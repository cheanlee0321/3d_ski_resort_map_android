package app.skiresort3d.ui.records

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.ui.theme.AlpineMuted

private const val MAX_CHART_SAMPLES = 720

private class PreparedChartSeries(
    val samples: FloatArray,
    val minV: Double,
    val span: Double,
)

private fun prepareChartSeries(values: List<Double>): PreparedChartSeries? {
    var count = 0
    var minV = Double.POSITIVE_INFINITY
    var maxV = Double.NEGATIVE_INFINITY
    for (v in values) {
        if (v.isFinite()) {
            count++
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
    }
    if (count < 2) return null
    val span = (maxV - minV).coerceAtLeast(1.0)

    if (count <= MAX_CHART_SAMPLES) {
        val norm = FloatArray(count)
        var outIdx = 0
        for (v in values) {
            if (v.isFinite()) {
                norm[outIdx++] = ((v - minV) / span).toFloat().coerceIn(0f, 1f)
            }
        }
        return PreparedChartSeries(norm, minV, span)
    }

    // Peak-preserving min/max bucket decimation so 20k+ point tracks draw fast without losing spikes
    val finite = DoubleArray(count)
    var k = 0
    for (v in values) {
        if (v.isFinite()) finite[k++] = v
    }
    val bucketCount = MAX_CHART_SAMPLES / 2
    val out = ArrayList<Float>(MAX_CHART_SAMPLES + 2)
    out.add(((finite[0] - minV) / span).toFloat().coerceIn(0f, 1f))
    val innerLen = count - 2
    if (innerLen > 0) {
        for (b in 0 until bucketCount) {
            val start = 1 + (b.toLong() * innerLen / bucketCount).toInt()
            val end = 1 + (((b + 1).toLong() * innerLen) / bucketCount).toInt().coerceAtMost(innerLen)
            if (start >= end) continue
            var bMin = finite[start]
            var bMax = finite[start]
            var minIdx = start
            var maxIdx = start
            for (i in start + 1 until end) {
                val cur = finite[i]
                if (cur < bMin) {
                    bMin = cur
                    minIdx = i
                }
                if (cur > bMax) {
                    bMax = cur
                    maxIdx = i
                }
            }
            val nMin = ((bMin - minV) / span).toFloat().coerceIn(0f, 1f)
            val nMax = ((bMax - minV) / span).toFloat().coerceIn(0f, 1f)
            if (minIdx <= maxIdx) {
                out.add(nMin)
                if (maxIdx != minIdx) out.add(nMax)
            } else {
                out.add(nMax)
                out.add(nMin)
            }
        }
    }
    out.add(((finite[count - 1] - minV) / span).toFloat().coerceIn(0f, 1f))
    val norm = FloatArray(out.size) { out[it] }
    return PreparedChartSeries(norm, minV, span)
}

@Composable
fun MetricLineChart(
    title: String,
    values: List<Double>,
    lineColor: Color,
    minLabel: String,
    maxLabel: String,
    modifier: Modifier = Modifier,
) {
    val prepared = remember(values) { prepareChartSeries(values) }
    val linePath = remember { Path() }
    val fillPath = remember { Path() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AlpineMuted)
            Text("$minLabel – $maxLabel", fontSize = 11.sp, color = AlpineMuted)
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(116.dp),
        ) {
            val series = prepared ?: return@Canvas
            val samples = series.samples
            if (samples.size < 2) return@Canvas
            val padTop = 8.dp.toPx()
            val padBot = 8.dp.toPx()
            val plotH = (size.height - padTop - padBot).coerceAtLeast(1f)
            val stepX = size.width / (samples.size - 1).toFloat()

            // Horizontal guide lines
            for (g in 0..2) {
                val gy = padTop + plotH * (g / 2f)
                drawLine(
                    color = Color(0xFFE2EBF3),
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            linePath.rewind()
            fillPath.rewind()
            for (idx in samples.indices) {
                val x = idx * stepX
                val y = padTop + plotH * (1f - samples[idx])
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, size.height - padBot)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(size.width, size.height - padBot)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.02f)),
                    startY = padTop,
                    endY = size.height - padBot,
                ),
            )
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}
