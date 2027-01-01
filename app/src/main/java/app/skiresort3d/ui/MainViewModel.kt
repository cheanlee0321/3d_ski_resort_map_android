package app.skiresort3d.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.skiresort3d.BuildConfig
import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.data.geo.ResortDistance
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.model.AndroidResortCatalog
import app.skiresort3d.data.model.AppLocale
import app.skiresort3d.data.model.AppSettings
import app.skiresort3d.data.model.PrefectureGroup
import app.skiresort3d.data.model.PrefectureItem
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.data.repository.AppUpdateDownloadStatus
import app.skiresort3d.data.repository.AppUpdateManager
import app.skiresort3d.data.repository.LocationFetchResult
import app.skiresort3d.data.repository.LocationRepository
import app.skiresort3d.data.repository.PackDownloadManager
import app.skiresort3d.data.repository.PackDownloadStatus
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.RemoteAppVersion
import app.skiresort3d.data.repository.RemotePacksManifest
import app.skiresort3d.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface NearestLocationUiEvent {
    data class AutoOpenResort(val candidate: ResortDistance) : NearestLocationUiEvent
    data class ShowNearestCandidates(
        val candidates: List<ResortDistance>,
        val isOutsideJapan: Boolean,
    ) : NearestLocationUiEvent
    data class OutOfResortRange(
        val resortId: String,
        val distanceKm: Double,
        val limitKm: Double = MainViewModel.RESORT_LOCATION_RANGE_KM,
    ) : NearestLocationUiEvent
    data object PermissionDenied : NearestLocationUiEvent
    data object GpsDisabled : NearestLocationUiEvent
    data object Timeout : NearestLocationUiEvent
    data class Error(val message: String) : NearestLocationUiEvent
}

data class ResortsUiState(
    val catalog: AndroidResortCatalog? = null,
    val settings: AppSettings = AppSettings(),
    val searchQuery: String = "",
    val collapsedPrefectures: Set<String> = emptySet(),
    val filteredGroups: List<PrefectureGroup> = emptyList(),
    val visibleResortCount: Int = 0,
    val allExpanded: Boolean = true,
    val userLocation: UserLocation? = null,
    val distanceByResortId: Map<String, Double> = emptyMap(),
    val isLocating: Boolean = false,
    val packDownloadStatuses: Map<String, PackDownloadStatus> = emptyMap(),
    val packSizesBytes: Map<String, Long> = emptyMap(),
    val downloadedPackIds: Set<String> = emptySet(),
    val updatablePackIds: Set<String> = emptySet(),
)

data class AppUpdateUiState(
    val availableUpdate: RemoteAppVersion? = null,
    val downloadStatus: AppUpdateDownloadStatus = AppUpdateDownloadStatus.Idle,
    val isChecking: Boolean = false,
)

sealed interface AppUpdateToastEvent {
    data object AlreadyUpToDate : AppUpdateToastEvent
    data object CheckFailed : AppUpdateToastEvent
    data object InstallLaunchFailed : AppUpdateToastEvent
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val packRepository = PackRepository(application.applicationContext)
    val packDownloadManager = PackDownloadManager(application.applicationContext)
    val appUpdateManager = AppUpdateManager(application.applicationContext)
    val locationRepository = LocationRepository(application.applicationContext)
    private val settingsRepository = SettingsRepository(application.applicationContext)

    private val _appUpdateState = MutableStateFlow(AppUpdateUiState())
    val appUpdateState: StateFlow<AppUpdateUiState> = _appUpdateState.asStateFlow()

    private val _appUpdateToast = MutableStateFlow<AppUpdateToastEvent?>(null)
    val appUpdateToast: StateFlow<AppUpdateToastEvent?> = _appUpdateToast.asStateFlow()

    private var appUpdateDownloadJob: Job? = null

    private val catalogFlow = MutableStateFlow(runCatching { packRepository.loadCatalog() }.getOrNull())
    private val searchQueryFlow = MutableStateFlow("")
    private val collapsedFlow = MutableStateFlow<Set<String>>(emptySet())
    private val userLocationFlow = MutableStateFlow<UserLocation?>(null)
    private val isLocatingFlow = MutableStateFlow(false)
    private val packDownloadStatusesFlow = MutableStateFlow<Map<String, PackDownloadStatus>>(emptyMap())
    private val packSizesBytesFlow = MutableStateFlow<Map<String, Long>>(
        packDownloadManager.getCachedManifest()?.packs?.mapValues { it.value.sizeBytes } ?: emptyMap()
    )
    private val downloadedPackIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val updatablePackIdsFlow = MutableStateFlow<Set<String>>(emptySet())

    private val _locationEvent = MutableStateFlow<NearestLocationUiEvent?>(null)
    val locationEvent: StateFlow<NearestLocationUiEvent?> = _locationEvent.asStateFlow()

    init {
        refreshDownloadedPackIds()
        refreshUpdatablePackIds()
        viewModelScope.launch(Dispatchers.IO) {
            val validIds = catalogFlow.value?.resorts?.map { it.id }?.toSet().orEmpty()
            if (validIds.isNotEmpty() && packDownloadManager.pruneOrphanedPacks(validIds) > 0) {
                runCatching { packRepository.loadCatalog(forceRefresh = true) }.onSuccess {
                    catalogFlow.value = it
                }
                refreshDownloadedPackIds()
            }
            packDownloadManager.fetchManifest(forceRefresh = true).onSuccess { manifest ->
                packSizesBytesFlow.value = manifest.packs.mapValues { it.value.sizeBytes }
                refreshUpdatablePackIds(manifest)
            }
            appUpdateManager.cleanupStaleUpdateApks(BuildConfig.VERSION_CODE)
            val currentSettings = settingsRepository.settingsFlow.first()
            val nowMs = System.currentTimeMillis()
            if (nowMs - currentSettings.lastUpdateCheckAtMs >= AppUpdateManager.AUTO_CHECK_INTERVAL_MS) {
                appUpdateManager.fetchLatestVersion().onSuccess { remote ->
                    settingsRepository.setLastUpdateCheckAtMs(nowMs)
                    if (AppUpdateManager.isUpdateAvailable(remote, BuildConfig.VERSION_CODE) &&
                        remote.versionCode != currentSettings.skippedUpdateVersionCode
                    ) {
                        _appUpdateState.update { it.copy(availableUpdate = remote) }
                    }
                }
            }
        }
    }

    private val catalogIndexFlow = catalogFlow.map { catalog ->
        catalog?.let { buildCatalogSearchIndex(it) }
    }

    private val filteredGroupsFlow = combine(catalogIndexFlow, searchQueryFlow) { index, query ->
        if (index == null) {
            Triple(emptyList<PrefectureGroup>(), 0, query)
        } else {
            val groups = filterIndexedGroups(index, query)
            Triple(groups, groups.sumOf { it.resorts.size }, query)
        }
    }

    private val distancesFlow = combine(catalogFlow, userLocationFlow) { catalog, userLoc ->
        val distances = if (catalog != null && userLoc != null) {
            GeoUtils.distanceMap(userLoc.lat, userLoc.lon, catalog.resorts)
        } else {
            emptyMap()
        }
        userLoc to distances
    }

    val uiState: StateFlow<ResortsUiState> = combine(
        combine(catalogFlow, settingsRepository.settingsFlow, filteredGroupsFlow, collapsedFlow) { catalog, settings, filtered, collapsed ->
            Quad(catalog, settings, filtered, collapsed)
        },
        distancesFlow,
        isLocatingFlow,
        packDownloadStatusesFlow,
        packSizesBytesFlow,
        downloadedPackIdsFlow,
        updatablePackIdsFlow,
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val quad = args[0] as Quad<AndroidResortCatalog?, AppSettings, Triple<List<PrefectureGroup>, Int, String>, Set<String>>
        val catalog = quad.first
        val settings = quad.second
        val (groups, visibleCount, query) = quad.third
        val collapsed = quad.fourth
        @Suppress("UNCHECKED_CAST")
        val distPair = args[1] as Pair<UserLocation?, Map<String, Double>>
        val userLoc = distPair.first
        val distances = distPair.second
        val isLocating = args[2] as Boolean
        @Suppress("UNCHECKED_CAST")
        val downloadStatuses = args[3] as Map<String, PackDownloadStatus>
        @Suppress("UNCHECKED_CAST")
        val packSizes = args[4] as Map<String, Long>
        @Suppress("UNCHECKED_CAST")
        val downloadedIds = args[5] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val updatableIds = args[6] as Set<String>

        val isSearching = query.trim().isNotEmpty()
        val allExpanded = !isSearching &&
            catalog != null &&
            catalog.prefectures.all { it.regionName !in collapsed }

        ResortsUiState(
            catalog = catalog,
            settings = settings,
            searchQuery = query,
            collapsedPrefectures = collapsed,
            filteredGroups = groups,
            visibleResortCount = visibleCount,
            allExpanded = allExpanded,
            userLocation = userLoc,
            distanceByResortId = distances,
            isLocating = isLocating,
            packDownloadStatuses = downloadStatuses,
            packSizesBytes = packSizes,
            downloadedPackIds = downloadedIds,
            updatablePackIds = updatableIds,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val cat = catalogFlow.value
            val groups = if (cat != null) buildFilteredGroups(cat, "") else emptyList()
            ResortsUiState(
                catalog = cat,
                filteredGroups = groups,
                visibleResortCount = groups.sumOf { it.resorts.size },
            )
        },
    )

    private fun refreshDownloadedPackIds() {
        val resorts = catalogFlow.value?.resorts.orEmpty()
        downloadedPackIdsFlow.value = resorts
            .filter { packRepository.isPackDownloaded(it.id) }
            .map { it.id }
            .toSet()
    }

    private fun refreshUpdatablePackIds(manifest: RemotePacksManifest? = packDownloadManager.getCachedManifest()) {
        updatablePackIdsFlow.value = downloadedPackIdsFlow.value
            .filter { packDownloadManager.hasUpdateAvailable(it, manifest) }
            .toSet()
    }

    fun downloadResortPack(resortId: String, onSuccess: (() -> Unit)? = null) {
        val currentStatus = packDownloadStatusesFlow.value[resortId]
        if (currentStatus is PackDownloadStatus.Downloading || currentStatus is PackDownloadStatus.Extracting) {
            return
        }
        packDownloadStatusesFlow.update {
            it + (resortId to PackDownloadStatus.Downloading(0f, 0L, packSizesBytesFlow.value[resortId] ?: 0L))
        }
        viewModelScope.launch {
            val result = packDownloadManager.downloadPack(resortId) { status ->
                packDownloadStatusesFlow.update { it + (resortId to status) }
            }
            if (result.isSuccess) {
                withContext(Dispatchers.IO) {
                    runCatching { packRepository.loadCatalog(forceRefresh = true) }.onSuccess {
                        catalogFlow.value = it
                    }
                    refreshDownloadedPackIds()
                    val manifest = packDownloadManager.getCachedManifest()
                    manifest?.let {
                        packSizesBytesFlow.value = it.packs.mapValues { entry -> entry.value.sizeBytes }
                    }
                    refreshUpdatablePackIds(manifest)
                }
                onSuccess?.invoke()
            }
        }
    }

    fun deleteDownloadedPack(resortId: String, onDeleted: (() -> Unit)? = null) {
        val currentStatus = packDownloadStatusesFlow.value[resortId]
        if (currentStatus is PackDownloadStatus.Downloading || currentStatus is PackDownloadStatus.Extracting) {
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (packDownloadManager.deleteDownloadedPack(resortId)) {
                runCatching { packRepository.loadCatalog(forceRefresh = true) }.onSuccess {
                    catalogFlow.value = it
                }
                packDownloadStatusesFlow.update { it - resortId }
                refreshDownloadedPackIds()
                refreshUpdatablePackIds()
                if (onDeleted != null) {
                    withContext(Dispatchers.Main) {
                        onDeleted.invoke()
                    }
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun togglePrefecture(regionName: String) {
        collapsedFlow.update { current ->
            if (regionName in current) current - regionName else current + regionName
        }
    }

    fun toggleExpandCollapseAll() {
        val catalog = catalogFlow.value ?: return
        val allRegionNames = catalog.prefectures.map { it.regionName }.toSet()
        collapsedFlow.update { current ->
            if (current.isEmpty()) allRegionNames else emptySet()
        }
    }

    fun setLocale(locale: AppLocale) {
        viewModelScope.launch { settingsRepository.setLocale(locale) }
    }

    fun setUnitSystem(unitSystem: UnitSystem) {
        viewModelScope.launch { settingsRepository.setUnitSystem(unitSystem) }
    }

    fun setNearestRadiusKm(radiusKm: Double) {
        viewModelScope.launch { settingsRepository.setNearestRadiusKm(radiusKm) }
    }

    fun setRecordingIntervalSec(intervalSec: Int) {
        viewModelScope.launch { settingsRepository.setRecordingIntervalSec(intervalSec) }
    }

    fun setOffRouteThresholdM(meters: Int) {
        viewModelScope.launch { settingsRepository.setOffRouteThresholdM(meters) }
    }

    fun setKeepScreenOnNav(keepOn: Boolean) {
        viewModelScope.launch { settingsRepository.setKeepScreenOnNav(keepOn) }
    }

    fun checkForAppUpdateManually() {
        if (_appUpdateState.value.isChecking) return
        _appUpdateState.update { it.copy(isChecking = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = appUpdateManager.fetchLatestVersion()
                result.onSuccess { remote ->
                    settingsRepository.setLastUpdateCheckAtMs(System.currentTimeMillis())
                    if (AppUpdateManager.isUpdateAvailable(remote, BuildConfig.VERSION_CODE)) {
                        _appUpdateState.update {
                            it.copy(
                                availableUpdate = remote,
                                downloadStatus = AppUpdateDownloadStatus.Idle,
                            )
                        }
                    } else {
                        _appUpdateToast.value = AppUpdateToastEvent.AlreadyUpToDate
                    }
                }.onFailure {
                    _appUpdateToast.value = AppUpdateToastEvent.CheckFailed
                }
            } finally {
                _appUpdateState.update { it.copy(isChecking = false) }
            }
        }
    }

    private var appUpdateDownloadSeq: Long = 0L

    fun startAppUpdateDownload() {
        val state = _appUpdateState.value
        val remote = state.availableUpdate ?: return
        if (state.downloadStatus is AppUpdateDownloadStatus.Downloading ||
            state.downloadStatus is AppUpdateDownloadStatus.Verifying
        ) {
            return
        }
        val mySeq = ++appUpdateDownloadSeq
        appUpdateDownloadJob = viewModelScope.launch {
            appUpdateManager.downloadApk(remote) { status ->
                if (appUpdateDownloadSeq == mySeq) {
                    _appUpdateState.update { it.copy(downloadStatus = status) }
                }
            }
        }
    }

    fun cancelAppUpdateDownload() {
        appUpdateDownloadSeq++
        appUpdateDownloadJob?.cancel()
        appUpdateDownloadJob = null
        _appUpdateState.update { it.copy(downloadStatus = AppUpdateDownloadStatus.Idle) }
    }

    fun dismissAppUpdateDialog() {
        val status = _appUpdateState.value.downloadStatus
        if (status is AppUpdateDownloadStatus.Downloading ||
            status is AppUpdateDownloadStatus.Verifying
        ) {
            return
        }
        _appUpdateState.update {
            it.copy(
                availableUpdate = null,
                downloadStatus = AppUpdateDownloadStatus.Idle,
            )
        }
    }

    fun skipAvailableUpdate() {
        val remote = _appUpdateState.value.availableUpdate ?: return
        viewModelScope.launch {
            settingsRepository.setSkippedUpdateVersionCode(remote.versionCode)
        }
        _appUpdateState.update {
            it.copy(
                availableUpdate = null,
                downloadStatus = AppUpdateDownloadStatus.Idle,
            )
        }
    }

    fun reportInstallLaunchFailed() {
        _appUpdateToast.value = AppUpdateToastEvent.InstallLaunchFailed
    }

    fun consumeAppUpdateToast() {
        _appUpdateToast.value = null
    }

    fun hasLocationPermission(): Boolean = locationRepository.hasLocationPermission()

    fun consumeLocationEvent() {
        _locationEvent.value = null
    }

    fun reportPermissionDenied() {
        _locationEvent.value = NearestLocationUiEvent.PermissionDenied
    }

    fun locateNearestResort(autoOpenIfClose: Boolean = true, activeResortId: String? = null) {
        if (isLocatingFlow.value) return
        viewModelScope.launch {
            isLocatingFlow.value = true
            try {
                when (val result = locationRepository.fetchCurrentLocation()) {
                    is LocationFetchResult.Success -> {
                        val loc = result.location
                        userLocationFlow.value = loc
                        val catalog = catalogFlow.value ?: return@launch
                        val nearest3 = GeoUtils.findNearestResorts(loc.lat, loc.lon, catalog.resorts, limit = 3)
                        if (nearest3.isEmpty()) return@launch
                        val radiusKm = uiState.value.settings.nearestRadiusKm
                        if (autoOpenIfClose) {
                            val top = nearest3.first()
                            if (top.distanceKm <= radiusKm) {
                                _locationEvent.value = NearestLocationUiEvent.AutoOpenResort(top)
                            } else {
                                _locationEvent.value = NearestLocationUiEvent.ShowNearestCandidates(
                                    candidates = nearest3,
                                    isOutsideJapan = !GeoUtils.isInsideJapanBounds(loc.lat, loc.lon),
                                )
                            }
                        } else if (!activeResortId.isNullOrBlank()) {
                            val activeResort = catalog.resorts.firstOrNull { it.id == activeResortId }
                            if (activeResort != null) {
                                val distKm = GeoUtils.haversineDistanceKm(loc.lat, loc.lon, activeResort.lat, activeResort.lon)
                                if (distKm > RESORT_LOCATION_RANGE_KM) {
                                    _locationEvent.value = NearestLocationUiEvent.OutOfResortRange(
                                        resortId = activeResort.id,
                                        distanceKm = distKm,
                                        limitKm = RESORT_LOCATION_RANGE_KM,
                                    )
                                }
                            }
                        }
                    }

                    LocationFetchResult.PermissionDenied -> {
                        _locationEvent.value = NearestLocationUiEvent.PermissionDenied
                    }

                    LocationFetchResult.GpsDisabled -> {
                        _locationEvent.value = NearestLocationUiEvent.GpsDisabled
                    }

                    LocationFetchResult.Timeout -> {
                        _locationEvent.value = NearestLocationUiEvent.Timeout
                    }

                    is LocationFetchResult.Error -> {
                        _locationEvent.value = NearestLocationUiEvent.Error(result.message)
                    }
                }
            } finally {
                isLocatingFlow.value = false
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private data class IndexedResort(
        val resort: ResortItem,
        val searchHaystack: String,
    )

    private data class CatalogSearchIndex(
        val orderedPrefectures: List<Pair<PrefectureItem, List<IndexedResort>>>,
        val allGroupsUnfiltered: List<PrefectureGroup>,
    )

    companion object {
        const val RESORT_LOCATION_RANGE_KM = 10.0

        private fun buildCatalogSearchIndex(catalog: AndroidResortCatalog): CatalogSearchIndex {
            val byRegion = catalog.resorts.groupBy { it.regionName }
            val orderedPrefs = catalog.prefectures.sortedBy { it.order }
            val indexedPairs = ArrayList<Pair<PrefectureItem, List<IndexedResort>>>(orderedPrefs.size)
            val unfilteredGroups = ArrayList<PrefectureGroup>(orderedPrefs.size)

            for (pref in orderedPrefs) {
                val resortsInPref = byRegion[pref.regionName].orEmpty()
                if (resortsInPref.isEmpty()) continue
                unfilteredGroups += PrefectureGroup(prefecture = pref, resorts = resortsInPref)
                val indexedList = resortsInPref.map { r ->
                    val haystack = buildString {
                        append(r.nameZh).append(' ')
                        append(r.nameJa).append(' ')
                        append(r.nameEn).append(' ')
                        append(r.subtitle).append(' ')
                        append(r.id).append(' ')
                        append(pref.regionName).append(' ')
                        append(pref.jaName).append(' ')
                        append(pref.enName).append(' ')
                        append(pref.areaGroup).append(' ')
                        append(pref.jaAreaGroup).append(' ')
                        append(pref.enAreaGroup).append(' ')
                        r.aboutResorts.forEach { append(it).append(' ') }
                        if (r.isBackcountry) {
                            append("bc backcountry 野雪 バックカントリー ")
                        }
                    }.lowercase()
                    IndexedResort(r, haystack)
                }
                indexedPairs += pref to indexedList
            }
            return CatalogSearchIndex(indexedPairs, unfilteredGroups)
        }

        private fun filterIndexedGroups(
            index: CatalogSearchIndex,
            rawQuery: String,
        ): List<PrefectureGroup> {
            val query = rawQuery.trim().lowercase()
            if (query.isEmpty()) return index.allGroupsUnfiltered

            val groups = ArrayList<PrefectureGroup>(index.orderedPrefectures.size)
            for ((pref, indexedResorts) in index.orderedPrefectures) {
                val matched = indexedResorts.mapNotNull { item ->
                    if (item.searchHaystack.contains(query)) item.resort else null
                }
                if (matched.isNotEmpty()) {
                    groups += PrefectureGroup(prefecture = pref, resorts = matched)
                }
            }
            return groups
        }

        fun buildFilteredGroups(
            catalog: AndroidResortCatalog,
            rawQuery: String,
        ): List<PrefectureGroup> = filterIndexedGroups(buildCatalogSearchIndex(catalog), rawQuery)
    }
}
