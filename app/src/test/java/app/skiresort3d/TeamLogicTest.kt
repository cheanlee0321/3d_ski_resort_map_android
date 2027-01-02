package app.skiresort3d

import app.skiresort3d.data.team.JoinValidationResult
import app.skiresort3d.data.team.LeaveValidationResult
import app.skiresort3d.data.team.TeamInfo
import app.skiresort3d.data.team.TeamMember
import app.skiresort3d.data.team.TeamQrHelper
import app.skiresort3d.data.team.TeamRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamLogicTest {
    @Test
    fun inviteCodeGenerationAndDeepLinkParsing() {
        val code = TeamRules.generateInviteCode()
        assertEquals(6, code.length)
        assertTrue(code.all { it.isLetterOrDigit() && it.isUpperCase() || it.isDigit() })

        assertEquals("DEMO26", TeamRules.normalizeInviteCode("skiresort3d://join/demo26"))
        assertEquals("AB34CD", TeamRules.normalizeInviteCode("  ab-34 cd  "))
        assertEquals("XYZ789", TeamRules.normalizeInviteCode("https://example.com/join/xyz789?foo=1"))

        // Regression: malformed/hyphenated/short join/ deep links must NEVER fall back to "SKIRES"
        assertEquals("AB34CD", TeamRules.normalizeInviteCode("skiresort3d://join/ab-34cd"))
        assertEquals("1234", TeamRules.normalizeInviteCode("skiresort3d://join/1234"))
        assertEquals("", TeamRules.normalizeInviteCode("skiresort3d://join/"))
        assertEquals("XY12ZW", TeamRules.normalizeInviteCode("https://example.com/JOIN/xy-12-zw?ref=1"))
        assertEquals("1234", TeamRules.normalizeInviteCode("https://example.com/JOIN/1234?ref=abcd"))
        assertEquals("ABCDEF", TeamRules.normalizeInviteCode("SKIRESORT3D://JOIN/ab_cd_ef"))
    }

    @Test
    fun joinValidationEnforcesMaxMembersAndBlacklist() {
        val base = TeamInfo(
            id = "t1",
            name = "Crew",
            inviteCode = "DEMO26",
            captainUid = "u0",
            members = listOf(TeamMember("u0", "Cap", "#0284c7", isCaptain = true)),
            bannedUids = listOf("u_bad"),
        )
        assertEquals(JoinValidationResult.AlreadyMember, TeamRules.validateJoin(base, "u0"))
        assertEquals(JoinValidationResult.Banned, TeamRules.validateJoin(base, "u_bad"))
        assertEquals(JoinValidationResult.Allowed, TeamRules.validateJoin(base, "u_ok"))

        val full = base.copy(
            members = List(TeamRules.MAX_MEMBERS) { TeamMember("m$it", "M$it", "#0284c7") },
        )
        assertEquals(JoinValidationResult.TeamFull, TeamRules.validateJoin(full, "u_new"))
    }

    @Test
    fun captainCannotLeaveWhileOtherMembersRemain() {
        val twoMembers = TeamInfo(
            id = "t1",
            name = "Crew",
            inviteCode = "DEMO26",
            captainUid = "u0",
            members = listOf(
                TeamMember("u0", "Cap", "#0284c7", isCaptain = true),
                TeamMember("u1", "Mem", "#7c3aed", isCaptain = false),
            ),
        )
        assertEquals(
            LeaveValidationResult.CaptainMustTransferOrDisband,
            TeamRules.validateLeave(twoMembers, "u0"),
        )
        assertEquals(
            LeaveValidationResult.Allowed,
            TeamRules.validateLeave(twoMembers, "u1"),
        )

        val soloCaptain = twoMembers.copy(members = listOf(twoMembers.members.first()))
        assertEquals(
            LeaveValidationResult.Allowed,
            TeamRules.validateLeave(soloCaptain, "u0"),
        )
    }

    @Test
    fun qrMatrixEncodesInviteLinkCleanly() {
        val link = TeamRules.buildInviteLink("DEMO26")
        val matrix = TeamQrHelper.encodeQrMatrix(link, 128)
        assertEquals(128 * 128, matrix.size)
        assertTrue(matrix.any { it })
        assertTrue(matrix.any { !it })
    }

    @Test
    fun pickAvailableMemberColorAvoidsColorsAlreadyInUse() {
        val existing = listOf(
            TeamMember("u0", "Cap", TeamRules.MEMBER_COLORS[0], isCaptain = true),
            TeamMember("u2", "Alex", TeamRules.MEMBER_COLORS[2], isCaptain = false),
        )
        val picked = TeamRules.pickAvailableMemberColor(existing)
        assertEquals(TeamRules.MEMBER_COLORS[1], picked)
    }
}
