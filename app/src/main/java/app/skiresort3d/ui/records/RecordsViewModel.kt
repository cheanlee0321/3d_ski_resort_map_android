package app.skiresort3d.ui.records

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.skiresort3d.data.db.SkiResortDatabase
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.db.TrackSegmentEntity
import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.data.io.GpxBatchZipExporter
import app.skiresort3d.data.io.GpxSerializer
import app.skiresort3d.data.io.TrackFileImporter
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.RecordOrganizer
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.TrackRepository
import app.skiresort3d.data.tracking.ReplayJsonBuilder
import app.skiresort3d.service.ActiveRecordingState
import app.skiresort3d.service.RecordingController
import app.skiresort3d.service.RecordingStatus
import app.skiresort3d.service.TrackRecordingService
import app.skiresort3d.ui.viewer.ReplaySession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class TrackDetailState(
    val track: TrackEntity,
    val points: List<TrackPointEntity>,
    val segments: List<TrackSegmentEntity>,
)

sealed interface RecordsToastEvent {
    data class ImportSuccess(val title: String, val pointCount: Int) : RecordsToastEvent
    data object ImportFailed : RecordsToastEvent
    data class BatchUpdated(val count: Int) : RecordsToastEvent
    data class BatchDeleted(val count: Int) : RecordsToastEvent
    data class ZipExported(val count: Int) : RecordsToastEvent
    data object ZipExportFailed : RecordsToastEvent
    data class AutoClassified(val count: Int) : RecordsToastEvent
}

class RecordsViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val packRepo = PackRepository(appContext)
    private val trackRepo = TrackRepository(
        trackDao = SkiResortDatabase.getInstance(appContext).trackDao(),
        demSampler = DemElevationSampler(packRepo),
    )

    val tracks: StateFlow<List<TrackEntity>> = trackRepo.observeFinishedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeRecording: StateFlow<ActiveRecordingState> = RecordingController.state

    private val _unfinishedTrack = MutableStateFlow<TrackEntity?>(null)
    val unfinishedTrack: StateFlow<TrackEntity?> = _unfinishedTrack.asStateFlow()

    private val _selectedDetail = MutableStateFlow<TrackDetailState?>(null)
    val selectedDetail: StateFlow<TrackDetailState?> = _selectedDetail.asStateFlow()

    private val _toastEvent = MutableStateFlow<RecordsToastEvent?>(null)
    val toastEvent: StateFlow<RecordsToastEvent?> = _toastEvent.asStateFlow()

    private var detailLoadJob: Job? = null
    private var switchTypeJob: Job? = null

    init {
        checkUnfinishedTrack()
    }

    fun checkUnfinishedTrack() {
        viewModelScope.launch {
            if (activeRecording.value.status == RecordingStatus.IDLE) {
                _unfinishedTrack.value = trackRepo.findLatestUnfinishedTrack()
            }
        }
    }

    fun consumeToast() {
        _toastEvent.value = null
    }

    fun startRecording(
        context: Context,
        activityType: String,
        intervalSec: Int,
        matchedResort: ResortItem?,
        resumeTrackId: String? = null,
    ) {
        _unfinishedTrack.value = null
        TrackRecordingService.sendAction(
            context = context,
            action = TrackRecordingService.ACTION_START,
            activityType = activityType,
            resortId = matchedResort?.id,
            regionName = matchedResort?.regionName,
            locationLabel = matchedResort?.nameZh,
            category = if (matchedResort != null) RecordCategory.RESORT_3D else RecordCategory.EXPLORE,
            intervalSec = intervalSec,
            resumeTrackId = resumeTrackId,
        )
    }

    fun pauseRecording(context: Context) {
        TrackRecordingService.sendAction(context, TrackRecordingService.ACTION_PAUSE)
    }

    fun resumeRecording(context: Context) {
        TrackRecordingService.sendAction(context, TrackRecordingService.ACTION_RESUME)
    }

    fun stopRecording(context: Context) {
        TrackRecordingService.sendAction(context, TrackRecordingService.ACTION_STOP)
    }

    fun finalizeUnfinishedTrack(trackId: String) {
        viewModelScope.launch {
            val resorts = withContext(Dispatchers.IO) {
                runCatching { packRepo.loadCatalog().resorts }.getOrDefault(emptyList())
            }
            trackRepo.autoResolveLocationIfMissing(trackId, resorts, appContext)
            trackRepo.recomputeAndSaveStats(trackId, markFinished = true)
            _unfinishedTrack.value = null
        }
    }

    fun openTrackDetail(trackId: String) {
        detailLoadJob?.cancel()
        detailLoadJob = viewModelScope.launch {
            val track = trackRepo.getTrack(trackId) ?: return@launch
            val pts = trackRepo.getPoints(trackId)
            val segs = trackRepo.getSegments(trackId)
            _selectedDetail.value = TrackDetailState(track, pts, segs)
        }
    }

    fun closeTrackDetail() {
        detailLoadJob?.cancel()
        detailLoadJob = null
        _selectedDetail.value = null
    }

    fun renameTrack(trackId: String, newTitle: String) {
        viewModelScope.launch {
            trackRepo.renameTrack(trackId, newTitle)
            if (_selectedDetail.value?.track?.id == trackId) {
                openTrackDetail(trackId)
            }
        }
    }

    fun updateTrackMeta(
        trackId: String,
        title: String,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        notes: String?,
    ) {
        viewModelScope.launch {
            trackRepo.updateTrackMeta(
                trackId = trackId,
                title = title,
                category = category,
                resortId = resortId,
                regionName = regionName,
                locationLabel = locationLabel,
                notes = notes,
            )
            if (_selectedDetail.value?.track?.id == trackId) {
                openTrackDetail(trackId)
            }
        }
    }

    fun toggleTrackStar(trackId: String, currentStarred: Boolean) {
        viewModelScope.launch {
            trackRepo.setTrackStarred(trackId, !currentStarred)
            if (_selectedDetail.value?.track?.id == trackId) {
                openTrackDetail(trackId)
            }
        }
    }

    fun batchUpdateTracks(
        trackIds: Collection<String>,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
    ) {
        val ids = trackIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            trackRepo.batchUpdateOrganization(ids, category, resortId, regionName, locationLabel)
            _toastEvent.value = RecordsToastEvent.BatchUpdated(ids.size)
            val currentDetailId = _selectedDetail.value?.track?.id
            if (currentDetailId != null && currentDetailId in ids) {
                openTrackDetail(currentDetailId)
            }
        }
    }

    fun batchDeleteTracks(trackIds: Collection<String>) {
        val ids = trackIds.toList()
        if (ids.isEmpty()) return
        if (_selectedDetail.value?.track?.id in ids) {
            detailLoadJob?.cancel()
            detailLoadJob = null
            _selectedDetail.value = null
        }
        viewModelScope.launch {
            trackRepo.deleteTracks(ids)
            _toastEvent.value = RecordsToastEvent.BatchDeleted(ids.size)
        }
    }

    fun exportTracksZip(context: Context, trackIds: Collection<String>) {
        val ids = trackIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val bundle = withContext(Dispatchers.IO) {
                ids.mapNotNull { id ->
                    val track = trackRepo.getTrack(id) ?: return@mapNotNull null
                    val pts = trackRepo.getPoints(id)
                    track to pts
                }
            }
            if (bundle.isEmpty()) {
                _toastEvent.value = RecordsToastEvent.ZipExportFailed
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                GpxBatchZipExporter.exportAndShareTracksZip(context, bundle)
            }
            _toastEvent.value = if (ok) {
                RecordsToastEvent.ZipExported(bundle.size)
            } else {
                RecordsToastEvent.ZipExportFailed
            }
        }
    }

    fun autoClassifyAllTracks() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                val resorts = runCatching { packRepo.loadCatalog().resorts }.getOrDefault(emptyList())
                trackRepo.autoClassifyAllTracks(resorts, appContext)
            }
            _toastEvent.value = RecordsToastEvent.AutoClassified(count)
        }
    }

    fun switchActivityType(trackId: String, newType: String) {
        switchTypeJob?.cancel()
        switchTypeJob = viewModelScope.launch {
            val updated = trackRepo.recomputeAndSaveStats(trackId, activityTypeOverride = newType) ?: return@launch
            if (_selectedDetail.value?.track?.id == trackId) {
                val pts = trackRepo.getPoints(trackId)
                val segs = trackRepo.getSegments(trackId)
                if (_selectedDetail.value?.track?.id == trackId) {
                    _selectedDetail.value = TrackDetailState(updated, pts, segs)
                }
            }
        }
    }

    fun deleteTrack(trackId: String) {
        if (_selectedDetail.value?.track?.id == trackId) {
            detailLoadJob?.cancel()
            detailLoadJob = null
            _selectedDetail.value = null
        }
        viewModelScope.launch {
            trackRepo.deleteTrack(trackId)
            if (_selectedDetail.value?.track?.id == trackId) {
                _selectedDetail.value = null
            }
        }
    }

    fun exportTrackGpx(context: Context, trackId: String) {
        viewModelScope.launch {
            val track = trackRepo.getTrack(trackId) ?: return@launch
            val pts = trackRepo.getPoints(trackId)
            withContext(Dispatchers.Main) {
                GpxSerializer.exportAndShare(context, track, pts)
            }
        }
    }

    fun buildReplaySession(detail: TrackDetailState): ReplaySession? {
        val json = ReplayJsonBuilder.buildJson(detail.track, detail.points, detail.segments) ?: return null
        val useThreeJs = RecordOrganizer.effectiveCategory(detail.track) == RecordCategory.RESORT_3D &&
            !detail.track.resortId.isNullOrBlank() &&
            packRepo.isPackBundled(detail.track.resortId)
        return ReplaySession(
            trackId = detail.track.id,
            title = detail.track.title,
            activityType = detail.track.activityType,
            resortId = detail.track.resortId,
            useThreeJs = useThreeJs,
            replayJson = json,
            startTimeMs = detail.points.first().timestampMs,
            endTimeMs = detail.points.last().timestampMs,
        )
    }

    fun buildReplaySessionForTrack(trackId: String, onReady: (ReplaySession?) -> Unit) {
        viewModelScope.launch {
            val track = trackRepo.getTrack(trackId)
            if (track == null) {
                onReady(null)
                return@launch
            }
            val pts = trackRepo.getPoints(trackId)
            val segs = trackRepo.getSegments(trackId)
            onReady(buildReplaySession(TrackDetailState(track, pts, segs)))
        }
    }

    fun importFromUri(uri: Uri, openAfterImport: Boolean = true) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = queryDisplayName(uri)
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@runCatching null
                    val newId = UUID.randomUUID().toString()
                    val parsed = TrackFileImporter.parse(bytes, fileName, newId)
                    if (parsed.points.isEmpty()) return@runCatching null

                    val fallbackTitle = fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Imported Track"
                    val resorts = runCatching { packRepo.loadCatalog().resorts }.getOrDefault(emptyList())

                    val entity = TrackEntity(
                        id = newId,
                        title = parsed.title ?: fallbackTitle,
                        activityType = parsed.activityTypeHint ?: "",
                        source = "imported",
                        resortId = parsed.resortIdHint,
                        locationLabel = parsed.locationLabelHint,
                        startedAtMs = parsed.points.first().timestampMs,
                        endedAtMs = parsed.points.last().timestampMs,
                        isFinished = true,
                        category = parsed.categoryHint ?: RecordCategory.EXPLORE,
                        regionName = parsed.regionNameHint,
                        notes = parsed.notesHint,
                        isStarred = parsed.isStarredHint,
                    )
                    trackRepo.insertImportedTrack(
                        track = entity,
                        points = parsed.points,
                        resorts = resorts,
                        context = appContext,
                        categoryHint = parsed.categoryHint,
                        resortIdHint = parsed.resortIdHint,
                        regionNameHint = parsed.regionNameHint,
                        locationLabelHint = parsed.locationLabelHint,
                    )
                }.getOrNull()
            }

            if (result != null) {
                _toastEvent.value = RecordsToastEvent.ImportSuccess(result.title, result.pointCount)
                if (openAfterImport) {
                    openTrackDetail(result.id)
                }
            } else {
                _toastEvent.value = RecordsToastEvent.ImportFailed
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment
    }.getOrNull()
}
