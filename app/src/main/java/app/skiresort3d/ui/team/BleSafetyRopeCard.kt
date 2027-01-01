package app.skiresort3d.ui.team

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.skiresort3d.data.ble.RopeDistanceBand
import app.skiresort3d.data.ble.RopePeerStatus
import app.skiresort3d.data.team.TeamQrHelper
import app.skiresort3d.data.team.TeamRules
import app.skiresort3d.service.BleSafetyRopeBridge
import app.skiresort3d.service.BleSafetyRopeService
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.safety.SosRed
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineBorder
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.OfflineGreen
import app.skiresort3d.ui.theme.OfflineGreenBg

@Composable
fun BleSafetyRopeCard(
    defaultCode: String?,
    defaultTeamName: String?,
    defaultMemberName: String,
    strings: AppStrings,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val ropeState by BleSafetyRopeBridge.state.collectAsStateWithLifecycle()
    var showQrDialog by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.isNotEmpty() && grants.values.all { it } && BleSafetyRopeBridge.hasBlePermissions(context)) {
            pendingAction?.invoke()
        } else {
            onToast(strings.ropePermissionNeeded)
        }
        pendingAction = null
    }

    fun runWithBlePerm(action: () -> Unit) {
        if (BleSafetyRopeBridge.hasBlePermissions(context)) {
            action()
        } else {
            pendingAction = action
            permissionLauncher.launch(BleSafetyRopeBridge.requiredPermissions())
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, if (ropeState.isActive) OfflineGreen else AlpineBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (ropeState.isActive) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
                    contentDescription = null,
                    tint = if (ropeState.isActive) OfflineGreen else AlpineBlue,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.ropeTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AlpineInk,
                    )
                    Text(
                        text = strings.ropeSubtitle,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = AlpineMuted,
                    )
                }
            }

            if (!ropeState.statusError.isNullOrBlank()) {
                Text(
                    text = ropeState.statusError!!,
                    color = SosRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (!ropeState.isActive) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = {
                            runWithBlePerm {
                                val code = defaultCode?.takeIf { it.length >= 4 } ?: TeamRules.generateInviteCode()
                                val tName = defaultTeamName?.takeIf { it.isNotBlank() } ?: "Rope Squad"
                                BleSafetyRopeService.start(
                                    context = context,
                                    teamCode = code,
                                    teamName = tName,
                                    mySlot = 0,
                                    myName = defaultMemberName.ifBlank { "Captain" },
                                    timeoutSec = 30,
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            strings.ropeStartCaptainBtn,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            runWithBlePerm {
                                TeamQrHelper.scanRopeQrCode(
                                    context = context,
                                    onInviteScanned = { invite ->
                                        BleSafetyRopeService.start(
                                            context = context,
                                            teamCode = invite.code,
                                            teamName = invite.teamName,
                                            mySlot = invite.slot,
                                            myName = defaultMemberName.ifBlank { "Member #${invite.slot}" },
                                            timeoutSec = 30,
                                        )
                                    },
                                    onError = onToast,
                                )
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(
                            strings.ropeScanJoinBtn,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                if (ropeState.listenOnly) {
                    Surface(
                        color = Color(0xFFFFFBEB),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = strings.ropeListenOnlyHint,
                            color = Color(0xFF92400E),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }

                // Chain visual: Front — You — Back
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    NeighborNodeBox(
                        label = strings.ropeFrontLabel,
                        peer = ropeState.prevPeer,
                        strings = strings,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        color = AlpineBlue,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(strings.ropeYouLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text("#${ropeState.mySlot}", color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp)
                        }
                    }
                    NeighborNodeBox(
                        label = strings.ropeBackLabel,
                        peer = ropeState.nextPeer,
                        strings = strings,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (!ropeState.lastAlertText.isNullOrBlank()) {
                    Surface(
                        color = Color(0xFFFEF2F2),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = ropeState.lastAlertText!!,
                            color = SosRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }

                // Timeout selector (30 / 60 / 90s)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(strings.ropeTimeoutLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AlpineMuted)
                    listOf(30, 60, 90).forEach { sec ->
                        FilterChip(
                            selected = ropeState.timeoutSec == sec,
                            onClick = { BleSafetyRopeService.setTimeout(context, sec) },
                            label = { Text("${sec}s", fontSize = 11.sp) },
                        )
                    }
                }

                // Controls row
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedButton(
                        onClick = { showQrDialog = true },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(strings.ropeShowQrBtn, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { BleSafetyRopeService.setWaitForMe(context, !ropeState.waitForMe) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ropeState.waitForMe) Color(0xFFD97706) else OfflineGreen,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (ropeState.waitForMe) strings.ropeWaitActiveBtn else strings.ropeWaitBtn,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    TextButton(
                        onClick = { BleSafetyRopeService.stop(context) },
                    ) {
                        Text(strings.ropeStopBtn, color = SosRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showQrDialog && ropeState.isActive) {
        val inviteUri = remember(ropeState.teamCode, ropeState.nextInviteSlot, ropeState.teamName) {
            TeamQrHelper.encodeRopeInvite(ropeState.teamCode, ropeState.nextInviteSlot, ropeState.teamName)
        }
        val qrBitmap = remember(inviteUri) {
            runCatching { TeamQrHelper.generateQrBitmap(inviteUri, 420) }.getOrNull()
        }
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text(strings.ropeQrDialogTitle, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "${ropeState.teamCode} · Slot #${ropeState.nextInviteSlot}",
                        fontWeight = FontWeight.ExtraBold,
                        color = AlpineBlue,
                        fontSize = 15.sp,
                    )
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "BLE Safety Rope QR",
                            modifier = Modifier.size(200.dp),
                        )
                    }
                    Text(
                        text = strings.ropeQrDialogHint,
                        fontSize = 12.sp,
                        color = AlpineMuted,
                        textAlign = TextAlign.Center,
                    )
                    OutlinedButton(
                        onClick = { BleSafetyRopeService.bumpInviteSlot(context) },
                        enabled = ropeState.nextInviteSlot < 15,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(strings.ropeNextSlotBtn((ropeState.nextInviteSlot + 1).coerceIn(1, 15)), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) {
                    Text(strings.settingsClose, fontWeight = FontWeight.Bold)
                }
            },
        )
    }
}

@Composable
private fun NeighborNodeBox(
    label: String,
    peer: RopePeerStatus?,
    strings: AppStrings,
    modifier: Modifier = Modifier,
) {
    val isLost = peer?.distanceBand == RopeDistanceBand.LOST
    val bg = when {
        peer == null -> Color(0xFFF8FAFC)
        peer.isSos || isLost -> Color(0xFFFEF2F2)
        peer.isWaitForMe -> Color(0xFFFFFBEB)
        else -> OfflineGreenBg
    }
    val fg = when {
        peer == null -> AlpineMuted
        peer.isSos || isLost -> SosRed
        peer.isWaitForMe -> Color(0xFFB45309)
        else -> OfflineGreen
    }
    Surface(
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
        ) {
            Text(label, fontSize = 10.sp, color = AlpineMuted)
            Text(
                text = peer?.name ?: strings.ropeNoPeerLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
            )
            if (peer != null) {
                val badge = when {
                    peer.isSos -> "SOS"
                    isLost -> "${strings.ropeLostLabel} ${peer.lostSec}s"
                    peer.distanceBand == RopeDistanceBand.NEAR -> "NEAR"
                    peer.distanceBand == RopeDistanceBand.MID -> "MID"
                    else -> "FAR"
                }
                Text(badge, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = fg)
            }
        }
    }
}
