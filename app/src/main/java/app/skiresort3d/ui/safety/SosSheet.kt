package app.skiresort3d.ui.safety

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.safety.ResortEmergencyDirectory
import app.skiresort3d.data.safety.SosMessageBuilder
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted

val SosRed = Color(0xFFDC2626)
private val SosRedBg = Color(0xFFFEF2F2)
private val SosRedBorder = Color(0xFFFECACA)

fun readDeviceBatteryPct(context: Context): Int? {
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return null
    val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    return if (level in 0..100) level else null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SosSheet(
    resortId: String?,
    resortName: String?,
    location: UserLocation?,
    localeCode: String,
    strings: AppStrings,
    activeWatchShareUrl: String? = null,
    isWatchSosMarked: Boolean = false,
    onMarkWatchSos: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val emergencyInfo = remember(resortId) { ResortEmergencyDirectory.lookup(resortId) }
    val batteryPct = remember { readDeviceBatteryPct(context) }
    val nowMs = remember { System.currentTimeMillis() }
    var copiedNotice by remember { mutableStateOf(false) }

    val sosMessage = remember(resortName, location, batteryPct, nowMs, localeCode, activeWatchShareUrl) {
        SosMessageBuilder.buildSosMessage(
            resortName = resortName,
            lat = location?.lat,
            lon = location?.lon,
            elevationM = location?.ele,
            accuracyM = location?.accuracy,
            batteryPct = batteryPct,
            timestampMs = nowMs,
            localeCode = localeCode,
            watchShareUrl = activeWatchShareUrl,
        )
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = SosRedBg,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = SosRed,
                        modifier = Modifier.padding(8.dp).size(24.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.sosSheetTitle,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = SosRed,
                    )
                    Text(
                        text = strings.sosDialHint,
                        fontSize = 12.sp,
                        color = AlpineMuted,
                    )
                }
            }

            // High-contrast coordinate card (works 100% offline)
            Surface(
                color = SosRedBg,
                border = BorderStroke(1.5.dp, SosRedBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!resortName.isNullOrBlank()) {
                        Text(
                            text = resortName,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = AlpineInk,
                        )
                    }
                    if (location != null) {
                        Text(
                            text = SosMessageBuilder.formatDecimal(location.lat, location.lon),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF7F1D1D),
                        )
                        Text(
                            text = "${SosMessageBuilder.formatDms(location.lat, true)}  ${SosMessageBuilder.formatDms(location.lon, false)}",
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF991B1B),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            location.ele?.let {
                                Text(
                                    text = "${strings.sosElevationLabel}: ${it.toInt()} m",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AlpineInk,
                                )
                            }
                            location.accuracy?.let {
                                Text(
                                    text = "±${it.toInt()} m",
                                    fontSize = 12.sp,
                                    color = AlpineMuted,
                                )
                            }
                            batteryPct?.let {
                                Text(
                                    text = "${strings.sosBatteryLabel}: $it%",
                                    fontSize = 12.sp,
                                    color = AlpineMuted,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = strings.sosNoGpsFix,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF991B1B),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    OutlinedButton(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cb?.setPrimaryClip(ClipData.newPlainText("SOS Coordinates", sosMessage))
                            copiedNotice = true
                        },
                        border = BorderStroke(1.dp, SosRedBorder),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            tint = SosRed,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = if (copiedNotice) strings.sosCopiedToast else strings.sosCopyCoordsBtn,
                            color = SosRed,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            // Dial buttons (ACTION_DIAL — safe, no CALL_PHONE permission needed)
            if (emergencyInfo.patrolPhone != null) {
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_DIAL, Uri.parse("tel:${emergencyInfo.patrolPhone}")),
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SosRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "${emergencyInfo.patrolLabel ?: strings.sosPatrolLabel} (${emergencyInfo.patrolPhone})",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_DIAL, Uri.parse("tel:${emergencyInfo.emergencyPhone}")),
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (emergencyInfo.patrolPhone == null) SosRed else Color(0xFF991B1B),
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = strings.sosCall119Btn,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                    )
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_DIAL, Uri.parse("tel:${emergencyInfo.policePhone}")),
                            )
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(
                        text = emergencyInfo.policePhone,
                        fontWeight = FontWeight.Bold,
                        color = AlpineInk,
                    )
                }
            }

            // One-tap SMS & Share
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                                putExtra("sms_body", sosMessage)
                            }
                            context.startActivity(smsIntent)
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Icon(Icons.Rounded.Sms, contentDescription = null, tint = AlpineBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(strings.sosSmsBtn, fontWeight = FontWeight.Bold, color = AlpineBlue, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, sosMessage)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, strings.sosShareBtn))
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, tint = AlpineBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(strings.sosShareBtn, fontWeight = FontWeight.Bold, color = AlpineBlue, fontSize = 13.sp)
                }
            }

            // Optional Watch Session SOS escalation (Phase B hook)
            if (onMarkWatchSos != null) {
                Surface(
                    onClick = {
                        if (!isWatchSosMarked) {
                            onMarkWatchSos()
                        }
                    },
                    color = if (isWatchSosMarked) Color(0xFFDCFCE7) else Color(0xFFFFF7ED),
                    border = BorderStroke(1.dp, if (isWatchSosMarked) Color(0xFF86EFAC) else Color(0xFFFED7AA)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (isWatchSosMarked) strings.sosWatchMarkedToast else strings.sosMarkWatchBtn,
                        color = if (isWatchSosMarked) Color(0xFF166534) else Color(0xFF9A3412),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(strings.settingsClose, color = AlpineMuted)
            }
        }
    }
}
