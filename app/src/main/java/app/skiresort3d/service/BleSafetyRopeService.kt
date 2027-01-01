package app.skiresort3d.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.IBinder
import android.os.ParcelUuid
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import app.skiresort3d.MainActivity
import app.skiresort3d.R
import app.skiresort3d.data.ble.RopeAlertEvent
import app.skiresort3d.data.ble.RopeDirection
import app.skiresort3d.data.ble.RopePeerStatus
import app.skiresort3d.data.ble.SafetyRopePacket
import app.skiresort3d.data.ble.SafetyRopeStateMachine
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.team.LiveMemberLocation
import app.skiresort3d.ui.safety.readDeviceBatteryPct
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class SafetyRopeUiState(
    val isActive: Boolean = false,
    val teamCode: String = "",
    val teamName: String = "",
    val mySlot: Int = 0,
    val myName: String = "",
    val nextInviteSlot: Int = 1,
    val timeoutSec: Int = 30,
    val waitForMe: Boolean = false,
    val sosAlert: Boolean = false,
    val listenOnly: Boolean = false,
    val statusError: String? = null,
    val prevPeer: RopePeerStatus? = null,
    val nextPeer: RopePeerStatus? = null,
    val allPeers: List<RopePeerStatus> = emptyList(),
    val lastAlertText: String? = null,
    val bleLocations: List<LiveMemberLocation> = emptyList(),
)

object BleSafetyRopeBridge {
    private val _state = MutableStateFlow(SafetyRopeUiState())
    val state: StateFlow<SafetyRopeUiState> = _state.asStateFlow()

    @Volatile
    var locationProvider: (() -> UserLocation?)? = null

    fun setState(next: SafetyRopeUiState) {
        _state.value = next
    }

    fun hasBlePermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
}

/**
 * Offline BLE Safety Rope foreground service.
 * Uses connectionless 24-byte manufacturer data advertising + filtered scanning
 * with multi-hop TTL relay so teammates stay linked in tree runs / whiteouts with zero cell signal.
 */
class BleSafetyRopeService : Service() {
    private val ropeLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var stateMachine: SafetyRopeStateMachine? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var scanner: BluetoothLeScanner? = null
    private var toneGenerator: ToneGenerator? = null
    private var tickJob: Job? = null
    private var mySeq: Int = 0
    private var isAdvertising: Boolean = false
    private var isScanning: Boolean = false
    private var listenOnly: Boolean = false
    private var waitForMe: Boolean = false
    private var sosAlert: Boolean = false
    private var nextInviteSlot: Int = 1
    private var teamName: String = "Rope Squad"
    private var lastAlertText: String? = null
    private var boostedScan: Boolean = false
    @Volatile
    private var lastStartupError: String? = null

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            if (errorCode != AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED) {
                synchronized(ropeLock) {
                    isAdvertising = false
                }
            }
        }
    }

    private val lastIosGattReadMs = ConcurrentHashMap<String, Long>()
    private val activeGatts = ConcurrentHashMap.newKeySet<BluetoothGatt>()

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val record = result.scanRecord ?: return
            val payload = record.getManufacturerSpecificData(SafetyRopePacket.MANUFACTURER_ID)
            if (payload != null) {
                ingestRawPayload(payload, result.rssi)
                return
            }
            val serviceUuids = record.serviceUuids ?: return
            if (serviceUuids.any { it.uuid == IOS_SERVICE_UUID }) {
                pollIosPeerGatt(result.device, result.rssi)
            }
        }
    }

    private fun ingestRawPayload(payload: ByteArray, rssi: Int) {
        val pkt = SafetyRopePacket.decode(payload) ?: return
        val nowMs = System.currentTimeMillis()
        val events = synchronized(ropeLock) {
            val sm = stateMachine ?: return@synchronized emptyList()
            sm.onPacketReceived(pkt, rssi, nowMs)
        }
        if (events.isNotEmpty()) {
            handleEvents(events)
        }
        publishState()
    }

    @SuppressLint("MissingPermission")
    private fun pollIosPeerGatt(device: BluetoothDevice, rssi: Int) {
        val address = device.address ?: return
        val nowMs = System.currentTimeMillis()
        val last = lastIosGattReadMs[address] ?: 0L
        if (nowMs - last < IOS_GATT_POLL_COOLDOWN_MS) return
        lastIosGattReadMs[address] = nowMs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val closed = AtomicBoolean(false)
            val gattRef = arrayOfNulls<BluetoothGatt>(1)
            val closeGatt: (BluetoothGatt?) -> Unit = { g ->
                if (closed.compareAndSet(false, true)) {
                    if (g != null) activeGatts.remove(g)
                    runCatching { g?.disconnect() }
                    runCatching { g?.close() }
                }
            }
            val timeoutJob = scope.launch {
                delay(5_000L)
                closeGatt(gattRef[0])
            }
            val gatt = device.connectGatt(
                this,
                false,
                object : BluetoothGattCallback() {
                    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                        if (status != BluetoothGatt.GATT_SUCCESS) {
                            timeoutJob.cancel()
                            closeGatt(gatt)
                            return
                        }
                        if (newState == BluetoothProfile.STATE_CONNECTED) {
                            if (closed.get()) {
                                closeGatt(gatt)
                                return
                            }
                            runCatching { gatt.discoverServices() }.onFailure {
                                timeoutJob.cancel()
                                closeGatt(gatt)
                            }
                        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                            timeoutJob.cancel()
                            closeGatt(gatt)
                        }
                    }

                    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                        if (status != BluetoothGatt.GATT_SUCCESS || closed.get()) {
                            timeoutJob.cancel()
                            closeGatt(gatt)
                            return
                        }
                        val ch = gatt.getService(IOS_SERVICE_UUID)?.getCharacteristic(IOS_PACKET_CHAR_UUID)
                        if (ch != null) {
                            runCatching { gatt.readCharacteristic(ch) }.onFailure {
                                timeoutJob.cancel()
                                closeGatt(gatt)
                            }
                        } else {
                            timeoutJob.cancel()
                            closeGatt(gatt)
                        }
                    }

                    @Deprecated("Deprecated in API 33")
                    override fun onCharacteristicRead(
                        gatt: BluetoothGatt,
                        characteristic: BluetoothGattCharacteristic,
                        status: Int,
                    ) {
                        timeoutJob.cancel()
                        if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == IOS_PACKET_CHAR_UUID) {
                            @Suppress("DEPRECATION")
                            val value = characteristic.value
                            if (value != null) ingestRawPayload(value, rssi)
                        }
                        closeGatt(gatt)
                    }

                    override fun onCharacteristicRead(
                        gatt: BluetoothGatt,
                        characteristic: BluetoothGattCharacteristic,
                        value: ByteArray,
                        status: Int,
                    ) {
                        timeoutJob.cancel()
                        if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == IOS_PACKET_CHAR_UUID) {
                            ingestRawPayload(value, rssi)
                        }
                        closeGatt(gatt)
                    }
                },
                BluetoothDevice.TRANSPORT_LE,
            )
            gattRef[0] = gatt
            if (gatt != null) {
                activeGatts.add(gatt)
                if (closed.get()) closeGatt(gatt)
            }
            if (gattRef[0] == null) {
                timeoutJob.cancel()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val code = intent.getStringExtra(EXTRA_CODE).orEmpty().trim().uppercase()
                val slot = intent.getIntExtra(EXTRA_SLOT, 0).coerceIn(0, 15)
                val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "Skier" }
                val timeoutSec = intent.getIntExtra(EXTRA_TIMEOUT_SEC, 30).coerceIn(30, 90)
                synchronized(ropeLock) {
                    teamName = intent.getStringExtra(EXTRA_TEAM_NAME).orEmpty().ifBlank { "Rope Squad" }
                    nextInviteSlot = (slot + 1).coerceIn(1, 15)
                    waitForMe = false
                    sosAlert = false
                    lastAlertText = null
                }
                startRope(code, slot, name, timeoutSec)
            }
            ACTION_SET_TIMEOUT -> {
                val timeoutSec = intent.getIntExtra(EXTRA_TIMEOUT_SEC, 30).coerceIn(30, 90)
                synchronized(ropeLock) {
                    stateMachine?.timeoutSec = timeoutSec
                }
                publishState()
            }
            ACTION_SET_WAIT -> {
                val flag = intent.getBooleanExtra(EXTRA_FLAG, false)
                synchronized(ropeLock) {
                    waitForMe = flag
                }
                broadcastOwnPacketNow()
                publishState()
            }
            ACTION_SET_SOS -> {
                val flag = intent.getBooleanExtra(EXTRA_FLAG, false)
                synchronized(ropeLock) {
                    sosAlert = flag
                }
                broadcastOwnPacketNow()
                publishState()
            }
            ACTION_BUMP_INVITE_SLOT -> {
                synchronized(ropeLock) {
                    nextInviteSlot = (nextInviteSlot + 1).coerceIn(1, 15)
                }
                publishState()
            }
            ACTION_STOP -> stopRopeAndSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun failStart(message: String, removeForeground: Boolean = false) {
        lastStartupError = message
        BleSafetyRopeBridge.setState(SafetyRopeUiState(isActive = false, statusError = message))
        if (removeForeground) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        }
        stopSelf()
    }

    @SuppressLint("MissingPermission")
    private fun startRope(code: String, slot: Int, myName: String, timeoutSec: Int) {
        lastStartupError = null
        if (code.length < 4) {
            failStart("Invalid rope code")
            return
        }
        if (!BleSafetyRopeBridge.hasBlePermissions(this)) {
            failStart("Bluetooth permission required")
            return
        }

        val notif = buildOngoingNotification(code, timeoutSec)
        val hasLocationPerm = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val fgType = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (hasLocationPerm) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            else -> 0
        }
        val fgResult = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, NOTIF_ONGOING_ID, notif, fgType)
            } else {
                startForeground(NOTIF_ONGOING_ID, notif)
            }
        }.recoverCatching { err ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && fgType != ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) {
                Log.w(TAG, "startForeground with type $fgType failed, retrying CONNECTED_DEVICE only", err)
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ONGOING_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                )
            } else {
                throw err
            }
        }
        fgResult.onFailure { err ->
            Log.e(TAG, "startForeground failed", err)
            failStart(err.message ?: "Cannot start foreground service")
            return
        }

        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = bm?.adapter
        if (adapter == null || !adapter.isEnabled) {
            failStart("Bluetooth is turned off", removeForeground = true)
            return
        }

        val bleAdv = runCatching {
            if (adapter.isMultipleAdvertisementSupported) adapter.bluetoothLeAdvertiser else null
        }.getOrNull()
        val bleScanner = runCatching { adapter.bluetoothLeScanner }.getOrNull()
        synchronized(ropeLock) {
            stateMachine = SafetyRopeStateMachine(
                teamCode = code,
                mySlot = slot,
                myName = myName,
                timeoutSec = timeoutSec,
            )
            advertiser = bleAdv
            listenOnly = (bleAdv == null)
            scanner = bleScanner
        }

        startScanning(lowLatency = false)
        startLoop()
        publishState()
    }

    private fun hasAdvertisePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun safeStopAdvertising() {
        val adv = synchronized(ropeLock) {
            if (!isAdvertising) return
            isAdvertising = false
            advertiser
        } ?: return
        if (!hasAdvertisePermission()) return
        try {
            adv.stopAdvertising(advertiseCallback)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        } catch (_: Throwable) {
            // Adapter already turned off
        }
    }

    @SuppressLint("MissingPermission")
    private fun startScanning(lowLatency: Boolean) {
        val sc = synchronized(ropeLock) { scanner } ?: return
        stopScanning()
        val mfgFilter = ScanFilter.Builder()
            .setManufacturerData(
                SafetyRopePacket.MANUFACTURER_ID,
                byteArrayOf(SafetyRopePacket.MAGIC_0, SafetyRopePacket.MAGIC_1),
                byteArrayOf(0xFF.toByte(), 0xFF.toByte()),
            )
            .build()
        val iosFilter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(IOS_SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED)
            .setReportDelay(0)
            .build()
        runCatching {
            sc.startScan(listOf(mfgFilter, iosFilter), settings, scanCallback)
            synchronized(ropeLock) {
                isScanning = true
                boostedScan = lowLatency
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanning() {
        val sc = synchronized(ropeLock) {
            if (!isScanning) return
            isScanning = false
            scanner
        } ?: return
        runCatching { sc.stopScan(scanCallback) }
    }

    @SuppressLint("MissingPermission")
    private fun advertisePayload(payload: ByteArray) {
        val adv = synchronized(ropeLock) {
            if (listenOnly) return
            advertiser
        } ?: return
        if (!hasAdvertisePermission()) return
        try {
            synchronized(ropeLock) {
                if (isAdvertising) {
                    runCatching { adv.stopAdvertising(advertiseCallback) }
                    isAdvertising = false
                }
            }
            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(false)
                .setTimeout(0)
                .build()
            val data = AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false)
                .addManufacturerData(SafetyRopePacket.MANUFACTURER_ID, payload)
                .build()
            adv.startAdvertising(settings, data, advertiseCallback)
            synchronized(ropeLock) {
                isAdvertising = true
            }
        } catch (_: SecurityException) {
            synchronized(ropeLock) { isAdvertising = false }
        } catch (_: Throwable) {
            synchronized(ropeLock) { isAdvertising = false }
        }
    }

    private fun buildOwnPacket(): SafetyRopePacket? {
        val (teamHash, slot, seq, waitFlag, sosFlag) = synchronized(ropeLock) {
            val sm = stateMachine ?: return null
            mySeq = (mySeq + 1) and 0xFF
            RopePacketHeader(sm.teamHash, sm.mySlot, mySeq, waitForMe, sosAlert)
        }
        val loc = BleSafetyRopeBridge.locationProvider?.invoke()
        val ageSec = loc?.let { ((System.currentTimeMillis() - it.timestampMs) / 1000L).toInt().coerceIn(0, 65535) } ?: 0
        return SafetyRopePacket(
            teamHash = teamHash,
            memberSlot = slot,
            seq = seq,
            ttl = SafetyRopePacket.MAX_TTL,
            isCaptain = slot == 0,
            sosAlert = sosFlag,
            waitForMe = waitFlag,
            hasGps = loc != null,
            lat = loc?.lat ?: 0.0,
            lon = loc?.lon ?: 0.0,
            eleM = loc?.ele?.toInt() ?: 0,
            ageSec = ageSec,
            batteryPct = readDeviceBatteryPct(applicationContext),
        )
    }

    private data class RopePacketHeader(
        val teamHash: Int,
        val slot: Int,
        val seq: Int,
        val waitFlag: Boolean,
        val sosFlag: Boolean,
    )

    private fun broadcastOwnPacketNow() {
        buildOwnPacket()?.let { advertisePayload(it.encode()) }
    }

    private fun startLoop() {
        tickJob?.cancel()
        tickJob = scope.launch {
            var tick = 0
            while (isActive) {
                val (hasSm, relay) = synchronized(ropeLock) {
                    val sm = stateMachine ?: return@synchronized false to null
                    val nextRelay = if (tick % 2 == 1) sm.drainNextRelayPacket() else null
                    true to nextRelay
                }
                if (!hasSm) break
                val pkt = relay ?: buildOwnPacket()
                if (pkt != null) {
                    advertisePayload(pkt.encode())
                }

                val nowMs = System.currentTimeMillis()
                val (events, anyLost, currentBoosted) = synchronized(ropeLock) {
                    val sm = stateMachine ?: return@synchronized Triple(emptyList<RopeAlertEvent>(), false, boostedScan)
                    val evts = sm.evaluateTick(nowMs)
                    val lost = sm.peerForSlot(sm.prevNeighborSlot())?.lostSec?.let { it > 0 } == true ||
                        sm.peerForSlot(sm.nextNeighborSlot())?.lostSec?.let { it > 0 } == true
                    Triple(evts, lost, boostedScan)
                }
                if (events.isNotEmpty()) {
                    handleEvents(events)
                }

                if (anyLost && !currentBoosted) {
                    startScanning(lowLatency = true)
                } else if (!anyLost && currentBoosted) {
                    startScanning(lowLatency = false)
                }

                publishState()
                tick++
                delay(2_000L)
            }
        }
    }

    private fun handleEvents(events: List<RopeAlertEvent>) {
        if (events.isEmpty()) return
        for (evt in events) {
            when (evt) {
                is RopeAlertEvent.NeighborLost -> {
                    val dirLabel = if (evt.direction == RopeDirection.FRONT) "前方" else "後方"
                    val msg = "$dirLabel ${evt.name} 已斷線 ${evt.lostSec}s，請停下來確認！"
                    synchronized(ropeLock) { lastAlertText = msg }
                    triggerAlertFeedback(msg, urgent = true)
                }
                is RopeAlertEvent.NeighborRecovered -> {
                    synchronized(ropeLock) { lastAlertText = "${evt.name} 已恢復連線" }
                }
                is RopeAlertEvent.WaitForMe -> {
                    val msg = "${evt.name} 請求：等我一下！"
                    synchronized(ropeLock) { lastAlertText = msg }
                    triggerAlertFeedback(msg, urgent = false)
                }
                is RopeAlertEvent.PeerSos -> {
                    val msg = "SOS！隊友 ${evt.name} 發出緊急求助！"
                    synchronized(ropeLock) { lastAlertText = msg }
                    triggerAlertFeedback(msg, urgent = true)
                }
            }
        }
    }

    private fun triggerAlertFeedback(message: String, urgent: Boolean) {
        // Vibration (distinct pattern for urgent disconnect / SOS)
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            val pattern = if (urgent) longArrayOf(0, 350, 150, 350, 150, 500) else longArrayOf(0, 220, 120, 220)
            vib?.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
        // Short audio tone (audible through helmet earbuds)
        runCatching {
            val tone = if (urgent) ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD else ToneGenerator.TONE_PROP_BEEP2
            val tg = synchronized(ropeLock) {
                toneGenerator ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85).also { toneGenerator = it }
            }
            tg.startTone(tone, if (urgent) 450 else 250)
        }
        // High-priority alert notification
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val n = NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(if (urgent) "安全繩警報" else "安全繩通知")
                .setContentText(message)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIF_ALERT_ID, n)
        }
    }

    private fun publishState() {
        val snapshot = synchronized(ropeLock) {
            val sm = stateMachine ?: return
            SafetyRopeUiState(
                isActive = true,
                teamCode = sm.teamCode,
                teamName = teamName,
                mySlot = sm.mySlot,
                myName = sm.myName,
                nextInviteSlot = nextInviteSlot,
                timeoutSec = sm.timeoutSec,
                waitForMe = waitForMe,
                sosAlert = sosAlert,
                listenOnly = listenOnly,
                statusError = null,
                prevPeer = sm.peerForSlot(sm.prevNeighborSlot()),
                nextPeer = sm.peerForSlot(sm.nextNeighborSlot()),
                allPeers = sm.peerStatuses(),
                lastAlertText = lastAlertText,
                bleLocations = sm.toLiveMemberLocations(),
            )
        }
        BleSafetyRopeBridge.setState(snapshot)
    }

    private fun closeAllActiveGatts() {
        val snapshot = activeGatts.toList()
        activeGatts.clear()
        snapshot.forEach { gatt ->
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
    }

    private fun stopRopeAndSelf() {
        tickJob?.cancel()
        closeAllActiveGatts()
        stopScanning()
        safeStopAdvertising()
        synchronized(ropeLock) {
            stateMachine = null
        }
        lastStartupError = null
        BleSafetyRopeBridge.setState(SafetyRopeUiState(isActive = false))
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        tickJob?.cancel()
        closeAllActiveGatts()
        stopScanning()
        safeStopAdvertising()
        synchronized(ropeLock) {
            stateMachine = null
            runCatching { toneGenerator?.release() }
            toneGenerator = null
        }
        BleSafetyRopeBridge.setState(SafetyRopeUiState(isActive = false, statusError = lastStartupError))
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ONGOING_ID, "BLE Safety Rope", NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERT_ID, "Safety Rope Alerts", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    private fun buildOngoingNotification(code: String, timeoutSec: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, BleSafetyRopeService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ONGOING_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("BLE 安全繩運作中 ($code)")
            .setContentText("斷線提醒 ${timeoutSec}s · 免行動網路")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    companion object {
        private const val TAG = "BleSafetyRopeService"
        private const val CHANNEL_ONGOING_ID = "ble_safety_rope_ongoing"
        private const val CHANNEL_ALERT_ID = "ble_safety_rope_alert"
        private const val NOTIF_ONGOING_ID = 5002
        private const val NOTIF_ALERT_ID = 5003

        private const val ACTION_START = "app.skiresort3d.ROPE_START"
        private const val ACTION_STOP = "app.skiresort3d.ROPE_STOP"
        private const val ACTION_SET_TIMEOUT = "app.skiresort3d.ROPE_TIMEOUT"
        private const val ACTION_SET_WAIT = "app.skiresort3d.ROPE_WAIT"
        private const val ACTION_SET_SOS = "app.skiresort3d.ROPE_SOS"
        private const val ACTION_BUMP_INVITE_SLOT = "app.skiresort3d.ROPE_BUMP_SLOT"

        private const val EXTRA_CODE = "code"
        private const val EXTRA_SLOT = "slot"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_TEAM_NAME = "team_name"
        private const val EXTRA_TIMEOUT_SEC = "timeout_sec"
        private const val EXTRA_FLAG = "flag"

        val IOS_SERVICE_UUID: UUID = UUID.fromString("53523344-0000-1000-8000-00805F9B34FB")
        val IOS_PACKET_CHAR_UUID: UUID = UUID.fromString("53523344-0001-1000-8000-00805F9B34FB")
        private const val IOS_GATT_POLL_COOLDOWN_MS = 4_000L

        fun start(
            context: Context,
            teamCode: String,
            teamName: String,
            mySlot: Int,
            myName: String,
            timeoutSec: Int = 30,
        ) {
            val trimmedCode = teamCode.trim().uppercase()
            if (trimmedCode.length < 4) {
                BleSafetyRopeBridge.setState(SafetyRopeUiState(isActive = false, statusError = "Invalid rope code"))
                return
            }
            if (!BleSafetyRopeBridge.hasBlePermissions(context)) {
                BleSafetyRopeBridge.setState(SafetyRopeUiState(isActive = false, statusError = "Bluetooth permission required"))
                return
            }
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            if (adapter == null || !adapter.isEnabled) {
                BleSafetyRopeBridge.setState(SafetyRopeUiState(isActive = false, statusError = "Bluetooth is turned off"))
                return
            }
            val intent = Intent(context, BleSafetyRopeService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CODE, trimmedCode)
                putExtra(EXTRA_TEAM_NAME, teamName)
                putExtra(EXTRA_SLOT, mySlot)
                putExtra(EXTRA_NAME, myName)
                putExtra(EXTRA_TIMEOUT_SEC, timeoutSec)
            }
            runCatching {
                context.startForegroundService(intent)
            }.onFailure { err ->
                BleSafetyRopeBridge.setState(
                    SafetyRopeUiState(isActive = false, statusError = err.message ?: "Cannot start foreground service"),
                )
            }
        }

        fun setTimeout(context: Context, timeoutSec: Int) {
            if (!BleSafetyRopeBridge.state.value.isActive) return
            runCatching {
                context.startService(Intent(context, BleSafetyRopeService::class.java).apply {
                    action = ACTION_SET_TIMEOUT
                    putExtra(EXTRA_TIMEOUT_SEC, timeoutSec)
                })
            }
        }

        fun setWaitForMe(context: Context, enabled: Boolean) {
            if (!BleSafetyRopeBridge.state.value.isActive) return
            runCatching {
                context.startService(Intent(context, BleSafetyRopeService::class.java).apply {
                    action = ACTION_SET_WAIT
                    putExtra(EXTRA_FLAG, enabled)
                })
            }
        }

        fun setSos(context: Context, enabled: Boolean) {
            if (!BleSafetyRopeBridge.state.value.isActive) return
            runCatching {
                context.startService(Intent(context, BleSafetyRopeService::class.java).apply {
                    action = ACTION_SET_SOS
                    putExtra(EXTRA_FLAG, enabled)
                })
            }
        }

        fun bumpInviteSlot(context: Context) {
            if (!BleSafetyRopeBridge.state.value.isActive) return
            runCatching {
                context.startService(Intent(context, BleSafetyRopeService::class.java).apply {
                    action = ACTION_BUMP_INVITE_SLOT
                })
            }
        }

        fun stop(context: Context) {
            if (!BleSafetyRopeBridge.state.value.isActive) return
            runCatching {
                context.startService(Intent(context, BleSafetyRopeService::class.java).apply {
                    action = ACTION_STOP
                })
            }.onFailure {
                runCatching { context.stopService(Intent(context, BleSafetyRopeService::class.java)) }
            }
        }
    }
}
