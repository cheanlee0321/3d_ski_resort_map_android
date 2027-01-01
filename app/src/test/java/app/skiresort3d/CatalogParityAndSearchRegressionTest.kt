package app.skiresort3d

import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.data.model.AndroidResortCatalog
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.WebEngineView
import app.skiresort3d.ui.MainViewModel
import app.skiresort3d.ui.webview.WebAssetsPathHandler
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogParityAndSearchRegressionTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loadCatalog(): AndroidResortCatalog {
        val candidates = listOf(
            File("src/main/assets/catalog/android_resorts_catalog.json"),
            File("app/src/main/assets/catalog/android_resorts_catalog.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("android_resorts_catalog.json not found")
        return json.decodeFromString(file.readText(Charsets.UTF_8))
    }

    @Test
    fun androidCatalogMatchesWebCatalogAndHasNoLegacyOrphans() {
        val androidCatalog = loadCatalog()
        assertEquals(81, androidCatalog.totalResorts)
        assertEquals(81, androidCatalog.resorts.size)
        assertEquals(17, androidCatalog.prefectures.size)

        val androidIds = androidCatalog.resorts.map { it.id }.toSet()
        assertEquals(81, androidIds.size)
        assertTrue(androidIds.contains("yuzawa-snow-link"))
        assertTrue(androidIds.none { it in setOf("akakura", "ishiuchi-maruyama") })

        for (r in androidCatalog.resorts) {
            assertTrue("${r.id} lat out of Japan range: ${r.lat}", r.lat in 24.0..46.0)
            assertTrue("${r.id} lon out of Japan range: ${r.lon}", r.lon in 122.0..149.0)
        }

        // Cross-repo parity check when sibling web repo is present
        val webCatalogCandidates = listOf(
            File("../../3d_ski_resort_map_web/src/data/resortsCatalog.json"),
            File("../3d_ski_resort_map_web/src/data/resortsCatalog.json"),
        )
        val webCatalogFile = webCatalogCandidates.firstOrNull { it.isFile }
        if (webCatalogFile != null) {
            val webRoot = json.parseToJsonElement(webCatalogFile.readText(Charsets.UTF_8)).jsonObject
            val webIds = webRoot["resorts"]!!.jsonArray
                .map { it.jsonObject["id"]!!.jsonPrimitive.content }
                .toSet()
            assertEquals("Android and Web resort ID sets must match", webIds, androidIds)

            val webLocFile = File(webCatalogFile.parentFile, "resortLocations.json")
            if (webLocFile.isFile) {
                val webLocKeys = json.parseToJsonElement(webLocFile.readText(Charsets.UTF_8)).jsonObject.keys
                assertEquals("resortLocations.json must match catalog IDs", webIds, webLocKeys)
            }
        }
    }

    @Test
    fun searchFiltersByMultiLangNameIdPrefectureAreaGroupAndBc() {
        val catalog = loadCatalog()

        val all = MainViewModel.buildFilteredGroups(catalog, "")
        assertEquals(16, all.size)
        assertEquals(81, all.sumOf { it.resorts.size })

        assertTrue(MainViewModel.buildFilteredGroups(catalog, "二世谷").flatMap { it.resorts }.any { it.id == "niseko-united" })
        assertTrue(MainViewModel.buildFilteredGroups(catalog, "ニセコ").flatMap { it.resorts }.any { it.id == "niseko-united" })
        assertTrue(MainViewModel.buildFilteredGroups(catalog, "  hakuba  ").flatMap { it.resorts }.size >= 4)
        assertTrue(MainViewModel.buildFilteredGroups(catalog, "yuzawa-snow-link").flatMap { it.resorts }.any { it.id == "yuzawa-snow-link" })
        assertTrue(MainViewModel.buildFilteredGroups(catalog, "長野").isNotEmpty())
        assertTrue(MainViewModel.buildFilteredGroups(catalog, "Nagano").isNotEmpty())
        assertTrue(MainViewModel.buildFilteredGroups(catalog, "東北").isNotEmpty())
        assertTrue(MainViewModel.buildFilteredGroups(catalog, "Tohoku").isNotEmpty())

        val bcExpected = catalog.resorts.filter { it.isBackcountry }.map { it.id }.toSet()
        assertEquals(22, bcExpected.size)
        for (bcQuery in listOf("BC", "野雪", "backcountry")) {
            val matched = MainViewModel.buildFilteredGroups(catalog, bcQuery).flatMap { it.resorts }.map { it.id }.toSet()
            assertTrue("Query '$bcQuery' must match all 22 BC areas", matched.containsAll(bcExpected))
        }

        assertTrue(MainViewModel.buildFilteredGroups(catalog, "ZZZZ_NO_MATCH").isEmpty())
    }

    @Test
    fun demElevationSamplerFindsContainingResort() {
        val catalog = loadCatalog()
        val niseko = DemElevationSampler.findContainingResort(42.867, 140.67, catalog.resorts)
        assertNotNull(niseko)
        assertEquals("niseko-united", niseko!!.id)
        assertNull(DemElevationSampler.findContainingResort(35.6812, 139.7671, catalog.resorts))
    }

    @Test
    fun webAssetUriBuilderEncodesParamsAndHandlesOptionalFrom() {
        assertEquals(
            "https://appassets.androidplatform.net/index.html?embed=android&view=explore&lang=en",
            PackRepository.buildWebAssetUri(WebEngineView.EXPLORE, localeCode = "en"),
        )
        assertEquals(
            "https://appassets.androidplatform.net/index.html?embed=android&resort=niseko-united&lang=ja",
            PackRepository.buildWebAssetUri(WebEngineView.RESORT, resortId = "niseko-united", localeCode = "ja"),
        )
        assertEquals(
            "https://appassets.androidplatform.net/index.html?embed=android&resort=niseko-united&from=explore&lang=zh-TW",
            PackRepository.buildWebAssetUri(WebEngineView.RESORT, resortId = "niseko-united", from = "explore", localeCode = "zh-TW"),
        )
    }

    @Test
    fun mimeTypeForCoversAllWebAndBinaryAssetExtensions() {
        assertEquals("text/html", WebAssetsPathHandler.mimeTypeFor("index.html"))
        assertEquals("text/javascript", WebAssetsPathHandler.mimeTypeFor("assets/app.js"))
        assertEquals("text/javascript", WebAssetsPathHandler.mimeTypeFor("assets/worker.mjs"))
        assertEquals("text/css", WebAssetsPathHandler.mimeTypeFor("assets/main.css"))
        assertEquals("application/json", WebAssetsPathHandler.mimeTypeFor("manifest.json"))
        assertEquals("application/json", WebAssetsPathHandler.mimeTypeFor("pistes.geojson"))
        assertEquals("image/webp", WebAssetsPathHandler.mimeTypeFor("overview.webp"))
        assertEquals("image/png", WebAssetsPathHandler.mimeTypeFor("icon.png"))
        assertEquals("image/svg+xml", WebAssetsPathHandler.mimeTypeFor("pin.svg"))
        assertEquals("font/woff2", WebAssetsPathHandler.mimeTypeFor("font.woff2"))
        assertEquals("application/wasm", WebAssetsPathHandler.mimeTypeFor("decoder.wasm"))
        assertEquals("application/octet-stream", WebAssetsPathHandler.mimeTypeFor("near.bin"))
        assertEquals("application/xml", WebAssetsPathHandler.mimeTypeFor("route.gpx"))
        assertEquals("application/xml", WebAssetsPathHandler.mimeTypeFor("data.xml"))
        assertEquals("application/octet-stream", WebAssetsPathHandler.mimeTypeFor("mystery.xyz"))
    }
}
