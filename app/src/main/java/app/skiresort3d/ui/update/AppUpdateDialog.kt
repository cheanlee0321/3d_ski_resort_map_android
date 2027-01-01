package app.skiresort3d.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.skiresort3d.data.repository.AppUpdateDownloadStatus
import app.skiresort3d.data.repository.RemoteAppVersion
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.BcOrangeBg
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AppUpdateDialog(
    remote: RemoteAppVersion,
    currentVersionName: String,
    downloadStatus: AppUpdateDownloadStatus,
    strings: AppStrings,
    canInstallPackages: () -> Boolean,
    onOpenInstallPermissionSettings: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onLaunchInstall: (File) -> Unit,
    onSkipVersion: () -> Unit,
    onDismiss: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentCanInstall by rememberUpdatedState(canInstallPackages)
    val currentLaunchInstall by rememberUpdatedState(onLaunchInstall)
    var hasInstallPermission by remember { mutableStateOf(canInstallPackages()) }
    var pendingInstallAfterPermission by rememberSaveable { mutableStateOf(false) }

    val isBusy = downloadStatus is AppUpdateDownloadStatus.Downloading ||
        downloadStatus is AppUpdateDownloadStatus.Verifying

    LaunchedEffect(downloadStatus) {
        if (downloadStatus is AppUpdateDownloadStatus.ReadyToInstall) {
            val allowed = currentCanInstall()
            hasInstallPermission = allowed
            if (allowed) {
                pendingInstallAfterPermission = false
                currentLaunchInstall(downloadStatus.apkFile)
            } else {
                pendingInstallAfterPermission = true
            }
        }
    }

    DisposableEffect(lifecycleOwner, downloadStatus) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val allowed = currentCanInstall()
                hasInstallPermission = allowed
                if (allowed &&
                    pendingInstallAfterPermission &&
                    downloadStatus is AppUpdateDownloadStatus.ReadyToInstall
                ) {
                    pendingInstallAfterPermission = false
                    currentLaunchInstall(downloadStatus.apkFile)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sizeLabel = if (remote.sizeBytes > 0L) formatUpdateBytesMb(remote.sizeBytes) else "APK"

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Text(
                text = strings.updateAvailableTitle(remote.versionName),
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = AlpineInk,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.updateVersionTransition(currentVersionName, remote.versionName, sizeLabel),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AlpineBlue,
                )

                if (remote.releaseNotes.isNotBlank()) {
                    Surface(
                        color = AlpineIce,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 160.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = strings.updateReleaseNotesLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AlpineMuted,
                            )
                            Text(
                                text = remote.releaseNotes.trim(),
                                fontSize = 13.sp,
                                color = AlpineInk,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                }

                when (downloadStatus) {
                    is AppUpdateDownloadStatus.Downloading -> {
                        LinearProgressIndicator(
                            progress = { downloadStatus.progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = AlpineBlue,
                        )
                        val pct = (downloadStatus.progress * 100).roundToInt()
                        val dlMb = formatUpdateBytesMb(downloadStatus.downloadedBytes)
                        val totMb = formatUpdateBytesMb(downloadStatus.totalBytes)
                        Text(
                            text = if (downloadStatus.totalBytes > 0L) "$pct%  ($dlMb / $totMb)" else dlMb,
                            fontSize = 12.sp,
                            color = AlpineMuted,
                        )
                    }

                    AppUpdateDownloadStatus.Verifying -> {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = AlpineBlue,
                        )
                        Text(
                            text = strings.updateVerifyingLabel,
                            fontSize = 12.sp,
                            color = AlpineMuted,
                        )
                    }

                    is AppUpdateDownloadStatus.ReadyToInstall -> {
                        if (!hasInstallPermission) {
                            Surface(
                                color = BcOrangeBg,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = strings.updatePermissionRequiredNotice,
                                    color = Color(0xFF8A4B00),
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }

                    is AppUpdateDownloadStatus.Error -> {
                        Text(
                            text = downloadStatus.message,
                            fontSize = 12.sp,
                            color = Color(0xFFDC2626),
                        )
                    }

                    AppUpdateDownloadStatus.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when (downloadStatus) {
                is AppUpdateDownloadStatus.ReadyToInstall -> {
                    if (!hasInstallPermission) {
                        Button(
                            onClick = {
                                pendingInstallAfterPermission = true
                                onOpenInstallPermissionSettings()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        ) {
                            Text(strings.updateOpenPermissionBtn, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = { onLaunchInstall(downloadStatus.apkFile) },
                            colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        ) {
                            Text(strings.updateInstallNowBtn, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                is AppUpdateDownloadStatus.Error -> {
                    Button(
                        onClick = onStartDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                    ) {
                        Text(strings.updateRetryBtn, fontWeight = FontWeight.Bold)
                    }
                }

                is AppUpdateDownloadStatus.Downloading,
                AppUpdateDownloadStatus.Verifying,
                -> {
                    Button(
                        onClick = {},
                        enabled = false,
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                    ) {
                        Text(strings.updateNowBtn, fontWeight = FontWeight.Bold)
                    }
                }

                AppUpdateDownloadStatus.Idle -> {
                    Button(
                        onClick = onStartDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                    ) {
                        Text(strings.updateNowBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            if (isBusy) {
                TextButton(onClick = onCancelDownload) {
                    Text(strings.updateCancelDownloadBtn)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (downloadStatus is AppUpdateDownloadStatus.Idle ||
                        downloadStatus is AppUpdateDownloadStatus.Error
                    ) {
                        TextButton(onClick = onSkipVersion) {
                            Text(strings.updateSkipVersionBtn, color = AlpineMuted)
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text(strings.updateLaterBtn)
                    }
                }
            }
        },
    )
}

private fun formatUpdateBytesMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
