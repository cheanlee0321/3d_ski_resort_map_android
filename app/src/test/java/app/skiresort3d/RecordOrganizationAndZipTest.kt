package app.skiresort3d

import app.skiresort3d.data.db.RouteDao
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.geo.RecordLocationResolver
import app.skiresort3d.data.io.GpxBatchZipExporter
import app.skiresort3d.data.io.GpxSerializer
import app.skiresort3d.data.io.RouteGpxSerializer
import app.skiresort3d.data.io.TrackFileImporter
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.RecordCategoryFilter
import app.skiresort3d.data.model.RecordFilterState
import app.skiresort3d.data.model.RecordGroupBy
import app.skiresort3d.data.model.RecordOrganizer
import app.skiresort3d.data.model.RecordSourceFilter
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.repository.RouteRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipInputStream

class RecordOrganizationAndZipTest {

    private val utc = ZoneId.of("UTC")

    private val sampleResorts = listOf(
        ResortItem(
            id = "hakuba-happo-one",
            nameZh = "白馬八方尾根",
            nameJa = "白馬八方尾根",
            nameEn = "Hakuba Happo-One",
            regionName = "長野縣",
            imagePath = "",
            routeCount = 12,
            packUrl = "",
            packBundled = true,
            lat = 36.7000,
            lon = 137.8180,
            botEle = 760.0,
            midEle = 1400.0,
            topEle = 1831.0,
        ),
        ResortItem(
            id = "niseko-united",
            nameZh = "二世谷全山",
            nameJa = "ニセコユナイテッド",
            nameEn = "Niseko United",
            regionName = "北海道",
            imagePath = "",
            routeCount = 20,
            packUrl = "",
            packBundled = true,
            lat = 42.8670,
            lon = 140.6700,
            botEle = 300.0,
            midEle = 800.0,
            topEle = 1308.0,
        ),
    )

    private fun epochUtc(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day).atTime(2, 0).atZone(utc).toInstant().toEpochMilli()

    @Test
    fun seasonKeyFollowsOctoberToSeptemberRule() {
        assertEquals("2026/27", RecordOrganizer.seasonKey(epochUtc(2026, 12, 20), utc))
        assertEquals("2026/27", RecordOrganizer.seasonKey(epochUtc(2027, 2, 15), utc))
        assertEquals("2025/26", RecordOrganizer.seasonKey(epochUtc(2026, 9, 30), utc))
        assertEquals("2026/27", RecordOrganizer.seasonKey(epochUtc(2026, 10, 1), utc))
    }

    @Test
    fun offlineResolverMatchesResortThenPeakThenFallback() {
        // Layer 1: Near Hakuba Happo-One -> resort3d
        val r1 = RecordLocationResolver.resolveOffline(
            lat = 36.7010,
            lon = 137.8190,
            resorts = sampleResorts,
        )
        assertEquals(RecordCategory.RESORT_3D, r1.category)
        assertEquals("hakuba-happo-one", r1.resortId)
        assertEquals("長野縣", r1.regionName)
        assertEquals("白馬八方尾根", r1.locationLabel)

        // Layer 2: Near Mt. Fuji (outside ski resorts) -> explore + offline peak name
        val r2 = RecordLocationResolver.resolveOffline(
            lat = 35.3620,
            lon = 138.7280,
            resorts = sampleResorts,
        )
        assertEquals(RecordCategory.EXPLORE, r2.category)
        assertNull(r2.resortId)
        assertEquals("富士山", r2.locationLabel)

        // Explicit explore hint with custom location is preserved even if near resort
        val r3 = RecordLocationResolver.resolveOffline(
            lat = 36.7010,
            lon = 137.8190,
            resorts = sampleResorts,
            categoryHint = RecordCategory.EXPLORE,
            regionNameHint = "長野縣",
            locationLabelHint = "唐松岳野雪",
        )
        assertEquals(RecordCategory.EXPLORE, r3.category)
        assertNull(r3.resortId)
        assertEquals("唐松岳野雪", r3.locationLabel)
    }

    @Test
    fun filterAndGroupTracksByCategoryDateAndLocation() {
        val resortMap = sampleResorts.associateBy { it.id }
        val tracks = listOf(
            TrackEntity(
                id = "t1",
                title = "Happo Powder",
                activityType = "ski",
                source = "recorded",
                resortId = "hakuba-happo-one",
                locationLabel = "白馬八方尾根",
                startedAtMs = epochUtc(2027, 1, 2),
                isFinished = true,
                totalDistanceM = 18_500.0,
                skiVerticalDropM = 4200.0,
                skiRunCount = 9,
                category = RecordCategory.RESORT_3D,
                regionName = "長野縣",
                notes = "Deep powder day",
                isStarred = true,
            ),
            TrackEntity(
                id = "t2",
                title = "Niseko Gate 3",
                activityType = "ski",
                source = "imported",
                resortId = "niseko-united",
                locationLabel = "二世谷全山",
                startedAtMs = epochUtc(2026, 12, 24),
                isFinished = true,
                totalDistanceM = 12_000.0,
                skiVerticalDropM = 2800.0,
                skiRunCount = 6,
                category = RecordCategory.RESORT_3D,
                regionName = "北海道",
            ),
            TrackEntity(
                id = "t3",
                title = "Mt Fuji Climb",
                activityType = "hike",
                source = "recorded",
                resortId = null,
                locationLabel = "富士山",
                startedAtMs = epochUtc(2026, 8, 12),
                isFinished = true,
                totalDistanceM = 14_200.0,
                hikeAscentM = 1450.0,
                category = RecordCategory.EXPLORE,
                regionName = "山梨縣",
            ),
            TrackEntity(
                id = "t4",
                title = "Unknown Trail",
                activityType = "hike",
                source = "recorded",
                resortId = null,
                locationLabel = null,
                startedAtMs = epochUtc(2026, 10, 5),
                isFinished = true,
                totalDistanceM = 5_000.0,
                hikeAscentM = 300.0,
                category = RecordCategory.EXPLORE,
            ),
        )

        // Filter 3D Resorts + Group by Date -> season prefix + 2 months
        val resortFilter = RecordFilterState(
            category = RecordCategoryFilter.RESORT_3D,
            groupBy = RecordGroupBy.DATE,
        )
        val filteredResort = RecordOrganizer.filterTracks(tracks, resortFilter, resortMap, "zh", utc)
        assertEquals(2, filteredResort.size)
        val resortDateGroups = RecordOrganizer.groupTracks(
            tracks = filteredResort,
            filter = resortFilter,
            resortMap = resortMap,
            localeCode = "zh",
            unclassifiedLocationLabel = "未分類地點",
            seasonLabelFormatter = { "$it 雪季" },
            yearMonthLabelFormatter = { y, m -> "${y}年${m}月" },
            zoneId = utc,
        )
        assertEquals(2, resortDateGroups.size)
        assertEquals("2026/27 雪季 · 2027年1月", resortDateGroups[0].title)
        assertEquals("2026/27 雪季 · 2026年12月", resortDateGroups[1].title)

        // Filter Explore + Group by Location -> unclassified is placed last
        val exploreFilter = RecordFilterState(
            category = RecordCategoryFilter.EXPLORE,
            groupBy = RecordGroupBy.LOCATION,
        )
        val filteredExplore = RecordOrganizer.filterTracks(tracks, exploreFilter, resortMap, "zh", utc)
        val locGroups = RecordOrganizer.groupTracks(
            tracks = filteredExplore,
            filter = exploreFilter,
            resortMap = resortMap,
            localeCode = "zh",
            unclassifiedLocationLabel = "未分類地點",
            seasonLabelFormatter = { it },
            yearMonthLabelFormatter = { y, m -> "$y-$m" },
            zoneId = utc,
        )
        assertEquals(2, locGroups.size)
        assertEquals("富士山", locGroups[0].title)
        assertEquals("山梨縣", locGroups[0].subtitle)
        assertEquals("未分類地點", locGroups[1].title)

        // Search by notes + starred + source
        val narrowFilter = RecordFilterState(
            query = "powder",
            sourceFilter = RecordSourceFilter.RECORDED,
            starredOnly = true,
        )
        val narrow = RecordOrganizer.filterTracks(tracks, narrowFilter, resortMap, "zh", utc)
        assertEquals(1, narrow.size)
        assertEquals("t1", narrow[0].id)
    }

    @Test
    fun gpxTrackAndRouteRoundTripPreserveSki3dMetadataExtensions() {
        val ts = epochUtc(2027, 1, 2)
        val track = TrackEntity(
            id = "tk-ext",
            title = "八方尾根早鳥滑行",
            activityType = "ski",
            source = "recorded",
            resortId = "hakuba-happo-one",
            locationLabel = "白馬八方尾根",
            startedAtMs = ts,
            isFinished = true,
            category = RecordCategory.RESORT_3D,
            regionName = "長野縣",
            notes = "雪況極佳 & 無風",
            isStarred = true,
        )
        val points = listOf(
            TrackPointEntity(trackId = "tk-ext", timestampMs = ts, lat = 36.700, lon = 137.818, filteredEleM = 1800.0),
            TrackPointEntity(trackId = "tk-ext", timestampMs = ts + 5_000L, lat = 36.698, lon = 137.820, filteredEleM = 1750.0),
        )

        val trackXml = GpxSerializer.toGpx11Xml(track, points)
        val parsedTrack = TrackFileImporter.parse(trackXml.toByteArray(Charsets.UTF_8), "test.gpx", "tk-ext")
        assertEquals(RecordCategory.RESORT_3D, parsedTrack.categoryHint)
        assertEquals("ski", parsedTrack.activityTypeHint)
        assertEquals("hakuba-happo-one", parsedTrack.resortIdHint)
        assertEquals("長野縣", parsedTrack.regionNameHint)
        assertEquals("白馬八方尾根", parsedTrack.locationLabelHint)
        assertEquals("雪況極佳 & 無風", parsedTrack.notesHint)
        assertTrue(parsedTrack.isStarredHint)

        val route = RouteEntity(
            id = "rt-ext",
            title = "立山雄山縱走",
            activityType = "hike",
            resortId = null,
            locationLabel = "立山（大汝山）",
            waypointsJson = "[]",
            createdAtMs = ts,
            updatedAtMs = ts,
            category = RecordCategory.EXPLORE,
            regionName = "富山縣",
            notes = "攜帶冰爪",
            isStarred = true,
        )
        val wps = listOf(
            RouteWaypoint("w1", 36.5758, 137.6194, 3003.0, "雄山"),
            RouteWaypoint("w2", 36.5800, 137.6210, 3015.0, "大汝山"),
        )
        val routeXml = RouteGpxSerializer.toGpx11Xml(route, wps)
        val parsedRoute = RouteGpxSerializer.parseGpxRoute(routeXml.toByteArray(Charsets.UTF_8))
        assertEquals("立山雄山縱走", parsedRoute.title)
        assertEquals(RecordCategory.EXPLORE, parsedRoute.categoryHint)
        assertEquals("hike", parsedRoute.activityTypeHint)
        assertNull(parsedRoute.resortIdHint)
        assertEquals("富山縣", parsedRoute.regionNameHint)
        assertEquals("立山（大汝山）", parsedRoute.locationLabelHint)
        assertEquals("攜帶冰爪", parsedRoute.notesHint)
        assertTrue(parsedRoute.isStarredHint)
        assertEquals(2, parsedRoute.waypoints.size)
    }

    @Test
    fun batchZipExporterCreatesCategorizedFoldersAndDeduplicatesCollisions() {
        val tsSki = epochUtc(2027, 1, 2)
        val tsHike = epochUtc(2026, 10, 12)

        val ski1 = TrackEntity(
            id = "s1",
            title = "白馬八方尾根",
            activityType = "ski",
            source = "recorded",
            resortId = "hakuba-happo-one",
            locationLabel = "白馬八方尾根",
            startedAtMs = tsSki,
            isFinished = true,
            category = RecordCategory.RESORT_3D,
            regionName = "長野縣",
        )
        val ski2Dup = ski1.copy(id = "s2")
        val hike1 = TrackEntity(
            id = "h1",
            title = "立山縱走",
            activityType = "hike",
            source = "recorded",
            resortId = null,
            locationLabel = "立山",
            startedAtMs = tsHike,
            isFinished = true,
            category = RecordCategory.EXPLORE,
            regionName = "富山縣",
        )
        val samplePts = listOf(
            TrackPointEntity(trackId = "s1", timestampMs = tsSki, lat = 36.700, lon = 137.818, rawEleM = 1500.0),
            TrackPointEntity(trackId = "s1", timestampMs = tsSki + 2000L, lat = 36.699, lon = 137.819, rawEleM = 1480.0),
        )

        val baos = ByteArrayOutputStream()
        val count = GpxBatchZipExporter.writeTracksZip(
            items = listOf(ski1 to samplePts, ski2Dup to samplePts, hike1 to samplePts),
            out = baos,
            zoneId = utc,
        )
        assertEquals(3, count)

        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(baos.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes()
                entry = zis.nextEntry
            }
        }

        assertEquals(3, entries.size)
        assertTrue(entries.containsKey("3D雪場/2026-27/長野縣_白馬八方尾根/2027-01-02_白馬八方尾根.gpx"))
        assertTrue(entries.containsKey("3D雪場/2026-27/長野縣_白馬八方尾根/2027-01-02_白馬八方尾根_2.gpx"))
        assertTrue(entries.containsKey("探索登山規劃/2026/富山縣_立山/2026-10-12_立山縱走.gpx"))

        // Verify unzipped GPX content parses cleanly with preserved metadata
        val unzippedSki = entries["3D雪場/2026-27/長野縣_白馬八方尾根/2027-01-02_白馬八方尾根.gpx"]
        assertNotNull(unzippedSki)
        val parsed = TrackFileImporter.parse(unzippedSki!!, "test.gpx", "s1")
        assertEquals(RecordCategory.RESORT_3D, parsed.categoryHint)
        assertEquals("hakuba-happo-one", parsed.resortIdHint)

        // Also test routes ZIP export
        val routeSki = RouteEntity(
            id = "rs1",
            title = "八方黑線規劃",
            activityType = "ski",
            resortId = "hakuba-happo-one",
            locationLabel = "白馬八方尾根",
            waypointsJson = "[]",
            createdAtMs = tsSki,
            updatedAtMs = tsSki,
            category = RecordCategory.RESORT_3D,
            regionName = "長野縣",
        )
        val wps = listOf(
            RouteWaypoint("a", 36.700, 137.818, 1800.0, "Top"),
            RouteWaypoint("b", 36.695, 137.825, 1200.0, "Mid"),
        )
        val routeZipOut = ByteArrayOutputStream()
        val routeCount = GpxBatchZipExporter.writeRoutesZip(listOf(routeSki to wps), routeZipOut, utc)
        assertEquals(1, routeCount)

        val routeEntries = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(routeZipOut.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                routeEntries += entry.name
                entry = zis.nextEntry
            }
        }
        assertEquals(listOf("3D雪場/規劃路線/2026-27/長野縣_白馬八方尾根/2027-01-02_八方黑線規劃.gpx"), routeEntries)
    }

    @Test
    fun webWptOnlyRouteAndPrefixedTrackAndInvalidCoordsAreHandledCleanly() {
        val webWptGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="3D Ski Resort Route Planner" xmlns="http://www.topografix.com/GPX/1/1" xmlns:ski3d="https://skiresort3d.app/gpx/1">
              <metadata>
                <name>Web Wpt &amp; Route</name>
                <extensions>
                  <ski3d:category>explore</ski3d:category>
                  <ski3d:activityType>hike</ski3d:activityType>
                  <ski3d:regionName>富山縣</ski3d:regionName>
                  <ski3d:locationLabel>立山</ski3d:locationLabel>
                  <ski3d:starred>true</ski3d:starred>
                </extensions>
              </metadata>
              <wpt lat="36.5758" lon="137.6194"><ele>3003</ele><name>Oyama</name><desc>Summit shrine</desc></wpt>
              <wpt lat="95.0" lon="137.6210"><ele>3015</ele><name>BadLat</name></wpt>
              <wpt lat="36.5800" lon="137.6210"><ele>3015</ele><name>Onanji</name></wpt>
            </gpx>
        """.trimIndent()
        val parsedRoute = RouteGpxSerializer.parseGpxRoute(webWptGpx.toByteArray(Charsets.UTF_8))
        assertEquals("Web Wpt & Route", parsedRoute.title)
        assertEquals(RecordCategory.EXPLORE, parsedRoute.categoryHint)
        assertEquals("富山縣", parsedRoute.regionNameHint)
        assertEquals("立山", parsedRoute.locationLabelHint)
        assertTrue(parsedRoute.isStarredHint)
        assertEquals(2, parsedRoute.waypoints.size)
        assertEquals("Oyama", parsedRoute.waypoints[0].name)
        assertEquals("Summit shrine", parsedRoute.waypoints[0].note)

        val prefixedTrack = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx:gpx xmlns:gpx="http://www.topografix.com/GPX/1/1" version="1.1">
              <gpx:trk><gpx:name>Prefixed</gpx:name><gpx:trkseg>
                <gpx:trkpt lat="36.698" lon="137.820"><gpx:ele>1700</gpx:ele><gpx:time>2027-01-02T01:05:00Z</gpx:time></gpx:trkpt>
                <gpx:trkpt lat="NaN" lon="137.820"><gpx:ele>1700</gpx:ele><gpx:time>2027-01-02T01:02:00Z</gpx:time></gpx:trkpt>
                <gpx:trkpt lat="36.700" lon="200.0"><gpx:ele>1700</gpx:ele><gpx:time>2027-01-02T01:03:00Z</gpx:time></gpx:trkpt>
                <gpx:trkpt lat="36.700" lon="137.818"><gpx:ele>1800</gpx:ele><gpx:time>2027-01-02T01:00:00Z</gpx:time></gpx:trkpt>
              </gpx:trkseg></gpx:trk>
            </gpx:gpx>
        """.trimIndent()
        val parsedTrack = TrackFileImporter.parse(prefixedTrack.toByteArray(Charsets.UTF_8), "prefixed.gpx", "pf1")
        assertEquals(2, parsedTrack.points.size)
        assertTrue(parsedTrack.points[0].timestampMs < parsedTrack.points[1].timestampMs)
    }

    @Test
    fun zipExporterFallsBackToResortMapAndSanitizesTraversalTitles() {
        val resortMap = sampleResorts.associateBy { it.id }
        val tsSki = epochUtc(2027, 1, 2)
        val legacyTrack = TrackEntity(
            id = "leg-zip-1",
            title = "../evil/path",
            activityType = "ski",
            source = "recorded",
            resortId = "hakuba-happo-one",
            locationLabel = null,
            startedAtMs = tsSki,
            isFinished = true,
            category = RecordCategory.RESORT_3D,
            regionName = null,
        )
        val symbolTrack = legacyTrack.copy(id = "sym-zip-2", title = "!!!", regionName = "長野縣", locationLabel = "上高地", resortId = null, category = RecordCategory.EXPLORE)
        val pts = listOf(
            TrackPointEntity(trackId = "leg-zip-1", timestampMs = tsSki, lat = 36.700, lon = 137.818, rawEleM = 1500.0),
            TrackPointEntity(trackId = "leg-zip-1", timestampMs = tsSki + 2000L, lat = 36.699, lon = 137.819, rawEleM = 1480.0),
        )
        val path = GpxBatchZipExporter.buildTrackZipEntryPath(legacyTrack, utc, resortMap)
        assertTrue(path.startsWith("3D雪場/2026-27/長野縣_白馬八方尾根/"))
        assertFalse(path.contains(".."))
        assertFalse(path.contains("未分類地點"))

        val baos = ByteArrayOutputStream()
        val count = GpxBatchZipExporter.writeTracksZip(
            items = listOf(legacyTrack to pts, symbolTrack to pts),
            out = baos,
            zoneId = utc,
            resortMap = resortMap,
        )
        assertEquals(2, count)
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(baos.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                names += entry.name
                entry = zis.nextEntry
            }
        }
        assertEquals(2, names.size)
        assertTrue(names[1].contains("track_sym-zip-"))
    }

    @Test
    fun routeRepositoryBatchUpdatePreservesUpdatedAtAndAutoClassifyProtectsExplore() = runTest {
        val dao = InMemoryRouteDao()
        val repo = RouteRepository(dao)
        val oldTs = epochUtc(2025, 2, 14)

        val exploreNearResort = repo.saveRoute(
            id = "exp-near",
            title = "Karamatsu BC",
            activityType = "hike",
            resortId = null,
            locationLabel = "唐松岳野雪",
            waypoints = listOf(
                RouteWaypoint("w1", 36.701, 137.817, 1800.0, "Start"),
                RouteWaypoint("w2", 36.703, 137.816, 2000.0, "Ridge"),
            ),
            existingCreatedAtMs = oldTs,
            category = RecordCategory.EXPLORE,
            regionName = null,
        ).copy(updatedAtMs = oldTs)
        dao.upsertRoute(exploreNearResort)

        val legacyResort = repo.saveRoute(
            id = "leg-near",
            title = "Legacy Happo Line",
            activityType = "ski",
            resortId = null,
            locationLabel = null,
            waypoints = listOf(
                RouteWaypoint("w1", 36.701, 137.817, 1800.0, "Top"),
                RouteWaypoint("w2", 36.700, 137.819, 1400.0, "Base"),
            ),
            existingCreatedAtMs = oldTs,
            category = RecordCategory.EXPLORE,
            regionName = null,
        ).copy(updatedAtMs = oldTs)
        dao.upsertRoute(legacyResort)

        // Batch update must preserve updatedAtMs
        repo.batchUpdateOrganization(
            routeIds = listOf("exp-near"),
            category = RecordCategory.EXPLORE,
            resortId = null,
            regionName = null,
            locationLabel = "唐松岳野雪",
        )
        assertEquals(oldTs, dao.getRoute("exp-near")?.updatedAtMs)

        // Auto-classify must keep explicit explore near resort as explore while classifying legacy blank resort route
        val updatedCount1 = repo.autoClassifyAllRoutes(sampleResorts, context = null)
        assertEquals(1, updatedCount1)
        val afterExplore = dao.getRoute("exp-near")!!
        val afterLegacy = dao.getRoute("leg-near")!!
        assertEquals(RecordCategory.EXPLORE, afterExplore.category)
        assertNull(afterExplore.resortId)
        assertEquals(RecordCategory.RESORT_3D, afterLegacy.category)
        assertEquals("hakuba-happo-one", afterLegacy.resortId)
        assertEquals(oldTs, afterLegacy.updatedAtMs)

        // Idempotent second run
        val updatedCount2 = repo.autoClassifyAllRoutes(sampleResorts, context = null)
        assertEquals(0, updatedCount2)
    }
}

private class InMemoryRouteDao : RouteDao {
    private val items = MutableStateFlow<List<RouteEntity>>(emptyList())

    override fun observeAllRoutes(): Flow<List<RouteEntity>> =
        items.map { list -> list.sortedByDescending { it.updatedAtMs } }

    override suspend fun getAllRoutes(): List<RouteEntity> =
        items.value.sortedByDescending { it.updatedAtMs }

    override fun observeRoutesForResort(resortId: String): Flow<List<RouteEntity>> =
        items.map { list -> list.filter { it.resortId == resortId } }

    override suspend fun getRoute(routeId: String): RouteEntity? =
        items.value.firstOrNull { it.id == routeId }

    override suspend fun upsertRoute(route: RouteEntity) {
        val current = items.value.toMutableList()
        val idx = current.indexOfFirst { it.id == route.id }
        if (idx >= 0) current[idx] = route else current.add(route)
        items.value = current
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
