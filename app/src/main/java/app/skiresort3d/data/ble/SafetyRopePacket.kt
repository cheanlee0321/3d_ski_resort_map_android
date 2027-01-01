package app.skiresort3d.data.ble

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * Fixed 24-byte Manufacturer Data payload carried inside Legacy BLE Advertising packets.
 * Fits within the 31-byte legacy advertisement limit so all Android 8+ devices stay compatible.
 *
 * Layout (big-endian):
 * - 0..1:   Magic bytes 0x53, 0x52 ("SR")
 * - 2..5:   teamHash (32-bit hash derived from rope code)
 * - 6:      memberSlot (0 = captain, 1..15 = members)
 * - 7:      seq (wrapping 0..255 for deduplication)
 * - 8:      ttl (0..3 remaining relay hops)
 * - 9:      flags (bit 0 = isCaptain, bit 1 = sosAlert, bit 2 = waitForMe, bit 3 = hasGps)
 * - 10..13: latE6 (Int, latitude * 1e6)
 * - 14..17: lonE6 (Int, longitude * 1e6)
 * - 18..19: eleM (Short, meters clamped -500..9000)
 * - 20..21: ageSec (UShort, seconds since GPS fix)
 * - 22:     batteryPct (UByte, 0..100, 255 = unknown)
 * - 23:     crc8 (poly 0x07 over bytes 0..22)
 */
data class SafetyRopePacket(
    val teamHash: Int,
    val memberSlot: Int,
    val seq: Int,
    val ttl: Int,
    val isCaptain: Boolean,
    val sosAlert: Boolean,
    val waitForMe: Boolean,
    val hasGps: Boolean,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val eleM: Int = 0,
    val ageSec: Int = 0,
    val batteryPct: Int? = null,
) {
    fun encode(): ByteArray {
        val buf = ByteBuffer.allocate(PACKET_SIZE).order(ByteOrder.BIG_ENDIAN)
        buf.put(MAGIC_0)
        buf.put(MAGIC_1)
        buf.putInt(teamHash)
        buf.put((memberSlot and 0x0F).toByte())
        buf.put((seq and 0xFF).toByte())
        buf.put((ttl.coerceIn(0, MAX_TTL)).toByte())
        val validGps = hasGps && lat.isFinite() && lon.isFinite()
        var flags = 0
        if (isCaptain) flags = flags or FLAG_CAPTAIN
        if (sosAlert) flags = flags or FLAG_SOS
        if (waitForMe) flags = flags or FLAG_WAIT
        if (validGps) flags = flags or FLAG_HAS_GPS
        buf.put(flags.toByte())

        val latE6 = if (validGps) (lat.coerceIn(-90.0, 90.0) * 1_000_000.0).roundToInt() else 0
        val lonE6 = if (validGps) (lon.coerceIn(-180.0, 180.0) * 1_000_000.0).roundToInt() else 0
        buf.putInt(latE6)
        buf.putInt(lonE6)
        buf.putShort(eleM.coerceIn(-500, 9000).toShort())
        buf.putShort(ageSec.coerceIn(0, 65535).toShort())
        val batByte = batteryPct?.coerceIn(0, 100) ?: BATTERY_UNKNOWN
        buf.put(batByte.toByte())

        val bytes = buf.array()
        bytes[PACKET_SIZE - 1] = crc8(bytes, 0, PACKET_SIZE - 1)
        return bytes
    }

    companion object {
        const val MANUFACTURER_ID = 0x5352 // "SR"
        const val PACKET_SIZE = 24
        const val MAX_TTL = 3
        const val MAGIC_0: Byte = 0x53 // 'S'
        const val MAGIC_1: Byte = 0x52 // 'R'
        const val BATTERY_UNKNOWN = 255

        const val FLAG_CAPTAIN = 0x01
        const val FLAG_SOS = 0x02
        const val FLAG_WAIT = 0x04
        const val FLAG_HAS_GPS = 0x08

        fun decode(bytes: ByteArray): SafetyRopePacket? {
            if (bytes.size != PACKET_SIZE) return null
            if (bytes[0] != MAGIC_0 || bytes[1] != MAGIC_1) return null
            val expectedCrc = crc8(bytes, 0, PACKET_SIZE - 1)
            if (bytes[PACKET_SIZE - 1] != expectedCrc) return null

            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            buf.short // skip magic
            val teamHash = buf.int
            val slot = buf.get().toInt() and 0xFF
            if (slot !in 0..15) return null
            val seq = buf.get().toInt() and 0xFF
            val ttl = buf.get().toInt() and 0xFF
            val flags = buf.get().toInt() and 0xFF
            val latE6 = buf.int
            val lonE6 = buf.int
            val eleM = buf.short.toInt()
            val ageSec = buf.short.toInt() and 0xFFFF
            val batRaw = buf.get().toInt() and 0xFF
            val battery = if (batRaw in 0..100) batRaw else null

            return SafetyRopePacket(
                teamHash = teamHash,
                memberSlot = slot,
                seq = seq,
                ttl = ttl.coerceIn(0, MAX_TTL),
                isCaptain = (flags and FLAG_CAPTAIN) != 0,
                sosAlert = (flags and FLAG_SOS) != 0,
                waitForMe = (flags and FLAG_WAIT) != 0,
                hasGps = (flags and FLAG_HAS_GPS) != 0,
                lat = latE6 / 1_000_000.0,
                lon = lonE6 / 1_000_000.0,
                eleM = eleM,
                ageSec = ageSec,
                batteryPct = battery,
            )
        }

        fun computeTeamHash(ropeCode: String): Int {
            val normalized = ropeCode.trim().uppercase()
            val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            return ByteBuffer.wrap(digest, 0, 4).order(ByteOrder.BIG_ENDIAN).int
        }

        fun crc8(data: ByteArray, offset: Int, length: Int): Byte {
            var crc = 0
            for (i in offset until offset + length) {
                crc = crc xor (data[i].toInt() and 0xFF)
                repeat(8) {
                    crc = if ((crc and 0x80) != 0) {
                        ((crc shl 1) xor 0x07) and 0xFF
                    } else {
                        (crc shl 1) and 0xFF
                    }
                }
            }
            return crc.toByte()
        }
    }
}
