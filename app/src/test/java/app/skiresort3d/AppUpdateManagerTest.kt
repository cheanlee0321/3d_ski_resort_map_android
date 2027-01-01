package app.skiresort3d

import app.skiresort3d.data.repository.AppUpdateManager
import app.skiresort3d.data.repository.RemoteAppVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun parseVersionJson_parsesValidPayloadAndIgnoresUnknownKeys() {
        val raw = """
            {
              "schemaVersion": 1,
              "tag": "v1.0.7",
              "versionCode": 12,
              "versionName": "1.0.7",
              "apkUrl": "https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/download/v1.0.7/app-release.apk",
              "sizeBytes": 56400000,
              "sha256": "abcdef0123456789",
              "releaseNotes": "Bug fixes and performance improvements",
              "extraFutureField": true
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseVersionJson(raw)
        assertEquals(1, parsed.schemaVersion)
        assertEquals("v1.0.7", parsed.tag)
        assertEquals(12, parsed.versionCode)
        assertEquals("1.0.7", parsed.versionName)
        assertEquals(56_400_000L, parsed.sizeBytes)
        assertEquals("abcdef0123456789", parsed.sha256)
        assertEquals("Bug fixes and performance improvements", parsed.releaseNotes)
    }

    @Test
    fun isUpdateAvailable_comparesVersionCodeStrictly() {
        val remote = RemoteAppVersion(versionCode = 12, versionName = "1.0.7")
        assertTrue(AppUpdateManager.isUpdateAvailable(remote, currentVersionCode = 11))
        assertFalse(AppUpdateManager.isUpdateAvailable(remote, currentVersionCode = 12))
        assertFalse(AppUpdateManager.isUpdateAvailable(remote, currentVersionCode = 13))
    }

    @Test
    fun resolveApkUrl_acceptsTrustedUrlAndFallsBackWhenBlank() {
        val trustedUrl =
            "https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/download/v1.0.7/app-release.apk"
        val withUrl = RemoteAppVersion(versionCode = 12, versionName = "1.0.7", apkUrl = trustedUrl)
        assertTrue(AppUpdateManager.isTrustedApkUrl(trustedUrl))
        assertEquals(trustedUrl, AppUpdateManager.resolveApkUrl(withUrl))

        val blankUrl = RemoteAppVersion(versionCode = 12, versionName = "1.0.7", apkUrl = "   ")
        assertEquals(AppUpdateManager.LATEST_APK_URL, AppUpdateManager.resolveApkUrl(blankUrl))
    }

    @Test(expected = IllegalArgumentException::class)
    fun resolveApkUrl_rejectsUntrustedExternalUrl() {
        val evil = RemoteAppVersion(
            versionCode = 12,
            versionName = "1.0.7",
            apkUrl = "https://example.com/evil.apk",
        )
        assertFalse(AppUpdateManager.isTrustedApkUrl(evil.apkUrl))
        AppUpdateManager.resolveApkUrl(evil)
    }

    @Test
    fun verifySha256_matchesCaseInsensitivelyAndAllowsBlankExpected() {
        assertTrue(AppUpdateManager.verifySha256("abcdef1234", "ABCDEF1234"))
        assertTrue(AppUpdateManager.verifySha256("abcdef1234", "  abcdef1234  "))
        assertFalse(AppUpdateManager.verifySha256("abcdef1234", "0000000000"))
        assertTrue(AppUpdateManager.verifySha256("abcdef1234", ""))
        assertTrue(AppUpdateManager.verifySha256("abcdef1234", "   "))
    }
}
