package app.skiresort3d.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ExploreRouteParserTest {

    @Test
    fun `preserves trail-routed leg geometry and anchor names`() {
        val raw = """
            {
              "title": "Mt. Yotei Ridge",
              "waypoints": [
                {"id": "w1", "lat": 42.8200, "lon": 140.8000, "ele": 1000, "name": "Trailhead", "note": "Parking"},
                {"id": "w2", "lat": 42.8300, "lon": 140.8100, "ele": 1500, "name": "Mid Hut", "note": "Water"},
                {"id": "w3", "lat": 42.8400, "lon": 140.8200, "ele": 1898, "name": "Summit", "note": ""}
              ],
              "legs": [
                {
                  "fromId": "w1",
                  "toId": "w2",
                  "points": [
                    {"lat": 42.8200, "lon": 140.8000, "ele": 1000},
                    {"lat": 42.8250, "lon": 140.8040, "ele": 1240},
                    {"lat": 42.8300, "lon": 140.8100, "ele": 1500}
                  ]
                },
                {
                  "fromId": "w2",
                  "toId": "w3",
                  "points": [
                    {"lat": 42.8300, "lon": 140.8100, "ele": 1500},
                    {"lat": 42.8350, "lon": 140.8160, "ele": 1700},
                    {"lat": 42.8400, "lon": 140.8200, "ele": 1898}
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = parseExportedExploreRouteJson(raw)
        assertNotNull(parsed)
        val (title, wps) = parsed!!
        assertEquals("Mt. Yotei Ridge", title)
        // 3 + 3 points minus 1 deduplicated shared joint at Mid Hut = 5 points
        assertEquals(5, wps.size)
        assertEquals("Trailhead", wps[0].name)
        assertEquals("Parking", wps[0].note)
        assertEquals("", wps[1].name)
        assertEquals(42.8250, wps[1].lat, 1e-6)
        assertEquals("Mid Hut", wps[2].name)
        assertEquals("Water", wps[2].note)
        assertEquals("", wps[3].name)
        assertEquals("Summit", wps[4].name)
    }

    @Test
    fun `falls back to waypoints when legs are absent`() {
        val raw = """
            {
              "title": "",
              "waypoints": [
                {"id": "a", "lat": 36.95, "lon": 138.78, "ele": 400, "name": "Start"},
                {"id": "b", "lat": 36.96, "lon": 138.79, "ele": 900, "name": "Top"}
              ]
            }
        """.trimIndent()

        val parsed = parseExportedExploreRouteJson(raw)
        assertNotNull(parsed)
        val (title, wps) = parsed!!
        assertEquals("Hike Route", title)
        assertEquals(2, wps.size)
        assertEquals("Start", wps[0].name)
        assertEquals("Top", wps[1].name)
    }

    @Test
    fun `returns null for invalid json or fewer than two valid points`() {
        assertNull(parseExportedExploreRouteJson("not json"))
        assertNull(
            parseExportedExploreRouteJson(
                """{"title":"One","waypoints":[{"lat":36.9,"lon":138.8},{"lat":999,"lon":138.8}]}""",
            ),
        )
    }
}
