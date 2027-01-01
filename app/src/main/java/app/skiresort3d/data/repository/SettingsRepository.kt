package app.skiresort3d.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.skiresort3d.data.model.AppLocale
import app.skiresort3d.data.model.AppSettings
import app.skiresort3d.data.model.UnitSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ski_resort_settings",
)

class SettingsRepository(
    private val context: Context,
) {
    private object Keys {
        val LOCALE = stringPreferencesKey("app_locale")
        val UNIT_SYSTEM = stringPreferencesKey("unit_system")
        val NEAREST_RADIUS_KM = doublePreferencesKey("nearest_radius_km")
        val RECORDING_INTERVAL_SEC = intPreferencesKey("recording_interval_sec")
        val OFF_ROUTE_THRESHOLD_M = intPreferencesKey("off_route_threshold_m")
        val KEEP_SCREEN_ON_NAV = booleanPreferencesKey("keep_screen_on_nav")
        val SKIPPED_UPDATE_VERSION_CODE = intPreferencesKey("skipped_update_version_code")
        val LAST_UPDATE_CHECK_AT_MS = longPreferencesKey("last_update_check_at_ms")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            locale = AppLocale.fromStorage(prefs[Keys.LOCALE]),
            unitSystem = UnitSystem.fromStorage(prefs[Keys.UNIT_SYSTEM]),
            nearestRadiusKm = prefs[Keys.NEAREST_RADIUS_KM] ?: 5.0,
            recordingIntervalSec = prefs[Keys.RECORDING_INTERVAL_SEC] ?: 1,
            offRouteThresholdM = prefs[Keys.OFF_ROUTE_THRESHOLD_M] ?: 50,
            keepScreenOnNav = prefs[Keys.KEEP_SCREEN_ON_NAV] ?: true,
            skippedUpdateVersionCode = prefs[Keys.SKIPPED_UPDATE_VERSION_CODE] ?: 0,
            lastUpdateCheckAtMs = prefs[Keys.LAST_UPDATE_CHECK_AT_MS] ?: 0L,
        )
    }

    suspend fun setLocale(locale: AppLocale) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LOCALE] = locale.storageValue
        }
    }

    suspend fun setUnitSystem(unitSystem: UnitSystem) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.UNIT_SYSTEM] = unitSystem.storageValue
        }
    }

    suspend fun setNearestRadiusKm(radiusKm: Double) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.NEAREST_RADIUS_KM] = radiusKm
        }
    }

    suspend fun setRecordingIntervalSec(intervalSec: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RECORDING_INTERVAL_SEC] = intervalSec.coerceIn(1, 5)
        }
    }

    suspend fun setOffRouteThresholdM(meters: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.OFF_ROUTE_THRESHOLD_M] = meters.coerceIn(20, 250)
        }
    }

    suspend fun setKeepScreenOnNav(keepOn: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.KEEP_SCREEN_ON_NAV] = keepOn
        }
    }

    suspend fun setSkippedUpdateVersionCode(versionCode: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SKIPPED_UPDATE_VERSION_CODE] = versionCode
        }
    }

    suspend fun setLastUpdateCheckAtMs(timestampMs: Long) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK_AT_MS] = timestampMs
        }
    }
}
