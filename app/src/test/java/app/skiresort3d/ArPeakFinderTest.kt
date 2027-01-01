package app.skiresort3d

import app.skiresort3d.data.ar.ArPeak
import app.skiresort3d.data.ar.ArPeakMath
import app.skiresort3d.data.ar.ArPeakRepository
import app.skiresort3d.data.ar.ObserverPose
import app.skiresort3d.data.geo.HeightGrid
import app.skiresort3d.data.geo.ResortDemGrid
import app.skiresort3d.ui.ar.arPeakStringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ArPeakFinderTest {

    @Test
    fun `distanceAndBearing accurately points from Hakuba Happo-One to Mt Shirouma`() {
        // Hakuba Happo-One (36.700, 137.818) -> Mt. Shirouma (36.7586, 137.7586) is ~8.4 km NW (~321°)
        val (distM, azDeg) = ArPeakMath.distanceAndBearing(36.700, 137.818, 36.7586, 137.7586)
        assertTrue("Expected ~8.4 km, got $distM", distM in 7800.0..9200.0)
        assertTrue("Expected NW bearing ~315-330°, got $azDeg", azDeg in 310.0..335.0)
        assertEquals("NW", ArPeakMath.compassCardinal(azDeg))
    }

    @Test
    fun `apparentAltitudeDeg accounts for Earth curvature and atmospheric refraction`() {
        // Same elevation 50 km away -> horizon drop ~ (0.87 * 50000^2) / (2 * 6371000) ≈ 170.7 m => negative angle
        val alt50km = ArPeakMath.apparentAltitudeDeg(1500.0, 1500.0, 50_000.0)
        assertTrue("Expected negative apparent altitude at 50km due to curvature, got $alt50km", alt50km < -0.15)

        // 1000 m higher peak at 10 km -> roughly +5.67°
        val altHigh = ArPeakMath.apparentAltitudeDeg(1000.0, 2000.0, 10_000.0)
        assertTrue("Expected ~5.67°, got $altHigh", altHigh in 5.4..5.9)
    }

    @Test
    fun `parseLandmarksJson converts local pack coordinates back to WGS84 and resolves localized names`() {
        val sampleJson = """
            [
              {"source":"osm","kind":"peak","x":-5307.1,"z":-6489.7,"elevation":2932.3,"ja":"白馬岳","en":"Mt. Shirouma","zh":null},
              {"source":"osm","kind":"village","x":100.0,"z":100.0,"elevation":750.0,"ja":"白馬村","en":"Hakuba"}
            ]
        """.trimIndent()
        val parsed = ArPeakRepository.parseLandmarksJson(
            jsonText = sampleJson,
            resortId = "hakuba-happo-one",
            originLat = 36.700,
            originLon = 137.818,
        )
        assertEquals(1, parsed.size)
        val pk = parsed.first()
        assertEquals("白馬岳", pk.localizedName("ja"))
        assertEquals("Mt. Shirouma", pk.localizedName("en"))
        assertEquals(2932.3, pk.elevationM, 0.01)
        // -z means North (+lat), -x means West (-lon)
        assertTrue(pk.lat > 36.75 && pk.lat < 36.77)
        assertTrue(pk.lon > 137.75 && pk.lon < 137.77)
    }

    @Test
    fun `DEM line-of-sight detects intervening ridge occlusion and computes horizon profile`() {
        // Build a synthetic 21x21 DEM grid spanning [-2000, +2000]m around (36.7, 137.8)
        val w = 21
        val flatData = ShortArray(w * w) { 10_000.toShort() } // 1000.0 m everywhere
        // Raise an intervening ridge at z = -800 m (row = 6) to 1800.0 m (18000 dm)
        val ridgeRow = 6
        for (col in 0 until w) {
            flatData[ridgeRow * w + col] = 18_000.toShort()
        }
        val grid = ResortDemGrid(
            resortId = "synthetic",
            originLat = 36.7,
            originLon = 137.8,
            near = HeightGrid(
                data = flatData,
                width = w,
                height = w,
                minX = -2000.0,
                maxX = 2000.0,
                minZ = -2000.0,
                maxZ = 2000.0,
                scaleToMeters = 0.1,
            ),
        )

        // Observer at origin (1000m) looking North (-z) toward peak at z=-1800m:
        // Low peak at 1400m behind 1800m ridge -> occluded = true
        val (lowLat, lowLon) = ArPeakMath.worldToLatLon(36.7, 137.8, 0.0, -1800.0)
        assertTrue(
            ArPeakMath.isOccludedByDem(
                observerLat = 36.7,
                observerLon = 137.8,
                observerEleM = 1002.0,
                peakLat = lowLat,
                peakLon = lowLon,
                peakEleM = 1400.0,
                distanceM = 1800.0,
                demGrid = grid,
            ),
        )

        // Very tall peak at 3200m rises well above the 1800m ridge -> occluded = false
        assertFalse(
            ArPeakMath.isOccludedByDem(
                observerLat = 36.7,
                observerLon = 137.8,
                observerEleM = 1002.0,
                peakLat = lowLat,
                peakLon = lowLon,
                peakEleM = 3200.0,
                distanceM = 1800.0,
                demGrid = grid,
            ),
        )

        val pose = ObserverPose(
            lat = 36.7,
            lon = 137.8,
            elevationM = 1002.0,
            azimuthDeg = 0.0,
            pitchDeg = 10.0,
        )
        val profile = ArPeakMath.computeHorizonProfile(pose, grid, sampleCount = 16)
        assertEquals(16, profile.size)
        assertTrue("Ridge should elevate horizon above +20°", profile.any { it.maxAltitudeDeg > 20.0 })
    }

    @Test
    fun `projectPeaks places nearby peaks in FOV and separates overlapping labels vertically`() {
        val peaks = listOf(
            ArPeak("p1", "白馬岳", "白馬岳", "Mt. Shirouma", 36.7586, 137.7586, 2932.0),
            ArPeak("p2", "旭岳", "旭岳", "Mt. Asahi", 36.7575, 137.7540, 2867.0),
        )
        val pose = ObserverPose(
            lat = 36.700,
            lon = 137.818,
            elevationM = 1400.0,
            azimuthDeg = 320.0,
            pitchDeg = 8.0,
        )
        val projected = ArPeakMath.projectPeaks(peaks, pose, maxDistanceKm = 50.0)
        assertEquals(2, projected.size)
        assertTrue(projected[0].screenX in 0f..1f)
        assertTrue(projected[1].screenX in 0f..1f)
        // Collision resolver should separate the two closely clustered peaks vertically
        assertTrue(
            "Expected labels separated vertically",
            abs(projected[0].labelY - projected[1].labelY) >= 0.05f,
        )
    }

    @Test
    fun `offline Japan peak database and trilingual AR strings are populated`() {
        assertTrue(ArPeakRepository.JAPAN_PEAKS_OFFLINE.size >= 40)
        for (loc in listOf("zh-TW", "ja", "en")) {
            val s = arPeakStringsFor(loc)
            assertTrue(s.title.isNotBlank())
            assertTrue(s.cameraEnableBtn.isNotBlank())
            assertTrue(s.showOccludedLabel.isNotBlank())
        }
    }

    @Test
    fun `computeOpticalFovDeg computes center-cropped portrait and landscape FOV accurately`() {
        // Typical 4:3 smartphone sensor (6.4x4.8mm, f=4.5mm) on 9:20 portrait viewport (90° sensor)
        val (pHfov, pVfov) = ArPeakMath.computeOpticalFovDeg(
            sensorWidthMm = 6.4,
            sensorHeightMm = 4.8,
            focalLengthMm = 4.5,
            viewWidth = 1080,
            viewHeight = 2200,
            relativeRotationDeg = 90,
        )
        assertTrue("Portrait cropped HFOV should be ~38-40°, got $pHfov", pHfov in 35.0..44.0)
        assertTrue("Portrait VFOV should be ~70°, got $pVfov", pVfov in 66.0..75.0)
        assertTrue("Portrait VFOV should exceed HFOV", pVfov > pHfov)

        // Same sensor in landscape 20:9 viewport (0° relative rotation)
        val (lHfov, lVfov) = ArPeakMath.computeOpticalFovDeg(
            sensorWidthMm = 6.4,
            sensorHeightMm = 4.8,
            focalLengthMm = 4.5,
            viewWidth = 2200,
            viewHeight = 1080,
            relativeRotationDeg = 0,
        )
        assertTrue("Landscape HFOV should exceed VFOV", lHfov > lVfov)
        assertTrue("Landscape HFOV should be ~70°, got $lHfov", lHfov in 66.0..75.0)
    }
}
