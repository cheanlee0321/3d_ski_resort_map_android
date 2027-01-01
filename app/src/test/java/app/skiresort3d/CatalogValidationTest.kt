package app.skiresort3d

import app.skiresort3d.data.model.AndroidResortCatalog
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.WebEngineView
import app.skiresort3d.ui.MainViewModel
import app.skiresort3d.ui.webview.WebAssetsPathHandler
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogValidationTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loadGeneratedCatalog(): AndroidResortCatalog {
        val candidates = listOf(
            File("src/main/assets/catalog/android_resorts_catalog.json"),
            File("app/src/main/assets/catalog/android_resorts_catalog.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Catalog JSON not found; run scripts/sync_web_assets.py first.")
        return json.decodeFromString(file.readText(Charsets.UTF_8))
    }

    @Test
    fun catalogHasValidSpecInvariants() {
        val catalog = loadGeneratedCatalog()
        assertTrue("Expected at least 67 resorts, got ${catalog.totalResorts}", catalog.totalResorts >= 67)
        assertEquals(catalog.totalResorts, catalog.resorts.size)

        val bcIds = catalog.resorts.filter { it.isBackcountry }.map { it.id }.toSet()
        assertTrue(
            "Expected core BC areas in catalog, got $bcIds",
            bcIds.containsAll(setOf("sandanyama", "asahidake", "kurodake", "hakkoda", "gassan")),
        )

        val hokkaidoResorts = catalog.resorts.filter { it.regionName == "北海道" }
        assertTrue("Expected Hokkaido resorts to be present", hokkaidoResorts.isNotEmpty())
        assertTrue(
            "Expected Hokkaido BC areas to be present",
            hokkaidoResorts.map { it.id }.containsAll(listOf("kurodake", "sandanyama", "asahidake")),
        )

        // Prefectures ordered strictly ascending north-to-south
        val orders = catalog.prefectures.map { it.order }
        assertEquals(orders.sorted(), orders)
    }

    @Test
    fun backcountrySearchMatchesAll5Areas() {
        val catalog = loadGeneratedCatalog()
        val matched = MainViewModel.buildFilteredGroups(catalog, "BC")
            .flatMap { it.resorts }
            .map { it.id }
            .toSet()
        assertTrue(
            matched.containsAll(setOf("sandanyama", "asahidake", "kurodake", "hakkoda", "gassan")),
        )
    }

    @Test
    fun webAssetUriBuilderMatchesEmbedContract() {
        val exploreUri = PackRepository.buildWebAssetUri(
            view = WebEngineView.EXPLORE,
            localeCode = "zh-TW",
        )
        assertEquals(
            "https://appassets.androidplatform.net/index.html?embed=android&view=explore&lang=zh-TW",
            exploreUri,
        )

        val resortUri = PackRepository.buildWebAssetUri(
            view = WebEngineView.RESORT,
            resortId = "niseko-united",
            from = "explore",
            localeCode = "ja",
        )
        assertEquals(
            "https://appassets.androidplatform.net/index.html?embed=android&resort=niseko-united&from=explore&lang=ja",
            resortUri,
        )
    }

    @Test
    fun mimeTypesCoverAllWebEngineAssets() {
        assertEquals("text/javascript", WebAssetsPathHandler.mimeTypeFor("assets/maplibre-gl-worker.mjs"))
        assertEquals("image/webp", WebAssetsPathHandler.mimeTypeFor("packs/niseko-united/overview.webp"))
        assertEquals("font/woff2", WebAssetsPathHandler.mimeTypeFor("fonts/sc.woff2"))
        assertEquals("application/octet-stream", WebAssetsPathHandler.mimeTypeFor("packs/niseko-united/near.bin"))
        assertEquals("text/html", WebAssetsPathHandler.mimeTypeFor("index.html"))
    }
}
