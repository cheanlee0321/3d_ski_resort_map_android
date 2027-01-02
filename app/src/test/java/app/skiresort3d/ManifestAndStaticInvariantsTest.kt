package app.skiresort3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Structural, manifest, concurrency, lifecycle, and anti-regression invariant tests
 * covering bug classes from commit 2573f7f that pure math unit tests cannot observe.
 */
class ManifestAndStaticInvariantsTest {

    private fun resolveAppMainDir(): File {
        val candidates = listOf(
            File("src/main"),
            File("app/src/main"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("app/src/main not found from ${File(".").absolutePath}")
    }

    private fun readSource(relativePath: String): String {
        val f = File(resolveAppMainDir(), "java/app/skiresort3d/$relativePath")
        assertTrue("Expected source file to exist: ${f.path}", f.isFile)
        return f.readText(Charsets.UTF_8)
    }

    @Test
    fun androidManifestEnforcesBleNeverForLocationCleartextOffAndNonExportedComponents() {
        val manifestFile = File(resolveAppMainDir(), "AndroidManifest.xml")
        assertTrue(manifestFile.isFile)

        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = dbf.newDocumentBuilder().parse(manifestFile)
        val androidNs = "http://schemas.android.com/apk/res/android"

        // 1. BLUETOOTH_SCAN must declare neverForLocation
        val permissions = doc.getElementsByTagName("uses-permission")
        var foundBleScan = false
        for (i in 0 until permissions.length) {
            val el = permissions.item(i) as Element
            if (el.getAttributeNS(androidNs, "name") == "android.permission.BLUETOOTH_SCAN") {
                foundBleScan = true
                assertEquals(
                    "BLUETOOTH_SCAN must include android:usesPermissionFlags=\"neverForLocation\"",
                    "neverForLocation",
                    el.getAttributeNS(androidNs, "usesPermissionFlags"),
                )
            }
        }
        assertTrue("BLUETOOTH_SCAN permission missing from AndroidManifest.xml", foundBleScan)

        // 2. Application must disable cleartext traffic
        val appEl = doc.getElementsByTagName("application").item(0) as Element
        assertEquals("false", appEl.getAttributeNS(androidNs, "usesCleartextTraffic"))

        // 3. Every service, receiver, and provider must explicitly set exported="false"
        for (tag in listOf("service", "receiver", "provider")) {
            val nodes = doc.getElementsByTagName(tag)
            assertTrue("Expected at least one <$tag>", nodes.length > 0)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as Element
                val name = el.getAttributeNS(androidNs, "name")
                assertEquals(
                    "<$tag android:name=\"$name\"> must be android:exported=\"false\"",
                    "false",
                    el.getAttributeNS(androidNs, "exported"),
                )
            }
        }

        // 4. Foreground service types
        val services = doc.getElementsByTagName("service")
        val serviceTypes = mutableMapOf<String, String>()
        for (i in 0 until services.length) {
            val el = services.item(i) as Element
            serviceTypes[el.getAttributeNS(androidNs, "name")] =
                el.getAttributeNS(androidNs, "foregroundServiceType")
        }
        assertTrue(serviceTypes[".service.BleSafetyRopeService"].orEmpty().contains("connectedDevice"))
        assertTrue(serviceTypes[".service.TrackRecordingService"].orEmpty().contains("location"))
        assertTrue(serviceTypes[".service.TeamLocationService"].orEmpty().contains("location"))

        // 5. FileProvider grants URI permissions
        val providers = doc.getElementsByTagName("provider")
        var foundFileProvider = false
        for (i in 0 until providers.length) {
            val el = providers.item(i) as Element
            if (el.getAttributeNS(androidNs, "name") == "androidx.core.content.FileProvider") {
                foundFileProvider = true
                assertEquals("true", el.getAttributeNS(androidNs, "grantUriPermissions"))
            }
        }
        assertTrue("FileProvider missing from AndroidManifest.xml", foundFileProvider)
    }

    @Test
    fun firebaseTeamBackendNeverSwallowsCancellationOnAwaitAndBoundsRtdbCalls() {
        val src = readSource("data/team/FirebaseTeamBackend.kt")

        // 1. Raw `runCatching { ... .await() }` blocks swallow CancellationException; must use runCatchingCancellable
        val rawRunCatchingPattern = Regex("""\brunCatching\s*\{""")
        val lines = src.lines()
        val badAwaitLines = mutableListOf<Int>()
        for ((idx, line) in lines.withIndex()) {
            if (!rawRunCatchingPattern.containsMatchIn(line)) continue
            // Inspect up to the matching closing brace within a 25-line window
            var depth = 0
            var sawAwait = false
            for (j in idx until minOf(lines.size, idx + 25)) {
                val l = lines[j]
                depth += l.count { it == '{' } - l.count { it == '}' }
                if (l.contains(".await()")) sawAwait = true
                if (depth <= 0 && j >= idx) break
            }
            if (sawAwait) badAwaitLines.add(idx + 1)
        }
        assertEquals(
            "FirebaseTeamBackend.kt must use runCatchingCancellable instead of raw runCatching around .await() at lines: $badAwaitLines",
            emptyList<Int>(),
            badAwaitLines,
        )

        // 2. Every rtdb.getReference(...).*.await() must be bounded by withTimeout/withTimeoutOrNull
        val unguardedRtdbLines = mutableListOf<Int>()
        for ((idx, line) in lines.withIndex()) {
            if (line.contains("rtdb.getReference") && line.contains(".await()")) {
                val contextWindow = lines.subList(maxOf(0, idx - 4), idx + 1).joinToString("\n")
                if (!contextWindow.contains("withTimeout")) {
                    unguardedRtdbLines.add(idx + 1)
                }
            }
        }
        assertEquals(
            "FirebaseTeamBackend.kt has unbounded RTDB .await() calls (offline deadlock risk) at lines: $unguardedRtdbLines",
            emptyList<Int>(),
            unguardedRtdbLines,
        )
    }

    @Test
    fun watchSessionRepositoryAndReminderReceiverGuardOfflineTimeoutsAndNotifications() {
        val repoSrc = readSource("data/safety/WatchSessionRepository.kt")
        assertTrue("WatchSessionRepository must coalesce concurrent publishes via publishInFlight", repoSrc.contains("publishInFlight"))
        assertTrue("WatchSessionRepository must queue pendingOfflineLocation on timeout", repoSrc.contains("pendingOfflineLocation"))
        assertTrue("WatchSessionRepository must bound RTDB awaits with withTimeout", repoSrc.contains("withTimeout("))
        assertTrue("WatchSessionRepository must bound RTDB cleanup with withTimeoutOrNull", repoSrc.contains("withTimeoutOrNull("))
        val nonCommentRepoLines = repoSrc.lines().filterNot {
            val t = it.trim()
            t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")
        }.joinToString("\n")
        assertFalse(
            "WatchSessionRepository must NEVER call onDisconnect().removeValue() (kills watch pin in ski dead zones!)",
            nonCommentRepoLines.contains("onDisconnect().removeValue()"),
        )

        val receiverSrc = readSource("service/WatchReminderReceiver.kt")
        assertTrue(
            "WatchReminderReceiver must only dismiss notification when action succeeded",
            receiverSrc.contains("res?.isSuccess == true"),
        )
    }

    @Test
    fun bleSafetyRopeAndTeamLocationServicesPreventGattLeaksAndStopDeadlocks() {
        val bleSrc = readSource("service/BleSafetyRopeService.kt")
        assertTrue("BleSafetyRopeService must use BluetoothDevice.TRANSPORT_LE", bleSrc.contains("BluetoothDevice.TRANSPORT_LE"))
        val closeGattCalls = Regex("""closeAllActiveGatts\s*\(""").findAll(bleSrc).count()
        assertTrue(
            "BleSafetyRopeService must call closeAllActiveGatts() in both stopRopeAndSelf() and onDestroy()",
            closeGattCalls >= 3, // definition + stopRopeAndSelf + onDestroy
        )

        val locSrc = readSource("service/TeamLocationService.kt")
        assertTrue("TeamLocationService must cancel-and-replace publishJob", locSrc.contains("publishJob?.cancel()"))
        assertTrue("TeamLocationService must bound stop cleanup with withTimeoutOrNull", locSrc.contains("withTimeoutOrNull("))
        assertTrue(
            "TeamLocationService must gate publishes with TeamLocationPublishPolicy.shouldPublish",
            locSrc.contains("TeamLocationPublishPolicy.shouldPublish"),
        )
        assertTrue(
            "TeamLocationService must default interval to TeamLocationPublishPolicy.DEFAULT_INTERVAL_SEC",
            locSrc.contains("TeamLocationPublishPolicy.DEFAULT_INTERVAL_SEC"),
        )

        val fbSrc = readSource("data/team/FirebaseTeamBackend.kt")
        assertTrue(
            "FirebaseTeamBackend must implement setForegroundActive to manage background listener lifecycle",
            fbSrc.contains("override fun setForegroundActive("),
        )
        assertTrue(
            "FirebaseTeamBackend must detach RTDB locationsListener via detachLocationsListenerLocked",
            fbSrc.contains("detachLocationsListenerLocked("),
        )

        val actSrc = readSource("MainActivity.kt")
        assertTrue(
            "MainActivity onStart must notify teamViewModel.onAppForegroundChanged(true)",
            actSrc.contains("teamViewModel.onAppForegroundChanged(true)"),
        )
        assertTrue(
            "MainActivity onStop must notify teamViewModel.onAppForegroundChanged(false)",
            actSrc.contains("teamViewModel.onAppForegroundChanged(false)"),
        )
    }

    @Test
    fun webViewArCameraAndViewModelsMaintainLifecycleAndConcurrencyGuards() {
        val webViewSrc = readSource("ui/webview/SkiResortWebView.kt")
        assertTrue("PooledSkiResortWebView must forward ON_PAUSE to webView.onPause()", webViewSrc.contains("webView.onPause()"))
        assertTrue("PooledSkiResortWebView must forward ON_RESUME to webView.onResume()", webViewSrc.contains("webView.onResume()"))

        val poolSrc = readSource("ui/webview/WebViewPool.kt")
        val clearPlanIdx = poolSrc.indexOf("fun clearSkiPlan(")
        assertTrue(clearPlanIdx >= 0)
        assertTrue(
            "WebViewPool.clearSkiPlan must use evalBridgeRetry so commands aren't dropped before bridge ready",
            poolSrc.substring(clearPlanIdx, minOf(poolSrc.length, clearPlanIdx + 500)).contains("evalBridgeRetry"),
        )
        // Relive save/delete/load must all be synchronous via runBlocking so save(); load(); is consistent
        for (prop in listOf("onSaveReliveProject =", "onDeleteReliveProject =", "onLoadReliveProjects =")) {
            val idx = poolSrc.indexOf(prop)
            assertTrue("Missing $prop in WebViewPool.kt", idx >= 0)
            val body = poolSrc.substring(idx, minOf(poolSrc.length, idx + 450))
            assertTrue("$prop must use runBlocking(Dispatchers.IO) for sync bridge parity", body.contains("runBlocking"))
        }

        val arSrc = readSource("ui/ar/ArPeakFinderScreen.kt")
        assertTrue("ArPeakFinderScreen must observe Lifecycle.Event.ON_PAUSE", arSrc.contains("Lifecycle.Event.ON_PAUSE"))
        assertTrue("ArPeakFinderScreen must track camera open/close generation via AtomicLong", arSrc.contains("AtomicLong"))

        val mainVmSrc = readSource("ui/MainViewModel.kt")
        assertTrue("MainViewModel must guard app update callbacks with appUpdateDownloadSeq", mainVmSrc.contains("appUpdateDownloadSeq"))
        assertFalse(
            "MainViewModel must NOT wipe catalogFlow to null via loadCatalog(...).getOrNull()",
            Regex("""catalogFlow\.value\s*=\s*runCatching\s*\{\s*packRepository\.loadCatalog""").containsMatchIn(mainVmSrc),
        )

        val navVmSrc = readSource("ui/navigation/NavigationViewModel.kt")
        assertTrue("NavigationViewModel.importGpxIntoDraft must guard against stale draft after IO", navVmSrc.contains("expectedResortId"))

        val recVmSrc = readSource("ui/records/RecordsViewModel.kt")
        assertTrue("RecordsViewModel must cancel overlapping switchActivityType jobs", recVmSrc.contains("switchTypeJob?.cancel()"))

        val planPanelSrc = readSource("ui/viewer/SkiPlanPanel.kt")
        assertFalse(
            "SkiPlanPanel LazyColumn must use composite index key, not bare wp.id",
            planPanelSrc.contains("key = { _, wp -> wp.id }"),
        )

        val ropeCardSrc = readSource("ui/team/BleSafetyRopeCard.kt")
        val cjkRegex = Regex("[\u4E00-\u9FFF\u3040-\u30FF]")
        assertFalse(
            "BleSafetyRopeCard.kt must not contain hardcoded CJK UI literals",
            Regex("""Text\s*\(\s*"[^"]*[\u4E00-\u9FFF\u3040-\u30FF]""").containsMatchIn(ropeCardSrc),
        )
        assertTrue("BleSafetyRopeCard must cap invite slot at < 15", ropeCardSrc.contains("nextInviteSlot < 15"))
    }
}
