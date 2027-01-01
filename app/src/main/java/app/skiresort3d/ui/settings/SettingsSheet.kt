package app.skiresort3d.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.skiresort3d.BuildConfig
import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.data.model.AppLocale
import app.skiresort3d.data.model.AppSettings
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.service.BatteryOptimizationHelper
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.BcOrange
import app.skiresort3d.ui.theme.OfflineGreen
import kotlin.math.abs

private val RADIUS_OPTIONS_KM = listOf(2.0, 5.0, 10.0, 20.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: AppSettings,
    strings: AppStrings,
    packMode: String,
    bundledPacks: Int,
    totalResorts: Int,
    onLocaleSelected: (AppLocale) -> Unit,
    onUnitSelected: (UnitSystem) -> Unit,
    onNearestRadiusSelected: (Double) -> Unit,
    onRecordingIntervalSelected: (Int) -> Unit,
    onOffRouteThresholdSelected: (Int) -> Unit,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    isCheckingUpdate: Boolean = false,
    onCheckForUpdate: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isIgnoringBatteryOpt by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOpt = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = strings.settingsTitle,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AlpineInk,
            )

            Text(
                text = strings.settingsLanguage,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineMuted,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilterChip(
                    selected = settings.locale == AppLocale.SYSTEM,
                    onClick = { onLocaleSelected(AppLocale.SYSTEM) },
                    label = { Text(strings.settingsLanguageSystem, fontSize = 12.sp) },
                )
                FilterChip(
                    selected = settings.locale == AppLocale.ZH_TW,
                    onClick = { onLocaleSelected(AppLocale.ZH_TW) },
                    label = { Text("繁中", fontSize = 12.sp) },
                )
                FilterChip(
                    selected = settings.locale == AppLocale.JA,
                    onClick = { onLocaleSelected(AppLocale.JA) },
                    label = { Text("日本語", fontSize = 12.sp) },
                )
                FilterChip(
                    selected = settings.locale == AppLocale.EN,
                    onClick = { onLocaleSelected(AppLocale.EN) },
                    label = { Text("EN", fontSize = 12.sp) },
                )
            }

            HorizontalDivider()

            Text(
                text = strings.settingsUnits,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.unitSystem == UnitSystem.METRIC,
                    onClick = { onUnitSelected(UnitSystem.METRIC) },
                    label = { Text(strings.settingsMetric, fontSize = 12.sp) },
                )
                FilterChip(
                    selected = settings.unitSystem == UnitSystem.IMPERIAL,
                    onClick = { onUnitSelected(UnitSystem.IMPERIAL) },
                    label = { Text(strings.settingsImperial, fontSize = 12.sp) },
                )
            }

            HorizontalDivider()

            Text(
                text = strings.settingsNearestRadius,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RADIUS_OPTIONS_KM.forEach { radiusKm ->
                    FilterChip(
                        selected = abs(settings.nearestRadiusKm - radiusKm) < 0.01,
                        onClick = { onNearestRadiusSelected(radiusKm) },
                        label = {
                            Text(
                                text = GeoUtils.formatRadiusLabel(radiusKm, settings.unitSystem),
                                fontSize = 12.sp,
                            )
                        },
                    )
                }
            }

            HorizontalDivider()

            Text(
                text = strings.settingsRecordingInterval,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.recordingIntervalSec == 1,
                    onClick = { onRecordingIntervalSelected(1) },
                    label = { Text(strings.settingsInterval1s, fontSize = 12.sp) },
                )
                FilterChip(
                    selected = settings.recordingIntervalSec >= 3,
                    onClick = { onRecordingIntervalSelected(4) },
                    label = { Text(strings.settingsInterval4s, fontSize = 12.sp) },
                )
            }

            HorizontalDivider()

            Text(
                text = strings.settingsOffRouteRadius,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 50, 100).forEach { m ->
                    FilterChip(
                        selected = settings.offRouteThresholdM == m,
                        onClick = { onOffRouteThresholdSelected(m) },
                        label = { Text("$m m", fontSize = 12.sp) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.settingsKeepScreenOn,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AlpineInk,
                )
                Switch(
                    checked = settings.keepScreenOnNav,
                    onCheckedChange = onKeepScreenOnChanged,
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = strings.settingsBatteryOptTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AlpineInk,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (isIgnoringBatteryOpt) {
                            strings.settingsBatteryOptGranted
                        } else {
                            strings.settingsBatteryOptRestricted
                        },
                        fontSize = 12.sp,
                        color = if (isIgnoringBatteryOpt) OfflineGreen else BcOrange,
                    )
                }
                if (!isIgnoringBatteryOpt) {
                    TextButton(
                        onClick = {
                            BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context)
                        },
                    ) {
                        Text(strings.batteryOptActionBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = strings.settingsAppVersionTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AlpineInk,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        fontSize = 12.sp,
                        color = AlpineMuted,
                    )
                }
                TextButton(
                    onClick = onCheckForUpdate,
                    enabled = !isCheckingUpdate,
                ) {
                    Text(
                        text = if (isCheckingUpdate) {
                            strings.settingsCheckingUpdateLabel
                        } else {
                            strings.settingsCheckUpdateBtn
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Surface(
                color = AlpineIce,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = strings.settingsPackInfoTitle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlpineInk,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = strings.settingsPackInfoBody(packMode, bundledPacks, totalResorts),
                        fontSize = 12.sp,
                        color = AlpineMuted,
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(strings.settingsClose, fontWeight = FontWeight.Bold)
            }
        }
    }
}
