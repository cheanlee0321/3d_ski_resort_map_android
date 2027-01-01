package app.skiresort3d.ui.navigation

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.data.navigation.NavigationState
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.records.formatDist
import app.skiresort3d.ui.records.formatDuration
import app.skiresort3d.ui.theme.OfflineGreen
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Shared native top Navigation HUD for both Three.js (ski) and MapLibre (hike) views (Spec §8).
 */
@Composable
fun NavigationHud(
    state: NavigationState,
    unitSystem: UnitSystem,
    keepScreenOn: Boolean,
    strings: AppStrings,
    onSkipNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var lastVibrateMs by remember { mutableLongStateOf(0L) }
    var isCollapsed by rememberSaveable { mutableStateOf(false) }

    // Keep screen on during active navigation (Spec §8)
    DisposableEffect(keepScreenOn, context) {
        val window = (context as? Activity)?.window
        if (keepScreenOn && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (keepScreenOn && window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Haptic vibration on off-route alert with 15s cooldown
    LaunchedEffect(state.isOffRoute) {
        if (state.isOffRoute) {
            val now = System.currentTimeMillis()
            if (now - lastVibrateMs >= 15_000L) {
                lastVibrateMs = now
                triggerAlertVibration(context)
            }
        }
    }

    val target = state.waypoints.getOrNull(state.targetIndex)
    val nextDistStr = formatShortDistance(state.distanceToNextM, unitSystem)
    val remDistStr = formatDist(state.remainingDistanceM, unitSystem)
    val etaStr = formatDuration(state.remainingEtaSec)
    val offDistStr = formatShortDistance(state.offRouteDistanceM, unitSystem)

    if (isCollapsed) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Surface(
                onClick = { isCollapsed = false },
                color = Color(0xF218334B),
                shape = RoundedCornerShape(999.dp),
                shadowElevation = 6.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Surface(
                        color = if (state.isArrived) OfflineGreen else Color(0xFF10B981),
                        shape = CircleShape,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = if (state.isArrived) Icons.Rounded.CheckCircle else Icons.Rounded.Navigation,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .padding(5.dp)
                                .rotate(if (state.isArrived) 0f else state.relativeArrowDeg),
                        )
                    }
                    Text(
                        text = if (state.isArrived) strings.navArrivedTitle else nextDistStr,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    if (state.isOffRoute) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFDC2626)),
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = strings.planExpand,
                        tint = Color(0xFFD5E5F5),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            color = Color(0xF218334B),
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Rotating directional arrow
                Surface(
                    color = if (state.isArrived) OfflineGreen else Color(0xFF10B981),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = if (state.isArrived) Icons.Rounded.CheckCircle else Icons.Rounded.Navigation,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .padding(9.dp)
                            .rotate(if (state.isArrived) 0f else state.relativeArrowDeg),
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.isArrived) {
                            strings.navArrivedTitle
                        } else {
                            "$nextDistStr → ${target?.name?.ifBlank { "P${state.targetIndex + 1}" } ?: ""}"
                        },
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${state.targetIndex + 1}/${state.waypoints.size} · $remDistStr · ETA $etaStr",
                        color = Color(0xFFD5E5F5),
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }

                if (!state.isArrived && state.targetIndex < state.waypoints.lastIndex) {
                    IconButton(onClick = onSkipNext, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Skip waypoint",
                            tint = Color.White,
                        )
                    }
                }
                IconButton(onClick = { isCollapsed = true }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = strings.planCollapse,
                        tint = Color.White,
                    )
                }
                IconButton(onClick = onStop, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.navStopBtn,
                        tint = Color.White,
                    )
                }
            }
        }

        if (state.isOffRoute) {
            Surface(
                color = Color(0xFFDC2626),
                shape = RoundedCornerShape(12.dp),
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(
                        text = strings.navOffRouteAlert(offDistStr),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

private fun formatShortDistance(meters: Double, unitSystem: UnitSystem): String {
    if (!meters.isFinite()) return "—"
    return if (unitSystem == UnitSystem.IMPERIAL) {
        val ft = meters * 3.28084
        if (ft < 1000) "${ft.roundToInt()} ft" else String.format(Locale.US, "%.2f mi", meters / 1609.344)
    } else {
        if (meters < 1000) "${meters.roundToInt()} m" else String.format(Locale.US, "%.2f km", meters / 1000.0)
    }
}

private fun triggerAlertVibration(context: Context) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator?.vibrate(
                VibrationEffect.createOneShot(350L, VibrationEffect.DEFAULT_AMPLITUDE),
            )
        } else {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            v?.vibrate(VibrationEffect.createOneShot(350L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}
