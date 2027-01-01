package app.skiresort3d

import app.skiresort3d.data.team.RawTrackPoint
import app.skiresort3d.data.team.TeamMember
import app.skiresort3d.data.team.TeamTrackMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamTrackMergerTest {
    @Test
    fun mergeFillsOnlyGapsLargerThanThreshold() {
        val t0 = 1_700_000_000_000L
        val hiFreq = listOf(
            RawTrackPoint(t0, 42.868, 140.690, 1100.0),
            RawTrackPoint(t0 + 5_000L, 42.867, 140.691, 1080.0),
            // 30-second gap -> proxy points at +15s, +20s, +25s MUST be inserted
            RawTrackPoint(t0 + 35_000L, 42.864, 140.694, 980.0),
        )
        val proxy = listOf(
            RawTrackPoint(t0 + 2_000L, 42.868, 140.690, 1095.0), // inside 5s span -> ignore
            RawTrackPoint(t0 + 15_000L, 42.866, 140.692, 1050.0), // inside 30s gap -> insert
            RawTrackPoint(t0 + 25_000L, 42.865, 140.693, 1015.0), // inside 30s gap -> insert
        )

        val (merged, source) = TeamTrackMerger.mergeMemberPoints(hiFreq, proxy, gapThresholdMs = 15_000L)
        assertEquals("1s + 5s Merged", source)
        assertEquals(5, merged.size)
        assertEquals(listOf(t0, t0 + 5_000L, t0 + 15_000L, t0 + 25_000L, t0 + 35_000L), merged.map { it.epochMs })
    }

    @Test
    fun mergeFallsBackToProxyWhenHighFreqMissing() {
        val t0 = 1_700_000_000_000L
        val proxy = listOf(
            RawTrackPoint(t0, 42.868, 140.690, 1100.0),
            RawTrackPoint(t0 + 5_000L, 42.867, 140.691, 1080.0),
        )
        val (merged, source) = TeamTrackMerger.mergeMemberPoints(emptyList(), proxy)
        assertEquals("5s Proxy", source)
        assertEquals(2, merged.size)
    }

    @Test
    fun buildMergedRecordingExcludesNonConsentedMembersAndBuildsMultiGpxAndReplay() {
        val t0 = 1_700_000_000_000L
        val alice = TeamMember("u1", "Alice", "#0284c7", isCaptain = true)
        val bob = TeamMember("u2", "Bob", "#7c3aed", isCaptain = false)
        val charlie = TeamMember("u3", "Charlie", "#e11d48", isCaptain = false)

        val merged = TeamTrackMerger.buildMergedRecording(
            sessionId = "s1",
            title = "Niseko Lap",
            activityType = "ski",
            resortId = "niseko-united",
            consentedMembers = listOf(alice, bob), // Charlie did NOT opt in
            highFreqByUid = mapOf(
                "u1" to listOf(
                    RawTrackPoint(t0, 42.868, 140.690, 1100.0),
                    RawTrackPoint(t0 + 20_000L, 42.865, 140.693, 980.0),
                ),
                "u3" to listOf(
                    RawTrackPoint(t0, 42.860, 140.700, 500.0),
                    RawTrackPoint(t0 + 20_000L, 42.858, 140.702, 420.0),
                ),
            ),
            proxyByUid = mapOf(
                "u2" to listOf(
                    RawTrackPoint(t0, 42.867, 140.688, 1050.0),
                    RawTrackPoint(t0 + 20_000L, 42.864, 140.691, 930.0),
                ),
            ),
        )

        assertEquals(2, merged.summaries.size)
        assertTrue(merged.mergedGpx.contains("<name>Alice</name>"))
        assertTrue(merged.mergedGpx.contains("<name>Bob</name>"))
        assertFalse(merged.mergedGpx.contains("Charlie"))
        assertEquals(2, Regex("<trk>").findAll(merged.mergedGpx).count())
        assertTrue(merged.multiReplayJson.contains("\"contract\":\"multi-replay-v1\""))
        assertTrue(merged.multiReplayJson.contains("Alice"))
        assertTrue(merged.multiReplayJson.contains("Bob"))
        assertFalse(merged.multiReplayJson.contains("Charlie"))
    }

    @Test
    fun extractMemberGpxReturnsStandaloneValidGpxAndEmptyForUnknownMember() {
        val t0 = 1_700_000_000_000L
        val alice = TeamMember("u1", "Alice & Co", "#0284c7", isCaptain = true)
        val bob = TeamMember("u2", "Bob", "#7c3aed", isCaptain = false)
        val merged = TeamTrackMerger.buildMergedRecording(
            sessionId = "s2",
            title = "Powder Day",
            activityType = "ski",
            resortId = "niseko-united",
            consentedMembers = listOf(alice, bob),
            highFreqByUid = mapOf(
                "u1" to listOf(
                    RawTrackPoint(t0, 42.868, 140.690, 1100.0),
                    RawTrackPoint(t0 + 10_000L, 42.865, 140.693, 980.0),
                ),
            ),
            proxyByUid = mapOf(
                "u2" to listOf(
                    RawTrackPoint(t0, 42.867, 140.688, 1050.0),
                    RawTrackPoint(t0 + 10_000L, 42.864, 140.691, 930.0),
                ),
            ),
        )

        val aliceGpx = TeamTrackMerger.extractMemberGpx(merged.mergedGpx, "Alice & Co", "Powder Day")
        assertTrue(aliceGpx.contains("<gpx version=\"1.1\""))
        assertTrue(aliceGpx.contains("<name>Alice &amp; Co</name>"))
        assertFalse(aliceGpx.contains("<name>Bob</name>"))
        assertEquals(1, Regex("<trk>").findAll(aliceGpx).count())
        assertEquals("", TeamTrackMerger.extractMemberGpx(merged.mergedGpx, "Nobody", "Powder Day"))
    }

    @Test
    fun mergeSanitizesNonFiniteAndOutOfRangeCoordinates() {
        val t0 = 1_700_000_000_000L
        val hi = listOf(
            RawTrackPoint(t0, Double.NaN, 140.69, 1000.0),
            RawTrackPoint(t0 + 1_000L, 95.0, 140.69, 1000.0),
            RawTrackPoint(t0 + 2_000L, 42.86, 200.0, 1000.0),
            RawTrackPoint(t0 + 3_000L, 42.86, 140.69, Double.NaN),
        )
        val (merged, source) = TeamTrackMerger.mergeMemberPoints(hi, emptyList())
        assertEquals("1s High-Freq", source)
        assertEquals(1, merged.size)
        assertEquals(0.0, merged[0].ele, 1e-6)
    }
}
