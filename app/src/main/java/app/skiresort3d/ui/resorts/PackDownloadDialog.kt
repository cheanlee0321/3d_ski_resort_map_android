package app.skiresort3d.ui.resorts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.repository.PackDownloadStatus
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineMuted
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun PackDownloadDialog(
    resort: ResortItem,
    localeCode: String,
    downloadStatus: PackDownloadStatus,
    sizeBytes: Long?,
    isUpdate: Boolean = false,
    onStartDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = resort.displayName(localeCode)
    val sizeLabel = sizeBytes?.let { formatBytesMb(it) } ?: "7–10 MB"
    val isBusy = downloadStatus is PackDownloadStatus.Downloading || downloadStatus is PackDownloadStatus.Extracting

    val (title, body, buttonText) = if (isUpdate) {
        when (localeCode) {
            "ja" -> Triple(
                "オフラインマップを更新",
                "「$name」の新しい3Dマップデータ（約 $sizeLabel）が利用可能です。今すぐ更新しますか？",
                "更新 ($sizeLabel)",
            )
            "en" -> Triple(
                "Update Offline 3D Map",
                "A newer 3D map pack for $name (~$sizeLabel) is available. Update now?",
                "Update ($sizeLabel)",
            )
            else -> Triple(
                "更新離線 3D 雪場圖資",
                "偵測到「$name」有新版離線 3D 圖資（約 $sizeLabel），是否立即更新？",
                "立即更新 ($sizeLabel)",
            )
        }
    } else {
        when (localeCode) {
            "ja" -> Triple(
                "オフラインマップをダウンロード",
                "「$name」の3Dマップデータ（約 $sizeLabel）はまだ端末に保存されていません。ダウンロードして3Dマップを開きますか？",
                "ダウンロード ($sizeLabel)",
            )
            "en" -> Triple(
                "Download Offline 3D Map",
                "The 3D map pack for $name (~$sizeLabel) is not downloaded yet. Download it now to open the 3D resort map?",
                "Download ($sizeLabel)",
            )
            else -> Triple(
                "下載離線 3D 雪場圖資",
                "「$name」的離線 3D 圖資（約 $sizeLabel）尚未下載至手機，是否立即下載並開啟 3D 地圖？",
                "立即下載 ($sizeLabel)",
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Text(text = title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text = body, fontSize = 14.sp)

                when (downloadStatus) {
                    is PackDownloadStatus.Downloading -> {
                        LinearProgressIndicator(
                            progress = { downloadStatus.progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = AlpineBlue,
                        )
                        val pct = (downloadStatus.progress * 100).roundToInt()
                        val dlMb = formatBytesMb(downloadStatus.downloadedBytes)
                        val totMb = formatBytesMb(downloadStatus.totalBytes)
                        Text(
                            text = "$pct%  ($dlMb / $totMb)",
                            fontSize = 12.sp,
                            color = AlpineMuted,
                        )
                    }

                    PackDownloadStatus.Extracting -> {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = AlpineBlue,
                        )
                        Text(
                            text = when (localeCode) {
                                "ja" -> "マップデータを展開中..."
                                "en" -> "Extracting map pack..."
                                else -> "正在解壓縮圖資..."
                            },
                            fontSize = 12.sp,
                            color = AlpineMuted,
                        )
                    }

                    is PackDownloadStatus.Error -> {
                        Text(
                            text = downloadStatus.message,
                            fontSize = 12.sp,
                            color = Color(0xFFDC2626),
                        )
                    }

                    PackDownloadStatus.Idle -> Unit
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onStartDownload,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
            ) {
                Text(
                    text = if (downloadStatus is PackDownloadStatus.Error) {
                        when (localeCode) {
                            "ja" -> "再試行"
                            "en" -> "Retry"
                            else -> "重試下載"
                        }
                    } else {
                        buttonText
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
            ) {
                Text(
                    text = when (localeCode) {
                        "ja" -> "キャンセル"
                        "en" -> "Cancel"
                        else -> "取消"
                    },
                )
            }
        },
    )
}

private fun formatBytesMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
