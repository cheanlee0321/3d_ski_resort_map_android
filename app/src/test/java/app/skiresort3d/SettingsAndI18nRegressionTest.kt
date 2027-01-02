package app.skiresort3d

import app.skiresort3d.data.model.AppLocale
import app.skiresort3d.data.model.AppSettings
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.ui.i18n.appStringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SettingsAndI18nRegressionTest {

    @Test
    fun appLocaleRoundTripsStorageAndResolvesSystemLocales() {
        for (locale in AppLocale.entries) {
            assertEquals(locale, AppLocale.fromStorage(locale.storageValue))
        }
        assertEquals(AppLocale.SYSTEM, AppLocale.fromStorage(null))
        assertEquals(AppLocale.SYSTEM, AppLocale.fromStorage("unknown"))

        assertEquals("zh-TW", AppLocale.ZH_TW.resolveLocaleCode(Locale.ENGLISH))
        assertEquals("ja", AppLocale.JA.resolveLocaleCode(Locale.ENGLISH))
        assertEquals("en", AppLocale.EN.resolveLocaleCode(Locale.JAPANESE))

        assertEquals("ja", AppLocale.SYSTEM.resolveLocaleCode(Locale.JAPANESE))
        assertEquals("zh-TW", AppLocale.SYSTEM.resolveLocaleCode(Locale.TRADITIONAL_CHINESE))
        assertEquals("en", AppLocale.SYSTEM.resolveLocaleCode(Locale.ENGLISH))
        assertEquals("en", AppLocale.SYSTEM.resolveLocaleCode(Locale.GERMAN))
    }

    @Test
    fun unitSystemRoundTripsAndDefaultsToMetric() {
        assertEquals(UnitSystem.METRIC, UnitSystem.fromStorage("metric"))
        assertEquals(UnitSystem.IMPERIAL, UnitSystem.fromStorage("imperial"))
        assertEquals(UnitSystem.METRIC, UnitSystem.fromStorage(null))
        assertEquals(UnitSystem.METRIC, UnitSystem.fromStorage("bogus"))
    }

    @Test
    fun appSettingsHasExpectedDefaults() {
        val defaults = AppSettings()
        assertEquals(AppLocale.SYSTEM, defaults.locale)
        assertEquals(UnitSystem.METRIC, defaults.unitSystem)
        assertEquals(5.0, defaults.nearestRadiusKm, 1e-6)
        assertEquals(1, defaults.recordingIntervalSec)
        assertEquals(50, defaults.offRouteThresholdM)
        assertTrue(defaults.keepScreenOnNav)
    }

    @Test
    fun appStringsProvideNonBlankCopyAndWorkingFormattersForAllLocales() {
        for (code in listOf("zh-TW", "ja", "en", "unknown-fallback")) {
            val s = appStringsFor(code)
            assertTrue("$code appTitle", s.appTitle.isNotBlank())
            assertTrue("$code tabResorts", s.tabResorts.isNotBlank())
            assertTrue("$code tabExplore", s.tabExplore.isNotBlank())
            assertTrue("$code tabRecords", s.tabRecords.isNotBlank())
            assertTrue("$code tabTeam", s.tabTeam.isNotBlank())
            assertTrue("$code searchPlaceholder", s.searchPlaceholder.isNotBlank())
            assertTrue("$code navStartBtn", s.navStartBtn.isNotBlank())
            assertTrue("$code teamShowQrBtn", s.teamShowQrBtn.isNotBlank())

            // Exercise every formatter lambda
            assertTrue(s.resortsCountLabel(81).contains("81"))
            assertTrue(s.routeCountLabel(4).contains("4"))
            assertTrue(s.devPackNotBundledMessage("Niseko", "niseko-united").contains("niseko-united"))
            assertTrue(s.settingsPackInfoBody("thin", 0, 81).contains("81"))
            assertTrue(s.distanceAway("2.5 km").contains("2.5 km"))
            assertTrue(s.nearestCandidatesSubtitle("5 km").contains("5 km"))
            assertTrue(s.autoOpenedResortToast("Niseko", "1.2 km").contains("Niseko"))
            assertTrue(s.outOfResortRangeBody("Niseko", "800 km", "10 km").contains("800 km"))
            assertTrue(s.importSuccessToast("Run", 120).contains("120"))
            assertTrue(s.navOffRouteAlert("75 m").contains("75 m"))
            assertTrue(s.routeSavedToast("Ridge").contains("Ridge"))
            assertTrue(s.teamRouteUpdatedBanner(3).contains("3"))
            assertTrue(s.ropeNextSlotBtn(4).contains("#4"))
        }
    }

    @Test
    fun reflectionAuditAllAppStringsAndNestedGroupsAcrossLocales() {
        val cjkRegex = Regex("[\u4E00-\u9FFF\u3040-\u30FF]")

        fun auditObject(locale: String, obj: Any, prefix: String) {
            for (method in obj.javaClass.declaredMethods) {
                if (!method.name.startsWith("get") || method.parameterCount != 0) continue
                if (method.returnType == String::class.java) {
                    val value = method.invoke(obj) as? String ?: ""
                    assertTrue("$locale $prefix.${method.name} must not be blank", value.isNotBlank())
                    if (locale == "en") {
                        assertTrue(
                            "en $prefix.${method.name} leaked CJK characters: '$value'",
                            !cjkRegex.containsMatchIn(value),
                        )
                    }
                }
            }
        }

        for (code in listOf("zh-TW", "ja", "en")) {
            val s = appStringsFor(code)
            auditObject(code, s, "AppStrings")
            auditObject(code, s.safety, "SafetyStrings")
            auditObject(code, s.recordsOrg, "RecordsOrgStrings")
            for (slot in 1..15) {
                val label = s.ropeNextSlotBtn(slot)
                assertTrue("$code ropeNextSlotBtn($slot) blank", label.isNotBlank())
                assertTrue("$code ropeNextSlotBtn($slot) missing #$slot", label.contains("#$slot"))
                if (code == "en") {
                    assertTrue("en ropeNextSlotBtn($slot) leaked CJK: '$label'", !cjkRegex.containsMatchIn(label))
                }
            }
        }
    }
}
