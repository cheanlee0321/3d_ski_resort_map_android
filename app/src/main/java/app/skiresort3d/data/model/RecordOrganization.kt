package app.skiresort3d.data.model

import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.db.TrackEntity
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

object RecordCategory {
    const val RESORT_3D = "resort3d"
    const val EXPLORE = "explore"

    fun normalize(raw: String?, resortId: String? = null): String {
        val cleaned = raw?.trim()?.lowercase(Locale.ROOT)
        return when (cleaned) {
            RESORT_3D, "resort", "resort_3d", "ski_resort" -> RESORT_3D
            EXPLORE, "hike", "mountain", "planner" -> EXPLORE
            else -> if (!resortId.isNullOrBlank()) RESORT_3D else EXPLORE
        }
    }
}

enum class RecordCategoryFilter {
    ALL,
    RESORT_3D,
    EXPLORE,
}

enum class RecordGroupBy {
    DATE,
    LOCATION,
}

enum class RecordSourceFilter {
    ALL,
    RECORDED,
    IMPORTED,
}

data class RecordFilterState(
    val category: RecordCategoryFilter = RecordCategoryFilter.ALL,
    val groupBy: RecordGroupBy = RecordGroupBy.DATE,
    val query: String = "",
    val periodFilter: String? = null, // null = all; e.g. "2026/27" (season) or "2026" (year)
    val sourceFilter: RecordSourceFilter = RecordSourceFilter.ALL,
    val starredOnly: Boolean = false,
)

data class TrackGroup(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val items: List<TrackEntity>,
    val totalDistanceM: Double,
    val totalVerticalDropM: Double,
    val totalAscentM: Double,
    val totalRuns: Int,
)

data class RouteGroup(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val items: List<RouteEntity>,
    val totalDistanceM: Double,
    val totalAscentM: Double,
    val totalDescentM: Double,
)

object RecordOrganizer {

    private fun toZoned(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): ZonedDateTime =
        Instant.ofEpochMilli(epochMs).atZone(zoneId)

    /**
     * Northern-hemisphere ski season key (Oct–Sep), e.g., 2026-12-21 -> "2026/27", 2027-02-10 -> "2026/27".
     */
    fun seasonKey(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val dt = toZoned(epochMs, zoneId)
        val startYear = if (dt.monthValue >= 10) dt.year else dt.year - 1
        val endShort = (startYear + 1) % 100
        return String.format(Locale.US, "%04d/%02d", startYear, endShort)
    }

    fun yearKey(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        String.format(Locale.US, "%04d", toZoned(epochMs, zoneId).year)

    fun yearMonthKey(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val dt = toZoned(epochMs, zoneId)
        return String.format(Locale.US, "%04d-%02d", dt.year, dt.monthValue)
    }

    fun dateKey(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val dt = toZoned(epochMs, zoneId)
        return String.format(Locale.US, "%04d-%02d-%02d", dt.year, dt.monthValue, dt.dayOfMonth)
    }

    fun effectiveCategory(track: TrackEntity): String =
        RecordCategory.normalize(track.category, track.resortId)

    fun effectiveCategory(route: RouteEntity): String =
        RecordCategory.normalize(route.category, route.resortId)

    fun resolveDisplayLocation(
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        resortMap: Map<String, ResortItem>,
        localeCode: String,
    ): Pair<String?, String?> {
        val resort = resortId?.let { resortMap[it] }
        val resolvedLabel = locationLabel?.takeIf { it.isNotBlank() }
            ?: resort?.displayName(localeCode)
        val resolvedRegion = regionName?.takeIf { it.isNotBlank() }
            ?: resort?.regionName?.takeIf { it.isNotBlank() }
        return resolvedRegion to resolvedLabel
    }

    fun availableTrackPeriods(
        tracks: List<TrackEntity>,
        categoryFilter: RecordCategoryFilter,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<String> {
        val scoped = tracks.filter { matchesCategory(effectiveCategory(it), categoryFilter) }
        val useSeason = categoryFilter == RecordCategoryFilter.RESORT_3D
        return scoped
            .map { if (useSeason) seasonKey(it.startedAtMs, zoneId) else yearKey(it.startedAtMs, zoneId) }
            .distinct()
            .sortedDescending()
    }

    fun availableRoutePeriods(
        routes: List<RouteEntity>,
        categoryFilter: RecordCategoryFilter,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<String> {
        val scoped = routes.filter { matchesCategory(effectiveCategory(it), categoryFilter) }
        val useSeason = categoryFilter == RecordCategoryFilter.RESORT_3D
        return scoped
            .map { if (useSeason) seasonKey(it.updatedAtMs, zoneId) else yearKey(it.updatedAtMs, zoneId) }
            .distinct()
            .sortedDescending()
    }

    fun filterTracks(
        tracks: List<TrackEntity>,
        filter: RecordFilterState,
        resortMap: Map<String, ResortItem>,
        localeCode: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<TrackEntity> {
        val q = filter.query.trim().lowercase(Locale.ROOT)
        val useSeason = filter.category == RecordCategoryFilter.RESORT_3D
        return tracks.filter { t ->
            if (!matchesCategory(effectiveCategory(t), filter.category)) return@filter false
            if (filter.starredOnly && !t.isStarred) return@filter false
            when (filter.sourceFilter) {
                RecordSourceFilter.RECORDED -> if (t.source != "recorded") return@filter false
                RecordSourceFilter.IMPORTED -> if (t.source != "imported") return@filter false
                RecordSourceFilter.ALL -> Unit
            }
            if (!filter.periodFilter.isNullOrBlank()) {
                val period = if (useSeason) seasonKey(t.startedAtMs, zoneId) else yearKey(t.startedAtMs, zoneId)
                if (period != filter.periodFilter) return@filter false
            }
            if (q.isNotEmpty()) {
                val (region, label) = resolveDisplayLocation(
                    t.resortId,
                    t.regionName,
                    t.locationLabel,
                    resortMap,
                    localeCode,
                )
                val resort = t.resortId?.let { resortMap[it] }
                val haystack = buildString {
                    append(t.title).append(' ')
                    append(region.orEmpty()).append(' ')
                    append(label.orEmpty()).append(' ')
                    append(t.notes.orEmpty()).append(' ')
                    append(resort?.nameZh.orEmpty()).append(' ')
                    append(resort?.nameJa.orEmpty()).append(' ')
                    append(resort?.nameEn.orEmpty()).append(' ')
                    append(dateKey(t.startedAtMs, zoneId))
                }.lowercase(Locale.ROOT)
                if (!haystack.contains(q)) return@filter false
            }
            true
        }
    }

    fun filterRoutes(
        routes: List<RouteEntity>,
        filter: RecordFilterState,
        resortMap: Map<String, ResortItem>,
        localeCode: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<RouteEntity> {
        val q = filter.query.trim().lowercase(Locale.ROOT)
        val useSeason = filter.category == RecordCategoryFilter.RESORT_3D
        return routes.filter { r ->
            if (!matchesCategory(effectiveCategory(r), filter.category)) return@filter false
            if (filter.starredOnly && !r.isStarred) return@filter false
            if (!filter.periodFilter.isNullOrBlank()) {
                val period = if (useSeason) seasonKey(r.updatedAtMs, zoneId) else yearKey(r.updatedAtMs, zoneId)
                if (period != filter.periodFilter) return@filter false
            }
            if (q.isNotEmpty()) {
                val (region, label) = resolveDisplayLocation(
                    r.resortId,
                    r.regionName,
                    r.locationLabel,
                    resortMap,
                    localeCode,
                )
                val resort = r.resortId?.let { resortMap[it] }
                val haystack = buildString {
                    append(r.title).append(' ')
                    append(region.orEmpty()).append(' ')
                    append(label.orEmpty()).append(' ')
                    append(r.notes.orEmpty()).append(' ')
                    append(resort?.nameZh.orEmpty()).append(' ')
                    append(resort?.nameJa.orEmpty()).append(' ')
                    append(resort?.nameEn.orEmpty()).append(' ')
                    append(dateKey(r.updatedAtMs, zoneId))
                }.lowercase(Locale.ROOT)
                if (!haystack.contains(q)) return@filter false
            }
            true
        }
    }

    fun groupTracks(
        tracks: List<TrackEntity>,
        filter: RecordFilterState,
        resortMap: Map<String, ResortItem>,
        localeCode: String,
        unclassifiedLocationLabel: String,
        seasonLabelFormatter: (String) -> String,
        yearMonthLabelFormatter: (Int, Int) -> String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<TrackGroup> {
        if (tracks.isEmpty()) return emptyList()
        return when (filter.groupBy) {
            RecordGroupBy.DATE -> {
                val sorted = tracks.sortedByDescending { it.startedAtMs }
                val useSeason = filter.category == RecordCategoryFilter.RESORT_3D
                val buckets = LinkedHashMap<String, MutableList<TrackEntity>>()
                val titles = HashMap<String, Pair<String, String?>>()
                for (t in sorted) {
                    val dt = toZoned(t.startedAtMs, zoneId)
                    val ymKey = String.format(Locale.US, "%04d-%02d", dt.year, dt.monthValue)
                    val season = seasonKey(t.startedAtMs, zoneId)
                    val key = if (useSeason) "date:$season:$ymKey" else "date:$ymKey"
                    buckets.getOrPut(key) { mutableListOf() }.add(t)
                    if (!titles.containsKey(key)) {
                        val ymTitle = yearMonthLabelFormatter(dt.year, dt.monthValue)
                        titles[key] = if (useSeason) {
                            "${seasonLabelFormatter(season)} · $ymTitle" to null
                        } else {
                            ymTitle to null
                        }
                    }
                }
                buckets.entries.map { (key, list) ->
                    val (title, subtitle) = titles[key] ?: (key to null)
                    TrackGroup(
                        key = key,
                        title = title,
                        subtitle = subtitle,
                        items = list,
                        totalDistanceM = list.sumOf { it.totalDistanceM },
                        totalVerticalDropM = list.sumOf { it.skiVerticalDropM },
                        totalAscentM = list.sumOf { it.hikeAscentM },
                        totalRuns = list.sumOf { it.skiRunCount },
                    )
                }
            }

            RecordGroupBy.LOCATION -> {
                val sorted = tracks.sortedByDescending { it.startedAtMs }
                val buckets = LinkedHashMap<String, MutableList<TrackEntity>>()
                val titles = HashMap<String, Pair<String, String?>>()
                for (t in sorted) {
                    val (region, label) = resolveDisplayLocation(
                        t.resortId,
                        t.regionName,
                        t.locationLabel,
                        resortMap,
                        localeCode,
                    )
                    val isUnclassified = label.isNullOrBlank() && region.isNullOrBlank()
                    val key = when {
                        !t.resortId.isNullOrBlank() -> "loc:resort:${t.resortId}"
                        !isUnclassified -> "loc:${region.orEmpty()}|${label.orEmpty()}"
                        else -> "loc:__unclassified__"
                    }
                    buckets.getOrPut(key) { mutableListOf() }.add(t)
                    if (!titles.containsKey(key)) {
                        val title = when {
                            !label.isNullOrBlank() -> label
                            !region.isNullOrBlank() -> region
                            else -> unclassifiedLocationLabel
                        }
                        val subtitle = if (!label.isNullOrBlank() && !region.isNullOrBlank() && region != label) {
                            region
                        } else {
                            null
                        }
                        titles[key] = title to subtitle
                    }
                }
                // Keep unclassified at the bottom; sort classified groups by most recent track
                val ordered = buckets.entries.sortedWith(
                    compareBy<Map.Entry<String, MutableList<TrackEntity>>> { it.key == "loc:__unclassified__" }
                        .thenByDescending { it.value.firstOrNull()?.startedAtMs ?: 0L },
                )
                ordered.map { (key, list) ->
                    val (title, subtitle) = titles[key] ?: (unclassifiedLocationLabel to null)
                    TrackGroup(
                        key = key,
                        title = title,
                        subtitle = subtitle,
                        items = list,
                        totalDistanceM = list.sumOf { it.totalDistanceM },
                        totalVerticalDropM = list.sumOf { it.skiVerticalDropM },
                        totalAscentM = list.sumOf { it.hikeAscentM },
                        totalRuns = list.sumOf { it.skiRunCount },
                    )
                }
            }
        }
    }

    fun groupRoutes(
        routes: List<RouteEntity>,
        filter: RecordFilterState,
        resortMap: Map<String, ResortItem>,
        localeCode: String,
        unclassifiedLocationLabel: String,
        seasonLabelFormatter: (String) -> String,
        yearMonthLabelFormatter: (Int, Int) -> String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<RouteGroup> {
        if (routes.isEmpty()) return emptyList()
        return when (filter.groupBy) {
            RecordGroupBy.DATE -> {
                val sorted = routes.sortedByDescending { it.updatedAtMs }
                val useSeason = filter.category == RecordCategoryFilter.RESORT_3D
                val buckets = LinkedHashMap<String, MutableList<RouteEntity>>()
                val titles = HashMap<String, Pair<String, String?>>()
                for (r in sorted) {
                    val dt = toZoned(r.updatedAtMs, zoneId)
                    val ymKey = String.format(Locale.US, "%04d-%02d", dt.year, dt.monthValue)
                    val season = seasonKey(r.updatedAtMs, zoneId)
                    val key = if (useSeason) "rdate:$season:$ymKey" else "rdate:$ymKey"
                    buckets.getOrPut(key) { mutableListOf() }.add(r)
                    if (!titles.containsKey(key)) {
                        val ymTitle = yearMonthLabelFormatter(dt.year, dt.monthValue)
                        titles[key] = if (useSeason) {
                            "${seasonLabelFormatter(season)} · $ymTitle" to null
                        } else {
                            ymTitle to null
                        }
                    }
                }
                buckets.entries.map { (key, list) ->
                    val (title, subtitle) = titles[key] ?: (key to null)
                    RouteGroup(
                        key = key,
                        title = title,
                        subtitle = subtitle,
                        items = list,
                        totalDistanceM = list.sumOf { it.totalDistanceM },
                        totalAscentM = list.sumOf { it.totalAscentM },
                        totalDescentM = list.sumOf { it.totalDescentM },
                    )
                }
            }

            RecordGroupBy.LOCATION -> {
                val sorted = routes.sortedByDescending { it.updatedAtMs }
                val buckets = LinkedHashMap<String, MutableList<RouteEntity>>()
                val titles = HashMap<String, Pair<String, String?>>()
                for (r in sorted) {
                    val (region, label) = resolveDisplayLocation(
                        r.resortId,
                        r.regionName,
                        r.locationLabel,
                        resortMap,
                        localeCode,
                    )
                    val isUnclassified = label.isNullOrBlank() && region.isNullOrBlank()
                    val key = when {
                        !r.resortId.isNullOrBlank() -> "rloc:resort:${r.resortId}"
                        !isUnclassified -> "rloc:${region.orEmpty()}|${label.orEmpty()}"
                        else -> "rloc:__unclassified__"
                    }
                    buckets.getOrPut(key) { mutableListOf() }.add(r)
                    if (!titles.containsKey(key)) {
                        val title = when {
                            !label.isNullOrBlank() -> label
                            !region.isNullOrBlank() -> region
                            else -> unclassifiedLocationLabel
                        }
                        val subtitle = if (!label.isNullOrBlank() && !region.isNullOrBlank() && region != label) {
                            region
                        } else {
                            null
                        }
                        titles[key] = title to subtitle
                    }
                }
                val ordered = buckets.entries.sortedWith(
                    compareBy<Map.Entry<String, MutableList<RouteEntity>>> { it.key == "rloc:__unclassified__" }
                        .thenByDescending { it.value.firstOrNull()?.updatedAtMs ?: 0L },
                )
                ordered.map { (key, list) ->
                    val (title, subtitle) = titles[key] ?: (unclassifiedLocationLabel to null)
                    RouteGroup(
                        key = key,
                        title = title,
                        subtitle = subtitle,
                        items = list,
                        totalDistanceM = list.sumOf { it.totalDistanceM },
                        totalAscentM = list.sumOf { it.totalAscentM },
                        totalDescentM = list.sumOf { it.totalDescentM },
                    )
                }
            }
        }
    }

    private fun matchesCategory(category: String, filter: RecordCategoryFilter): Boolean = when (filter) {
        RecordCategoryFilter.ALL -> true
        RecordCategoryFilter.RESORT_3D -> category == RecordCategory.RESORT_3D
        RecordCategoryFilter.EXPLORE -> category == RecordCategory.EXPLORE
    }
}
