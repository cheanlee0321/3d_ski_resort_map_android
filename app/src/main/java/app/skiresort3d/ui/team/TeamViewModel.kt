package app.skiresort3d.ui.team

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.db.SkiResortDatabase
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.RouteRepository
import app.skiresort3d.data.repository.TrackRepository
import app.skiresort3d.data.team.GroupRecordingSession
import app.skiresort3d.data.team.GoogleSignInHelper
import app.skiresort3d.data.team.GoogleSignInResult
import app.skiresort3d.data.team.LeaveValidationResult
import app.skiresort3d.data.team.LiveMemberLocation
import app.skiresort3d.data.team.MemberTrackSummary
import app.skiresort3d.data.team.RawTrackPoint
import app.skiresort3d.data.team.TeamBackend
import app.skiresort3d.data.team.TeamBackendFactory
import app.skiresort3d.data.team.TeamBackendMode
import app.skiresort3d.data.team.TeamInfo
import app.skiresort3d.data.team.TeamOpResult
import app.skiresort3d.data.team.TeamRules
import app.skiresort3d.data.team.TeamSharedRoute
import app.skiresort3d.data.team.TeamTrackMerger
import app.skiresort3d.data.team.TeamUser
import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.service.BleSafetyRopeBridge
import app.skiresort3d.service.TeamLocationBridge
import app.skiresort3d.service.TeamLocationService
import app.skiresort3d.service.TeamSharingState
import app.skiresort3d.ui.viewer.ReplaySession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class TeamUiState(
    val backendMode: TeamBackendMode = TeamBackendMode.DEMO,
    val user: TeamUser? = null,
    val joinedTeams: List<TeamInfo> = emptyList(),
    val team: TeamInfo? = null,
    val liveLocations: List<LiveMemberLocation> = emptyList(),
    val teamRoutes: List<TeamSharedRoute> = emptyList(),
    val activeSession: GroupRecordingSession? = null,
    val completedSessions: List<GroupRecordingSession> = emptyList(),
    val sharingState: TeamSharingState = TeamSharingState(),
    val isBusy: Boolean = false,
) {
    val isCaptain: Boolean get() = user != null && team?.captainUid == user.uid
}

class TeamViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val backend: TeamBackend = TeamBackendFactory.create(appContext)
    private val packRepo = PackRepository(appContext)
    private val db = SkiResortDatabase.getInstance(appContext)
    private val routeRepo = RouteRepository(db.routeDao())
    private val trackRepo = TrackRepository(db.trackDao(), DemElevationSampler(packRepo))
    private val json = Json { ignoreUnknownKeys = true }

    private val busyCount = AtomicInteger(0)
    private val _isBusy = MutableStateFlow(false)
    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _pendingRouteUpdate = MutableStateFlow<TeamSharedRoute?>(null)
    val pendingRouteUpdate: StateFlow<TeamSharedRoute?> = _pendingRouteUpdate.asStateFlow()

    private val trackedRouteVersions = mutableMapOf<String, Int>()
    private var currentlyNavigatedTeamRouteId: String? = null
    private var currentlyNavigatedVersion: Int = 0
    private var pendingInviteCodeAfterSignIn: String? = null

    val uiState: StateFlow<TeamUiState> = combine(
        combine(backend.currentUser, backend.joinedTeams, backend.currentTeam) { user, joined, team ->
            Triple(user, joined, team)
        },
        backend.liveLocations,
        backend.teamRoutes,
        combine(backend.activeSession, backend.completedSessions, TeamLocationBridge.state, _isBusy) { act, done, share, busy ->
            Quad(act, done, share, busy)
        },
    ) { (user, joined, team), locs, routes, (act, done, share, busy) ->
        TeamUiState(
            backendMode = backend.backendMode,
            user = user,
            joinedTeams = joined,
            team = team,
            liveLocations = locs,
            teamRoutes = routes,
            activeSession = act,
            completedSessions = done,
            sharingState = share,
            isBusy = busy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TeamUiState(backendMode = backend.backendMode))

    private val bridgeOnPublish: suspend (String?, LiveMemberLocation) -> Unit = { teamId, loc ->
        backend.publishLiveLocation(loc, teamId)
    }
    private val bridgeOnClear: suspend (String?) -> Unit = { teamId ->
        backend.clearMyLiveLocation(teamId)
    }
    private val bridgeIdentityProvider: () -> Triple<String, String, String>? = {
        val user = backend.currentUser.value
        val member = backend.currentTeam.value?.members?.firstOrNull { it.uid == user?.uid }
        if (user != null) Triple(user.uid, user.displayName, member?.colorHex ?: TeamRules.pickMemberColor(0)) else null
    }

    val teammatesJson: StateFlow<String> = combine(
        backend.liveLocations,
        backend.currentUser,
        BleSafetyRopeBridge.state,
    ) { locs, user, ropeState ->
        val merged = linkedMapOf<String, LiveMemberLocation>()
        for (l in locs) {
            if (l.uid == user?.uid) continue // Own dot is already rendered via native GPS
            if (!l.lat.isFinite() || !l.lon.isFinite()) continue
            merged[l.uid] = l
        }
        // Merge offline BLE peer coordinates whenever Firebase has no fresher fix
        for (bl in ropeState.bleLocations) {
            if (!bl.lat.isFinite() || !bl.lon.isFinite()) continue
            val existing = merged[bl.uid]
            if (existing == null || bl.updatedAtMs > existing.updatedAtMs) {
                merged[bl.uid] = bl
            }
        }
        val arr = JSONArray()
        for (l in merged.values) {
            arr.put(
                JSONObject().apply {
                    put("id", l.uid)
                    put("name", l.displayName)
                    put("color", l.colorHex)
                    put("lat", l.lat)
                    put("lon", l.lon)
                    l.ele?.takeIf { it.isFinite() }?.let { put("ele", it) }
                    l.headingDeg?.takeIf { it.isFinite() }?.let { put("heading", it.toDouble()) }
                    put("updatedAt", l.updatedAtMs)
                },
            )
        }
        arr.toString()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "[]")

    init {
        TeamLocationBridge.onPublish = bridgeOnPublish
        TeamLocationBridge.onClear = bridgeOnClear
        TeamLocationBridge.identityProvider = bridgeIdentityProvider

        // Stop live sharing if the active team changes externally (e.g., kicked, disbanded, or fallback)
        viewModelScope.launch {
            backend.currentTeam.collect { team ->
                val sharing = TeamLocationBridge.state.value
                val activeSharingTeamId = sharing.teamId ?: TeamLocationBridge.pendingTeamId
                if ((sharing.isSharing || TeamLocationBridge.startPending) &&
                    !activeSharingTeamId.isNullOrBlank() &&
                    team?.id != activeSharingTeamId
                ) {
                    stopActiveSharingAndNav(appContext)
                }
            }
        }

        // Watch for captain updates to the team route currently being navigated (non-disruptive prompt, Spec §7)
        viewModelScope.launch {
            backend.teamRoutes.collect { routes ->
                val navId = currentlyNavigatedTeamRouteId ?: return@collect
                val latest = routes.firstOrNull { it.id == navId } ?: return@collect
                val prevVer = trackedRouteVersions[navId] ?: currentlyNavigatedVersion
                if (latest.version > prevVer && latest.version > currentlyNavigatedVersion) {
                    _pendingRouteUpdate.value = latest
                }
            }
        }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun showMessage(message: String) {
        _toastMessage.value = message
    }

    fun signIn(displayName: String? = null, idToken: String? = null) = runBusy {
        when (val res = backend.signIn(displayName, idToken)) {
            is TeamOpResult.Success -> {
                val pendingCode = pendingInviteCodeAfterSignIn
                pendingInviteCodeAfterSignIn = null
                if (!pendingCode.isNullOrBlank()) {
                    when (val joinRes = backend.joinTeam(pendingCode)) {
                        is TeamOpResult.Success -> _toastMessage.value = "Joined ${joinRes.value.name}"
                        is TeamOpResult.Error -> _toastMessage.value = joinRes.message
                    }
                } else {
                    _toastMessage.value = "Signed in as ${res.value.displayName}"
                }
            }
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun signInWithGoogle(activityContext: Context) = runBusy {
        when (val gRes = GoogleSignInHelper.signIn(activityContext)) {
            is GoogleSignInResult.Success -> {
                when (val res = backend.signIn(gRes.displayName, gRes.idToken)) {
                    is TeamOpResult.Success -> {
                        val pendingCode = pendingInviteCodeAfterSignIn
                        pendingInviteCodeAfterSignIn = null
                        if (!pendingCode.isNullOrBlank()) {
                            when (val joinRes = backend.joinTeam(pendingCode)) {
                                is TeamOpResult.Success -> _toastMessage.value = "Joined ${joinRes.value.name}"
                                is TeamOpResult.Error -> _toastMessage.value = joinRes.message
                            }
                        } else {
                            _toastMessage.value = "Signed in as ${res.value.displayName}"
                        }
                    }
                    is TeamOpResult.Error -> _toastMessage.value = res.message
                }
            }
            GoogleSignInResult.Cancelled -> Unit
            is GoogleSignInResult.Error -> _toastMessage.value = gRes.message
        }
    }

    private fun stopActiveSharingAndNav(context: Context = appContext) {
        onStopNavigatingTeamRoute()
        val sharing = TeamLocationBridge.state.value
        val hasTeamSharing = (sharing.isSharing && !sharing.teamId.isNullOrBlank()) ||
            (TeamLocationBridge.startPending && !TeamLocationBridge.pendingTeamId.isNullOrBlank())
        if (hasTeamSharing) {
            TeamLocationService.stop(context)
        }
    }

    fun signOut(context: Context) = runBusy {
        pendingInviteCodeAfterSignIn = null
        stopActiveSharingAndNav(context)
        backend.signOut()
    }

    fun createTeam(name: String) = runBusy {
        if (backend.currentTeam.value != null) {
            stopActiveSharingAndNav()
        }
        when (val res = backend.createTeam(name)) {
            is TeamOpResult.Success -> _toastMessage.value = "Created ${res.value.name} (${res.value.inviteCode})"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun joinTeam(rawCodeOrLink: String) = runBusy {
        val normalized = TeamRules.normalizeInviteCode(rawCodeOrLink)
        if (backend.currentUser.value == null) {
            if (backend.backendMode == TeamBackendMode.DEMO) {
                backend.signIn("Rider")
            } else {
                if (normalized.length == 6) {
                    pendingInviteCodeAfterSignIn = normalized
                    _toastMessage.value = "Sign in to join $normalized"
                } else {
                    _toastMessage.value = "Please sign in first"
                }
                return@runBusy
            }
        }
        val previousTeam = backend.currentTeam.value
        if (previousTeam != null && previousTeam.inviteCode != normalized) {
            stopActiveSharingAndNav()
        }
        when (val res = backend.joinTeam(rawCodeOrLink)) {
            is TeamOpResult.Success -> _toastMessage.value = "Joined ${res.value.name}"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun selectTeam(teamId: String) = runBusy {
        if (backend.currentTeam.value?.id == teamId) return@runBusy
        stopActiveSharingAndNav()
        when (val res = backend.selectTeam(teamId)) {
            is TeamOpResult.Success -> _toastMessage.value = "Switched to ${res.value.name}"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun leaveTeam(context: Context) = runBusy {
        val user = backend.currentUser.value
        val team = backend.currentTeam.value
        if (user != null && team != null && TeamRules.validateLeave(team, user.uid) == LeaveValidationResult.Allowed) {
            stopActiveSharingAndNav(context)
        }
        when (val res = backend.leaveTeam()) {
            is TeamOpResult.Success -> {
                stopActiveSharingAndNav(context)
                val next = backend.currentTeam.value
                _toastMessage.value = if (next != null) "Left team · Switched to ${next.name}" else "Left team"
            }
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun disbandTeam(context: Context) = runBusy {
        val user = backend.currentUser.value
        val team = backend.currentTeam.value
        if (user != null && team != null && team.captainUid == user.uid) {
            stopActiveSharingAndNav(context)
        }
        when (val res = backend.disbandTeam()) {
            is TeamOpResult.Success -> {
                stopActiveSharingAndNav(context)
                val next = backend.currentTeam.value
                _toastMessage.value = if (next != null) "Team disbanded · Switched to ${next.name}" else "Team disbanded"
            }
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun transferCaptain(targetUid: String) = runBusy {
        when (val res = backend.transferCaptain(targetUid)) {
            is TeamOpResult.Success -> _toastMessage.value = "Captaincy transferred"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun kickMember(targetUid: String, blacklist: Boolean) = runBusy {
        when (val res = backend.kickMember(targetUid, blacklist)) {
            is TeamOpResult.Success -> _toastMessage.value = if (blacklist) "Member removed & blocked" else "Member removed"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun toggleLocationSharing(context: Context, enable: Boolean, intervalSec: Int, autoStopMinutes: Int) {
        val team = backend.currentTeam.value ?: return
        if (enable) {
            TeamLocationService.start(context, team.name, intervalSec, autoStopMinutes, teamId = team.id)
            _toastMessage.value = "Live sharing ON (${intervalSec}s)"
        } else {
            TeamLocationService.stop(context)
            _toastMessage.value = "Live sharing stopped"
        }
    }

    fun onAppForegroundChanged(isForeground: Boolean) {
        backend.setForegroundActive(isForeground)
    }

    fun shareInviteLink(context: Context, team: TeamInfo) {
        val link = TeamRules.buildInviteLink(team.inviteCode)
        val text = "Join my ski squad \"${team.name}\" in 3D Ski Resort!\nInvite code: ${team.inviteCode}\n$link"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Share Team Invite"))
        }.onFailure {
            _toastMessage.value = "Unable to open share sheet"
        }
    }

    fun publishRoute(route: RouteEntity, setActive: Boolean = true) = runBusy {
        when (val res = backend.publishTeamRoute(route, setActive)) {
            is TeamOpResult.Success -> _toastMessage.value = "Published \"${res.value.title}\" (v${res.value.version})"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun bumpRouteVersion(route: TeamSharedRoute) = runBusy {
        // Only apply demo coordinate offset in offline Demo mode; preserve real waypoints in Firebase Live mode.
        val updatedWaypoints = if (backend.backendMode == TeamBackendMode.DEMO && route.waypoints.isNotEmpty()) {
            val last = route.waypoints.last()
            route.waypoints.dropLast(1) + last.copy(
                lat = last.lat + 0.0012,
                lon = last.lon + 0.0010,
                name = "${last.name.ifBlank { "Finish" }} (v${route.version + 1})",
            )
        } else {
            route.waypoints
        }
        when (val res = backend.bumpTeamRouteVersion(route.id, updatedWaypoints)) {
            is TeamOpResult.Success -> _toastMessage.value = "Updated \"${res.value.title}\" to v${res.value.version}"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun setActiveTeamRoute(routeId: String?) = runBusy {
        when (val res = backend.setActiveTeamRoute(routeId)) {
            is TeamOpResult.Success -> Unit
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun deleteTeamRoute(routeId: String) = runBusy {
        when (val res = backend.deleteTeamRoute(routeId)) {
            is TeamOpResult.Success -> Unit
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun toRouteEntity(shared: TeamSharedRoute): RouteEntity {
        val now = System.currentTimeMillis()
        return RouteEntity(
            id = "teamroute_${shared.id}_v${shared.version}",
            title = shared.title,
            activityType = shared.activityType,
            resortId = shared.resortId,
            locationLabel = shared.locationLabel,
            waypointsJson = json.encodeToString(shared.waypoints),
            totalDistanceM = 0.0,
            totalAscentM = 0.0,
            totalDescentM = 0.0,
            estimatedDurationSec = 0L,
            createdAtMs = now,
            updatedAtMs = now,
        )
    }

    fun saveCopyToMyRoutes(shared: TeamSharedRoute) = runBusy {
        routeRepo.saveRoute(
            id = "copy_${UUID.randomUUID().toString().take(8)}",
            title = shared.title,
            activityType = shared.activityType,
            resortId = shared.resortId,
            locationLabel = shared.locationLabel,
            waypoints = shared.waypoints,
        )
        _toastMessage.value = "Saved copy of \"${shared.title}\""
    }

    fun onStartNavigatingTeamRoute(shared: TeamSharedRoute) {
        currentlyNavigatedTeamRouteId = shared.id
        currentlyNavigatedVersion = shared.version
        trackedRouteVersions[shared.id] = shared.version
        _pendingRouteUpdate.value = null
    }

    fun onStopNavigatingTeamRoute() {
        currentlyNavigatedTeamRouteId = null
        _pendingRouteUpdate.value = null
    }

    fun dismissPendingRouteUpdate() {
        _pendingRouteUpdate.value?.let { latest ->
            trackedRouteVersions[latest.id] = latest.version
        }
        _pendingRouteUpdate.value = null
    }

    fun acceptPendingRouteUpdate(): TeamSharedRoute? {
        val latest = _pendingRouteUpdate.value ?: return null
        currentlyNavigatedVersion = latest.version
        trackedRouteVersions[latest.id] = latest.version
        _pendingRouteUpdate.value = null
        return latest
    }

    fun startGroupSession(title: String, activityType: String, resortId: String?) = runBusy {
        when (val res = backend.startGroupSession(title, activityType, resortId)) {
            is TeamOpResult.Success -> _toastMessage.value = "Group recording started"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun setGroupConsent(sessionId: String, optIn: Boolean) = runBusy {
        when (val res = backend.setGroupSessionConsent(sessionId, optIn)) {
            is TeamOpResult.Success -> _toastMessage.value = if (optIn) "Opted in to group recording" else "Opted out — location won't be archived"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun stopAndMergeGroupSession(localTrackId: String? = null) = runBusy {
        val activeStartMs = backend.activeSession.value?.startedAtMs ?: 0L
        val localPts = if (!localTrackId.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                trackRepo.getPoints(localTrackId)
                    .filter { activeStartMs <= 0L || it.timestampMs >= activeStartMs - 10_000L }
                    .map { RawTrackPoint(it.timestampMs, it.lat, it.lon, it.filteredEleM ?: it.rawEleM ?: 0.0) }
            }.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        when (val res = backend.stopAndMergeGroupSession(localPts)) {
            is TeamOpResult.Success -> _toastMessage.value = "Merged ${res.value.memberSummaries.size} member tracks"
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun deleteCompletedSession(sessionId: String) = runBusy {
        when (val res = backend.deleteCompletedSession(sessionId)) {
            is TeamOpResult.Success -> Unit
            is TeamOpResult.Error -> _toastMessage.value = res.message
        }
    }

    fun buildMultiReplaySession(
        session: GroupRecordingSession,
        selectedUids: Set<String>? = null,
    ): ReplaySession? {
        if (session.multiReplayJson.isBlank()) return null
        val obj = runCatching { JSONObject(session.multiReplayJson) }.getOrNull() ?: return null
        val rawParticipants = obj.optJSONArray("participants")
        if (rawParticipants == null || rawParticipants.length() == 0) return null
        var startMs = obj.optLong("startMs", session.startedAtMs)
        var endMs = obj.optLong("endMs", session.endedAtMs ?: (startMs + 60_000L))

        if (selectedUids != null) {
            val filtered = JSONArray()
            var minTs = Long.MAX_VALUE
            var maxTs = Long.MIN_VALUE
            for (i in 0 until rawParticipants.length()) {
                val p = rawParticipants.optJSONObject(i) ?: continue
                val id = p.optString("id")
                if (id !in selectedUids) continue
                filtered.put(p)
                val pts = p.optJSONArray("points") ?: continue
                for (j in 0 until pts.length()) {
                    val pt = pts.optJSONArray(j) ?: continue
                    val ts = pt.optLong(0, Long.MIN_VALUE)
                    if (ts != Long.MIN_VALUE) {
                        if (ts < minTs) minTs = ts
                        if (ts > maxTs) maxTs = ts
                    }
                }
            }
            if (filtered.length() == 0) return null
            obj.put("participants", filtered)
            if (minTs != Long.MAX_VALUE && maxTs != Long.MIN_VALUE) {
                startMs = minTs
                endMs = maxOf(minTs + 1000L, maxTs)
                obj.put("startMs", startMs)
                obj.put("endMs", endMs)
            }
        }

        val useThreeJs = session.activityType == "ski" &&
            !session.resortId.isNullOrBlank() &&
            packRepo.isPackBundled(session.resortId)
        return ReplaySession(
            trackId = session.id,
            title = session.title,
            activityType = session.activityType,
            resortId = session.resortId,
            useThreeJs = useThreeJs,
            replayJson = obj.toString(),
            startTimeMs = startMs,
            endTimeMs = endMs,
            isMultiReplay = true,
        )
    }

    fun shareMemberGpx(context: Context, session: GroupRecordingSession, summary: MemberTrackSummary) {
        val gpxText = summary.gpxContent.ifBlank {
            TeamTrackMerger.extractMemberGpx(session.mergedGpx, summary.displayName, session.title)
        }
        if (gpxText.isBlank()) {
            _toastMessage.value = "No GPX content available"
            return
        }
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeTitle = session.title.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "group_ride" }
            val safeName = summary.displayName.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "member" }
            val file = File(dir, "${safeTitle}_${safeName}.gpx")
            file.writeText(gpxText, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/gpx+xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share ${summary.displayName} GPX"))
        }.onFailure {
            _toastMessage.value = "Failed to export GPX"
        }
    }

    fun shareMergedGpx(context: Context, session: GroupRecordingSession) {
        if (session.mergedGpx.isBlank()) {
            _toastMessage.value = "No GPX content available"
            return
        }
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = session.title.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "group_ride" }
            val file = File(dir, "${safeName}_merged.gpx")
            file.writeText(session.mergedGpx, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/gpx+xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Merged GPX"))
        }.onFailure {
            _toastMessage.value = "Failed to export GPX"
        }
    }

    private fun runBusy(block: suspend () -> Unit) {
        viewModelScope.launch {
            if (busyCount.incrementAndGet() > 0) {
                _isBusy.value = true
            }
            try {
                block()
            } finally {
                if (busyCount.decrementAndGet() <= 0) {
                    busyCount.set(0)
                    _isBusy.value = false
                }
            }
        }
    }

    override fun onCleared() {
        if (TeamLocationBridge.onPublish === bridgeOnPublish) TeamLocationBridge.onPublish = null
        if (TeamLocationBridge.onClear === bridgeOnClear) TeamLocationBridge.onClear = null
        if (TeamLocationBridge.identityProvider === bridgeIdentityProvider) TeamLocationBridge.identityProvider = null
        backend.destroy()
        super.onCleared()
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
