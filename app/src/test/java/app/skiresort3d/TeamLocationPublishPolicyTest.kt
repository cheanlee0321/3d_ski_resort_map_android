package app.skiresort3d

import app.skiresort3d.service.TeamLocationPublishPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamLocationPublishPolicyTest {
    @Test
    fun defaultIntervalAndOptionsMatchSpec() {
        assertEquals(15, TeamLocationPublishPolicy.DEFAULT_INTERVAL_SEC)
        assertEquals(listOf(1, 3, 5, 15, 30), TeamLocationPublishPolicy.INTERVAL_OPTIONS_SEC)
    }

    @Test
    fun sanitizeIntervalSecClampsToSupportedBounds() {
        assertEquals(1, TeamLocationPublishPolicy.sanitizeIntervalSec(0))
        assertEquals(1, TeamLocationPublishPolicy.sanitizeIntervalSec(-5))
        assertEquals(1, TeamLocationPublishPolicy.sanitizeIntervalSec(1))
        assertEquals(15, TeamLocationPublishPolicy.sanitizeIntervalSec(15))
        assertEquals(30, TeamLocationPublishPolicy.sanitizeIntervalSec(30))
        assertEquals(30, TeamLocationPublishPolicy.sanitizeIntervalSec(60))
    }

    @Test
    fun shouldPublishEnforcesDisplacementThresholdAndHeartbeat() {
        val baseLat = 42.8620
        val baseLon = 140.6990
        val baseTs = 1_700_000_000_000L

        // First fix always publishes
        assertTrue(
            TeamLocationPublishPolicy.shouldPublish(
                lastPublishedLat = null,
                lastPublishedLon = null,
                lastPublishedAtMs = 0L,
                nextLat = baseLat,
                nextLon = baseLon,
                nowMs = baseTs,
            ),
        )

        // ~3m displacement within < 60s -> skip
        assertFalse(
            TeamLocationPublishPolicy.shouldPublish(
                lastPublishedLat = baseLat,
                lastPublishedLon = baseLon,
                lastPublishedAtMs = baseTs,
                nextLat = baseLat + 0.00003,
                nextLon = baseLon,
                nowMs = baseTs + 15_000L,
            ),
        )

        // ~15m displacement within < 60s -> publish
        assertTrue(
            TeamLocationPublishPolicy.shouldPublish(
                lastPublishedLat = baseLat,
                lastPublishedLon = baseLon,
                lastPublishedAtMs = baseTs,
                nextLat = baseLat + 0.00014,
                nextLon = baseLon,
                nowMs = baseTs + 15_000L,
            ),
        )

        // Stationary (< 10m) at >= 60s heartbeat -> publish
        assertTrue(
            TeamLocationPublishPolicy.shouldPublish(
                lastPublishedLat = baseLat,
                lastPublishedLon = baseLon,
                lastPublishedAtMs = baseTs,
                nextLat = baseLat + 0.00002,
                nextLon = baseLon,
                nowMs = baseTs + 60_000L,
            ),
        )

        // Non-finite coordinates never publish
        assertFalse(
            TeamLocationPublishPolicy.shouldPublish(
                lastPublishedLat = baseLat,
                lastPublishedLon = baseLon,
                lastPublishedAtMs = baseTs,
                nextLat = Double.NaN,
                nextLon = baseLon,
                nowMs = baseTs + 120_000L,
            ),
        )
        assertFalse(
            TeamLocationPublishPolicy.shouldPublish(
                lastPublishedLat = baseLat,
                lastPublishedLon = baseLon,
                lastPublishedAtMs = baseTs,
                nextLat = baseLat,
                nextLon = Double.POSITIVE_INFINITY,
                nowMs = baseTs + 120_000L,
            ),
        )

        // Backward clock jump while < 10m -> skip
        assertFalse(
            TeamLocationPublishPolicy.shouldPublish(
                lastPublishedLat = baseLat,
                lastPublishedLon = baseLon,
                lastPublishedAtMs = baseTs,
                nextLat = baseLat + 0.00002,
                nextLon = baseLon,
                nowMs = baseTs - 5_000L,
            ),
        )
    }
}
