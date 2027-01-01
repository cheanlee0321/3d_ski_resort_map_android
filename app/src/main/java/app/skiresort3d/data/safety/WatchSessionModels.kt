package app.skiresort3d.data.safety

import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64

const val DEFAULT_WATCH_WEB_BASE_URL = "https://3dskiresortmapweb.vercel.app"

@Serializable
data class WatchLastLocation(
    val lat: Double,
    val lon: Double,
    val ele: Double? = null,
    val speedMps: Float? = null,
    val headingDeg: Float? = null,
    val batteryPct: Int? = null,
    val updatedAtMs: Long,
)

@Serializable
data class WatchSession(
    val token: String,
    val ownerUid: String,
    val skierName: String,
    val resortId: String? = null,
    val resortName: String = "",
    val status: String = STATUS_ACTIVE,
    val startedAtMs: Long,
    val expectedReturnAtMs: Long,
    val bufferMinutes: Int = 30,
    val note: String = "",
    val patrolPhone: String? = null,
    val endedAtMs: Long? = null,
    val lastLocation: WatchLastLocation? = null,
) {
    val isActive: Boolean get() = status == STATUS_ACTIVE || status == STATUS_SOS

    companion object {
        const val STATUS_ACTIVE = "active"
        const val STATUS_SOS = "sos"
        const val STATUS_SAFE_RETURNED = "safe_returned"
    }
}

object WatchSessionUtils {
    private val secureRandom = SecureRandom()

    /**
     * Generates a 128-bit URL-safe capability token (22 base64url chars, no padding).
     */
    fun generateToken(bytesLen: Int = 16): String {
        val bytes = ByteArray(bytesLen)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun buildWatchShareUrl(
        baseUrl: String = DEFAULT_WATCH_WEB_BASE_URL,
        resortId: String?,
        token: String,
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val encodedToken = URLEncoder.encode(token, "UTF-8")
        return if (!resortId.isNullOrBlank()) {
            val encodedResort = URLEncoder.encode(resortId, "UTF-8")
            "$cleanBase/?resort=$encodedResort&watch=$encodedToken"
        } else {
            "$cleanBase/?view=explore&watch=$encodedToken"
        }
    }

    const val DEFAULT_REMINDER_LEAD_MINUTES = 15

    /**
     * Extends expected return time by [addMinutes]. If [nowMs] is already past
     * [currentExpectedMs], extends from [nowMs] so the session exits overdue immediately.
     */
    fun computeExtendedReturnMs(
        currentExpectedMs: Long,
        nowMs: Long,
        addMinutes: Int,
    ): Long {
        val base = maxOf(currentExpectedMs, nowMs)
        return base + addMinutes.coerceAtLeast(1) * 60_000L
    }

    /**
     * Computes when the pre-return reminder should fire (default 15 minutes before return).
     * Returns null if the trigger time is already in the past.
     */
    fun computeReminderTriggerMs(
        expectedReturnAtMs: Long,
        nowMs: Long,
        leadMinutes: Int = DEFAULT_REMINDER_LEAD_MINUTES,
    ): Long? {
        val trigger = expectedReturnAtMs - leadMinutes.coerceAtLeast(1) * 60_000L
        return if (trigger > nowMs) trigger else null
    }
}
