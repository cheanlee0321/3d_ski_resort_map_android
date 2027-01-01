package app.skiresort3d.data.safety

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

object SosMessageBuilder {

    fun formatDecimal(lat: Double, lon: Double): String {
        return String.format(Locale.US, "%.6f, %.6f", lat, lon)
    }

    fun formatDms(coord: Double, isLat: Boolean): String {
        val dir = if (isLat) {
            if (coord >= 0.0) "N" else "S"
        } else {
            if (coord >= 0.0) "E" else "W"
        }
        val absVal = abs(coord)
        val totalTenths = (absVal * 36000.0).roundToLong()
        val deg = totalTenths / 36000L
        val min = (totalTenths % 36000L) / 600L
        val sec = (totalTenths % 600L) / 10.0
        return String.format(Locale.US, "%d°%02d'%04.1f\"%s", deg, min, sec, dir)
    }

    fun formatTimestamp(timestampMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
        sdf.timeZone = timeZone
        return sdf.format(Date(timestampMs))
    }

    fun googleMapsUrl(lat: Double, lon: Double): String {
        return String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", lat, lon)
    }

    fun buildSosMessage(
        resortName: String?,
        lat: Double?,
        lon: Double?,
        elevationM: Double?,
        accuracyM: Float?,
        batteryPct: Int?,
        timestampMs: Long,
        localeCode: String,
        watchShareUrl: String? = null,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val timeText = formatTimestamp(timestampMs, timeZone)
        val hasFix = lat != null && lon != null
        val eleText = elevationM?.let { String.format(Locale.US, "%.0f m", it) }
        val accText = accuracyM?.let { String.format(Locale.US, "±%.0f m", it) }
        val batText = batteryPct?.let { "${it.coerceIn(0, 100)}%" }

        return when (localeCode) {
            "ja" -> buildString {
                appendLine("【SOS 緊急救助要請】")
                if (!resortName.isNullOrBlank()) appendLine("場所: $resortName")
                if (hasFix) {
                    appendLine("座標 (WGS84): ${formatDecimal(lat!!, lon!!)}")
                    appendLine("DMS: ${formatDms(lat, true)} ${formatDms(lon, false)}")
                    if (eleText != null) appendLine("標高: $eleText")
                    if (accText != null) appendLine("GPS精度: $accText")
                    appendLine("地図: ${googleMapsUrl(lat, lon)}")
                } else {
                    appendLine("GPS: 未測位（位置情報を取得できません）")
                }
                if (batText != null) appendLine("バッテリー: $batText")
                appendLine("時刻: $timeText")
                if (!watchShareUrl.isNullOrBlank()) append("リアルタイム見守り: $watchShareUrl")
            }.trimEnd()

            "en" -> buildString {
                appendLine("[SOS EMERGENCY]")
                if (!resortName.isNullOrBlank()) appendLine("Location: $resortName")
                if (hasFix) {
                    appendLine("Coords (WGS84): ${formatDecimal(lat!!, lon!!)}")
                    appendLine("DMS: ${formatDms(lat, true)} ${formatDms(lon, false)}")
                    if (eleText != null) appendLine("Elevation: $eleText")
                    if (accText != null) appendLine("Accuracy: $accText")
                    appendLine("Map: ${googleMapsUrl(lat, lon)}")
                } else {
                    appendLine("GPS: No GPS fix available")
                }
                if (batText != null) appendLine("Battery: $batText")
                appendLine("Time: $timeText")
                if (!watchShareUrl.isNullOrBlank()) append("Live watch link: $watchShareUrl")
            }.trimEnd()

            else -> buildString {
                appendLine("【SOS 緊急求助】")
                if (!resortName.isNullOrBlank()) appendLine("位置：$resortName")
                if (hasFix) {
                    appendLine("座標 (WGS84)：${formatDecimal(lat!!, lon!!)}")
                    appendLine("度分秒：${formatDms(lat, true)} ${formatDms(lon, false)}")
                    if (eleText != null) appendLine("海拔：$eleText")
                    if (accText != null) appendLine("GPS 精度：$accText")
                    appendLine("地圖：${googleMapsUrl(lat, lon)}")
                } else {
                    appendLine("GPS：尚未定位（無法取得座標）")
                }
                if (batText != null) appendLine("電量：$batText")
                appendLine("時間：$timeText")
                if (!watchShareUrl.isNullOrBlank()) append("即時留守連結：$watchShareUrl")
            }.trimEnd()
        }
    }
}
