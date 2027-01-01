package app.skiresort3d

import app.skiresort3d.data.safety.ResortEmergencyDirectory
import app.skiresort3d.data.safety.SosMessageBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class SosSafetyTest {

    @Test
    fun emergencyDirectoryReturnsPatrolForKnownResortsAndFallsBackTo119() {
        val niseko = ResortEmergencyDirectory.lookup("niseko-united")
        assertNotNull(niseko.patrolPhone)
        assertEquals("119", niseko.emergencyPhone)
        assertEquals("110", niseko.policePhone)

        val happo = ResortEmergencyDirectory.lookup("HAKUBA-HAPPO-ONE")
        assertNotNull(happo.patrolPhone)

        val unknown = ResortEmergencyDirectory.lookup("unknown-bc-zone")
        assertNull(unknown.patrolPhone)
        assertEquals("119", unknown.emergencyPhone)

        val nullInfo = ResortEmergencyDirectory.lookup(null)
        assertNull(nullInfo.patrolPhone)
        assertEquals("119", nullInfo.emergencyPhone)
    }

    @Test
    fun decimalAndDmsFormattingMatchWgs84() {
        assertEquals("42.862000, 140.687000", SosMessageBuilder.formatDecimal(42.862, 140.687))
        assertEquals("42°51'43.2\"N", SosMessageBuilder.formatDms(42.862, true))
        assertEquals("140°41'13.2\"E", SosMessageBuilder.formatDms(140.687, false))
        assertEquals("33°52'07.7\"S", SosMessageBuilder.formatDms(-33.8688, true))
        assertEquals("118°14'37.3\"W", SosMessageBuilder.formatDms(-118.2437, false))
    }

    @Test
    fun buildSosMessageHandlesGpsFixAndLocales() {
        val tz = TimeZone.getTimeZone("Asia/Tokyo")
        val msgZh = SosMessageBuilder.buildSosMessage(
            resortName = "二世谷",
            lat = 42.862,
            lon = 140.687,
            elevationM = 1082.4,
            accuracyM = 6.2f,
            batteryPct = 74,
            timestampMs = 1_735_434_120_000L,
            localeCode = "zh-TW",
            watchShareUrl = "https://3dskiresortmapweb.vercel.app/?resort=niseko-united&watch=abc123",
            timeZone = tz,
        )
        assertTrue(msgZh.contains("42.862000, 140.687000"))
        assertTrue(msgZh.contains("1082 m"))
        assertTrue(msgZh.contains("74%"))
        assertTrue(msgZh.contains("maps.google.com/?q=42.862000,140.687000"))
        assertTrue(msgZh.contains("watch=abc123"))

        val msgJa = SosMessageBuilder.buildSosMessage(
            resortName = "ニセコ",
            lat = 42.862,
            lon = 140.687,
            elevationM = null,
            accuracyM = null,
            batteryPct = 50,
            timestampMs = 1_735_434_120_000L,
            localeCode = "ja",
            timeZone = tz,
        )
        assertTrue(msgJa.contains("SOS"))
        assertTrue(msgJa.contains("50%"))

        val msgEnNoFix = SosMessageBuilder.buildSosMessage(
            resortName = "Niseko",
            lat = null,
            lon = null,
            elevationM = null,
            accuracyM = null,
            batteryPct = null,
            timestampMs = 1_735_434_120_000L,
            localeCode = "en",
            timeZone = tz,
        )
        assertTrue(msgEnNoFix.contains("No GPS fix"))
    }
}
