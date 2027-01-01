package app.skiresort3d

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FirebaseSecurityRulesRegressionTest {

    private fun resolveFirebaseFile(name: String): File {
        val candidates = listOf(
            File("../firebase/$name"),
            File("firebase/$name"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("firebase/$name not found from ${File(".").absolutePath}")
    }

    @Test
    fun realtimeDatabaseRulesEnforceAuthAndUidScopedWrites() {
        val text = resolveFirebaseFile("database.rules.json").readText(Charsets.UTF_8)
        val root = JSONObject(text)
        val locations = root.getJSONObject("rules")
            .getJSONObject("teams")
            .getJSONObject("\$teamId")
            .getJSONObject("locations")

        assertEquals("auth != null", locations.getString(".read"))
        val uidNode = locations.getJSONObject("\$uid")
        assertTrue(uidNode.getString(".write").contains("auth.uid == \$uid"))
        val validate = uidNode.getString(".validate")
        assertTrue(validate.contains("lat"))
        assertTrue(validate.contains("lon"))
        assertTrue(validate.contains("updatedAtMs"))
        assertTrue(validate.contains("-90"))
        assertTrue(validate.contains("90"))
        assertTrue(validate.contains("-180"))
        assertTrue(validate.contains("180"))
    }

    @Test
    fun watchSessionsAllowTokenReadDenyRootListAndEnforceOwnerWrite() {
        val text = resolveFirebaseFile("database.rules.json").readText(Charsets.UTF_8)
        val root = JSONObject(text)
        val watchSessions = root.getJSONObject("rules").getJSONObject("watchSessions")
        assertEquals(false, watchSessions.getBoolean(".read"))

        val tokenNode = watchSessions.getJSONObject("\$token")
        assertEquals(true, tokenNode.getBoolean(".read"))
        val writeRule = tokenNode.getString(".write")
        assertTrue(writeRule.contains("auth != null"))
        assertTrue(writeRule.contains("ownerUid"))
        assertTrue(writeRule.contains("auth.uid"))

        val validateRule = tokenNode.getString(".validate")
        assertTrue(validateRule.contains("ownerUid"))
        assertTrue(validateRule.contains("skierName"))
        assertTrue(validateRule.contains("status"))
        assertTrue(validateRule.contains("startedAtMs"))
    }

    @Test
    fun firestoreRulesEnforceMemberCapBlacklistCaptainAndConsentGuards() {
        val rules = resolveFirebaseFile("firestore.rules").readText(Charsets.UTF_8)
        assertTrue(rules.contains("memberUids.size() <= 20"))
        assertTrue(rules.contains("request.resource.data.captainUid in request.resource.data.memberUids"))
        assertTrue(rules.contains("request.resource.data.memberUids.hasAll(resource.data.memberUids)"))
        assertTrue(rules.contains("resource.data.memberUids.hasAll(request.resource.data.memberUids)"))
        assertTrue(rules.contains("bannedUids"))
        assertTrue(rules.contains("match /routes/{routeId}"))
        assertTrue(rules.contains("allow write: if isCaptain(teamId);"))
        assertTrue(rules.contains("match /sessions/{sessionId}"))
        assertTrue(rules.contains("hasOnly(['consentedUids'])"))
        assertTrue(rules.contains("request.resource.data.consentedUids == resource.data.consentedUids"))
        assertTrue(rules.contains("match /inviteCodes/{code}"))
        assertTrue(rules.contains("captainUid == request.auth.uid"))
    }

    @Test
    fun storageRulesEnforceFileNamesAnd15MbSizeLimit() {
        val rules = resolveFirebaseFile("storage.rules").readText(Charsets.UTF_8)
        assertTrue(rules.contains("15 * 1024 * 1024"))
        assertTrue(rules.contains("request.auth.uid + '.gpx'"))
        assertTrue(rules.contains("'merged.gpx'"))
        assertTrue(rules.contains("'multi_replay.json'"))
    }
}
