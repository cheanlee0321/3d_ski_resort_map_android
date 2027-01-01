package app.skiresort3d.ui.safety

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.safety.WatchSession
import app.skiresort3d.data.team.TeamQrHelper
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.OfflineGreen
import app.skiresort3d.ui.theme.OfflineGreenBg
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun computeExpectedReturnMs(presetKey: String): Long {
    val cal = Calendar.getInstance()
    return when (presetKey) {
        "2h" -> System.currentTimeMillis() + 2L * 60L * 60L * 1000L
        "4h" -> System.currentTimeMillis() + 4L * 60L * 60L * 1000L
        "1630" -> {
            cal.set(Calendar.HOUR_OF_DAY, 16)
            cal.set(Calendar.MINUTE, 30)
            cal.set(Calendar.SECOND, 0)
            if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.timeInMillis
        }
        "1730" -> {
            cal.set(Calendar.HOUR_OF_DAY, 17)
            cal.set(Calendar.MINUTE, 30)
            cal.set(Calendar.SECOND, 0)
            if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.timeInMillis
        }
        else -> System.currentTimeMillis() + 4L * 60L * 60L * 1000L
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchSessionSheet(
    activeSession: WatchSession?,
    shareUrl: String?,
    defaultSkierName: String,
    resortName: String?,
    isBusy: Boolean,
    errorText: String?,
    strings: AppStrings,
    onStartSession: (skierName: String, expectedReturnAtMs: Long, bufferMinutes: Int, note: String) -> Unit,
    onExtendReturn: (addMinutes: Int) -> Unit = {},
    onMarkSafeReturned: () -> Unit,
    onDeleteSession: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var skierName by remember(defaultSkierName) { mutableStateOf(defaultSkierName.ifBlank { "Skier" }) }
    var preset by remember { mutableStateOf("4h") }
    var bufferMinutes by remember { mutableIntStateOf(30) }
    var note by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }

    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = if (activeSession?.status == WatchSession.STATUS_SOS) Color(0xFFFEF2F2) else OfflineGreenBg,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = null,
                        tint = if (activeSession?.status == WatchSession.STATUS_SOS) SosRed else OfflineGreen,
                        modifier = Modifier.padding(8.dp).size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.watchSheetTitle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AlpineInk,
                    )
                    Text(
                        text = strings.watchSheetSubtitle,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = AlpineMuted,
                    )
                }
            }

            if (activeSession == null || shareUrl == null) {
                // Setup form (30-second flow)
                if (!resortName.isNullOrBlank()) {
                    Surface(
                        color = Color(0xFFF1F5F9),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = resortName,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = AlpineInk,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                OutlinedTextField(
                    value = skierName,
                    onValueChange = { skierName = it.take(32) },
                    label = { Text(strings.watchSkierNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = strings.watchReturnTimeLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlpineInk,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf("2h" to "+2h", "4h" to "+4h", "1630" to "16:30", "1730" to "17:30").forEach { (k, label) ->
                        FilterChip(
                            selected = preset == k,
                            onClick = { preset = k },
                            label = { Text(label, fontSize = 12.sp) },
                        )
                    }
                }

                Text(
                    text = "${strings.watchBufferLabel}: ${bufferMinutes}m",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlpineInk,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 60).forEach { mins ->
                        FilterChip(
                            selected = bufferMinutes == mins,
                            onClick = { bufferMinutes = mins },
                            label = { Text("${mins}m", fontSize = 12.sp) },
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text(strings.watchNoteLabel) },
                    placeholder = { Text(strings.watchNotePlaceholder, fontSize = 12.sp) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText,
                        color = SosRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Text(
                    text = strings.watchOfflineHint,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = AlpineMuted,
                )

                Button(
                    onClick = {
                        onStartSession(
                            skierName,
                            computeExpectedReturnMs(preset),
                            bufferMinutes,
                            note,
                        )
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = OfflineGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Text(strings.watchStartBtn, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                }
            } else {
                // Active session panel
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText,
                        color = SosRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                val isSos = activeSession.status == WatchSession.STATUS_SOS
                Surface(
                    color = if (isSos) Color(0xFFFEF2F2) else OfflineGreenBg,
                    border = BorderStroke(1.dp, if (isSos) Color(0xFFFECACA) else Color(0xFFBBF7D0)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (isSos) strings.watchStatusSos else strings.watchStatusActive,
                            color = if (isSos) SosRed else OfflineGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = "${activeSession.skierName} · ${activeSession.resortName}",
                            color = AlpineInk,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${strings.watchReturnTimeLabel}: ${timeFmt.format(Date(activeSession.expectedReturnAtMs))} (+${activeSession.bufferMinutes}m)",
                            color = AlpineMuted,
                            fontSize = 12.sp,
                        )
                        if (activeSession.note.isNotBlank()) {
                            Text(
                                text = activeSession.note,
                                color = AlpineInk,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }

                // Quick extend expected return (+1h / +2h)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = strings.watchExtendLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlpineMuted,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = { onExtendReturn(60) },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp),
                        ) {
                            Text(strings.watchExtend1hBtn, color = AlpineBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { onExtendReturn(120) },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp),
                        ) {
                            Text(strings.watchExtend2hBtn, color = AlpineBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }

                // Share link + QR
                val qrBitmap = remember(shareUrl) {
                    runCatching { TeamQrHelper.generateQrBitmap(shareUrl, 360) }.getOrNull()
                }
                if (qrBitmap != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Watch QR Code",
                            modifier = Modifier.size(168.dp),
                        )
                        Text(
                            text = strings.watchQrHint,
                            fontSize = 11.sp,
                            color = AlpineMuted,
                        )
                    }
                }

                Surface(
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = shareUrl,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = AlpineInk,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = {
                            runCatching {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareUrl)
                                }
                                context.startActivity(Intent.createChooser(send, strings.watchShareLinkBtn))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(strings.watchShareLinkBtn, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cb?.setPrimaryClip(ClipData.newPlainText("3D Ski Watch Link", shareUrl))
                            copied = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(46.dp),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = AlpineBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(
                            text = if (copied) strings.watchCopiedToast else strings.watchCopyLinkBtn,
                            color = AlpineBlue,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                }

                Button(
                    onClick = onMarkSafeReturned,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = OfflineGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(strings.watchSafeReturnBtn, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                }

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = onDeleteSession, enabled = !isBusy) {
                        Text(strings.watchDeleteBtn, color = SosRed, fontSize = 12.sp)
                    }
                    TextButton(onClick = onDismiss) {
                        Text(strings.settingsClose, color = AlpineMuted)
                    }
                }
            }
        }
    }
}
