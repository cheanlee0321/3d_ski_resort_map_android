package app.skiresort3d.data.model

import java.util.Locale

enum class AppLocale(val storageValue: String) {
    SYSTEM("system"),
    ZH_TW("zh-TW"),
    JA("ja"),
    EN("en");

    fun resolveLocaleCode(systemLocale: Locale = Locale.getDefault()): String = when (this) {
        ZH_TW -> "zh-TW"
        JA -> "ja"
        EN -> "en"
        SYSTEM -> {
            val lang = systemLocale.language.lowercase(Locale.ROOT)
            when {
                lang.startsWith("ja") -> "ja"
                lang.startsWith("zh") -> "zh-TW"
                else -> "en"
            }
        }
    }

    companion object {
        fun fromStorage(value: String?): AppLocale =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

enum class UnitSystem(val storageValue: String) {
    METRIC("metric"),
    IMPERIAL("imperial");

    companion object {
        fun fromStorage(value: String?): UnitSystem =
            entries.firstOrNull { it.storageValue == value } ?: METRIC
    }
}

data class AppSettings(
    val locale: AppLocale = AppLocale.SYSTEM,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val nearestRadiusKm: Double = 5.0,
    val recordingIntervalSec: Int = 1, // 1 = standard (1s), 4 = battery saver (4s)
    val offRouteThresholdM: Int = 50, // 30 / 50 / 100 m (Spec §8)
    val keepScreenOnNav: Boolean = true, // Spec §8 default on
    val skippedUpdateVersionCode: Int = 0,
    val lastUpdateCheckAtMs: Long = 0L,
) {
    fun resolvedLocaleCode(): String = locale.resolveLocaleCode()
}
