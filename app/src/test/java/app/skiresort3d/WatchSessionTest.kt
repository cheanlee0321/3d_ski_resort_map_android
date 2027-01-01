package app.skiresort3d

import app.skiresort3d.data.safety.WatchLastLocation
import app.skiresort3d.data.safety.WatchSession
import app.skiresort3d.data.safety.WatchSessionUtils
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchSessionTest {

    @Test
    fun generatesHighEntropyUrlSafeUniqueTokens() {
        val t1 = WatchSessionUtils.generateToken()
        val t2 = WatchSessionUtils.generateToken()
        assertEquals(22, t1.length)
        assertEquals(22, t2.length)
        assertNotEquals(t1, t2)
        assertTrue(t1.matches(Regex("^[A-Za-z0-9_-]{22}$")))
    }

    @Test
    fun buildsShareUrlWithAndWithoutResortId() {
        val withResort = WatchSessionUtils.buildWatchShareUrl(
            baseUrl = "https://3dskiresortmapweb.vercel.app/",
            resortId = "niseko-united",
            token = "abc_123-XYZ",
        )
        assertEquals(
            "https://3dskiresortmapweb.vercel.app/?resort=niseko-united&watch=abc_123-XYZ",
            withResort,
        )

        val withoutResort = WatchSessionUtils.buildWatchShareUrl(
            baseUrl = "https://3dskiresortmapweb.vercel.app",
            resortId = null,
            token = "tok123",
        )
        assertEquals("https://3dskiresortmapweb.vercel.app/?view=explore&watch=tok123", withoutResort)
    }

    @Test
    fun watchSessionJsonRoundTripsCleanly() {
        val json = Json { ignoreUnknownKeys = true }
        val original = WatchSession(
            token = "tok_test_0123456789abc",
            ownerUid = "uid_123",
            skierName = "Che-An",
            resortId = "hakuba-happo-one",
            resortName = "白馬八方尾根",
            status = WatchSession.STATUS_ACTIVE,
            startedAtMs = 1_735_430_400_000L,
            expectedReturnAtMs = 1_735_455_600_000L,
            bufferMinutes = 30,
            note = "滑黑菱與兔平",
            patrolPhone = "+81-261-72-3280",
            lastLocation = WatchLastLocation(
                lat = 36.701,
                lon = 137.835,
                ele = 1480.0,
                speedMps = 8.4f,
                headingDeg = 110f,
                batteryPct = 78,
                updatedAtMs = 1_735_434_000_000L,
            ),
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<WatchSession>(encoded)
        assertEquals(original, decoded)
        assertTrue(decoded.isActive)
        assertTrue(!decoded.copy(status = WatchSession.STATUS_SAFE_RETURNED).isActive)
    }

    @Test
    fun extendReturnAndPreReturnReminderComputationsHandleBeforeAndAfterDeadline() {
        val now = 10_000_000L
        val futureExpected = now + 60 * 60_000L // +1h from now
        // Extending before deadline adds onto existing expectedReturnAtMs
        assertEquals(
            futureExpected + 60 * 60_000L,
            WatchSessionUtils.computeExtendedReturnMs(futureExpected, now, 60),
        )
        assertEquals(
            futureExpected + 120 * 60_000L,
            WatchSessionUtils.computeExtendedReturnMs(futureExpected, now, 120),
        )

        // Extending when already past deadline extends from now (exits overdue)
        val pastExpected = now - 30 * 60_000L
        assertEquals(
            now + 60 * 60_000L,
            WatchSessionUtils.computeExtendedReturnMs(pastExpected, now, 60),
        )

        // Reminder fires 15 minutes before expectedReturnAtMs
        assertEquals(
            futureExpected - 15 * 60_000L,
            WatchSessionUtils.computeReminderTriggerMs(futureExpected, now, 15),
        )
        // If less than 15 minutes remain, reminder trigger is null (already passed)
        assertEquals(
            null,
            WatchSessionUtils.computeReminderTriggerMs(now + 10 * 60_000L, now, 15),
        )
    }
}
