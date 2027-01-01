package app.skiresort3d

import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.data.model.AndroidResortCatalog
import app.skiresort3d.data.model.UnitSystem
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GeoUtilsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loadCatalog(): AndroidResortCatalog {
        val candidates = listOf(
            File("src/main/assets/catalog/android_resorts_catalog.json"),
            File("app/src/main/assets/catalog/android_resorts_catalog.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Catalog JSON not found")
        return json.decodeFromString(file.readText(Charsets.UTF_8))
    }

    @Test
    fun haversineDistanceIsAccurate() {
        val same = GeoUtils.haversineDistanceKm(42.867, 140.67, 42.867, 140.67)
        assertEquals(0.0, same, 0.001)

        // Niseko United <-> Tokyo Station (~802 km)
        val nisekoToTokyo = GeoUtils.haversineDistanceKm(42.867, 140.67, 35.6812, 139.7671)
        assertTrue("Expected ~802 km, got $nisekoToTokyo", nisekoToTokyo in 795.0..810.0)
    }

    @Test
    fun japanBoundsCheckWorks() {
        assertTrue(GeoUtils.isInsideJapanBounds(42.867, 140.67)) // Niseko
        assertTrue(GeoUtils.isInsideJapanBounds(35.6812, 139.7671)) // Tokyo
        assertFalse(GeoUtils.isInsideJapanBounds(25.033, 121.565)) // Taipei
        assertFalse(GeoUtils.isInsideJapanBounds(51.507, -0.127)) // London
    }

    @Test
    fun findNearestResortsReturnsSortedTop3() {
        val catalog = loadCatalog()
        val atNiseko = GeoUtils.findNearestResorts(42.867, 140.67, catalog.resorts, limit = 3)
        assertEquals(3, atNiseko.size)
        assertEquals("niseko-united", atNiseko.first().resort.id)
        assertTrue(atNiseko.first().distanceKm < 0.1)
        assertTrue(atNiseko[0].distanceKm <= atNiseko[1].distanceKm)
        assertTrue(atNiseko[1].distanceKm <= atNiseko[2].distanceKm)

        val atTokyo = GeoUtils.findNearestResorts(35.6812, 139.7671, catalog.resorts, limit = 3)
        assertEquals(3, atTokyo.size)
        assertTrue("Tokyo should be > 5 km from nearest resort", atTokyo.first().distanceKm > 5.0)
    }

    @Test
    fun distanceFormattingSupportsMetricAndImperial() {
        assertEquals("450 m", GeoUtils.formatDistance(0.45, UnitSystem.METRIC))
        assertEquals("3.2 km", GeoUtils.formatDistance(3.24, UnitSystem.METRIC))
        assertEquals("142 km", GeoUtils.formatDistance(142.3, UnitSystem.METRIC))

        assertEquals("328 ft", GeoUtils.formatDistance(0.1, UnitSystem.IMPERIAL))
        assertEquals("6.2 mi", GeoUtils.formatDistance(10.0, UnitSystem.IMPERIAL))
        assertEquals("124 mi", GeoUtils.formatDistance(200.0, UnitSystem.IMPERIAL))
    }
}
