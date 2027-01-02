package app.skiresort3d

import app.skiresort3d.data.db.RouteDao
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.io.GpxSerializer
import app.skiresort3d.data.io.RouteGpxSerializer
import app.skiresort3d.data.io.TrackFileImporter
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.navigation.NavigationEngine
import app.skiresort3d.data.repository.PackDownloadManager
import app.skiresort3d.data.repository.RemotePacksManifest
import app.skiresort3d.data.repository.RouteRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

private class FakeRouteDao : RouteDao {
    private val items = MutableStateFlow<List<RouteEntity>>(emptyList())

    override fun observeAllRoutes(): Flow<List<RouteEntity>> =
        items.map { list -> list.sortedByDescending { it.updatedAtMs } }

    override suspend fun getAllRoutes(): List<RouteEntity> =
        items.value.sortedByDescending { it.updatedAtMs }

    override fun observeRoutesForResort(resortId: String): Flow<List<RouteEntity>> =
        items.map { list -> list.filter { it.resortId == resortId }.sortedByDescending { it.updatedAtMs } }

    override suspend fun getRoute(routeId: String): RouteEntity? =
        items.value.firstOrNull { it.id == routeId }

    override suspend fun upsertRoute(route: RouteEntity) {
        items.value = items.value.filterNot { it.id == route.id } + route
    }

    override suspend fun updateRouteMeta(
        routeId: String,
        title: String,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        notes: String?,
        updatedAtMs: Long,
    ) {
        items.value = items.value.map {
            if (it.id == routeId) {
                it.copy(
                    title = title,
                    category = category,
                    resortId = resortId,
                    regionName = regionName,
                    locationLabel = locationLabel,
                    notes = notes,
                    updatedAtMs = updatedAtMs,
                )
            } else {
                it
            }
        }
    }

    override suspend fun setRouteStarred(routeId: String, isStarred: Boolean) {
        items.value = items.value.map { if (it.id == routeId) it.copy(isStarred = isStarred) else it }
    }

    override suspend fun batchUpdateRoutesOrganization(
        routeIds: List<String>,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
    ) {
        val idSet = routeIds.toSet()
        items.value = items.value.map {
            if (it.id in idSet) {
                it.copy(
                    category = category,
                    resortId = resortId,
                    regionName = regionName,
                    locationLabel = locationLabel,
                )
            } else {
                it
            }
        }
    }

    override suspend fun deleteRoute(routeId: String) {
        items.value = items.value.filterNot { it.id == routeId }
    }

    override suspend fun deleteRoutes(routeIds: List<String>) {
        val idSet = routeIds.toSet()
        items.value = items.value.filterNot { it.id in idSet }
    }
}

class PackAndRouteRegressionTest {

    @Test
    fun packResortIdValidationAndManifestDeserializationWork() {
        assertTrue(PackDownloadManager.isValidResortId("niseko-united"))
        assertTrue(PackDownloadManager.isValidResortId("hakuba_47"))
        assertTrue(PackDownloadManager.isValidResortId("a1"))

        for (invalid in listOf("", "..", "../x", "a/b", "Upper", "-lead", "with space")) {
            assertFalse("Expected invalid resortId: '$invalid'", PackDownloadManager.isValidResortId(invalid))
        }

        val json = Json { ignoreUnknownKeys = true }
        val manifest = json.decodeFromString<RemotePacksManifest>(
            """
            {
              "schemaVersion": 1,
              "tag": "maps-v1",
              "baseUrl": "https://example.com/packs/",
              "totalPacks": 1,
              "extraField": true,
              "packs": {
                "niseko-united": { "file": "niseko-united.zip", "sizeBytes": 12345 }
              }
            }
            """.trimIndent(),
        )
        assertEquals("maps-v1", manifest.tag)
        assertEquals(12345L, manifest.packs["niseko-united"]?.sizeBytes)
        assertEquals("", manifest.packs["niseko-united"]?.sha256)
    }

    @Test
    fun routeRepositoryComputesMetricsPreservesCreatedAtImportsAndDeletes() = runTest {
        val dao = FakeRouteDao()
        val repo = RouteRepository(dao)
        val wps = listOf(
            RouteWaypoint("1", 42.867, 140.670, 1200.0, "Top"),
            RouteWaypoint("2", 42.864, 140.673, 900.0, "Base"),
        )

        val saved = repo.saveRoute(
            id = "r1",
            title = "   ",
            activityType = "ski",
            resortId = "niseko-united",
            locationLabel = "Niseko",
            waypoints = wps,
            existingCreatedAtMs = 1_000L,
        )
        assertEquals("Ski Plan", saved.title)
        assertEquals(1_000L, saved.createdAtMs)
        assertTrue(saved.totalDistanceM > 400.0)
        assertEquals(300.0, saved.totalDescentM, 0.5)

        val hikeBlank = repo.saveRoute(
            id = "r2",
            title = "",
            activityType = "hike",
            resortId = null,
            locationLabel = null,
            waypoints = wps,
        )
        assertEquals("Hike Route", hikeBlank.title)
        assertEquals(wps, repo.decodeWaypoints(saved))
        assertTrue(repo.decodeWaypoints(saved.copy(waypointsJson = "{bad")).isEmpty())

        val niseko = ResortItem(
            id = "niseko-united",
            nameZh = "二世谷聯合雪場",
            nameJa = "ニセコユナイテッド",
            nameEn = "Niseko United",
            regionName = "北海道",
            imagePath = "",
            routeCount = 4,
            packUrl = "",
            packBundled = true,
            lat = 42.867,
            lon = 140.670,
            botEle = 260.0,
            midEle = 750.0,
            topEle = 1200.0,
        )
        assertNull(repo.importWaypointsAsRoute("Empty", null, emptyList(), listOf(niseko)))

        val importedSki = repo.importWaypointsAsRoute("In Resort", null, wps, listOf(niseko))
        assertNotNull(importedSki)
        assertEquals("ski", importedSki!!.activityType)
        assertEquals("niseko-united", importedSki.resortId)

        val tokyoWps = listOf(RouteWaypoint("t1", 35.68, 139.77, 100.0, "Start"))
        val importedHike = repo.importWaypointsAsRoute("Tokyo Walk", null, tokyoWps, listOf(niseko))
        assertEquals("hike", importedHike!!.activityType)
        assertNull(importedHike.resortId)

        val hinted = repo.importWaypointsAsRoute("Hinted", "hike", wps, listOf(niseko))
        assertEquals("hike", hinted!!.activityType)

        repo.deleteRoute("r1")
        assertFalse(repo.observeAllRoutes().first().any { it.id == "r1" })
    }

    @Test
    fun navigationEngineEdgeCasesHandleEmptyLiveSpeedAndPolylineProjection() {
        val emptyRoute = RouteEntity("r0", "Empty", "ski", null, null, "[]", 0.0, 0.0, 0.0, 0L, 0L, 0L)
        assertFalse(NavigationEngine.start(emptyRoute, emptyList()).isActive)

        assertEquals(0.0, NavigationEngine.distanceToPolylineMeters(42.86, 140.67, emptyList()), 0.001)
        assertEquals(
            0.0,
            NavigationEngine.distanceToPolylineMeters(42.86, 140.67, listOf(RouteWaypoint("1", 42.86, 140.67, 500.0))),
            0.001,
        )
        val line = listOf(
            RouteWaypoint("1", 42.86, 140.67, 1000.0),
            RouteWaypoint("2", 42.87, 140.67, 900.0),
        )
        val perpDist = NavigationEngine.distanceToPolylineMeters(42.865, 140.671, line)
        assertTrue("Expected ~81.6m perpendicular, got $perpDist", perpDist in 75.0..90.0)
        val endDist = NavigationEngine.distanceToPolylineMeters(42.871, 140.67, line)
        assertTrue("Expected ~111m clamped endpoint, got $endDist", endDist in 100.0..120.0)

        // liveAvgSpeedKmh override & fallback below threshold / NaN
        assertEquals(
            180L,
            NavigationEngine.estimateRemainingSeconds(2000.0, activityType = "ski", liveAvgSpeedKmh = 40.0),
        )
        assertEquals(
            360L,
            NavigationEngine.estimateRemainingSeconds(2000.0, activityType = "ski", liveAvgSpeedKmh = 1.0),
        )
        assertEquals(
            360L,
            NavigationEngine.estimateRemainingSeconds(2000.0, activityType = "ski", liveAvgSpeedKmh = Double.NaN),
        )
        assertEquals(
            360L,
            NavigationEngine.estimateRemainingSeconds(1000.0, activityType = "hike", liveAvgSpeedKmh = 10.0),
        )

        val metrics = NavigationEngine.estimateRouteMetrics(line, "ski")
        assertTrue(metrics.totalDistance3dM > 1100.0)
        assertEquals(100.0, metrics.descentM, 0.5)
        assertEquals(100.0, metrics.verticalDropM, 0.5)
    }

    @Test
    fun gpxEscapingTrkptFallbackAndTruncatedFitAreHandledCleanly() {
        val specialTitle = "Peak <A> & \"B\" 'C'"
        val base = 1_700_000_000_000L
        val track = TrackEntity("t1", specialTitle, "ski", source = "recorded", startedAtMs = base)
        val tpts = listOf(
            TrackPointEntity(trackId = "t1", timestampMs = base, lat = 42.86, lon = 140.67, filteredEleM = 1000.0),
            TrackPointEntity(trackId = "t1", timestampMs = base + 1000L, lat = 42.85, lon = 140.68, filteredEleM = 800.0),
        )
        val trackXml = GpxSerializer.toGpx11Xml(track, tpts)
        assertTrue(trackXml.contains("&lt;A&gt;"))
        assertTrue(trackXml.contains("&amp;"))
        val parsedTrack = TrackFileImporter.parseGpx(ByteArrayInputStream(trackXml.toByteArray(Charsets.UTF_8)))
        assertEquals(specialTitle, parsedTrack.title)

        val route = RouteEntity("r1", specialTitle, "hike", null, null, "[]", 0.0, 0.0, 0.0, 0L, base, base)
        val rWps = listOf(
            RouteWaypoint("1", 42.86, 140.67, 1000.0, "Gate & Start", "Note <1>"),
            RouteWaypoint("2", 42.85, 140.68, 800.0, "End"),
        )
        val routeXml = RouteGpxSerializer.toGpx11Xml(route, rWps)
        val parsedRoute = RouteGpxSerializer.parseGpxRoute(routeXml.toByteArray(Charsets.UTF_8))
        assertEquals(specialTitle, parsedRoute.title)
        assertEquals("Note <1>", parsedRoute.waypoints[0].note)

        // trkpt fallback when <rtept> is absent + type hint
        val trkOnlyGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1"><trk><name>Walk</name><type>walking</type><trkseg>
              <trkpt lat="36.70" lon="137.80"><ele>1200</ele></trkpt>
              <trkpt lat="36.71" lon="137.81"><ele>1300</ele></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        val parsedFallback = RouteGpxSerializer.parseGpxRoute(trkOnlyGpx.toByteArray(Charsets.UTF_8))
        assertEquals("hike", parsedFallback.activityTypeHint)
        assertEquals(2, parsedFallback.waypoints.size)

        // Truncated & invalid FIT payloads must not throw
        assertTrue(TrackFileImporter.parseFit(ByteArray(0)).points.isEmpty())
        assertTrue(TrackFileImporter.parseFit("not-a-fit-file-at-all".toByteArray()).points.isEmpty())
    }
}
