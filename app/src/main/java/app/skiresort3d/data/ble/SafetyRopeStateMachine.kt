package app.skiresort3d.data.ble

import app.skiresort3d.data.team.LiveMemberLocation
import app.skiresort3d.data.team.TeamRules
import java.util.ArrayDeque

enum class RopeDistanceBand {
    NEAR, // RSSI >= -65 dBm (approx. < 10m)
    MID,  // RSSI >= -80 dBm (approx. 10-25m)
    FAR,  // RSSI < -80 dBm  (approx. > 25m)
    LOST, // No packet within timeoutSec
}

enum class RopeDirection {
    FRONT,
    BACK,
}

data class RopeMember(
    val slot: Int,
    val name: String,
    val isCaptain: Boolean = false,
)

data class RopePeerStatus(
    val slot: Int,
    val name: String,
    val isCaptain: Boolean,
    val lastSeenMs: Long,
    val lastRssi: Int,
    val distanceBand: RopeDistanceBand,
    val lat: Double? = null,
    val lon: Double? = null,
    val eleM: Int? = null,
    val gpsAgeSec: Int = 0,
    val batteryPct: Int? = null,
    val isWaitForMe: Boolean = false,
    val isSos: Boolean = false,
    val hops: Int = 0,
    val lostSec: Int = 0,
)

sealed interface RopeAlertEvent {
    data class NeighborLost(
        val slot: Int,
        val name: String,
        val direction: RopeDirection,
        val lostSec: Int,
    ) : RopeAlertEvent

    data class NeighborRecovered(
        val slot: Int,
        val name: String,
        val direction: RopeDirection,
    ) : RopeAlertEvent

    data class WaitForMe(
        val slot: Int,
        val name: String,
    ) : RopeAlertEvent

    data class PeerSos(
        val slot: Int,
        val name: String,
        val lat: Double?,
        val lon: Double?,
    ) : RopeAlertEvent
}

/**
 * Pure-Kotlin state machine for the offline BLE Safety Rope.
 * Tracks front/back neighbors, deduplicates multi-hop relays, throttles alerts,
 * and converts valid peer GPS coordinates into [LiveMemberLocation] for offline 3D overlay.
 */
class SafetyRopeStateMachine(
    val teamCode: String,
    val mySlot: Int,
    val myName: String,
    var timeoutSec: Int = 30,
    val alertCooldownSec: Int = 20,
    val maxRelayQueueSize: Int = 8,
) {
    val teamHash: Int = SafetyRopePacket.computeTeamHash(teamCode)

    private val roster = linkedMapOf<Int, RopeMember>()
    private val peers = linkedMapOf<Int, RopePeerStatus>()
    private val lastSeqBySlot = mutableMapOf<Int, Int>()
    private val lastAlertMsBySlot = mutableMapOf<Int, Long>()
    private val lostSlots = mutableSetOf<Int>()
    private val relayQueue = ArrayDeque<SafetyRopePacket>()

    init {
        roster[mySlot] = RopeMember(slot = mySlot, name = myName, isCaptain = mySlot == 0)
    }

    fun registerMember(member: RopeMember) {
        roster[member.slot] = member
    }

    fun memberList(): List<RopeMember> = roster.values.sortedBy { it.slot }

    fun peerStatuses(): List<RopePeerStatus> = peers.values.sortedBy { it.slot }

    fun prevNeighborSlot(): Int? {
        val allSlots = (roster.keys + peers.keys).filter { it < mySlot }
        return allSlots.maxOrNull()
    }

    fun nextNeighborSlot(): Int? {
        val allSlots = (roster.keys + peers.keys).filter { it > mySlot }
        return allSlots.minOrNull()
    }

    fun peerForSlot(slot: Int?): RopePeerStatus? = if (slot == null) null else peers[slot]

    fun drainNextRelayPacket(): SafetyRopePacket? = relayQueue.pollFirst()

    fun pendingRelayCount(): Int = relayQueue.size

    fun onPacketReceived(
        packet: SafetyRopePacket,
        rssi: Int,
        nowMs: Long,
    ): List<RopeAlertEvent> {
        if (packet.teamHash != teamHash) return emptyList()
        if (packet.memberSlot == mySlot) return emptyList()

        val existing = peers[packet.memberSlot]
        val prevSeq = lastSeqBySlot[packet.memberSlot]
        if (existing != null && prevSeq != null && (nowMs - existing.lastSeenMs) < 10_000L) {
            val delta = (packet.seq - prevSeq) and 0xFF
            if (delta == 0 || delta >= 128) {
                return emptyList()
            }
        }
        lastSeqBySlot[packet.memberSlot] = packet.seq

        val events = mutableListOf<RopeAlertEvent>()
        val memberName = roster[packet.memberSlot]?.name ?: existing?.name ?: "Member #${packet.memberSlot}"
        val hops = (SafetyRopePacket.MAX_TTL - packet.ttl).coerceAtLeast(0)
        val band = bandForRssi(rssi)

        val updated = RopePeerStatus(
            slot = packet.memberSlot,
            name = memberName,
            isCaptain = packet.isCaptain,
            lastSeenMs = nowMs,
            lastRssi = rssi,
            distanceBand = band,
            lat = if (packet.hasGps) packet.lat else existing?.lat,
            lon = if (packet.hasGps) packet.lon else existing?.lon,
            eleM = if (packet.hasGps) packet.eleM else existing?.eleM,
            gpsAgeSec = if (packet.hasGps) packet.ageSec else (existing?.gpsAgeSec ?: 0),
            batteryPct = packet.batteryPct ?: existing?.batteryPct,
            isWaitForMe = packet.waitForMe,
            isSos = packet.sosAlert,
            hops = hops,
            lostSec = 0,
        )
        peers[packet.memberSlot] = updated
        roster.putIfAbsent(packet.memberSlot, RopeMember(packet.memberSlot, memberName, packet.isCaptain))

        // Recovery event for previously lost neighbor
        if (lostSlots.remove(packet.memberSlot)) {
            val dir = directionOf(packet.memberSlot)
            if (dir != null) {
                events.add(RopeAlertEvent.NeighborRecovered(packet.memberSlot, memberName, dir))
            }
        }

        // Immediate transition alerts for WaitForMe & SOS
        if (packet.waitForMe && existing?.isWaitForMe != true) {
            events.add(RopeAlertEvent.WaitForMe(packet.memberSlot, memberName))
        }
        if (packet.sosAlert && existing?.isSos != true) {
            events.add(
                RopeAlertEvent.PeerSos(
                    slot = packet.memberSlot,
                    name = memberName,
                    lat = updated.lat,
                    lon = updated.lon,
                ),
            )
        }

        // Enqueue multi-hop relay copy with decremented TTL
        if (packet.ttl > 0) {
            val relayed = packet.copy(ttl = packet.ttl - 1)
            if (relayQueue.size >= maxRelayQueueSize) {
                relayQueue.pollFirst()
            }
            relayQueue.addLast(relayed)
        }

        return events
    }

    fun evaluateTick(nowMs: Long): List<RopeAlertEvent> {
        val events = mutableListOf<RopeAlertEvent>()
        val timeoutMs = timeoutSec.coerceIn(10, 300) * 1000L
        val cooldownMs = alertCooldownSec.coerceAtLeast(5) * 1000L

        val prev = prevNeighborSlot()
        val next = nextNeighborSlot()

        // Update lostSec & distance band for all known peers
        for ((slot, peer) in peers.entries.toList()) {
            val ageMs = (nowMs - peer.lastSeenMs).coerceAtLeast(0L)
            val isLost = ageMs >= timeoutMs
            val updated = peer.copy(
                lostSec = if (isLost) (ageMs / 1000L).toInt() else 0,
                distanceBand = if (isLost) RopeDistanceBand.LOST else bandForRssi(peer.lastRssi),
            )
            peers[slot] = updated
        }

        val neighbors = listOfNotNull(
            prev?.let { it to RopeDirection.FRONT },
            next?.let { it to RopeDirection.BACK },
        )

        for ((slot, dir) in neighbors) {
            val peer = peers[slot] ?: continue
            val ageMs = (nowMs - peer.lastSeenMs).coerceAtLeast(0L)
            if (ageMs >= timeoutMs) {
                lostSlots.add(slot)
                val lastAlert = lastAlertMsBySlot[slot] ?: 0L
                if (nowMs - lastAlert >= cooldownMs) {
                    lastAlertMsBySlot[slot] = nowMs
                    events.add(
                        RopeAlertEvent.NeighborLost(
                            slot = slot,
                            name = peer.name,
                            direction = dir,
                            lostSec = (ageMs / 1000L).toInt(),
                        ),
                    )
                }
            }
        }
        return events
    }

    fun toLiveMemberLocations(): List<LiveMemberLocation> {
        return peers.values
            .filter { it.lat != null && it.lon != null }
            .map { p ->
                val adjustedMs = (p.lastSeenMs - p.gpsAgeSec * 1000L).coerceAtLeast(0L)
                LiveMemberLocation(
                    uid = "ble_${teamCode}_${p.slot}",
                    displayName = if (p.isSos) "${p.name} (SOS)" else if (p.isWaitForMe) "${p.name} (Wait)" else "${p.name} (BLE)",
                    colorHex = if (p.isSos) "#DC2626" else TeamRules.pickMemberColor(p.slot),
                    lat = p.lat!!,
                    lon = p.lon!!,
                    ele = p.eleM?.toDouble(),
                    headingDeg = null,
                    speedMps = null,
                    updatedAtMs = adjustedMs,
                )
            }
    }

    private fun directionOf(slot: Int): RopeDirection? = when (slot) {
        prevNeighborSlot() -> RopeDirection.FRONT
        nextNeighborSlot() -> RopeDirection.BACK
        else -> null
    }

    companion object {
        fun bandForRssi(rssi: Int): RopeDistanceBand = when {
            rssi >= -65 -> RopeDistanceBand.NEAR
            rssi >= -80 -> RopeDistanceBand.MID
            else -> RopeDistanceBand.FAR
        }
    }
}
