package app.skiresort3d.data.team

import app.skiresort3d.data.model.RouteWaypoint
import kotlinx.serialization.Serializable
import kotlin.random.Random

enum class TeamBackendMode {
    DEMO,
    FIREBASE,
}

@Serializable
data class TeamUser(
    val uid: String,
    val displayName: String,
    val email: String = "",
    val photoUrl: String? = null,
)

@Serializable
data class TeamMember(
    val uid: String,
    val displayName: String,
    val colorHex: String,
    val isCaptain: Boolean = false,
    val joinedAtMs: Long = 0L,
)

@Serializable
data class TeamInfo(
    val id: String,
    val name: String,
    val inviteCode: String,
    val captainUid: String,
    val members: List<TeamMember> = emptyList(),
    val bannedUids: List<String> = emptyList(),
    val activeRouteId: String? = null,
    val activeSessionId: String? = null,
    val createdAtMs: Long = 0L,
)

@Serializable
data class LiveMemberLocation(
    val uid: String,
    val displayName: String,
    val colorHex: String,
    val lat: Double,
    val lon: Double,
    val ele: Double? = null,
    val headingDeg: Float? = null,
    val speedMps: Float? = null,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class TeamSharedRoute(
    val id: String,
    val teamId: String,
    val title: String,
    val activityType: String = "ski",
    val resortId: String? = null,
    val locationLabel: String? = null,
    val waypoints: List<RouteWaypoint> = emptyList(),
    val version: Int = 1,
    val updatedByName: String = "",
    val updatedAtMs: Long = 0L,
)

@Serializable
data class MemberTrackSummary(
    val uid: String,
    val displayName: String,
    val colorHex: String,
    val distanceM: Double,
    val verticalDropM: Double,
    val maxSpeedKmh: Double,
    val avgPaceSecPerKm: Double?,
    val pointCount: Int,
    val sourceLabel: String, // "1s High-Freq", "1s + 5s Merged", "5s Proxy"
    val gpxContent: String = "",
)

@Serializable
data class GroupRecordingSession(
    val id: String,
    val teamId: String,
    val title: String,
    val activityType: String = "ski",
    val resortId: String? = null,
    val status: String = "active", // "active" | "completed"
    val startedByUid: String = "",
    val startedAtMs: Long = 0L,
    val endedAtMs: Long? = null,
    val consentedUids: List<String> = emptyList(),
    val memberSummaries: List<MemberTrackSummary> = emptyList(),
    val mergedGpx: String = "",
    val multiReplayJson: String = "",
)

data class MergedGroupRecording(
    val sessionId: String,
    val title: String,
    val activityType: String,
    val resortId: String?,
    val startMs: Long,
    val endMs: Long,
    val summaries: List<MemberTrackSummary>,
    val mergedGpx: String,
    val multiReplayJson: String,
)

sealed interface JoinValidationResult {
    data object Allowed : JoinValidationResult
    data object AlreadyMember : JoinValidationResult
    data object Banned : JoinValidationResult
    data object TeamFull : JoinValidationResult
}

sealed interface LeaveValidationResult {
    data object Allowed : LeaveValidationResult
    data object CaptainMustTransferOrDisband : LeaveValidationResult
}

object TeamRules {
    const val MAX_MEMBERS = 20
    const val DEMO_INVITE_CODE = "DEMO26"
    private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    val MEMBER_COLORS = listOf(
        "#0284c7", // Sky blue
        "#7c3aed", // Violet
        "#e11d48", // Rose
        "#d97706", // Amber
        "#059669", // Emerald
        "#0891b2", // Cyan
        "#4f46e5", // Indigo
        "#c026d3", // Fuchsia
    )

    fun generateInviteCode(random: Random = Random.Default): String =
        buildString(6) {
            repeat(6) {
                append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)])
            }
        }

    fun normalizeInviteCode(raw: String): String {
        val trimmed = raw.trim()
        val fromLink = Regex("""join/([A-Za-z0-9]{6})""", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
        val joinMatch = Regex("""join/""", RegexOption.IGNORE_CASE).find(trimmed)
        val afterJoin = if (joinMatch != null) {
            trimmed.substring(joinMatch.range.last + 1)
                .substringBefore('?')
                .substringBefore('#')
        } else {
            trimmed
        }
        val candidate = (fromLink ?: afterJoin)
            .uppercase()
            .filter { it.isLetterOrDigit() }
        return if (candidate.length >= 6) candidate.take(6) else candidate
    }

    fun pickMemberColor(index: Int): String =
        MEMBER_COLORS[Math.floorMod(index, MEMBER_COLORS.size)]

    fun pickAvailableMemberColor(existingMembers: List<TeamMember>): String {
        val counts = existingMembers.groupingBy { it.colorHex.lowercase() }.eachCount()
        return MEMBER_COLORS.minByOrNull { counts[it.lowercase()] ?: 0 } ?: MEMBER_COLORS.first()
    }

    fun validateJoin(team: TeamInfo, uid: String): JoinValidationResult {
        if (team.members.any { it.uid == uid }) return JoinValidationResult.AlreadyMember
        if (team.bannedUids.contains(uid)) return JoinValidationResult.Banned
        if (team.members.size >= MAX_MEMBERS) return JoinValidationResult.TeamFull
        return JoinValidationResult.Allowed
    }

    fun validateLeave(team: TeamInfo, uid: String): LeaveValidationResult {
        val isCaptain = team.captainUid == uid
        val hasOthers = team.members.any { it.uid != uid }
        return if (isCaptain && hasOthers) {
            LeaveValidationResult.CaptainMustTransferOrDisband
        } else {
            LeaveValidationResult.Allowed
        }
    }

    fun buildInviteLink(code: String): String = "skiresort3d://join/${code.uppercase()}"
}
