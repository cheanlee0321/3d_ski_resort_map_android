package app.skiresort3d.data.team

import android.content.Context
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.io.TrackFileImporter
import app.skiresort3d.data.model.RouteWaypoint
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Production Firebase Spark-tier backend (Auth + Firestore + Realtime Database + Storage).
 * Activated automatically whenever `app/google-services.json` is present.
 */
class FirebaseTeamBackend(
    context: Context,
) : TeamBackend {
    override val backendMode: TeamBackendMode = TeamBackendMode.FIREBASE

    private val appContext: Context = context.applicationContext
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
    private val rtdb: FirebaseDatabase = FirebaseDatabase.getInstance()
    private val storage: FirebaseStorage = FirebaseStorage.getInstance()
    private val json = Json { ignoreUnknownKeys = true }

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

    private val prefs = appContext.getSharedPreferences("team_prefs", Context.MODE_PRIVATE)
    private val backendScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listenerLock = Any()
    @Volatile private var isDestroyed = false
    private var membershipsListener: ListenerRegistration? = null
    private var teamListener: ListenerRegistration? = null
    private var routesListener: ListenerRegistration? = null
    private var sessionsListener: ListenerRegistration? = null
    private var locationsListener: ValueEventListener? = null
    private var locationsListenedTeamId: String? = null
    private var listenedTeamId: String? = null
    @Volatile private var isForegroundActive: Boolean = true
    private val sessionsSnapshotGen = AtomicLong(0L)
    @Volatile private var onDisconnectPath: String? = null
    private val proxyBuffer = ConcurrentHashMap<String, CopyOnWriteArrayList<RawTrackPoint>>()
    private val lastProxyTimestampByUid = ConcurrentHashMap<String, Long>()
    private val artifactFetchInFlight = ConcurrentHashMap.newKeySet<String>()

    init {
        auth.currentUser?.takeUnless { it.isAnonymous }?.let { fu ->
            _currentUser.value = TeamUser(
                uid = fu.uid,
                displayName = fu.displayName ?: fu.email?.substringBefore("@") ?: "Skier",
                email = fu.email.orEmpty(),
                photoUrl = fu.photoUrl?.toString(),
            )
            attachMembershipsListener(fu.uid)
        }
    }

    private fun getSavedActiveTeamId(uid: String): String? =
        prefs.getString("active_team_$uid", null)

    private fun saveActiveTeamId(uid: String, teamId: String?) {
        prefs.edit().apply {
            if (teamId == null) remove("active_team_$uid") else putString("active_team_$uid", teamId)
        }.apply()
    }

    private fun upsertJoinedTeam(team: TeamInfo) {
        _joinedTeams.update { list ->
            if (list.any { it.id == team.id }) {
                list.map { if (it.id == team.id) team else it }
            } else {
                (list + team).sortedBy { it.createdAtMs }
            }
        }
    }

    private fun clearTransientTeamState() {
        proxyBuffer.clear()
        lastProxyTimestampByUid.clear()
        _liveLocations.value = emptyList()
        _teamRoutes.value = emptyList()
        _activeSession.value = null
        _completedSessions.value = emptyList()
    }

    private fun removeTeamFromJoinedAndFallback(removedTeamId: String, uid: String?) {
        _joinedTeams.update { list -> list.filterNot { it.id == removedTeamId } }
        val wasActive = synchronized(listenerLock) { listenedTeamId == removedTeamId }
        if (wasActive || _currentTeam.value?.id == removedTeamId) {
            detachTeamListeners()
            clearTransientTeamState()
            val next = _joinedTeams.value.firstOrNull()
            if (next != null) {
                uid?.let { saveActiveTeamId(it, next.id) }
                _currentTeam.value = next
                attachTeamListeners(next.id)
            } else {
                uid?.let { saveActiveTeamId(it, null) }
                _currentTeam.value = null
            }
        }
    }

    override suspend fun signIn(displayNameOverride: String?, idToken: String?): TeamOpResult<TeamUser> {
        return try {
            val result = if (!idToken.isNullOrBlank()) {
                val cred = GoogleAuthProvider.getCredential(idToken, null)
                auth.signInWithCredential(cred).await()
            } else {
                return TeamOpResult.Error("Google ID token is required for Firebase sign-in")
            }
            val fu = result.user ?: return TeamOpResult.Error("Authentication failed")
            val user = TeamUser(
                uid = fu.uid,
                displayName = displayNameOverride?.takeIf { it.isNotBlank() }
                    ?: fu.displayName
                    ?: fu.email?.substringBefore("@")
                    ?: "Skier",
                email = fu.email.orEmpty(),
                photoUrl = fu.photoUrl?.toString(),
            )
            _currentUser.value = user
            attachMembershipsListener(user.uid)
            TeamOpResult.Success(user)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Sign-in failed")
        }
    }

    override suspend fun signOut() {
        clearMyLiveLocation()
        synchronized(listenerLock) {
            _currentUser.value = null
            membershipsListener?.remove(); membershipsListener = null
            detachTeamListenersLocked()
        }
        auth.signOut()
        _joinedTeams.value = emptyList()
        _currentTeam.value = null
        clearTransientTeamState()
    }

    private fun attachMembershipsListener(uid: String) {
        synchronized(listenerLock) {
            if (isDestroyed || _currentUser.value?.uid != uid || auth.currentUser?.uid != uid) return
            membershipsListener?.remove()
            membershipsListener = firestore.collection("teams")
                .whereArrayContains("memberUids", uid)
                .addSnapshotListener { snap, error ->
                    if (error != null || snap == null || isDestroyed) return@addSnapshotListener
                    if (_currentUser.value?.uid != uid) return@addSnapshotListener
                    val teams = snap.documents.mapNotNull { doc ->
                        parseTeamDoc(doc.data ?: emptyMap(), doc.id)
                    }.sortedBy { it.createdAtMs }
                    _joinedTeams.value = teams
                    val currentId = synchronized(listenerLock) { listenedTeamId }
                    when {
                        currentId != null && teams.any { it.id == currentId } -> {
                            // Keep current active team; update summary if needed via teamListener
                        }
                        currentId != null && snap.metadata.isFromCache -> {
                            // Ignore stale cache snapshot right after creating/joining a new team
                            return@addSnapshotListener
                        }
                        teams.isNotEmpty() -> {
                            val savedId = getSavedActiveTeamId(uid)
                            val next = teams.firstOrNull { it.id == savedId } ?: teams.first()
                            saveActiveTeamId(uid, next.id)
                            clearTransientTeamState()
                            _currentTeam.value = next
                            attachTeamListeners(next.id)
                        }
                        else -> {
                            detachTeamListeners()
                            saveActiveTeamId(uid, null)
                            _currentTeam.value = null
                            clearTransientTeamState()
                        }
                    }
                }
        }
    }

    override suspend fun createTeam(name: String): TeamOpResult<TeamInfo> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Sign in first")
        return try {
            val teamId = "team_${UUID.randomUUID().toString().take(10)}"
            val now = System.currentTimeMillis()
            val member = TeamMember(
                uid = user.uid,
                displayName = user.displayName,
                colorHex = TeamRules.pickMemberColor(0),
                isCaptain = true,
                joinedAtMs = now,
            )
            val cleanName = name.trim().ifBlank { "Alpine Squad" }
            var createdTeam: TeamInfo? = null
            for (attempt in 0 until 5) {
                val code = TeamRules.generateInviteCode()
                val team = TeamInfo(
                    id = teamId,
                    name = cleanName,
                    inviteCode = code,
                    captainUid = user.uid,
                    members = listOf(member),
                    createdAtMs = now,
                )
                val payload = hashMapOf(
                    "id" to team.id,
                    "name" to team.name,
                    "inviteCode" to team.inviteCode,
                    "captainUid" to team.captainUid,
                    "memberUids" to listOf(user.uid),
                    "membersJson" to json.encodeToString(team.members),
                    "bannedUids" to emptyList<String>(),
                    "activeRouteId" to null,
                    "activeSessionId" to null,
                    "createdAtMs" to now,
                )
                val teamRef = firestore.collection("teams").document(teamId)
                val codeRef = firestore.collection("inviteCodes").document(code)
                val claimed = firestore.runTransaction { tx ->
                    if (tx.get(codeRef).exists()) return@runTransaction false
                    tx.set(teamRef, payload)
                    tx.set(codeRef, mapOf("teamId" to teamId))
                    true
                }.await()
                if (claimed) {
                    createdTeam = team
                    break
                }
            }
            val finalTeam = createdTeam ?: return TeamOpResult.Error("Failed to allocate unique invite code")
            if (_currentTeam.value != null && _currentTeam.value?.id != teamId) {
                clearMyLiveLocation()
                clearTransientTeamState()
            }
            upsertJoinedTeam(finalTeam)
            saveActiveTeamId(user.uid, teamId)
            _currentTeam.value = finalTeam
            attachTeamListeners(teamId)
            TeamOpResult.Success(finalTeam)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to create team")
        }
    }

    override suspend fun joinTeam(inviteCode: String): TeamOpResult<TeamInfo> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Sign in first")
        val code = TeamRules.normalizeInviteCode(inviteCode)
        if (code.length != 6) return TeamOpResult.Error("Invalid 6-character code")
        return try {
            val codeDoc = firestore.collection("inviteCodes").document(code).get().await()
            val teamId = codeDoc.getString("teamId") ?: return TeamOpResult.Error("Invite code not found")
            val teamRef = firestore.collection("teams").document(teamId)
            val txResult = firestore.runTransaction { tx ->
                val teamSnap = tx.get(teamRef)
                val existing = parseTeamDoc(teamSnap.data ?: emptyMap(), teamId)
                    ?: return@runTransaction TeamOpResult.Error("Team not found")
                when (TeamRules.validateJoin(existing, user.uid)) {
                    JoinValidationResult.AlreadyMember -> return@runTransaction TeamOpResult.Success(existing)
                    JoinValidationResult.Banned -> return@runTransaction TeamOpResult.Error("You are blocked from this team")
                    JoinValidationResult.TeamFull -> return@runTransaction TeamOpResult.Error("Team is full (max ${TeamRules.MAX_MEMBERS})")
                    JoinValidationResult.Allowed -> Unit
                }
                val newMember = TeamMember(
                    uid = user.uid,
                    displayName = user.displayName,
                    colorHex = TeamRules.pickAvailableMemberColor(existing.members),
                    isCaptain = false,
                    joinedAtMs = System.currentTimeMillis(),
                )
                val updatedMembers = existing.members + newMember
                tx.update(
                    teamRef,
                    mapOf(
                        "memberUids" to FieldValue.arrayUnion(user.uid),
                        "membersJson" to json.encodeToString(updatedMembers),
                    ),
                )
                TeamOpResult.Success(existing.copy(members = updatedMembers))
            }.await()
            if (txResult is TeamOpResult.Success) {
                val joined = txResult.value
                if (_currentTeam.value != null && _currentTeam.value?.id != teamId) {
                    clearMyLiveLocation()
                    clearTransientTeamState()
                }
                upsertJoinedTeam(joined)
                saveActiveTeamId(user.uid, teamId)
                _currentTeam.value = joined
                attachTeamListeners(teamId)
            }
            txResult
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                TeamOpResult.Error("Unable to join team (you may be blocked or lack permission)")
            } else {
                TeamOpResult.Error(e.message ?: "Failed to join team")
            }
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to join team")
        }
    }

    override suspend fun selectTeam(teamId: String): TeamOpResult<TeamInfo> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Sign in first")
        val target = _joinedTeams.value.firstOrNull { it.id == teamId }
            ?: return TeamOpResult.Error("Team not found")
        val alreadyActive = synchronized(listenerLock) { listenedTeamId == teamId } && _currentTeam.value?.id == teamId
        if (alreadyActive) {
            return TeamOpResult.Success(_currentTeam.value ?: target)
        }
        clearMyLiveLocation()
        clearTransientTeamState()
        saveActiveTeamId(user.uid, teamId)
        _currentTeam.value = target
        attachTeamListeners(teamId)
        return TeamOpResult.Success(target)
    }

    override suspend fun leaveTeam(): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Success(Unit)
        if (TeamRules.validateLeave(team, user.uid) == LeaveValidationResult.CaptainMustTransferOrDisband) {
            return TeamOpResult.Error("Transfer captaincy or disband the team before leaving")
        }
        return try {
            clearMyLiveLocation()
            if (team.captainUid == user.uid) {
                return disbandTeam()
            }
            val teamRef = firestore.collection("teams").document(team.id)
            val txOutcome = firestore.runTransaction { tx ->
                val snap = tx.get(teamRef)
                val latest = parseTeamDoc(snap.data ?: emptyMap(), team.id) ?: return@runTransaction "LEFT"
                when (TeamRules.validateLeave(latest, user.uid)) {
                    LeaveValidationResult.CaptainMustTransferOrDisband -> return@runTransaction "CAPTAIN_MUST_TRANSFER"
                    LeaveValidationResult.Allowed -> Unit
                }
                if (latest.captainUid == user.uid) {
                    return@runTransaction "DISBAND_SOLO"
                }
                val remaining = latest.members.filterNot { it.uid == user.uid }
                tx.update(
                    teamRef,
                    mapOf(
                        "memberUids" to FieldValue.arrayRemove(user.uid),
                        "membersJson" to json.encodeToString(remaining),
                    ),
                )
                "LEFT"
            }.await()
            when (txOutcome) {
                "CAPTAIN_MUST_TRANSFER" -> return TeamOpResult.Error("Transfer captaincy or disband the team before leaving")
                "DISBAND_SOLO" -> return disbandTeam()
            }
            removeTeamFromJoinedAndFallback(team.id, user.uid)
            TeamOpResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to leave team")
        }
    }

    override suspend fun disbandTeam(): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Success(Unit)
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only the captain can disband")
        return try {
            clearMyLiveLocation()
            runCatchingCancellable {
                withTimeoutOrNull(2_500L) {
                    rtdb.getReference("teams/${team.id}/locations").removeValue().await()
                }
            }
            // Best-effort cleanup of subcollections while isCaptain(teamId) still evaluates true
            runCatchingCancellable {
                val routesSnap = firestore.collection("teams").document(team.id)
                    .collection("routes").get().await()
                for (doc in routesSnap.documents) {
                    runCatchingCancellable { doc.reference.delete().await() }
                }
            }
            runCatchingCancellable {
                val sessionsSnap = firestore.collection("teams").document(team.id)
                    .collection("sessions").get().await()
                for (doc in sessionsSnap.documents) {
                    runCatchingCancellable { doc.reference.delete().await() }
                }
            }
            runCatchingCancellable {
                sessionTeamCacheDir(team.id)?.deleteRecursively()
            }
            if (team.inviteCode.isNotBlank()) {
                runCatchingCancellable {
                    firestore.collection("inviteCodes").document(team.inviteCode).delete().await()
                }
            }
            firestore.collection("teams").document(team.id).delete().await()
            removeTeamFromJoinedAndFallback(team.id, user.uid)
            TeamOpResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to disband team")
        }
    }

    override suspend fun transferCaptain(targetUid: String): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only the captain can transfer")
        if (targetUid == user.uid) return TeamOpResult.Error("Already the captain")
        return try {
            val teamRef = firestore.collection("teams").document(team.id)
            val err = firestore.runTransaction { tx ->
                val snap = tx.get(teamRef)
                val latest = parseTeamDoc(snap.data ?: emptyMap(), team.id)
                    ?: return@runTransaction "Team not found"
                if (latest.captainUid != user.uid) return@runTransaction "Only the captain can transfer"
                if (latest.members.none { it.uid == targetUid }) return@runTransaction "Member not found"
                val updated = latest.members.map { it.copy(isCaptain = it.uid == targetUid) }
                tx.update(
                    teamRef,
                    mapOf(
                        "captainUid" to targetUid,
                        "membersJson" to json.encodeToString(updated),
                    ),
                )
                null
            }.await()
            if (err != null) TeamOpResult.Error(err) else TeamOpResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to transfer captaincy")
        }
    }

    override suspend fun kickMember(targetUid: String, blacklist: Boolean): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only the captain can remove members")
        if (targetUid == user.uid) return TeamOpResult.Error("Captain cannot kick self")
        return try {
            val teamRef = firestore.collection("teams").document(team.id)
            val err = firestore.runTransaction { tx ->
                val snap = tx.get(teamRef)
                val latest = parseTeamDoc(snap.data ?: emptyMap(), team.id)
                    ?: return@runTransaction "Team not found"
                if (latest.captainUid != user.uid) return@runTransaction "Only the captain can remove members"
                val remaining = latest.members.filterNot { it.uid == targetUid }
                val updates = hashMapOf<String, Any>(
                    "memberUids" to FieldValue.arrayRemove(targetUid),
                    "membersJson" to json.encodeToString(remaining),
                )
                if (blacklist) updates["bannedUids"] = FieldValue.arrayUnion(targetUid)
                tx.update(teamRef, updates)
                null
            }.await()
            if (err != null) return TeamOpResult.Error(err)
            runCatchingCancellable {
                withTimeoutOrNull(2_500L) {
                    rtdb.getReference("teams/${team.id}/locations/$targetUid").removeValue().await()
                }
            }
            TeamOpResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to remove member")
        }
    }

    override suspend fun publishLiveLocation(location: LiveMemberLocation, targetTeamId: String?) {
        val teamId = _currentTeam.value?.id ?: return
        if (targetTeamId != null && targetTeamId != teamId) return
        val authUid = auth.currentUser?.uid ?: return
        if (location.uid != authUid) return
        val path = "teams/$teamId/locations/${location.uid}"
        val ref = rtdb.getReference(path)
        try {
            val prevPath = onDisconnectPath
            if (prevPath != path) {
                if (prevPath != null) {
                    runCatching { rtdb.getReference(prevPath).onDisconnect().cancel() }
                }
                ref.onDisconnect().removeValue()
                onDisconnectPath = path
            }
            withTimeoutOrNull(4_000L) {
                ref.setValue(
                    mapOf(
                        "uid" to location.uid,
                        "displayName" to location.displayName,
                        "colorHex" to location.colorHex,
                        "lat" to location.lat,
                        "lon" to location.lon,
                        "ele" to location.ele,
                        "headingDeg" to location.headingDeg,
                        "speedMps" to location.speedMps,
                        "updatedAtMs" to location.updatedAtMs,
                    ),
                ).await()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Best-effort live location update
        }
    }

    override suspend fun clearMyLiveLocation(targetTeamId: String?) {
        val teamId = targetTeamId ?: _currentTeam.value?.id ?: return
        val uid = _currentUser.value?.uid ?: return
        val path = "teams/$teamId/locations/$uid"
        val ref = rtdb.getReference(path)
        runCatchingCancellable { withTimeoutOrNull(2_000L) { ref.onDisconnect().cancel().await() } }
        if (onDisconnectPath == path) onDisconnectPath = null
        runCatchingCancellable { withTimeoutOrNull(2_000L) { ref.removeValue().await() } }
    }

    override suspend fun publishTeamRoute(
        route: RouteEntity,
        setActive: Boolean,
    ): TeamOpResult<TeamSharedRoute> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can publish team routes")
        return try {
            val id = "troute_${UUID.randomUUID().toString().take(10)}"
            val wps = runCatching { json.decodeFromString<List<RouteWaypoint>>(route.waypointsJson) }.getOrDefault(emptyList())
            val shared = TeamSharedRoute(
                id = id,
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
            val teamDocRef = firestore.collection("teams").document(team.id)
            val routeDocRef = teamDocRef.collection("routes").document(id)
            if (setActive) {
                firestore.batch().apply {
                    set(routeDocRef, mapOf("json" to json.encodeToString(shared)))
                    update(teamDocRef, "activeRouteId", id)
                }.commit().await()
            } else {
                routeDocRef.set(mapOf("json" to json.encodeToString(shared))).await()
            }
            TeamOpResult.Success(shared)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to publish route")
        }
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
        return try {
            val updated = current.copy(
                title = newTitle?.trim()?.takeIf { it.isNotBlank() } ?: current.title,
                waypoints = updatedWaypoints,
                version = current.version + 1,
                updatedByName = user.displayName,
                updatedAtMs = System.currentTimeMillis(),
            )
            firestore.collection("teams").document(team.id)
                .collection("routes").document(routeId)
                .set(mapOf("json" to json.encodeToString(updated)))
                .await()
            TeamOpResult.Success(updated)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to update route")
        }
    }

    override suspend fun setActiveTeamRoute(routeId: String?): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can change active route")
        return try {
            firestore.collection("teams").document(team.id)
                .update("activeRouteId", routeId)
                .await()
            TeamOpResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to set active route")
        }
    }

    override suspend fun deleteTeamRoute(routeId: String): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can delete team routes")
        return try {
            val teamDocRef = firestore.collection("teams").document(team.id)
            val routeDocRef = teamDocRef.collection("routes").document(routeId)
            if (team.activeRouteId == routeId) {
                firestore.batch().apply {
                    delete(routeDocRef)
                    update(teamDocRef, "activeRouteId", null)
                }.commit().await()
            } else {
                routeDocRef.delete().await()
            }
            TeamOpResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to delete route")
        }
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
        return try {
            proxyBuffer.clear()
            lastProxyTimestampByUid.clear()
            val id = "gsess_${UUID.randomUUID().toString().take(10)}"
            val session = GroupRecordingSession(
                id = id,
                teamId = team.id,
                title = title.trim().ifBlank { "Group Ride" },
                activityType = activityType,
                resortId = resortId,
                status = "active",
                startedByUid = user.uid,
                startedAtMs = System.currentTimeMillis(),
                consentedUids = listOf(user.uid),
            )
            val teamDocRef = firestore.collection("teams").document(team.id)
            val sessionDocRef = teamDocRef.collection("sessions").document(id)
            firestore.batch().apply {
                set(sessionDocRef, mapOf("json" to json.encodeToString(session), "consentedUids" to listOf(user.uid)))
                update(teamDocRef, "activeSessionId", id)
            }.commit().await()
            TeamOpResult.Success(session)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to start group recording")
        }
    }

    override suspend fun setGroupSessionConsent(sessionId: String, optIn: Boolean): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        val currentActive = _activeSession.value
        if (currentActive != null && currentActive.id == sessionId &&
            currentActive.consentedUids.contains(user.uid) == optIn
        ) {
            return TeamOpResult.Success(Unit)
        }
        return try {
            val op = if (optIn) FieldValue.arrayUnion(user.uid) else FieldValue.arrayRemove(user.uid)
            firestore.collection("teams").document(team.id)
                .collection("sessions").document(sessionId)
                .update("consentedUids", op)
                .await()
            TeamOpResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to update consent")
        }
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
        val sess = _activeSession.value ?: return TeamOpResult.Error("No active session")
        if (team.captainUid != user.uid) {
            return TeamOpResult.Error("Only captain can stop group recording")
        }
        return try {
            // Upload own 1s GPX to Firebase Storage if consented (best-effort so Spark plans without Blaze still merge)
            if (sess.consentedUids.contains(user.uid) && !myLocalTrackPoints.isNullOrEmpty()) {
                val gpx = TeamTrackMerger.exportSingleTrackGpx(sess.title, user.displayName, myLocalTrackPoints)
                runCatchingCancellable {
                    storage.reference
                        .child("teams/${team.id}/sessions/${sess.id}/${user.uid}.gpx")
                        .putBytes(gpx.toByteArray(Charsets.UTF_8))
                        .await()
                }
            }
            val consented = team.members.filter { sess.consentedUids.contains(it.uid) }
            val hiMap = mutableMapOf<String, List<RawTrackPoint>>()
            for (member in consented) {
                if (member.uid == user.uid && !myLocalTrackPoints.isNullOrEmpty()) {
                    hiMap[member.uid] = myLocalTrackPoints
                } else {
                    runCatchingCancellable {
                        val bytes = storage.reference
                            .child("teams/${team.id}/sessions/${sess.id}/${member.uid}.gpx")
                            .getBytes(15L * 1024 * 1024)
                            .await()
                        val parsed = TrackFileImporter.parseGpx(ByteArrayInputStream(bytes))
                        if (parsed.points.isNotEmpty()) {
                            hiMap[member.uid] = parsed.points.map { pt ->
                                RawTrackPoint(pt.timestampMs, pt.lat, pt.lon, pt.rawEleM ?: 0.0)
                            }
                        }
                    }
                }
            }
            val proxySnapshot = proxyBuffer.mapValues { it.value.toList() }
            val merged = TeamTrackMerger.buildMergedRecording(
                sessionId = sess.id,
                title = sess.title,
                activityType = sess.activityType,
                resortId = sess.resortId,
                consentedMembers = consented,
                highFreqByUid = hiMap,
                proxyByUid = proxySnapshot,
            )
            // Cache locally so completed sessions immediately support Multi-Skier Replay & Share GPX
            writeLocalSessionArtifacts(team.id, sess.id, merged.mergedGpx, merged.multiReplayJson)

            // Store compact replay JSON in Firestore when comfortably below 1 MB limit; always upload full files to Storage
            val inlineReplay = if (merged.multiReplayJson.length <= 350_000) merged.multiReplayJson else ""
            val inlineGpx = if (merged.mergedGpx.length <= 350_000 && inlineReplay.length + merged.mergedGpx.length <= 500_000) {
                merged.mergedGpx
            } else {
                ""
            }
            val completed = sess.copy(
                status = "completed",
                endedAtMs = System.currentTimeMillis(),
                memberSummaries = merged.summaries.map { it.copy(gpxContent = "") },
                mergedGpx = inlineGpx,
                multiReplayJson = inlineReplay,
            )
            runCatchingCancellable {
                storage.reference
                    .child("teams/${team.id}/sessions/${sess.id}/merged.gpx")
                    .putBytes(merged.mergedGpx.toByteArray(Charsets.UTF_8))
                    .await()
            }
            runCatchingCancellable {
                storage.reference
                    .child("teams/${team.id}/sessions/${sess.id}/multi_replay.json")
                    .putBytes(merged.multiReplayJson.toByteArray(Charsets.UTF_8))
                    .await()
            }
            val teamDocRef = firestore.collection("teams").document(team.id)
            val sessionDocRef = teamDocRef.collection("sessions").document(sess.id)
            firestore.batch().apply {
                set(sessionDocRef, mapOf("json" to json.encodeToString(completed), "consentedUids" to completed.consentedUids))
                update(teamDocRef, "activeSessionId", null)
            }.commit().await()
            proxyBuffer.clear()
            lastProxyTimestampByUid.clear()
            TeamOpResult.Success(completed.copy(mergedGpx = merged.mergedGpx, multiReplayJson = merged.multiReplayJson))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to merge group session")
        }
    }

    override suspend fun deleteCompletedSession(sessionId: String): TeamOpResult<Unit> {
        val user = _currentUser.value ?: return TeamOpResult.Error("Not signed in")
        val team = _currentTeam.value ?: return TeamOpResult.Error("Not in a team")
        if (team.captainUid != user.uid) return TeamOpResult.Error("Only captain can delete sessions")
        return try {
            firestore.collection("teams").document(team.id)
                .collection("sessions").document(sessionId)
                .delete()
                .await()
            runCatchingCancellable {
                storage.reference.child("teams/${team.id}/sessions/$sessionId/merged.gpx").delete().await()
            }
            runCatchingCancellable {
                storage.reference.child("teams/${team.id}/sessions/$sessionId/multi_replay.json").delete().await()
            }
            runCatchingCancellable {
                storage.reference.child("teams/${team.id}/sessions/$sessionId/${user.uid}.gpx").delete().await()
            }
            sessionCacheDir(team.id, sessionId)?.deleteRecursively()
            TeamOpResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TeamOpResult.Error(e.message ?: "Failed to delete session")
        }
    }

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }

    companion object {
        internal fun isSafeCacheId(value: String): Boolean =
            value.isNotEmpty() && value.length <= 128 && value.all { it.isLetterOrDigit() || it == '_' || it == '-' }

        internal fun resolveSafeSessionTeamCacheDir(filesDir: File, teamId: String): File? {
            if (!isSafeCacheId(teamId)) return null
            val root = File(filesDir, "team_sessions").canonicalFile
            val target = File(root, teamId).canonicalFile
            if (target.parentFile != root) return null
            return target
        }

        internal fun resolveSafeSessionCacheDir(filesDir: File, teamId: String, sessionId: String): File? {
            if (!isSafeCacheId(teamId) || !isSafeCacheId(sessionId)) return null
            val teamDir = resolveSafeSessionTeamCacheDir(filesDir, teamId) ?: return null
            val target = File(teamDir, sessionId).canonicalFile
            if (target.parentFile != teamDir) return null
            return target
        }
    }

    private fun sessionTeamCacheDir(teamId: String): File? =
        resolveSafeSessionTeamCacheDir(appContext.filesDir, teamId)

    private fun sessionCacheDir(teamId: String, sessionId: String): File? =
        resolveSafeSessionCacheDir(appContext.filesDir, teamId, sessionId)

    private fun writeLocalSessionArtifacts(teamId: String, sessionId: String, mergedGpx: String, multiReplayJson: String) {
        runCatching {
            val dir = sessionCacheDir(teamId, sessionId)?.apply { mkdirs() } ?: return
            if (mergedGpx.isNotBlank()) File(dir, "merged.gpx").writeText(mergedGpx, Charsets.UTF_8)
            if (multiReplayJson.isNotBlank()) File(dir, "multi_replay.json").writeText(multiReplayJson, Charsets.UTF_8)
        }
    }

    private fun hydrateSessionFromLocalCache(session: GroupRecordingSession): GroupRecordingSession {
        if (session.mergedGpx.isNotBlank() && session.multiReplayJson.isNotBlank()) return session
        val dir = sessionCacheDir(session.teamId, session.id) ?: return session
        val cachedGpx = if (session.mergedGpx.isBlank()) {
            runCatching { File(dir, "merged.gpx").takeIf { it.isFile }?.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        } else session.mergedGpx
        val cachedReplay = if (session.multiReplayJson.isBlank()) {
            runCatching { File(dir, "multi_replay.json").takeIf { it.isFile }?.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        } else session.multiReplayJson
        return session.copy(mergedGpx = cachedGpx, multiReplayJson = cachedReplay)
    }

    private fun fetchMissingSessionArtifactsAsync(session: GroupRecordingSession) {
        if (session.mergedGpx.isNotBlank() && session.multiReplayJson.isNotBlank()) return
        if (!isSafeCacheId(session.teamId) || !isSafeCacheId(session.id)) return
        val key = "${session.teamId}/${session.id}"
        if (!artifactFetchInFlight.add(key)) return
        backendScope.launch {
            try {
                var gpx = session.mergedGpx
                var replay = session.multiReplayJson
                if (gpx.isBlank()) {
                    gpx = runCatchingCancellable {
                        storage.reference
                            .child("teams/${session.teamId}/sessions/${session.id}/merged.gpx")
                            .getBytes(15L * 1024 * 1024)
                            .await()
                            .toString(Charsets.UTF_8)
                    }.getOrDefault("")
                }
                if (replay.isBlank()) {
                    replay = runCatchingCancellable {
                        storage.reference
                            .child("teams/${session.teamId}/sessions/${session.id}/multi_replay.json")
                            .getBytes(15L * 1024 * 1024)
                            .await()
                            .toString(Charsets.UTF_8)
                    }.getOrDefault("")
                }
                if (gpx.isNotBlank() || replay.isNotBlank()) {
                    writeLocalSessionArtifacts(session.teamId, session.id, gpx, replay)
                    val currentListened = synchronized(listenerLock) { listenedTeamId }
                    if (isDestroyed || currentListened != session.teamId) return@launch
                    _completedSessions.update { list ->
                        list.map { cur ->
                            if (cur.id == session.id) {
                                cur.copy(
                                    mergedGpx = cur.mergedGpx.ifBlank { gpx },
                                    multiReplayJson = cur.multiReplayJson.ifBlank { replay },
                                )
                            } else cur
                        }
                    }
                }
            } finally {
                artifactFetchInFlight.remove(key)
            }
        }
    }

    private fun attachTeamListeners(teamId: String) {
        synchronized(listenerLock) {
            val activeUid = _currentUser.value?.uid
            if (isDestroyed || activeUid == null || auth.currentUser?.uid != activeUid) return
            if (listenedTeamId == teamId) return
            detachTeamListenersLocked()
            listenedTeamId = teamId

            teamListener = firestore.collection("teams").document(teamId)
                .addSnapshotListener { snap, error ->
                    if (isDestroyed || synchronized(listenerLock) { listenedTeamId != teamId }) return@addSnapshotListener
                    if (error != null) {
                        if (error.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                            return@addSnapshotListener
                        }
                        val myUid = _currentUser.value?.uid
                        myUid?.let { uid ->
                            backendScope.launch {
                                runCatchingCancellable {
                                    withTimeoutOrNull(2_500L) {
                                        rtdb.getReference("teams/$teamId/locations/$uid").removeValue().await()
                                    }
                                }
                            }
                        }
                        detachTeamListeners()
                        removeTeamFromJoinedAndFallback(teamId, myUid)
                        return@addSnapshotListener
                    }
                    if (snap == null) return@addSnapshotListener
                    val parsed = if (snap.exists()) {
                        parseTeamDoc(snap.data ?: emptyMap(), teamId)
                    } else {
                        null
                    }
                    val myUid = _currentUser.value?.uid
                    val stillMember = parsed != null && (myUid == null || parsed.members.any { it.uid == myUid })
                    if (!stillMember && snap.metadata.isFromCache) {
                        return@addSnapshotListener
                    }
                    if (!stillMember) {
                        myUid?.let { uid ->
                            backendScope.launch {
                                runCatchingCancellable {
                                    withTimeoutOrNull(2_500L) {
                                        rtdb.getReference("teams/$teamId/locations/$uid").removeValue().await()
                                    }
                                }
                            }
                        }
                        detachTeamListeners()
                        removeTeamFromJoinedAndFallback(teamId, myUid)
                        return@addSnapshotListener
                    }
                    upsertJoinedTeam(parsed!!)
                    _currentTeam.value = parsed
                    synchronized(listenerLock) {
                        syncLocationsListenerLocked()
                    }
                }

            routesListener = firestore.collection("teams").document(teamId).collection("routes")
                .addSnapshotListener { snap, _ ->
                    if (isDestroyed || synchronized(listenerLock) { listenedTeamId != teamId }) return@addSnapshotListener
                    if (snap == null) return@addSnapshotListener
                    _teamRoutes.value = snap.documents.mapNotNull { doc ->
                        doc.getString("json")?.let {
                            runCatching { json.decodeFromString<TeamSharedRoute>(it) }.getOrNull()
                        }
                    }.sortedByDescending { it.updatedAtMs }
                }

            sessionsListener = firestore.collection("teams").document(teamId).collection("sessions")
                .addSnapshotListener { snap, _ ->
                    if (snap == null) return@addSnapshotListener
                    val gen = sessionsSnapshotGen.incrementAndGet()
                    val docs = snap.documents.mapNotNull { doc ->
                        val raw = doc.getString("json") ?: return@mapNotNull null
                        @Suppress("UNCHECKED_CAST")
                        val consentedOverride = doc.get("consentedUids") as? List<String>
                        Triple(doc.id, raw, consentedOverride)
                    }
                    backendScope.launch {
                        val all = docs.mapNotNull { (docId, raw, consentedOverride) ->
                            runCatching {
                                val parsed = json.decodeFromString<GroupRecordingSession>(raw)
                                parsed.copy(
                                    id = docId,
                                    teamId = teamId,
                                    consentedUids = consentedOverride ?: parsed.consentedUids,
                                )
                            }.getOrNull()
                        }
                        val currentListened = synchronized(listenerLock) { listenedTeamId }
                        if (isDestroyed || currentListened != teamId || sessionsSnapshotGen.get() != gen) return@launch
                        val activeId = _currentTeam.value?.activeSessionId
                        val nextActive = all.firstOrNull { it.status == "active" && it.id == activeId }
                            ?: all.filter { it.status == "active" }.maxByOrNull { it.startedAtMs }
                        val prevActiveId = _activeSession.value?.id
                        _activeSession.value = nextActive
                        if (nextActive == null || (prevActiveId != null && prevActiveId != nextActive.id)) {
                            proxyBuffer.clear()
                            lastProxyTimestampByUid.clear()
                        }
                        val completed = all
                            .filter { it.status == "completed" }
                            .sortedByDescending { it.endedAtMs ?: 0L }
                            .map { hydrateSessionFromLocalCache(it) }
                        _completedSessions.value = completed
                        completed.forEach { fetchMissingSessionArtifactsAsync(it) }
                        synchronized(listenerLock) {
                            syncLocationsListenerLocked()
                        }
                    }
                }

            syncLocationsListenerLocked()
        }
    }

    override fun setForegroundActive(active: Boolean) {
        synchronized(listenerLock) {
            if (isForegroundActive == active) return
            isForegroundActive = active
            syncLocationsListenerLocked()
        }
    }

    private fun shouldListenToLocationsLocked(): Boolean {
        if (isDestroyed || listenedTeamId == null) return false
        if (isForegroundActive) return true
        // Keep listening in background only while acting as captain/starter proxy collector for an active group recording session.
        val activeSess = _activeSession.value ?: return false
        val myUid = _currentUser.value?.uid ?: return false
        val team = _currentTeam.value
        return team?.captainUid == myUid || activeSess.startedByUid == myUid
    }

    private fun syncLocationsListenerLocked() {
        val teamId = listenedTeamId
        if (teamId != null && shouldListenToLocationsLocked()) {
            attachLocationsListenerLocked(teamId)
        } else {
            detachLocationsListenerLocked()
        }
    }

    private fun attachLocationsListenerLocked(teamId: String) {
        if (locationsListener != null && locationsListenedTeamId == teamId) return
        detachLocationsListenerLocked()
        val locRef = rtdb.getReference("teams/$teamId/locations")
        locationsListenedTeamId = teamId
        locationsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isDestroyed || synchronized(listenerLock) { locationsListenedTeamId != teamId }) return
                val list = ArrayList<LiveMemberLocation>()
                val activeSess = _activeSession.value
                val currentTeam = _currentTeam.value
                val memberUids = currentTeam?.members?.mapTo(HashSet()) { it.uid }
                val myUid = _currentUser.value?.uid
                val isProxyCollector = activeSess != null && myUid != null &&
                    (currentTeam?.captainUid == myUid || activeSess.startedByUid == myUid)

                for (child in snapshot.children) {
                    val lat = child.child("lat").getValue(Double::class.java) ?: continue
                    val lon = child.child("lon").getValue(Double::class.java) ?: continue
                    if (!lat.isFinite() || !lon.isFinite()) continue
                    val uid = child.child("uid").getValue(String::class.java) ?: child.key ?: continue
                    if (memberUids != null && uid !in memberUids) continue
                    val name = child.child("displayName").getValue(String::class.java) ?: "Member"
                    val color = child.child("colorHex").getValue(String::class.java) ?: "#7c3aed"
                    val ele = child.child("ele").getValue(Double::class.java)?.takeIf { it.isFinite() }
                    val heading = child.child("headingDeg").getValue(Double::class.java)?.toFloat()?.takeIf { it.isFinite() }
                    val speed = child.child("speedMps").getValue(Double::class.java)?.toFloat()?.takeIf { it.isFinite() }
                    val updated = child.child("updatedAtMs").getValue(Long::class.java) ?: 0L
                    list.add(LiveMemberLocation(uid, name, color, lat, lon, ele, heading, speed, updated))

                    if (isProxyCollector &&
                        activeSess != null &&
                        activeSess.consentedUids.contains(uid) &&
                        updated > 0L &&
                        updated >= activeSess.startedAtMs - 10_000L
                    ) {
                        val prevTs = lastProxyTimestampByUid[uid]
                        if (prevTs == null || updated > prevTs) {
                            lastProxyTimestampByUid[uid] = updated
                            bufferCaptainProxyPoint(uid, RawTrackPoint(updated, lat, lon, ele ?: 0.0))
                        }
                    }
                }
                _liveLocations.value = list
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }.also { locRef.addValueEventListener(it) }
    }

    private fun detachLocationsListenerLocked() {
        val oldLocId = locationsListenedTeamId
        val oldLoc = locationsListener
        if (oldLocId != null && oldLoc != null) {
            rtdb.getReference("teams/$oldLocId/locations").removeEventListener(oldLoc)
        }
        locationsListener = null
        locationsListenedTeamId = null
    }

    private fun detachTeamListeners() {
        synchronized(listenerLock) {
            detachTeamListenersLocked()
        }
    }

    private fun detachTeamListenersLocked() {
        teamListener?.remove(); teamListener = null
        routesListener?.remove(); routesListener = null
        sessionsListener?.remove(); sessionsListener = null
        detachLocationsListenerLocked()
        listenedTeamId = null
        sessionsSnapshotGen.incrementAndGet()
        proxyBuffer.clear()
        lastProxyTimestampByUid.clear()
    }

    private fun parseTeamDoc(data: Map<String, Any>, teamId: String): TeamInfo? {
        val name = data["name"] as? String ?: return null
        val code = data["inviteCode"] as? String ?: ""
        val captainUid = data["captainUid"] as? String ?: ""
        val membersJson = data["membersJson"] as? String ?: "[]"
        val members = runCatching { json.decodeFromString<List<TeamMember>>(membersJson) }.getOrDefault(emptyList())
        @Suppress("UNCHECKED_CAST")
        val banned = (data["bannedUids"] as? List<String>) ?: emptyList()
        return TeamInfo(
            id = teamId,
            name = name,
            inviteCode = code,
            captainUid = captainUid,
            members = members,
            bannedUids = banned,
            activeRouteId = data["activeRouteId"] as? String,
            activeSessionId = data["activeSessionId"] as? String,
            createdAtMs = (data["createdAtMs"] as? Number)?.toLong() ?: 0L,
        )
    }

    override fun destroy() {
        isDestroyed = true
        synchronized(listenerLock) {
            membershipsListener?.remove(); membershipsListener = null
            detachTeamListenersLocked()
        }
        backendScope.cancel()
    }
}
