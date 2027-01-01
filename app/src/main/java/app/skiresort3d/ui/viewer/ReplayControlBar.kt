package app.skiresort3d.ui.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineInk

data class ReplaySession(
    val trackId: String,
    val title: String,
    val activityType: String,
    val resortId: String?,
    val useThreeJs: Boolean,
    val replayJson: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val isMultiReplay: Boolean = false,
)

private val SPEED_RATES = listOf(1.0, 2.0, 5.0, 10.0)

@Composable
fun ReplayControlBar(
    session: ReplaySession,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeek: (Double) -> Unit,
    onRateChange: (Double) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var playing by remember(session.trackId) { mutableStateOf(false) }
    var progress by remember(session.trackId) { mutableFloatStateOf(0f) }
    var rate by remember(session.trackId) { mutableStateOf(1.0) }

    val spanMs = (session.endTimeMs - session.startTimeMs).coerceAtLeast(1L)

    Surface(
        color = Color.White.copy(alpha = 0.96f),
        shadowElevation = 6.dp,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(
                    onClick = {
                        if (playing) {
                            playing = false
                            onPause()
                        } else {
                            playing = true
                            onPlay()
                        }
                    },
                ) {
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = AlpineBlue,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlpineInk,
                        maxLines = 1,
                    )
                    Slider(
                        value = progress,
                        onValueChange = { p ->
                            progress = p
                            onSeek(session.startTimeMs.toDouble() + spanMs.toDouble() * p.toDouble())
                        },
                    )
                }

                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close replay",
                        tint = AlpineInk,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SPEED_RATES.forEach { r ->
                    FilterChip(
                        selected = rate == r,
                        onClick = {
                            rate = r
                            onRateChange(r)
                        },
                        label = { Text("${r.toInt()}x", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    )
                }
            }
        }
    }
}
