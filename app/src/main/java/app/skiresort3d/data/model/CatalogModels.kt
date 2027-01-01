package app.skiresort3d.data.model

import kotlinx.serialization.Serializable

@Serializable
data class AndroidResortCatalog(
    val schemaVersion: Int,
    val packBundleMode: String,
    val totalResorts: Int,
    val bundledPacks: Int,
    val prefectures: List<PrefectureItem>,
    val resorts: List<ResortItem>,
)

@Serializable
data class PrefectureItem(
    val regionName: String,
    val jaName: String,
    val enName: String,
    val areaGroup: String,
    val jaAreaGroup: String,
    val enAreaGroup: String,
    val order: Int,
) {
    fun formatTitle(localeCode: String): String = when (localeCode) {
        "ja" -> jaName
        "en" -> enName
        else -> if (jaName == regionName) regionName else "$regionName / $jaName"
    }

    fun areaGroupName(localeCode: String): String = when (localeCode) {
        "ja" -> jaAreaGroup
        "en" -> enAreaGroup
        else -> areaGroup
    }
}

@Serializable
data class SnowForecastTarget(
    val slug: String,
    val label: String? = null,
    val labelZh: String? = null,
    val labelJa: String? = null,
    val labelEn: String? = null,
)

@Serializable
data class ResortItem(
    val id: String,
    val nameZh: String,
    val nameJa: String,
    val nameEn: String,
    val subtitle: String = "",
    val regionName: String,
    val imagePath: String,
    val routeCount: Int,
    val aboutResorts: List<String> = emptyList(),
    val isBackcountry: Boolean = false,
    val packUrl: String,
    val packBundled: Boolean,
    val lat: Double,
    val lon: Double,
    val botEle: Double,
    val midEle: Double,
    val topEle: Double,
    val snowForecastSlugs: List<SnowForecastTarget> = emptyList(),
) {
    fun displayName(localeCode: String): String = when (localeCode) {
        "ja" -> nameJa.ifBlank { nameZh }
        "en" -> nameEn.ifBlank { nameZh }
        else -> nameZh
    }

    fun displaySubtitle(prefecture: PrefectureItem?, localeCode: String): String = when (localeCode) {
        "ja" -> if (prefecture != null) "日本・${prefecture.jaName}" else subtitle
        "en" -> if (prefecture != null) "${prefecture.enName}, Japan" else subtitle
        else -> subtitle.ifBlank { if (prefecture != null) "日本・${prefecture.regionName}" else "" }
    }
}

data class PrefectureGroup(
    val prefecture: PrefectureItem,
    val resorts: List<ResortItem>,
)
