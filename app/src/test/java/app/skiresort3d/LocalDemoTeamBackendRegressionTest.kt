package app.skiresort3d

import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.team.LiveMemberLocation
import app.skiresort3d.data.team.LocalDemoTeamBackend
import app.skiresort3d.data.team.RawTrackPoint
import app.skiresort3d.data.team.TeamBackendMode
import app.skiresort3d.data.team.TeamOpResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalDemoTeamBackendRegressionTest {

    private lateinit var backend: LocalDemoTeamBackend

    @Before
    fun setUp() {
        backend = LocalDemoTeamBackend()
    }

    @After
    fun tearDown() {
        backend.destroy()
    }

    @Test
    fun unauthenticatedCallsReturnErrors() = runTest {
        assertEquals(TeamBackendMode.DEMO, backend.backendMode)
        assertTrue(backend.createTeam("Crew") is TeamOpResult.Error)
        assertTrue(backend.joinTeam("DEMO26") is TeamOpResult.Error)
        val route = RouteEntity("r1", "Test", "ski", "niseko-united", null, "[]", 0.0, 0.0, 0.0, 0L, 0L, 0L)
        assertTrue(backend.publishTeamRoute(route, setActive = true) is TeamOpResult.Error)
        assertTrue(backend.startGroupSession("Run", "ski", "niseko-united") is TeamOpResult.Error)
    }

    @Test
    fun signInAndCreateTeamSeedsRouteAndSetsCaptain() = runTest {
        val blankUser = (backend.signIn("   ") as TeamOpResult.Success).value
        assertEquals("Rider", blankUser.displayName)

        val namedUser = (backend.signIn("Che-An") as TeamOpResult.Success).value
        assertEquals("Che-An", namedUser.displayName)

        val team = (backend.createTeam("Powder Squad") as TeamOpResult.Success).value
        assertEquals("Powder Squad", team.name)
        assertEquals(namedUser.uid, team.captainUid)
        assertEquals(6, team.inviteCode.length)
        assertNotNull(team.activeRouteId)
        assertEquals(backend.currentTeam.value?.activeRouteId, team.activeRouteId)
        assertEquals(1, backend.teamRoutes.value.size)
    }

    @Test
    fun joinTeamNormalizesDeepLinkRejectsShortCodeAndSimulatesDemoTeammates() = runTest {
        backend.signIn("Che-An")
        assertTrue(backend.joinTeam("AB1") is TeamOpResult.Error)

        val team = (backend.joinTeam("skiresort3d://join/demo26") as TeamOpResult.Success).value
        assertEquals("DEMO26", team.inviteCode)
        assertEquals("Niseko Powder Crew", team.name)
        assertNotNull(team.activeRouteId)
        assertEquals(backend.currentTeam.value?.activeRouteId, team.activeRouteId)
        assertEquals(4, team.members.size) // user + Kenji + Yuki + Alex
        assertTrue(backend.liveLocations.value.isNotEmpty())
    }

    @Test
    fun captainControlsEnforceLeaveKickTransferAndDisband() = runTest {
        val user = (backend.signIn("Cap") as TeamOpResult.Success).value
        backend.joinTeam("DEMO26")

        // Cannot leave while other members remain
        assertTrue(backend.leaveTeam() is TeamOpResult.Error)
        // Cannot kick self
        assertTrue(backend.kickMember(user.uid, blacklist = false) is TeamOpResult.Error)

        // Kick & blacklist demo_alex
        assertTrue(backend.kickMember("demo_alex", blacklist = true) is TeamOpResult.Success)
        assertTrue(backend.currentTeam.value!!.bannedUids.contains("demo_alex"))
        assertFalse(backend.liveLocations.value.any { it.uid == "demo_alex" })

        // Transfer captaincy -> now previous captain can leave
        assertTrue(backend.transferCaptain("demo_kenji") is TeamOpResult.Success)
        assertEquals("demo_kenji", backend.currentTeam.value!!.captainUid)
        assertTrue(backend.leaveTeam() is TeamOpResult.Success)
        assertNull(backend.currentTeam.value)

        // Disband clears state when captain
        backend.createTeam("Temp")
        assertTrue(backend.disbandTeam() is TeamOpResult.Success)
        assertNull(backend.currentTeam.value)
        assertTrue(backend.teamRoutes.value.isEmpty())
        assertTrue(backend.liveLocations.value.isEmpty())
    }

    @Test
    fun liveLocationPublishAndClearOnlyAffectsSelf() = runTest {
        val user = (backend.signIn("Me") as TeamOpResult.Success).value
        backend.joinTeam("DEMO26")

        backend.publishLiveLocation(
            LiveMemberLocation(
                uid = user.uid,
                displayName = user.displayName,
                colorHex = "#0284c7",
                lat = 42.865,
                lon = 140.695,
                ele = 900.0,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
        assertTrue(backend.liveLocations.value.any { it.uid == user.uid })

        backend.clearMyLiveLocation()
        assertFalse(backend.liveLocations.value.any { it.uid == user.uid })
        assertTrue(backend.liveLocations.value.isNotEmpty())
    }

    @Test
    fun teamRoutesPublishBumpVersionAndDeleteClearsActive() = runTest {
        backend.signIn("Cap")
        backend.createTeam("Route Squad")
        val wps = listOf(
            RouteWaypoint("1", 42.868, 140.690, 1150.0, "Top"),
            RouteWaypoint("2", 42.860, 140.702, 500.0, "Base"),
        )
        val route = RouteEntity(
            id = "local-r1",
            title = "Line A",
            activityType = "ski",
            resortId = "niseko-united",
            locationLabel = "Niseko",
            waypointsJson = Json.encodeToString(wps),
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )
        val shared = (backend.publishTeamRoute(route, setActive = true) as TeamOpResult.Success).value
        assertEquals(1, shared.version)
        assertEquals(shared.id, backend.currentTeam.value!!.activeRouteId)

        val bumped = (backend.bumpTeamRouteVersion(shared.id, wps, "Line A v2") as TeamOpResult.Success).value
        assertEquals(2, bumped.version)
        assertEquals("Line A v2", bumped.title)

        assertTrue(backend.deleteTeamRoute(shared.id) is TeamOpResult.Success)
        assertNull(backend.currentTeam.value!!.activeRouteId)
    }

    @Test
    fun groupSessionRespectsConsentFiltersProxyAndProducesMergedArtifacts() = runTest {
        val user = (backend.signIn("Cap") as TeamOpResult.Success).value
        backend.joinTeam("DEMO26")

        val session = (backend.startGroupSession("Morning Laps", "ski", "niseko-united") as TeamOpResult.Success).value
        assertTrue(session.consentedUids.contains(user.uid))
        assertFalse(session.consentedUids.contains("demo_alex"))

        // Proxy point for unconsented member is safely ignored
        backend.bufferCaptainProxyPoint("demo_alex", RawTrackPoint(System.currentTimeMillis(), 42.86, 140.69, 900.0))

        // Toggle own consent off and back on
        backend.setGroupSessionConsent(session.id, optIn = false)
        assertFalse(backend.activeSession.value!!.consentedUids.contains(user.uid))
        backend.setGroupSessionConsent(session.id, optIn = true)
        assertTrue(backend.activeSession.value!!.consentedUids.contains(user.uid))

        val completed = (backend.stopAndMergeGroupSession(myLocalTrackPoints = null) as TeamOpResult.Success).value
        assertEquals("completed", completed.status)
        assertFalse(completed.mergedGpx.contains("Alex"))
        assertTrue(completed.mergedGpx.contains("Kenji"))
        assertTrue(completed.multiReplayJson.contains("\"contract\":\"multi-replay-v1\""))
        assertNull(backend.activeSession.value)
        assertEquals(1, backend.completedSessions.value.size)

        assertTrue(backend.deleteCompletedSession(completed.id) is TeamOpResult.Success)
        assertTrue(backend.completedSessions.value.isEmpty())

        backend.signOut()
        assertNull(backend.currentUser.value)
        assertNull(backend.currentTeam.value)
        assertTrue(backend.joinedTeams.value.isEmpty())
    }

    @Test
    fun multiTeamMembershipSupportsSwitchingIsolationAndFallbackOnLeave() = runTest {
        val user = (backend.signIn("Multi") as TeamOpResult.Success).value
        val teamA = (backend.createTeam("Alpha Crew") as TeamOpResult.Success).value
        val teamB = (backend.joinTeam("DEMO26") as TeamOpResult.Success).value
        val teamC = (backend.joinTeam("POWD99") as TeamOpResult.Success).value

        assertEquals(3, backend.joinedTeams.value.size)
        assertEquals(teamC.id, backend.currentTeam.value?.id)

        // Re-joining an existing code switches without duplicating
        val rejoinedB = (backend.joinTeam("demo26") as TeamOpResult.Success).value
        assertEquals(teamB.id, rejoinedB.id)
        assertEquals(3, backend.joinedTeams.value.size)
        assertEquals(teamB.id, backend.currentTeam.value?.id)

        // Publish a live location in team B, then publish a route in team A and verify state isolation
        backend.publishLiveLocation(
            LiveMemberLocation(
                uid = user.uid,
                displayName = user.displayName,
                colorHex = "#0284c7",
                lat = 42.865,
                lon = 140.695,
                ele = 900.0,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
        assertTrue(backend.liveLocations.value.any { it.uid == user.uid })

        val switchedA = (backend.selectTeam(teamA.id) as TeamOpResult.Success).value
        assertEquals(teamA.id, switchedA.id)
        assertFalse(backend.liveLocations.value.any { it.uid == user.uid })

        val customRoute = RouteEntity(
            id = "r_alpha",
            title = "Alpha Exclusive Line",
            activityType = "ski",
            resortId = "niseko-united",
            locationLabel = "Niseko",
            waypointsJson = "[]",
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )
        backend.publishTeamRoute(customRoute, setActive = true)
        assertTrue(backend.teamRoutes.value.any { it.title == "Alpha Exclusive Line" })

        // Start a session in team A and verify team B does not see team A's route or active session
        val sessA = (backend.startGroupSession("Alpha Run", "ski", "niseko-united") as TeamOpResult.Success).value
        assertEquals(sessA.id, backend.activeSession.value?.id)

        backend.selectTeam(teamB.id)
        assertFalse(backend.teamRoutes.value.any { it.title == "Alpha Exclusive Line" })
        assertNull(backend.activeSession.value)

        // Switch back to team A -> route and session preserved
        backend.selectTeam(teamA.id)
        assertTrue(backend.teamRoutes.value.any { it.title == "Alpha Exclusive Line" })
        assertEquals(sessA.id, backend.activeSession.value?.id)

        // Selecting an unknown team returns Error
        assertTrue(backend.selectTeam("team_does_not_exist") is TeamOpResult.Error)

        // Disband team A -> falls back to remaining team (team B)
        assertTrue(backend.disbandTeam() is TeamOpResult.Success)
        assertEquals(2, backend.joinedTeams.value.size)
        assertEquals(teamB.id, backend.currentTeam.value?.id)

        // Leave/disband remaining teams until empty
        assertTrue(backend.disbandTeam() is TeamOpResult.Success)
        assertEquals(1, backend.joinedTeams.value.size)
        assertEquals(teamC.id, backend.currentTeam.value?.id)

        assertTrue(backend.disbandTeam() is TeamOpResult.Success)
        assertTrue(backend.joinedTeams.value.isEmpty())
        assertNull(backend.currentTeam.value)
    }

    @Test
    fun staleTargetTeamIdPublishAndClearDoNotLeakAcrossTeamsAndProxyBufferClears() = runTest {
        val user = (backend.signIn("Guard") as TeamOpResult.Success).value
        val teamA = (backend.createTeam("Team A") as TeamOpResult.Success).value
        val teamB = (backend.joinTeam("DEMO26") as TeamOpResult.Success).value
        assertEquals(teamB.id, backend.currentTeam.value?.id)

        // Publishing with old teamA id while teamB is active must be ignored
        val myLoc = LiveMemberLocation(
            uid = user.uid,
            displayName = user.displayName,
            colorHex = "#0284c7",
            lat = 42.865,
            lon = 140.695,
            ele = 900.0,
            updatedAtMs = System.currentTimeMillis(),
        )
        backend.publishLiveLocation(myLoc, targetTeamId = teamA.id)
        assertFalse(backend.liveLocations.value.any { it.uid == user.uid })

        // Publishing with active teamB id succeeds
        backend.publishLiveLocation(myLoc, targetTeamId = teamB.id)
        assertTrue(backend.liveLocations.value.any { it.uid == user.uid })

        // Clearing with stale teamA id must NOT clear active teamB location
        backend.clearMyLiveLocation(targetTeamId = teamA.id)
        assertTrue(backend.liveLocations.value.any { it.uid == user.uid })

        // Clearing with active teamB id succeeds
        backend.clearMyLiveLocation(targetTeamId = teamB.id)
        assertFalse(backend.liveLocations.value.any { it.uid == user.uid })

        // Buffer proxy points in teamB, switch to teamA -> proxyBuffer must be cleared
        backend.startGroupSession("Run B", "ski", "niseko-united")
        backend.bufferCaptainProxyPoint("demo_kenji", RawTrackPoint(System.currentTimeMillis(), 42.86, 140.69, 900.0))
        val proxyField = LocalDemoTeamBackend::class.java.getDeclaredField("proxyBuffer").apply { isAccessible = true }
        val bufferBefore = proxyField.get(backend) as Map<*, *>
        assertTrue(bufferBefore.isNotEmpty())

        backend.selectTeam(teamA.id)
        val bufferAfter = proxyField.get(backend) as Map<*, *>
        assertTrue(bufferAfter.isEmpty())
    }

    @Test
    fun captainGuardsAndDoubleSessionStartAndBufferClearOnMerge() = runTest {
        backend.signIn("Cap")
        backend.joinTeam("DEMO26")
        val routeId = backend.teamRoutes.value.first().id

        // Transfer captaincy to self must fail
        assertTrue(backend.transferCaptain("local_me") is TeamOpResult.Error)

        // Start session and reject a second overlapping start
        val sess = (backend.startGroupSession("Run 1", "ski", "niseko-united") as TeamOpResult.Success).value
        assertTrue(backend.startGroupSession("Run 2", "ski", "niseko-united") is TeamOpResult.Error)

        // Buffer proxy point, transfer captaincy away while active -> former starter cannot stop/merge
        backend.bufferCaptainProxyPoint("demo_kenji", RawTrackPoint(sess.startedAtMs + 1000L, 42.86, 140.69, 900.0))
        val proxyField = LocalDemoTeamBackend::class.java.getDeclaredField("proxyBuffer").apply { isAccessible = true }
        assertTrue((proxyField.get(backend) as Map<*, *>).isNotEmpty())
        assertTrue(backend.transferCaptain("demo_kenji") is TeamOpResult.Success)
        assertTrue(backend.stopAndMergeGroupSession(null) is TeamOpResult.Error)

        // Non-captain cannot invoke other captain-only ops either
        assertTrue(backend.startGroupSession("Blocked", "ski", "niseko-united") is TeamOpResult.Error)
        assertTrue(backend.setActiveTeamRoute(null) is TeamOpResult.Error)
        assertTrue(backend.deleteTeamRoute(routeId) is TeamOpResult.Error)
    }

    @Test
    fun mergeClearsProxyBufferAndRejectsDeleteAfterCaptainTransfer() = runTest {
        backend.signIn("Cap")
        backend.joinTeam("DEMO26")
        val sess = (backend.startGroupSession("Run 1", "ski", "niseko-united") as TeamOpResult.Success).value
        backend.bufferCaptainProxyPoint("demo_kenji", RawTrackPoint(sess.startedAtMs + 1000L, 42.86, 140.69, 900.0))
        val proxyField = LocalDemoTeamBackend::class.java.getDeclaredField("proxyBuffer").apply { isAccessible = true }
        assertTrue((proxyField.get(backend) as Map<*, *>).isNotEmpty())
        val completed = (backend.stopAndMergeGroupSession(null) as TeamOpResult.Success).value
        assertTrue((proxyField.get(backend) as Map<*, *>).isEmpty())

        assertTrue(backend.transferCaptain("demo_kenji") is TeamOpResult.Success)
        assertTrue(backend.deleteCompletedSession(completed.id) is TeamOpResult.Error)
    }
}
