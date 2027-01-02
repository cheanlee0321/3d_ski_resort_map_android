package app.skiresort3d.data.team

import android.content.Context
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.model.RouteWaypoint
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.StateFlow

sealed interface TeamOpResult<out T> {
    data class Success<T>(val value: T) : TeamOpResult<T>
    data class Error(val message: String) : TeamOpResult<Nothing>
}

interface TeamBackend {
    val backendMode: TeamBackendMode
    val currentUser: StateFlow<TeamUser?>
    val joinedTeams: StateFlow<List<TeamInfo>>
    val currentTeam: StateFlow<TeamInfo?>
    val liveLocations: StateFlow<List<LiveMemberLocation>>
    val teamRoutes: StateFlow<List<TeamSharedRoute>>
    val activeSession: StateFlow<GroupRecordingSession?>
    val completedSessions: StateFlow<List<GroupRecordingSession>>

    suspend fun signIn(displayNameOverride: String? = null, idToken: String? = null): TeamOpResult<TeamUser>
    suspend fun signOut()

    suspend fun createTeam(name: String): TeamOpResult<TeamInfo>
    suspend fun joinTeam(inviteCode: String): TeamOpResult<TeamInfo>
    suspend fun selectTeam(teamId: String): TeamOpResult<TeamInfo>
    suspend fun leaveTeam(): TeamOpResult<Unit>
    suspend fun disbandTeam(): TeamOpResult<Unit>
    suspend fun transferCaptain(targetUid: String): TeamOpResult<Unit>
    suspend fun kickMember(targetUid: String, blacklist: Boolean): TeamOpResult<Unit>

    suspend fun publishLiveLocation(location: LiveMemberLocation, targetTeamId: String? = null)
    suspend fun clearMyLiveLocation(targetTeamId: String? = null)

    suspend fun publishTeamRoute(route: RouteEntity, setActive: Boolean): TeamOpResult<TeamSharedRoute>
    suspend fun bumpTeamRouteVersion(
        routeId: String,
        updatedWaypoints: List<RouteWaypoint>,
        newTitle: String? = null,
    ): TeamOpResult<TeamSharedRoute>
    suspend fun setActiveTeamRoute(routeId: String?): TeamOpResult<Unit>
    suspend fun deleteTeamRoute(routeId: String): TeamOpResult<Unit>

    suspend fun startGroupSession(
        title: String,
        activityType: String,
        resortId: String?,
    ): TeamOpResult<GroupRecordingSession>
    suspend fun setGroupSessionConsent(sessionId: String, optIn: Boolean): TeamOpResult<Unit>
    fun bufferCaptainProxyPoint(uid: String, point: RawTrackPoint)
    suspend fun stopAndMergeGroupSession(
        myLocalTrackPoints: List<RawTrackPoint>?,
    ): TeamOpResult<GroupRecordingSession>
    suspend fun deleteCompletedSession(sessionId: String): TeamOpResult<Unit>

    fun setForegroundActive(active: Boolean) = Unit

    fun destroy()
}

object TeamBackendFactory {
    fun create(context: Context): TeamBackend {
        val appContext = context.applicationContext
        val firebaseReady = runCatching {
            FirebaseApp.getApps(appContext).isNotEmpty() || FirebaseApp.initializeApp(appContext) != null
        }.getOrDefault(false)
        return if (firebaseReady) {
            FirebaseTeamBackend(appContext)
        } else {
            LocalDemoTeamBackend()
        }
    }
}
