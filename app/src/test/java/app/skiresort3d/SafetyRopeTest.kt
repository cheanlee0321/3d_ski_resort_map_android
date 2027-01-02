package app.skiresort3d

import app.skiresort3d.data.ble.RopeAlertEvent
import app.skiresort3d.data.ble.RopeDirection
import app.skiresort3d.data.ble.RopeDistanceBand
import app.skiresort3d.data.ble.SafetyRopePacket
import app.skiresort3d.data.ble.SafetyRopeStateMachine
import app.skiresort3d.data.team.TeamQrHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyRopeTest {

    @Test
    fun packetEncodesExactly24BytesAndRoundTrips() {
        val hash = SafetyRopePacket.computeTeamHash("ROPE26")
        val pkt = SafetyRopePacket(
            teamHash = hash,
            memberSlot = 3,
            seq = 42,
            ttl = 2,
            isCaptain = false,
            sosAlert = true,
            waitForMe = true,
            hasGps = true,
            lat = 42.862123,
            lon = 140.687456,
            eleM = 1125,
            ageSec = 17,
            batteryPct = 68,
        )
        val encoded = pkt.encode()
        assertEquals(24, encoded.size)

        val decoded = SafetyRopePacket.decode(encoded)
        assertNotNull(decoded)
        assertEquals(hash, decoded!!.teamHash)
        assertEquals(3, decoded.memberSlot)
        assertEquals(42, decoded.seq)
        assertEquals(2, decoded.ttl)
        assertEquals(false, decoded.isCaptain)
        assertEquals(true, decoded.sosAlert)
        assertEquals(true, decoded.waitForMe)
        assertEquals(true, decoded.hasGps)
        assertEquals(42.862123, decoded.lat, 1e-6)
        assertEquals(140.687456, decoded.lon, 1e-6)
        assertEquals(1125, decoded.eleM)
        assertEquals(17, decoded.ageSec)
        assertEquals(68, decoded.batteryPct)

        // Corrupt a byte -> CRC8 must reject
        val corrupted = encoded.copyOf()
        corrupted[10] = (corrupted[10].toInt() xor 0xFF).toByte()
        assertNull(SafetyRopePacket.decode(corrupted))
        assertNull(SafetyRopePacket.decode(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun stateMachineDetectsNeighborLostCooldownAndRecovery() {
        val sm = SafetyRopeStateMachine(
            teamCode = "ROPE99",
            mySlot = 1,
            myName = "Yuki",
            timeoutSec = 30,
            alertCooldownSec = 20,
        )
        val hash = SafetyRopePacket.computeTeamHash("ROPE99")

        // Front neighbor (#0) and back neighbor (#2) check in at t=0
        sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 1, ttl = 2, true, false, false, true, 42.860, 140.685, 1000, 0, 80),
            rssi = -60,
            nowMs = 1_000L,
        )
        sm.onPacketReceived(
            SafetyRopePacket(hash, 2, seq = 1, ttl = 2, false, false, false, true, 42.863, 140.689, 1020, 0, 75),
            rssi = -75,
            nowMs = 1_000L,
        )
        assertEquals(0, sm.prevNeighborSlot())
        assertEquals(2, sm.nextNeighborSlot())
        assertEquals(RopeDistanceBand.NEAR, sm.peerForSlot(0)?.distanceBand)
        assertEquals(RopeDistanceBand.MID, sm.peerForSlot(2)?.distanceBand)

        // Not lost yet at t=25s
        assertTrue(sm.evaluateTick(26_000L).isEmpty())

        // Both lost at t=31s
        val lostEvents = sm.evaluateTick(32_000L).filterIsInstance<RopeAlertEvent.NeighborLost>()
        assertEquals(2, lostEvents.size)
        assertTrue(lostEvents.any { it.slot == 0 && it.direction == RopeDirection.FRONT })
        assertTrue(lostEvents.any { it.slot == 2 && it.direction == RopeDirection.BACK })

        // Cooldown prevents spamming at t=36s
        assertTrue(sm.evaluateTick(37_000L).isEmpty())

        // Neighbor #0 recovers with new seq
        val recEvents = sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 2, ttl = 2, true, false, false, true, 42.861, 140.686, 1005, 0, 79),
            rssi = -62,
            nowMs = 38_000L,
        )
        assertTrue(recEvents.any { it is RopeAlertEvent.NeighborRecovered && it.slot == 0 })
    }

    @Test
    fun relayQueueDecrementsTtlDeduplicatesAndExportsLiveLocations() {
        val sm = SafetyRopeStateMachine(teamCode = "MESH1", mySlot = 2, myName = "Kenji")
        val hash = SafetyRopePacket.computeTeamHash("MESH1")

        // Wrong team hash ignored
        val foreign = SafetyRopePacket(SafetyRopePacket.computeTeamHash("OTHER"), 0, 1, 2, true, false, false, true, 42.0, 140.0)
        assertTrue(sm.onPacketReceived(foreign, -55, 1_000L).isEmpty())
        assertEquals(0, sm.pendingRelayCount())

        // Valid packet with waitForMe & SOS triggers immediate events and queues relay
        val pkt = SafetyRopePacket(hash, 0, seq = 7, ttl = 3, true, sosAlert = true, waitForMe = true, hasGps = true, 42.862, 140.687, 1100, 5, 55)
        val events = sm.onPacketReceived(pkt, -70, 10_000L)
        assertTrue(events.any { it is RopeAlertEvent.WaitForMe })
        assertTrue(events.any { it is RopeAlertEvent.PeerSos })
        assertEquals(1, sm.pendingRelayCount())
        val relayed = sm.drainNextRelayPacket()
        assertNotNull(relayed)
        assertEquals(2, relayed!!.ttl)

        // Duplicate seq ignored within 10s
        assertTrue(sm.onPacketReceived(pkt, -65, 11_000L).isEmpty())
        assertEquals(0, sm.pendingRelayCount())

        // Offline 3D overlay conversion
        val live = sm.toLiveMemberLocations()
        assertEquals(1, live.size)
        assertEquals(42.862, live[0].lat, 1e-6)
        assertEquals(5_000L, live[0].updatedAtMs)
        assertTrue(live[0].displayName.contains("SOS"))

        // Same seq accepted after >= 10s (handles peer restart seq reset)
        assertTrue(sm.onPacketReceived(pkt, -62, 21_000L).isEmpty())
        assertEquals(1, sm.pendingRelayCount())
        assertEquals(-62, sm.peerForSlot(0)?.lastRssi)
    }

    @Test
    fun ropeQrInviteRoundTrips() {
        val uri = TeamQrHelper.encodeRopeInvite("rope26", 3, "Niseko Tree Run")
        val parsed = TeamQrHelper.parseRopeInvite(uri)
        assertNotNull(parsed)
        assertEquals("ROPE26", parsed!!.code)
        assertEquals(3, parsed.slot)
        assertEquals("Niseko Tree Run", parsed.teamName)
        assertNull(TeamQrHelper.parseRopeInvite("skiresort3d://join/DEMO26"))
    }

    @Test
    fun stateMachineRejectsOutOfOrderPacketsAndHandles8BitSeqWraparound() {
        val sm = SafetyRopeStateMachine(teamCode = "WRAP26", mySlot = 2, myName = "Kenji")
        val hash = SafetyRopePacket.computeTeamHash("WRAP26")

        // Initial seq = 10
        sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 10, ttl = 2, true, sosAlert = false, waitForMe = false, hasGps = true, 42.860, 140.680, 1000, 0, 80),
            rssi = -65,
            nowMs = 1_000L,
        )
        sm.drainNextRelayPacket()

        // Stale/out-of-order seq = 9 within 10s must be ignored without overwriting lat/lon or re-relaying
        val staleEvents = sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 9, ttl = 2, true, sosAlert = true, waitForMe = true, hasGps = true, 40.000, 139.000, 500, 0, 20),
            rssi = -90,
            nowMs = 2_000L,
        )
        assertTrue(staleEvents.isEmpty())
        assertEquals(0, sm.pendingRelayCount())
        assertEquals(42.860, sm.peerForSlot(0)!!.lat!!, 1e-6)
        assertEquals(-65, sm.peerForSlot(0)!!.lastRssi)

        // Advance to seq = 255 -> seq = 0 -> seq = 1 (8-bit wrap-around: delta = 1) must be accepted
        sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 255, ttl = 2, true, false, false, true, 42.861, 140.681, 1010, 0, 79),
            rssi = -66,
            nowMs = 15_000L, // > 10s gap resets seq window to 255
        )
        sm.drainNextRelayPacket()

        sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 0, ttl = 2, true, false, false, true, 42.862, 140.682, 1020, 0, 78),
            rssi = -64,
            nowMs = 16_000L,
        )
        assertEquals(1, sm.pendingRelayCount())
        assertEquals(42.862, sm.peerForSlot(0)!!.lat!!, 1e-6)
        sm.drainNextRelayPacket()

        // Now at seq = 0, a delayed seq = 255 (delta = 255 >= 128) must be rejected
        sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 255, ttl = 2, true, false, false, true, 41.000, 140.000, 900, 0, 50),
            rssi = -85,
            nowMs = 17_000L,
        )
        assertEquals(0, sm.pendingRelayCount())
        assertEquals(42.862, sm.peerForSlot(0)!!.lat!!, 1e-6)

        // Boundary check: from seq = 0, delta = 128 is rejected, delta = 127 is accepted
        sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 128, ttl = 2, true, false, false, true, 41.500, 140.500, 950, 0, 60),
            rssi = -70,
            nowMs = 18_000L,
        )
        assertEquals(0, sm.pendingRelayCount())
        assertEquals(42.862, sm.peerForSlot(0)!!.lat!!, 1e-6)

        sm.onPacketReceived(
            SafetyRopePacket(hash, 0, seq = 127, ttl = 2, true, false, false, true, 42.865, 140.685, 1050, 0, 77),
            rssi = -63,
            nowMs = 19_000L,
        )
        assertEquals(1, sm.pendingRelayCount())
        assertEquals(42.865, sm.peerForSlot(0)!!.lat!!, 1e-6)
    }
}
