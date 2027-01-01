package app.skiresort3d

import app.skiresort3d.data.geo.ResortDemGrid
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DemElevationSamplerTest {

    private fun resolvePackNearBin(resortId: String): File? {
        val candidates = listOf(
            File("src/main/assets/web/packs/$resortId/near.bin"),
            File("app/src/main/assets/web/packs/$resortId/near.bin"),
            File("../3d_ski_resort_map_web/public/packs/$resortId/near.bin"),
            File("../../3d_ski_resort_map_web/public/packs/$resortId/near.bin"),
        )
        return candidates.firstOrNull { it.isFile }
    }

    @Test
    fun nisekoNearBinSamplesRealisticElevation() {
        val nearFile = resolvePackNearBin("niseko-united")
        assertNotNull("Expected niseko-united/near.bin in assets or sibling web repo", nearFile)

        val bytes = nearFile!!.readBytes()
        val nearGrid = ResortDemGrid.parseUint16LittleEndian(
            bytes = bytes,
            width = 513,
            height = 513,
            radiusMeters = 4096.0,
        )
        assertNotNull(nearGrid)

        val dem = ResortDemGrid(
            resortId = "niseko-united",
            originLat = 42.867,
            originLon = 140.67,
            near = nearGrid!!,
        )

        assertTrue(dem.isInsideNear(42.867, 140.67))
        val centerEle = dem.sampleElevationMeters(42.867, 140.67)
        assertNotNull(centerEle)
        assertTrue("Expected Niseko center ele in 500..1400m, got $centerEle", centerEle!! in 500.0..1400.0)

        // Tokyo must be outside Niseko DEM grid
        assertNull(dem.sampleElevationMeters(35.6812, 139.7671))
    }
}
