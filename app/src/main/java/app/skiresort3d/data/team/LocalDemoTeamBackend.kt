package app.skiresort3d.data.team

import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.model.RouteWaypoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.cos
import kotlin.math.sin

/**
 * Interactive offline/emulator Team Mode backend simulating real 5s live Niseko teammates,
 * invite code DEMO26, captaincy controls, route version bumps, and 1s/5s group replay merging.
 * Automatically replaced by [FirebaseTeamBackend] when `app/google-services.json` is configured.
 */
class LocalDemoTeamBackend : TeamBackend {
    override val backendMode: TeamBackendMode = TeamBackendMode.DEMO

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true }

    private data class DemoTeamState(
        var team: TeamInfo,
        var routes: List<TeamSharedRoute> = emptyList(),
        var activeSession: GroupRecordingSession? = null,
        var completedSessions: List<GroupRecordingSession> = emptyList(),
    )

    private val stateLock = Any()
    private val teamsById = LinkedHashMap<String, DemoTeamState>()

    private val _currentUser = MutableStateFlow<TeamUser?>(null)
    override val currentUser: StateFlow<TeamUser?> = _currentUser.asStateFlow()

    private val _joinedTeams = MutableStateFlow<List<TeamInfo>>(emptyList())
    override val joinedTeams: StateFlow<List<TeamInfo>> = _joinedTeams.asStateFlow()

    private val _currentTeam = MutableStateFlow<TeamInfo?>(null)
    override val currentTeam: StateFlow<TeamInfo?> = _currentTeam.asStateFlow()

    private val _liveLocations = MutableStateFlow<List<LiveMemberLocation>>(emptyList())
    override val liveLocations: StateFlow<List<LiveMemberLocation>> = _liveLocations.asStateFlow()

    private val _teamRoutes = MutableStateFlow<List<TeamSharedRoute>>(emptyList())
    override val teamRoutes: StateFlow<List<TeamSharedRoute>> = _teamRoutes.asStateFlow()

    private val _activeSession = MutableStateFlow<GroupRecordingSession?>(null)
    override val activeSession: StateFlow<GroupRecordingSession?> = _activeSession.asStateFlow()

    private val _completedSessions = MutableStateFlow<List<GroupRecordingSession>>(emptyList())
    override val completedSessions: StateFlow<List<GroupRecordingSession>> = _completedSessions.asStateFlow()

    private var simJob: Job? = null
    private val simTick = AtomicInteger(0)
    @Volatile private var myLiveLocation: LiveMemberLocation? = null
    private val proxyBuffer = ConcurrentHashMap<String, CopyOnWriteArrayList<RawTrackPoint>>()
    private val demoTracks = ConcurrentHashMap<String, MutableList<RawTrackPoint>>()

    private val demoTeammates = listOf(
        DemoRunner("demo_kenji", "Kenji", TeamRules.pickMemberColor(1), 42.8675, 140.6920, 1080.0, 42.8585, 140.7060, 320.0),
        DemoRunner("demo_yuki", "Yuki", TeamRules.pickMemberColor(2), 42.8662, 140.6840, 1020.0, 42.8562, 140.6980, 360.0),
        DemoRunner("demo_alex", "Alex", TeamRules.pickMemberColor(3), 42.8690, 140.6995, 960.0, 42.8610, 140.7130, 310.0),
    )

    private data class DemoRunner(
        val uid: String,
        val name: String,
        val color: String,
        val startLat: Double,
        val startLon: Double,
        val startEle: Double,
        val endLat: Double,
        val endLon: Double,
        val endEle: Double,
    ) {
        fun sampleAt(progress: Double, lateralOffset: Double): Triple<Double, Double, Double> {
            val t = progress.coerceIn(0.0, 1.0)
            val lat = startLat + (endLat - startLat) * t + sin(t * Math.PI * 3.0) * lateralOffset
            val lon = startLon + (endLon - startLon) * t + cos(t * Math.PI * 2.5) * lateralOffset
            val ele = startEle + (endEle - startEle) * t
            return Triple(lat, lon, ele)
        }
    }

    override suspend fun signIn(displayNameOverride: String?, idToken: String?): TeamOpResult<TeamUser> {
        val name = displayNameOverride?.trim()?.takeIf { it.isNotBlank() } ?: "Rider"
        val user = TeamUser(
            uid = "local_me",
            displayName = name,
            email = "demo@skiresort3d.local",
        )
        _currentUser.value = user
        return TeamOpResult.Success(user)
    }

    private fun syncJoinedTeams() {
        val snapshot = synchronized(stateLock) { teamsById.values.map { it.team } }
        _joinedTeams.value = snapshot
    }

    private fun saveActiveStateToMap() {
        val active = _currentTeam.value ?: return
        synchronized(stateLock) {
            val existing = teamsById[active.id]
            if (existing != null) {
                existing.team = active
                existing.routes = _teamRoutes.value
                existing.activeSession = _activeSession.value
                existing.completedSessions = _completedSessions.value
            } else {
                teamsById[active.id] = DemoTeamState(
                    team = active,
                    routes = _teamRoutes.value,
                    activeSession = _activeSession.value,
                    completedSessions = _completedSessions.value,
                )
            }
        }
        syncJoinedTeams()
    }

    private fun activateTeamState(state: DemoTeamState) {
        proxyBuffer.clear()
        demoTracks.clear()
        _currentTeam.value = state.team
        _teamRoutes.value = state.routes
        _activeSession.value = state.activeSession
        _completedSessions.value = state.completedSessions
        startSimulation()
    }

    override suspend fun signOut() {
        stopSimulation()
        myLiveLocation = null
        proxyBuffer.clear()
        demoTracks.clear()
        synchronized(stateLock) { teamsById.clear() }
        _joinedTeams.value = emptyList()
        _currentTeam.value = null
        _liveLocations.value = emptyList()
        _teamRoutes.value = emptyList()
        _activeSession.value = null
        _completedSessions.value = emptyList()
        _currentUser.value = null
    }

    override suspend fun createTeam(name: String): TeamOpResult<TeamInfo> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Sign in first")
        saveActiveStateToMap()
        myLiveLocation = null
        val now = System.currentTimeMillis()
        val team = TeamInfo(
            id = "team_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { "Alpine Squad" },
            inviteCode = TeamRules.generateInviteCode(),
            captainUid = user.uid,
            members = listOf(
                TeamMember(
                    uid = user.uid,
                    displayName = user.displayName,
                    colorHex = TeamRules.pickMemberColor(0),
                    isCaptain = true,
                    joinedAtMs = now,
                ),
            ),
            createdAtMs = now,
        )
        val route = buildDemoRoute(team, user.displayName)
        val teamWithRoute = team.copy(activeRouteId = route.id)
        val state = DemoTeamState(team = teamWithRoute, routes = listOf(route))
        synchronized(stateLock) { teamsById[team.id] = state }
        syncJoinedTeams()
        activateTeamState(state)
        return TeamOpResult.Success(teamWithRoute)
    }

    override suspend fun joinTeam(inviteCode: String): TeamOpResult<TeamInfo> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Sign in first")
        val code = TeamRules.normalizeInviteCode(inviteCode)
        if (code.length != 6) return TeamOpResult.Error("Enter a valid 6-character invite code")
        val existingEntry = synchronized(stateLock) {
            teamsById.values.firstOrNull { it.team.inviteCode == code }
        }
        if (existingEntry != null) {
            return selectTeam(existingEntry.team.id)
        }
        saveActiveStateToMap()
        myLiveLocation = null
        val now = System.currentTimeMillis()
        val members = buildList {
            // Make user captain in demo squad so all captain + member controls can be tested seamlessly
            add(
                TeamMember(
                    uid = user.uid,
                    displayName = user.displayName,
                    colorHex = TeamRules.pickMemberColor(0),
                    isCaptain = true,
                    joinedAtMs = now - 600_000L,
                ),
            )
            demoTeammates.forEachIndexed { idx, r ->
                add(
                    TeamMember(
                        uid = r.uid,
                        displayName = r.name,
                        colorHex = r.color,
                        isCaptain = false,
                        joinedAtMs = now - (500_000L - idx * 60_000L),
                    ),
                )
            }
        }
        val teamId = if (code == TeamRules.DEMO_INVITE_CODE) {
            "team_niseko_demo"
        } else {
            "team_demo_${code.lowercase()}"
        }
        val team = TeamInfo(
            id = teamId,
            name = if (code == TeamRules.DEMO_INVITE_CODE) "Niseko Powder Crew" else "Squad $code",
            inviteCode = code,
            captainUid = user.uid,
            members = members,
            createdAtMs = now - 3_600_000L,
        )
        val route = buildDemoRoute(team, user.displayName)
        val teamWithRoute = team.copy(activeRouteId = route.id)
        val state = DemoTeamState(team = teamWithRoute, routes = listOf(route))
        synchronized(stateLock) { teamsById[team.id] = state }
        syncJoinedTeams()
        activateTeamState(state)
        return TeamOpResult.Success(teamWithRoute)
    }

    override suspend fun selectTeam(teamId: String): TeamOpResult<TeamInfo> {
        _currentUser.value ?: return TeamOpResult.Error("Sign in first")
        val target = synchronized(stateLock) { teamsById[teamId] } ?: return TeamOpResult.Error("Team not found")
        val current = _currentTeam.value
        if (current?.id == teamId) {
            return TeamOpResult.Success(current)
        }
        saveActiveStateToMap()
        myLiveLocation = null
        activateTeamState(target)
        return TeamOpResult.Success(target.team)
    }

    private fun buildDemoRoute(team: TeamInfo, authorName: String): TeamSharedRoute =
        TeamSharedRoute(
            id = "troute_${team.id}_1",
            teamId = team.id,
            title = "Hirafu Summit → Base",
            activityType = "ski",
            resortId = "niseko-united",
            locationLabel = "Niseko United",
            waypoints = listOf(
                RouteWaypoint("wp1", 42.8685, 140.6895, 1180.0, "Summit Gate"),
                RouteWaypoint("wp2", 42.8645, 140.6968, 860.0, "Mid Ridge"),
                RouteWaypoint("wp3", 42.8612, 140.7018, 540.0, "Super Bowl"),
                RouteWaypoint("wp4", 42.8588, 140.7060, 310.0, "Hirafu Gondola"),
            ),
            version = 1,
            updatedByName = authorName,
            updatedAtMs = System.currentTimeMillis(),
        )

    private fun removeActiveTeamAndFallback(teamId: String) {
        myLiveLocation = null
        val next = synchronized(stateLock) {
            teamsById.remove(teamId)
            teamsById.values.firstOrNull()
        }
        syncJoinedTeams()
        if (next != null) {
            activateTeamState(next)
        } else {
            stopSimulation()
            proxyBuffer.clear()
            demoTracks.clear()
            _currentTeam.value = null
            _liveLocations.value = emptyList()
            _teamRoutes.value = emptyList()
            _activeSession.value = null
            _completedSessions.value = emptyList()
        }
    }

    override suspend fun leaveTeam(): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Success(Unit)
        if (TeamRules.validateLeave(team, user.uid) == LeaveValidationResult.CaptainMustTransferOrDisband) {
            return TeamOpResult.Error("Transfer captaincy or disband the team before leaving")
        }
        removeActiveTeamAndFallback(team.id)
        return TeamOpResult.Success(Unit)
    }

    override suspend fun disbandTeam(): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Success(Unit)
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only the captain can disband")
        removeActiveTeamAndFallback(team.id)
        return TeamOpResult.Success(Unit)
    }

    override suspend fun transferCaptain(targetUid: String): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only the captain can transfer")
        if (targetUid == user.uid) return TeamOpResult.Error("Already the captain")
        if (team.members.none { it.uid == targetUid }) return TeamOpResult.Error("Member not found")
        _currentTeam.value = team.copy(
            captainUid = targetUid,
            members = team.members.map { it.copy(isCaptain = it.uid == targetUid) },
        )
        saveActiveStateToMap()
        return TeamOpResult.Success(Unit)
    }

    override suspend fun kickMember(targetUid: String, blacklist: Boolean): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only the captain can remove members")
        if (targetUid == user.uid) return TeamOpResult.Error("Captain cannot kick self")
        _currentTeam.value = team.copy(
            members = team.members.filterNot { it.uid == targetUid },
            bannedUids = if (blacklist) (team.bannedUids + targetUid).distinct() else team.bannedUids,
        )
        _liveLocations.value = _liveLocations.value.filterNot { it.uid == targetUid }
        saveActiveStateToMap()
        return TeamOpResult.Success(Unit)
    }

    override suspend fun publishLiveLocation(location: LiveMemberLocation, targetTeamId: String?) {
        val currentId = _currentTeam.value?.id ?: return
        if (targetTeamId != null && targetTeamId != currentId) return
        myLiveLocation = location
        mergeLocations(System.currentTimeMillis())
    }

    override suspend fun clearMyLiveLocation(targetTeamId: String?) {
        val currentId = _currentTeam.value?.id
        if (targetTeamId != null && targetTeamId != currentId) return
        myLiveLocation = null
        val myUid = _currentUser.value?.uid
        if (myUid != null) {
            _liveLocations.value = _liveLocations.value.filterNot { it.uid == myUid }
        }
    }

    override suspend fun publishTeamRoute(
        route: RouteEntity,
        setActive: Boolean,
    ): TeamOpResult<TeamSharedRoute> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can publish team routes")
        val wps = runCatching { json.decodeFromString<List<RouteWaypoint>>(route.waypointsJson) }.getOrDefault(emptyList())
        val shared = TeamSharedRoute(
            id = "troute_${UUID.randomUUID().toString().take(8)}",
            teamId = team.id,
            title = route.title,
            activityType = route.activityType,
            resortId = route.resortId,
            locationLabel = route.locationLabel,
            waypoints = wps,
            version = 1,
            updatedByName = user.displayName,
            updatedAtMs = System.currentTimeMillis(),
        )
        _teamRoutes.value = listOf(shared) + _teamRoutes.value
        if (setActive) {
            _currentTeam.value = team.copy(activeRouteId = shared.id)
        }
        saveActiveStateToMap()
        return TeamOpResult.Success(shared)
    }

    override suspend fun bumpTeamRouteVersion(
        routeId: String,
        updatedWaypoints: List<RouteWaypoint>,
        newTitle: String?,
    ): TeamOpResult<TeamSharedRoute> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can update team routes")
        val current = _teamRoutes.value.firstOrNull { it.id == routeId }
            ?: return TeamOpResult.Error("Route not found")
        val updated = current.copy(
            title = newTitle?.trim()?.takeIf { it.isNotBlank() } ?: current.title,
            waypoints = updatedWaypoints,
            version = current.version + 1,
            updatedByName = user.displayName,
            updatedAtMs = System.currentTimeMillis(),
        )
        _teamRoutes.value = _teamRoutes.value.map { if (it.id == routeId) updated else it }
        saveActiveStateToMap()
        return TeamOpResult.Success(updated)
    }

    override suspend fun setActiveTeamRoute(routeId: String?): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can change active route")
        _currentTeam.value = team.copy(activeRouteId = routeId)
        saveActiveStateToMap()
        return TeamOpResult.Success(Unit)
    }

    override suspend fun deleteTeamRoute(routeId: String): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can delete team routes")
        _teamRoutes.value = _teamRoutes.value.filterNot { it.id == routeId }
        if (team.activeRouteId == routeId) {
            _currentTeam.value = team.copy(activeRouteId = null)
        }
        saveActiveStateToMap()
        return TeamOpResult.Success(Unit)
    }

    override suspend fun startGroupSession(
        title: String,
        activityType: String,
        resortId: String?,
    ): TeamOpResult<GroupRecordingSession> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can start group recording")
        if (_activeSession.value != null) return TeamOpResult.Error("A group recording session is already active")
        val now = System.currentTimeMillis()
        proxyBuffer.clear()
        demoTracks.clear()
        // In demo mode, Kenji & Yuki opt in automatically while Alex declines by default so consent filtering is testable
        val consented = buildList {
            add(user.uid)
            team.members.filter { it.uid != user.uid && it.uid != "demo_alex" }.forEach { add(it.uid) }
        }
        val session = GroupRecordingSession(
            id = "gsess_${UUID.randomUUID().toString().take(8)}",
            teamId = team.id,
            title = title.trim().ifBlank { "Group Ride" },
            activityType = activityType,
            resortId = resortId ?: "niseko-united",
            status = "active",
            startedByUid = user.uid,
            startedAtMs = now,
            consentedUids = consented,
        )
        _activeSession.value = session
        _currentTeam.value = team.copy(activeSessionId = session.id)
        saveActiveStateToMap()
        return TeamOpResult.Success(session)
    }

    override suspend fun setGroupSessionConsent(sessionId: String, optIn: Boolean): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val sess = _activeSession.value ?: return TeamOpResult.Error("No active session")
        if (sess.id != sessionId) return TeamOpResult.Error("Session mismatch")
        val next = if (optIn) {
            (sess.consentedUids + user.uid).distinct()
        } else {
            sess.consentedUids.filterNot { it == user.uid }
        }
        _activeSession.value = sess.copy(consentedUids = next)
        saveActiveStateToMap()
        return TeamOpResult.Success(Unit)
    }

    override fun bufferCaptainProxyPoint(uid: String, point: RawTrackPoint) {
        val sess = _activeSession.value ?: return
        if (!sess.consentedUids.contains(uid)) return
        proxyBuffer.computeIfAbsent(uid) { CopyOnWriteArrayList() }.add(point)
    }

    override suspend fun stopAndMergeGroupSession(
        myLocalTrackPoints: List<RawTrackPoint>?,
    ): TeamOpResult<GroupRecordingSession> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        val sess = _activeSession.value ?: return TeamOpResult.Error("No active group recording")
        if (team.captainUid != user.uid) {
            return TeamOpResult.Error("Only captain can stop group recording")
        }
        val now = System.currentTimeMillis()
        val startMs = minOf(sess.startedAtMs, now - 180_000L)
        val consentedMembers = team.members.filter { sess.consentedUids.contains(it.uid) }

        val hiFreq = mutableMapOf<String, List<RawTrackPoint>>()
        val pxMap = mutableMapOf<String, List<RawTrackPoint>>()

        for (member in consentedMembers) {
            when {
                member.uid == _currentUser.value?.uid && !myLocalTrackPoints.isNullOrEmpty() -> {
                    hiFreq[member.uid] = myLocalTrackPoints
                }
                member.uid == _currentUser.value?.uid -> {
                    // Generate a crisp Niseko run trace for demo replay when no live track exists
                    hiFreq[member.uid] = synthesizeRunPoints(
                        startMs = startMs,
                        count = 120,
                        stepMs = 1500L,
                        lat0 = 42.8685,
                        lon0 = 140.6895,
                        ele0 = 1160.0,
                        lat1 = 42.8588,
                        lon1 = 140.7060,
                        ele1 = 310.0,
                        curveAmp = 0.0007,
                    )
                }
                else -> {
                    val runner = demoTeammates.firstOrNull { it.uid == member.uid }
                    if (runner != null) {
                        val full = synthesizeRunPoints(
                            startMs = startMs,
                            count = 120,
                            stepMs = 1500L,
                            lat0 = runner.startLat,
                            lon0 = runner.startLon,
                            ele0 = runner.startEle,
                            lat1 = runner.endLat,
                            lon1 = runner.endLon,
                            ele1 = runner.endEle,
                            curveAmp = 0.0009,
                        )
                        // Simulate a 30s signal drop filled by captain's 5s proxy for Kenji
                        if (member.uid == "demo_kenji") {
                            hiFreq[member.uid] = full.filterIndexed { i, _ -> i !in 40..62 }
                            pxMap[member.uid] = full.filterIndexed { i, _ -> i % 3 == 0 }
                        } else {
                            pxMap[member.uid] = full.filterIndexed { i, _ -> i % 3 == 0 }
                        }
                    }
                }
            }
        }

        val merged = TeamTrackMerger.buildMergedRecording(
            sessionId = sess.id,
            title = sess.title,
            activityType = sess.activityType,
            resortId = sess.resortId,
            consentedMembers = consentedMembers,
            highFreqByUid = hiFreq,
            proxyByUid = pxMap,
        )

        val completed = sess.copy(
            status = "completed",
            endedAtMs = now,
            memberSummaries = merged.summaries,
            mergedGpx = merged.mergedGpx,
            multiReplayJson = merged.multiReplayJson,
        )
        _completedSessions.value = listOf(completed) + _completedSessions.value
        _activeSession.value = null
        _currentTeam.value = team.copy(activeSessionId = null)
        proxyBuffer.clear()
        demoTracks.clear()
        saveActiveStateToMap()
        return TeamOpResult.Success(completed)
    }

    override suspend fun deleteCompletedSession(sessionId: String): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can delete sessions")
        _completedSessions.value = _completedSessions.value.filterNot { it.id == sessionId }
        saveActiveStateToMap()
        return TeamOpResult.Success(Unit)
    }

    private fun synthesizeRunPoints(
        startMs: Long,
        count: Int,
        stepMs: Long,
        lat0: Double,
        lon0: Double,
        ele0: Double,
        lat1: Double,
        lon1: Double,
        ele1: Double,
        curveAmp: Double,
    ): List<RawTrackPoint> = List(count) { i ->
        val t = i.toDouble() / (count - 1).coerceAtLeast(1)
        RawTrackPoint(
            epochMs = startMs + i * stepMs,
            lat = lat0 + (lat1 - lat0) * t + sin(t * Math.PI * 3.0) * curveAmp,
            lon = lon0 + (lon1 - lon0) * t + cos(t * Math.PI * 2.5) * curveAmp * 0.7,
            ele = ele0 + (ele1 - ele0) * t,
        )
    }

    private fun startSimulation() {
        stopSimulation()
        mergeLocations(System.currentTimeMillis())
        simJob = scope.launch {
            while (true) {
                delay(5_000L)
                simTick.incrementAndGet()
                mergeLocations(System.currentTimeMillis())
            }
        }
    }

    private fun stopSimulation() {
        simJob?.cancel()
        simJob = null
    }

    private fun mergeLocations(nowMs: Long) {
        val team = _currentTeam.value ?: return
        val result = ArrayList<LiveMemberLocation>()
        myLiveLocation?.let { result.add(it) }
        val progress = ((simTick.get() % 24) / 23.0)
        demoTeammates.forEachIndexed { idx, runner ->
            if (team.members.none { it.uid == runner.uid }) return@forEachIndexed
            val offsetT = (progress + idx * 0.18) % 1.0
            val (lat, lon, ele) = runner.sampleAt(offsetT, 0.00055 * (idx + 1))
            val ageOffset = if (idx == 2) 240_000L else 0L // Show Alex as "4m" stale for visual realism
            result.add(
                LiveMemberLocation(
                    uid = runner.uid,
                    displayName = runner.name,
                    colorHex = runner.color,
                    lat = lat,
                    lon = lon,
                    ele = ele,
                    headingDeg = (120f + idx * 20f),
                    speedMps = 7.5f + idx * 1.2f,
                    updatedAtMs = nowMs - ageOffset,
                ),
            )
            val activeSess = _activeSession.value
            if (activeSess != null && nowMs >= activeSess.startedAtMs - 10_000L) {
                bufferCaptainProxyPoint(runner.uid, RawTrackPoint(nowMs, lat, lon, ele))
            }
        }
        _liveLocations.value = result
    }

    override fun destroy() {
        stopSimulation()
        scope.cancel()
    }
}
