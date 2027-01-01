package app.skiresort3d.data.navigation

import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.io.RouteGpxSerializer
import app.skiresort3d.data.model.RouteWaypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationEngineTest {

    @Test
    fun bearingAndRelativeTurnWrapCorrectly() {
        val north = NavigationEngine.initialBearingDeg(42.0, 140.0, 42.1, 140.0)
        val east = NavigationEngine.initialBearingDeg(42.0, 140.0, 42.0, 140.1)
        val south = NavigationEngine.initialBearingDeg(42.1, 140.0, 42.0, 140.0)
        val west = NavigationEngine.initialBearingDeg(42.0, 140.1, 42.0, 140.0)

        assertEquals(0.0, north, 1.0)
        assertEquals(90.0, east, 1.0)
        assertEquals(180.0, south, 1.0)
        assertEquals(270.0, west, 1.0)

        assertEquals(-20f, NavigationEngine.relativeTurnAngleDeg(350.0, 10f), 0.1f)
        assertEquals(20f, NavigationEngine.relativeTurnAngleDeg(10.0, 350f), 0.1f)
    }

    @Test
    fun arrivalAutoAdvancesAndOffRouteDetectsThreshold() {
        val wps = listOf(
            RouteWaypoint("1", 42.8670, 140.6700, 1200.0, "Top"),
            RouteWaypoint("2", 42.8660, 140.6700, 1150.0, "Mid"),
            RouteWaypoint("3", 42.8650, 140.6700, 1100.0, "Base"),
        )
        val route = RouteEntity(
            id = "r1",
            title = "Test Ski Line",
            activityType = "ski",
            resortId = "niseko-united",
            waypointsJson = "[]",
            createdAtMs = 0L,
            updatedAtMs = 0L,
        )

        var state = NavigationEngine.start(route, wps)
        assertEquals(0, state.targetIndex)

        // Move right onto waypoint 0 -> auto-advance to 1
        state = NavigationEngine.advance(state, UserLocation(42.8670, 140.6700, 1200.0), 180f, 50.0)
        assertEquals(1, state.targetIndex)
        assertFalse(state.isOffRoute)

        // Offset ~75 m east of the line (1 deg lon @ 42.86 ≈ 81,590 m -> 0.00092 deg ≈ 75 m)
        state = NavigationEngine.advance(state, UserLocation(42.8665, 140.67092, 1175.0), 180f, 50.0)
        assertTrue("Expected off-route (>50m), got ${state.offRouteDistanceM}", state.isOffRoute)
        assertTrue(state.offRouteDistanceM in 65.0..85.0)

        // Move to final waypoint -> arrived
        state = NavigationEngine.advance(state, UserLocation(42.8660, 140.6700, 1150.0), 180f, 50.0)
        assertEquals(2, state.targetIndex)
        state = NavigationEngine.advance(state, UserLocation(42.8650, 140.6700, 1100.0), 180f, 50.0)
        assertTrue(state.isArrived)
        assertEquals(0L, state.remainingEtaSec)
    }

    @Test
    fun etaUsesSkiDefault20KmhAndHikeClimbPenalty() {
        val skiEta = NavigationEngine.estimateRemainingSeconds(
            remainingDistM = 2000.0,
            activityType = "ski",
            liveAvgSpeedKmh = null,
        )
        // 2000 m at 20 km/h (5.556 m/s) = 360 s
        assertEquals(360L, skiEta)

        val hikeFlat = NavigationEngine.estimateRemainingSeconds(
            remainingDistM = 1000.0,
            remainingAscentM = 0.0,
            activityType = "hike",
            liveAvgSpeedKmh = null,
        )
        val hikeClimb = NavigationEngine.estimateRemainingSeconds(
            remainingDistM = 1000.0,
            remainingAscentM = 200.0,
            activityType = "hike",
            liveAvgSpeedKmh = null,
        )
        assertTrue("Climb ETA ($hikeClimb) must exceed flat ETA ($hikeFlat)", hikeClimb > hikeFlat + 1000L)
    }

    @Test
    fun routeGpxRoundTripWorks() {
        val wps = listOf(
            RouteWaypoint("a", 42.867, 140.670, 1200.0, "Start", "Top gate"),
            RouteWaypoint("b", 42.864, 140.673, 1020.0, "End", "Lift base"),
        )
        val route = RouteEntity(
            id = "rt1",
            title = "Hirafu Powder Line",
            activityType = "ski",
            resortId = "niseko-united",
            waypointsJson = "[]",
            createdAtMs = 1_700_000_000_000L,
            updatedAtMs = 1_700_000_000_000L,
        )
        val xml = RouteGpxSerializer.toGpx11Xml(route, wps)
        val parsed = RouteGpxSerializer.parseGpxRoute(xml.toByteArray(Charsets.UTF_8))
        assertEquals("Hirafu Powder Line", parsed.title)
        assertEquals("ski", parsed.activityTypeHint)
        assertEquals(2, parsed.waypoints.size)
        assertEquals("Top gate", parsed.waypoints[0].note)
        assertEquals(1020.0, parsed.waypoints[1].ele, 0.5)
    }
}
