package com.soundconnect.poster.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import com.soundconnect.poster.model.CodecType
import com.soundconnect.poster.model.HeadphoneUiState
import com.soundconnect.poster.model.HudAction
import com.soundconnect.poster.model.HudEvent
import com.soundconnect.poster.model.NcMode
import com.soundconnect.poster.model.RemotePlaybackState
import com.soundconnect.poster.model.SonyHeadphoneModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Dual-protocol Sony MDR Bluetooth RFCOMM client (Protocol V2 primary for WH-XB910N,
 * WH-CH720N, WH-CH520, and WI-C100, with V1 fallback) featuring:
 * - Stop-and-Wait ACK flow control
 * - Automatic Sony model detection (firmware CONNECT_RET_DEVICE_INFO + BT name fallback)
 * - Real-time DSEE status (VALID vs INVALID on LDAC vs OFF)
 * - Real-time A2DP kHz & bit depth via ACTION_CODEC_CONFIG_CHANGED + connectedDevices
 * - Live Multipoint Playback metadata & remote transport control (PLAY_*)
 */
class SonyMdrClient(private val context: Context) {

    private enum class ProtocolVersion { V2, V1 }

    companion object {
        private const val TAG = "SonyMdrClient"

        // Official Sony MDR RFCOMM Service UUIDs
        private val SONY_MDR_V2_UUID: UUID = UUID.fromString("956C7B26-D49A-4BA8-B03F-B17D393CB6E2")
        private val SONY_MDR_V1_UUID: UUID = UUID.fromString("96CC203E-5068-46AD-B32D-E316F5E069BA")

        private const val START_MARKER = 0x3E
        private const val END_MARKER = 0x3C
        private const val ESCAPE_MARKER = 0x3D

        private const val DATA_TYPE_ACK = 0x01
        private const val DATA_TYPE_MDR = 0x0C
        private const val DATA_TYPE_MDR_NO2 = 0x0E

        // Handshake
        private const val CMD_CONNECT_GET_PROTOCOL_INFO = 0x00
        private const val CMD_CONNECT_GET_DEVICE_INFO = 0x04
        private const val CMD_CONNECT_RET_DEVICE_INFO = 0x05
        private const val CMD_CONNECT_GET_SUPPORT_FUNCTION = 0x06
        private const val CMD_CONNECT_RET_SUPPORT_FUNCTION = 0x07

        // MDR V2 Table 1: Common Status (Codec & Real-Time Upscaling Effect)
        private const val V2_COMMON_GET_STATUS = 0x12
        private const val V2_COMMON_RET_STATUS = 0x13
        private const val V2_COMMON_NTFY_STATUS = 0x15
        private const val V2_COMMON_TYPE_AUDIO_CODEC = 0x02
        private const val V2_COMMON_TYPE_UPSCALING_EFFECT = 0x03

        // MDR V2 Table 1: Power & Battery
        private const val V2_POWER_GET_STATUS = 0x22
        private const val V2_POWER_RET_STATUS = 0x23
        private const val V2_POWER_NTFY_STATUS = 0x25
        private const val V2_POWER_TYPE_BATTERY = 0x00
        private const val V2_POWER_TYPE_POWER_OFF = 0x03
        private const val V2_POWER_TYPE_BATTERY_WITH_THRESHOLD = 0x08

        // Shared NCASM & Audio Param
        private const val CMD_NCASM_GET_CAPABILITY = 0x60
        private const val CMD_NCASM_RET_CAPABILITY = 0x61
        private const val CMD_NCASM_GET_STATUS = 0x62
        private const val CMD_NCASM_RET_STATUS = 0x63
        private const val CMD_NCASM_NTFY_STATUS = 0x65
        private const val CMD_NCASM_GET_PARAM = 0x66
        private const val CMD_NCASM_RET_PARAM = 0x67
        private const val CMD_NCASM_SET_PARAM = 0x68
        private const val CMD_NCASM_NTFY_PARAM = 0x69

        private const val CMD_AUDIO_GET_PARAM = 0xE6
        private const val CMD_AUDIO_RET_PARAM = 0xE7
        private const val CMD_AUDIO_NTFY_PARAM = 0xE9

        // MDR V2 Playback Controller (Multipoint Now Playing + Remote Control)
        private const val CMD_PLAY_GET_STATUS = 0xA2
        private const val CMD_PLAY_RET_STATUS = 0xA3
        private const val CMD_PLAY_SET_STATUS = 0xA4
        private const val CMD_PLAY_NTFY_STATUS = 0xA5
        private const val CMD_PLAY_GET_PARAM = 0xA6
        private const val CMD_PLAY_RET_PARAM = 0xA7
        private const val CMD_PLAY_NTFY_PARAM = 0xA9

        // PlaybackControl values for PLAY_SET_STATUS
        const val PLAY_CTRL_PAUSE = 0x01
        const val PLAY_CTRL_TRACK_UP = 0x02
        const val PLAY_CTRL_TRACK_DOWN = 0x03
        const val PLAY_CTRL_PLAY = 0x07

        // Legacy V1
        private const val V1_COMMON_GET_BATTERY = 0x10
        private const val V1_COMMON_RET_BATTERY = 0x11
        private const val V1_COMMON_NTFY_BATTERY = 0x13
        private const val V1_AUDIO_GET_CODEC = 0x18
        private const val V1_AUDIO_RET_CODEC = 0x19
        private const val V1_AUDIO_NTFY_CODEC = 0x1B
        private const val V1_COMMON_SET_POWER_OFF = 0x22
        private const val V1_COMMON_NTFY_POWER_OFF = 0x23

        // Sony AudioCodec values
        private const val CODEC_SBC = 0x01
        private const val CODEC_AAC = 0x02
        private const val CODEC_LDAC = 0x10

        // Broadcast actions
        private const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        private const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
        private const val ACTION_CODEC_CONFIG_CHANGED = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"

        // Known Xiaomi Sound Pocket MACs (rename-proof detection alongside name matching)
        private val XIAOMI_SOUND_POCKET_MACS = setOf(
            "AC:EF:92:CB:1C:38",
            "AC:EF:92:DD:C0:BD"
        )

        // Official Apple AirPods Accessory Protocol (AAP) Service UUID (normal + byte-reversed)
        private val APPLE_AIRPODS_UUID_1: UUID = UUID.fromString("74EC2172-0BAD-4D01-8F77-997B2BE0722A")
        private val APPLE_AIRPODS_UUID_2: UUID = UUID.fromString("2A72E02B-7B99-778F-014D-AD0B7221EC74")

        private const val PREFS_NAME = "soundconnect_prefs"
        private const val KEY_TWS_STEREO = "xiaomi_tws_stereo"
        private const val KEY_AIRPODS_AUTO_PAUSE = "airpods_auto_pause"
    }

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val coroutineErrorHandler = CoroutineExceptionHandler { _, throwable ->
        Log.w(TAG, "Recovered from background BT exception: ${throwable.message}")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineErrorHandler)
    private val sendMutex = Mutex()
    private val connectMutex = Mutex()
    private val writeLock = Any()
    private val _state = MutableStateFlow(
        HeadphoneUiState(
            isTwsStereoMode = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_TWS_STEREO, false),
            airPods = com.soundconnect.poster.model.AirPodsTelemetry(
                autoPauseEnabled = true
            )
        )
    )
    val state: StateFlow<HeadphoneUiState> = _state.asStateFlow()

    private val _debugLogs = MutableStateFlow<List<String>>(emptyList())
    val debugLogs: StateFlow<List<String>> = _debugLogs.asStateFlow()

    private val airPodsBleMonitor by lazy {
        AirPodsBleMonitor(
            context = context,
            scope = scope,
            adapterProvider = { bluetoothAdapter },
            isAirPodsConnectedProvider = {
                val st = _state.value
                st.model == SonyHeadphoneModel.AIRPODS_3 && st.isConnected && !st.isPoweredOff
            },
            isAutoPauseEnabledProvider = { true },
            onTelemetryUpdate = { telemetry ->
                _state.update { cur ->
                    if (cur.model != SonyHeadphoneModel.AIRPODS_3) return@update cur
                    val activePodBattery = listOfNotNull(telemetry.leftBattery, telemetry.rightBattery)
                        .minOrNull()
                    val anyPodCharging = telemetry.leftCharging || telemetry.rightCharging
                    cur.copy(
                        batteryLevel = activePodBattery ?: cur.batteryLevel,
                        isCharging = anyPodCharging,
                        airPods = telemetry.copy(
                            autoPauseEnabled = true,
                            pingingSide = null
                        )
                    )
                }
            },
            onDebugLog = { msg -> recordTextDebugLine(msg) }
        )
    }

    private val airPodsSonarPlayer by lazy {
        AirPodsSonarPlayer(scope = scope) { activeSide ->
            _state.update { cur ->
                cur.copy(airPods = cur.airPods.copy(pingingSide = activeSide))
            }
        }
    }

    fun debugSummaryHeader(): String {
        val st = _state.value
        if (st.model == SonyHeadphoneModel.AIRPODS_3) {
            val ap = st.airPods
            return "Model=AIRPODS_3 (0x${ap.modelHex}) | BLE=${if (ap.hasLiveBle) "LIVE" else "WAIT"} [${airPodsBleMonitor.activeStrategy.name}] (rssi=${ap.rssi}) | L=${ap.leftBattery ?: "--"}% R=${ap.rightBattery ?: "--"}% C=${ap.caseBattery ?: "--"}% | ${ap.wearSummary}"
        }
        val typeHex = "0x%02X".format(lastNcInquiredType)
        val detHex = detectedNcInquiredType?.let { "0x%02X".format(it) } ?: "null"
        return "Model=${st.model.name} | Proto=${activeProtocol.name} | ncType=$typeHex (init=$hasReceivedInitialNc, det=$detHex) | mode=${st.ncMode.name} | asmId=$lastAsmId amt=$lastAsmAmount"
    }

    private fun recordTextDebugLine(message: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val line = "$ts $message"
        Log.d(TAG, line)
        _debugLogs.update { cur -> (cur + line).takeLast(32) }
    }

    private fun recordDebugFrame(dir: String, payload: ByteArray) {
        if (payload.isEmpty()) return
        val cmd = payload[0].toInt() and 0xFF
        val relevant = (cmd == CMD_CONNECT_RET_SUPPORT_FUNCTION) || (cmd in 0x60..0x69)
        if (!relevant) return
        val hex = payload.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        recordTextDebugLine("$dir $hex")
    }

    fun queryNcAsmNow() {
        scope.launch {
            val out = activeOutput ?: return@launch
            if (activeProtocol == ProtocolVersion.V2) {
                val probeTypes = buildList {
                    if (hasReceivedInitialNc) add(lastNcInquiredType)
                    if (_state.value.model == SonyHeadphoneModel.WH_XB910N) add(0x16)
                    add(0x17)
                    add(0x16)
                    add(0x15)
                    add(0x13)
                }.distinct()
                for (t in probeTypes) {
                    sendCommandWithAck(out, byteArrayOf(CMD_NCASM_GET_PARAM.toByte(), t.toByte()))
                    delay(110L)
                    if (hasReceivedInitialNc && lastNcInquiredType == t) {
                        sendCommandWithAck(out, byteArrayOf(CMD_NCASM_GET_STATUS.toByte(), t.toByte()))
                        delay(80L)
                        sendCommandWithAck(out, byteArrayOf(CMD_NCASM_GET_CAPABILITY.toByte(), t.toByte()))
                        break
                    }
                }
            } else {
                sendCommandWithAck(out, byteArrayOf(CMD_NCASM_GET_PARAM.toByte(), 0x02))
            }
        }
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    }

    @Volatile
    private var a2dpProxy: BluetoothA2dp? = null
    @Volatile
    private var rfcommSocket: BluetoothSocket? = null
    @Volatile
    private var activeOutput: OutputStream? = null
    private var connectionJob: Job? = null
    private var isReceiverRegistered = false
    @Volatile
    private var activeDeviceAddress: String? = null
    @Volatile
    private var activeProtocol: ProtocolVersion = ProtocolVersion.V2
    private var outSeqNum = 0
    @Volatile
    private var pendingAck: CompletableDeferred<Int>? = null
    private var hasReceivedInitialNc = false
    private var detectedNcInquiredType: Int? = null
    private var lastNcInquiredType: Int = 0x17
    private var lastAsmId: Int = 0x00
    private var lastAsmAmount: Int = 20
    @Volatile
    private var lastAmbientEnforceMs: Long = 0L
    private var detectedPlayInquiredType: Int = 0x01
    @Volatile
    private var supportFunctionsDeferred: CompletableDeferred<Unit>? = null

    // Tracks whether Android A2DP has delivered real sample rate / bit depth for the current codec
    private var hasLiveA2dpSpecs = false
    private var hasReceivedUpscalingEffect = false

    private val a2dpListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = proxy as? BluetoothA2dp
                refreshA2dpTelemetry()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null
            }
        }
    }

    private val btReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }

            when (action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    if (isSupportedAudioDevice(device)) {
                        activeDeviceAddress = device?.address
                        hasLiveA2dpSpecs = false
                        hasReceivedUpscalingEffect = false
                        val detectedModel = detectModelFromDevice(device)
                        val resolvedModel = detectedModel ?: _state.value.model
                        _state.update { cur ->
                            val adjustedCodec = when {
                                !resolvedModel.usesSonyMdr -> resolvedModel.defaultCodec
                                !resolvedModel.supportsLdac && cur.codec == CodecType.LDAC -> CodecType.AAC
                                else -> cur.codec
                            }
                            cur.copy(
                                model = resolvedModel,
                                isConnected = true,
                                isPoweredOff = false,
                                deviceName = resolveDisplayName(device, resolvedModel),
                                codec = adjustedCodec,
                                sampleRateLabel = defaultSampleRate(adjustedCodec),
                                bitDepthLabel = defaultBitDepth(adjustedCodec),
                                dseeEnabled = if (!resolvedModel.usesSonyMdr) false else cur.dseeEnabled,
                                remotePlayback = if (!resolvedModel.usesSonyMdr) RemotePlaybackState() else cur.remotePlayback,
                                lastHudEvent = HudEvent(HudAction.POWER_ON)
                            )
                        }
                        readStandardBattery(device)
                        refreshA2dpTelemetry()
                        if (resolvedModel.usesSonyMdr) {
                            airPodsBleMonitor.stopScanning()
                            connectMdrAsync(device)
                        } else {
                            cancelMdrConnection()
                            if (resolvedModel == SonyHeadphoneModel.AIRPODS_3) {
                                airPodsBleMonitor.startScanning()
                            } else {
                                airPodsBleMonitor.stopScanning()
                            }
                        }
                    }
                }

                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    if (isSupportedAudioDevice(device) || (device != null && device.address == activeDeviceAddress)) {
                        val disconnectedAddr = device?.address
                        if (disconnectedAddr == null || disconnectedAddr == activeDeviceAddress) {
                            cancelMdrConnection()
                            airPodsSonarPlayer.stop()
                            hasLiveA2dpSpecs = false
                            _state.update {
                                it.copy(
                                    isConnected = false,
                                    isPoweredOff = true,
                                    remotePlayback = RemotePlaybackState(),
                                    lastHudEvent = HudEvent(HudAction.POWER_OFF)
                                )
                            }
                            // If another supported device (Sony, Xiaomi, or AirPods) is still connected, switch to it
                            scanAndConnect(forceReconnect = false)
                        }
                    }
                }

                ACTION_BATTERY_LEVEL_CHANGED -> {
                    if (isSupportedAudioDevice(device) || (device != null && device.address == activeDeviceAddress)) {
                        val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                        if (level in 0..100) {
                            _state.update { it.copy(batteryLevel = level) }
                        }
                    }
                }

                ACTION_CODEC_CONFIG_CHANGED -> {
                    val isTargetSupported = if (device != null) {
                        isSupportedAudioDevice(device) || device.address == activeDeviceAddress
                    } else {
                        _state.value.isConnected
                    }
                    if (!isTargetSupported) return

                    val statusObj: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(
                            BluetoothCodecStatus.EXTRA_CODEC_STATUS,
                            BluetoothCodecStatus::class.java
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra("android.bluetooth.extra.CODEC_STATUS")
                    }
                    if (statusObj != null) {
                        applyCodecStatusObject(statusObj, device)
                    } else {
                        refreshA2dpTelemetry()
                    }
                    if (_state.value.model.usesSonyMdr) {
                        queryCodecAndUpscalingOverMdr()
                    }
                }

                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED -> {
                    if (device != null && !isSupportedAudioDevice(device) && device.address != activeDeviceAddress) {
                        return
                    }
                    if (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED &&
                        device != null &&
                        isSupportedAudioDevice(device)
                    ) {
                        val a2dpState = intent.getIntExtra(
                            BluetoothProfile.EXTRA_STATE,
                            BluetoothProfile.STATE_DISCONNECTED
                        )
                        if (a2dpState == BluetoothProfile.STATE_CONNECTED) {
                            scanAndConnect(forceReconnect = false)
                        }
                    }
                    refreshA2dpTelemetry()
                    if (_state.value.model.usesSonyMdr) {
                        queryCodecAndUpscalingOverMdr()
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        registerReceivers()
        if (a2dpProxy == null) {
            try {
                bluetoothAdapter?.getProfileProxy(context, a2dpListener, BluetoothProfile.A2DP)
            } catch (e: SecurityException) {
                Log.w(TAG, "Missing Bluetooth permission for A2DP proxy", e)
            }
        }
        scanAndConnect(forceReconnect = false)
    }

    @SuppressLint("MissingPermission")
    fun scanAndConnect(forceReconnect: Boolean = false) {
        scope.launch {
            val adapter = bluetoothAdapter ?: return@launch
            if (!adapter.isEnabled) return@launch

            val bonded = try {
                adapter.bondedDevices
            } catch (e: SecurityException) {
                Log.w(TAG, "BLUETOOTH_CONNECT not granted yet", e)
                return@launch
            } ?: return@launch

            val connectedA2dp = try {
                a2dpProxy?.connectedDevices.orEmpty()
            } catch (_: Exception) {
                emptyList()
            }

            // Prefer actively connected supported audio device (A2DP connected first, then ACL connected)
            val target = connectedA2dp.firstOrNull { isSupportedAudioDevice(it) }
                ?: bonded.firstOrNull { isSupportedAudioDevice(it) && isDeviceConnected(it) }
                ?: bonded.firstOrNull { it.address == activeDeviceAddress && isSupportedAudioDevice(it) }
                ?: bonded.firstOrNull { isSonyHeadset(it) }
                ?: bonded.firstOrNull { isSupportedAudioDevice(it) }
                ?: return@launch

            val previousAddress = activeDeviceAddress
            val switchedDevice = previousAddress != null && previousAddress != target.address
            activeDeviceAddress = target.address
            val connected = connectedA2dp.any { it.address == target.address } || isDeviceConnected(target)
            if (switchedDevice) {
                hasLiveA2dpSpecs = false
                hasReceivedUpscalingEffect = false
            }

            val detectedModel = detectModelFromDevice(target)
            val resolvedModel = detectedModel ?: _state.value.model
            _state.update { cur ->
                val adjustedCodec = when {
                    !resolvedModel.usesSonyMdr -> resolvedModel.defaultCodec
                    !resolvedModel.supportsLdac && cur.codec == CodecType.LDAC -> CodecType.AAC
                    switchedDevice && resolvedModel.supportsLdac -> CodecType.LDAC
                    else -> cur.codec
                }
                cur.copy(
                    model = resolvedModel,
                    deviceName = resolveDisplayName(target, resolvedModel),
                    isConnected = connected,
                    isPoweredOff = !connected,
                    codec = adjustedCodec,
                    sampleRateLabel = if (!hasLiveA2dpSpecs || switchedDevice) defaultSampleRate(adjustedCodec) else cur.sampleRateLabel,
                    bitDepthLabel = if (!hasLiveA2dpSpecs || switchedDevice) defaultBitDepth(adjustedCodec) else cur.bitDepthLabel,
                    dseeEnabled = if (!resolvedModel.usesSonyMdr) false else cur.dseeEnabled,
                    remotePlayback = if (!resolvedModel.usesSonyMdr || !connected) RemotePlaybackState() else cur.remotePlayback
                )
            }
            readStandardBattery(target)
            refreshA2dpTelemetry()

            if (resolvedModel == SonyHeadphoneModel.AIRPODS_3) {
                cancelMdrConnection()
                airPodsBleMonitor.startScanning()
                return@launch
            } else {
                airPodsBleMonitor.stopScanning()
            }

            if (!connected || !resolvedModel.usesSonyMdr) {
                cancelMdrConnection()
                return@launch
            }

            // If we already have a live RFCOMM session (or active connect attempt) for this Sony headset,
            // keep it alive instead of tearing it down on every app switch!
            val alreadyLiveForDevice = !forceReconnect &&
                previousAddress == target.address &&
                connectionJob?.isActive == true &&
                rfcommSocket?.isConnected == true

            if (alreadyLiveForDevice) {
                queryCodecAndUpscalingOverMdr()
            } else if (forceReconnect || connectionJob?.isActive != true || previousAddress != target.address) {
                connectMdrAsync(target)
            }
        }
    }

    private fun cancelMdrConnection() {
        connectionJob?.cancel()
        connectionJob = null
        closeSocket()
    }

    fun toggleTwsStereoMode() {
        _state.update { cur ->
            val next = !cur.isTwsStereoMode
            prefs.edit().putBoolean(KEY_TWS_STEREO, next).apply()
            cur.copy(isTwsStereoMode = next)
        }
    }

    fun toggleAirPodsAutoPause() {
        _state.update { cur ->
            val next = !cur.airPods.autoPauseEnabled
            prefs.edit().putBoolean(KEY_AIRPODS_AUTO_PAUSE, next).apply()
            cur.copy(airPods = cur.airPods.copy(autoPauseEnabled = next))
        }
    }

    fun pingAirPod(side: String) {
        if (_state.value.model != SonyHeadphoneModel.AIRPODS_3) return
        airPodsSonarPlayer.ping(side)
    }

    fun notifyManualPlaybackToggle() {
        airPodsBleMonitor.clearManualPauseOverride()
    }

    fun ensureBleMonitorRunning() {
        if (_state.value.model == SonyHeadphoneModel.AIRPODS_3) {
            airPodsBleMonitor.startScanning(forceRestart = false)
        }
    }

    fun refreshBleMonitor() {
        if (_state.value.model == SonyHeadphoneModel.AIRPODS_3) {
            airPodsBleMonitor.startScanning(forceRestart = true)
        }
    }

    /**
     * Sends real Sony MDR NCASM_SET_PARAM (0x68) to switch between Noise Cancelling,
     * Ambient Sound, and Off on ANC-capable Sony models (WH-XB910N, WH-CH720N).
     */
    fun setNcMode(mode: NcMode) {
        val currentState = _state.value
        if (!currentState.model.usesSonyMdr || !currentState.model.supportsAnc) return

        // Optimistic UI update so App, Widgets, and Notification react instantaneously
        // (No centered HUD popup for NC / AMB / OFF)
        _state.update { cur ->
            cur.copy(ncMode = mode)
        }

        scope.launch {
            var output = activeOutput
            if (output == null) {
                // If tapped from widget/notification while socket is idle, reconnect briefly first
                scanAndConnect(forceReconnect = false)
                repeat(15) {
                    delay(120L)
                    output = activeOutput
                    if (output != null) return@repeat
                }
            }
            val liveOutput = output ?: return@launch

            val type = if (hasReceivedInitialNc) {
                lastNcInquiredType
            } else {
                detectedNcInquiredType ?: lastNcInquiredType
            }
            val payload = if (activeProtocol == ProtocolVersion.V2) {
                buildV2NcAsmSetPayload(type, mode)
            } else {
                buildV1NcAsmSetPayload(mode)
            }
            sendCommandWithAck(liveOutput, payload)

            // Confirm real hardware state back from headset so UI/Widgets/Notification stay in sync
            delay(220L)
            val confirmOutput = activeOutput ?: return@launch
            if (activeProtocol == ProtocolVersion.V2) {
                sendCommandWithAck(confirmOutput, byteArrayOf(CMD_NCASM_GET_PARAM.toByte(), type.toByte()))
            } else {
                sendCommandWithAck(confirmOutput, byteArrayOf(CMD_NCASM_GET_PARAM.toByte(), 0x02))
            }
        }
    }

    private fun buildV2NcAsmSetPayload(type: Int, mode: NcMode): ByteArray {
        // Always disable Focus on Voice (0x00 = NORMAL) and force Ambient Sound to max (20/20 = 0x14)
        val forcedAsmId = 0x00
        val forcedAsmAmount = 20
        // ValueChangeStatus byte[2] MUST always be 0x01 (CHANGED); 0x00 (UNDER_CHANGING) locks Sound Connect controls.
        return when (type) {
            0x16 -> when (mode) {
                // Hardware-verified on WH-XB910N: 8-byte payload!
                // [0x68, 0x16, 0x01(CHANGED), totalEffect(0|1), ncAsmMode(0=NC,1=ASM), 0x02(LEVEL_ADJ), asmId(0=NORMAL,1=VOICE), asmAmount(1..20)]
                NcMode.ANC -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    0x16,
                    0x01,
                    0x01,
                    0x00,
                    0x02,
                    forcedAsmId.toByte(),
                    forcedAsmAmount.toByte()
                )
                NcMode.AMBIENT -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    0x16,
                    0x01,
                    0x01,
                    0x01,
                    0x02,
                    forcedAsmId.toByte(),
                    forcedAsmAmount.toByte()
                )
                NcMode.OFF -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    0x16,
                    0x01,
                    0x00,
                    0x00,
                    0x02,
                    forcedAsmId.toByte(),
                    forcedAsmAmount.toByte()
                )
            }
            0x15, 0x17, 0x18, 0x19 -> when (mode) {
                // Hardware-verified on WH-CH720N / XM5 / ULT WEAR: 7-byte payload!
                // [0x68, type, 0x01(CHANGED), totalEffect(0|1), ncAsmMode(0=NC,1=ASM), asmId(0=NORMAL,1=VOICE), asmAmount(1..20)]
                NcMode.ANC -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    type.toByte(),
                    0x01,
                    0x01,
                    0x00,
                    0x00,
                    0x00
                )
                NcMode.AMBIENT -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    type.toByte(),
                    0x01,
                    0x01,
                    0x01,
                    forcedAsmId.toByte(),
                    forcedAsmAmount.toByte()
                )
                NcMode.OFF -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    type.toByte(),
                    0x01,
                    0x00,
                    0x00,
                    0x00,
                    0x00
                )
            }
            0x11, 0x12, 0x13, 0x14 -> when (mode) {
                NcMode.ANC -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    type.toByte(),
                    0x01,
                    0x01,
                    0x02,
                    0x00,
                    0x00
                )
                NcMode.AMBIENT -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    type.toByte(),
                    0x01,
                    0x01,
                    0x00,
                    forcedAsmId.toByte(),
                    forcedAsmAmount.toByte()
                )
                NcMode.OFF -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    type.toByte(),
                    0x01,
                    0x00,
                    0x00,
                    0x00,
                    0x00
                )
            }
            else -> when (mode) {
                NcMode.ANC -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    0x17,
                    0x01,
                    0x01,
                    0x00,
                    0x00,
                    0x00
                )
                NcMode.AMBIENT -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    0x17,
                    0x01,
                    0x01,
                    0x01,
                    forcedAsmId.toByte(),
                    forcedAsmAmount.toByte()
                )
                NcMode.OFF -> byteArrayOf(
                    CMD_NCASM_SET_PARAM.toByte(),
                    0x17,
                    0x01,
                    0x00,
                    0x00,
                    0x00,
                    0x00
                )
            }
        }
    }

    private fun buildV1NcAsmSetPayload(mode: NcMode): ByteArray {
        val effectOn = if (mode == NcMode.OFF) 0x00 else 0x01
        val ncValue = if (mode == NcMode.ANC) 0x02 else 0x00
        val forcedAsmId = 0x00
        val asmAmount = if (mode == NcMode.AMBIENT) 20 else 0x00
        return byteArrayOf(
            CMD_NCASM_SET_PARAM.toByte(),
            0x02,
            effectOn.toByte(),
            0x01,
            ncValue.toByte(),
            0x02,
            forcedAsmId.toByte(),
            asmAmount.toByte()
        )
    }

    fun sendRemotePlayPause(currentlyPlaying: Boolean) {
        val ctrl = if (currentlyPlaying) PLAY_CTRL_PAUSE else PLAY_CTRL_PLAY
        sendRemotePlaybackControl(ctrl)
    }

    fun sendRemoteNext() = sendRemotePlaybackControl(PLAY_CTRL_TRACK_UP)

    fun sendRemotePrevious() = sendRemotePlaybackControl(PLAY_CTRL_TRACK_DOWN)

    private fun sendRemotePlaybackControl(control: Int) {
        val output = activeOutput ?: return
        if (activeProtocol != ProtocolVersion.V2) return
        scope.launch {
            // PLAY_SET_STATUS: [0xA4, playInquiredType, EnableDisable.ENABLE (0x00), control]
            sendCommandWithAck(
                output,
                byteArrayOf(
                    CMD_PLAY_SET_STATUS.toByte(),
                    detectedPlayInquiredType.toByte(),
                    0x00,
                    control.toByte()
                )
            )
            delay(250)
            // Refresh status/param so UI updates promptly
            sendCommandWithAck(output, byteArrayOf(CMD_PLAY_GET_STATUS.toByte(), detectedPlayInquiredType.toByte()))
            sendCommandWithAck(output, byteArrayOf(CMD_PLAY_GET_PARAM.toByte(), detectedPlayInquiredType.toByte()))
        }
    }

    private fun registerReceivers() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(ACTION_BATTERY_LEVEL_CHANGED)
            addAction(ACTION_CODEC_CONFIG_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(btReceiver, filter)
        }
        isReceiverRegistered = true
    }

    @SuppressLint("MissingPermission")
    private fun isXiaomiSoundPocket(device: BluetoothDevice?): Boolean {
        if (device == null) return false
        val addr = device.address?.uppercase()
        if (addr != null && addr in XIAOMI_SOUND_POCKET_MACS) {
            return true
        }
        val name = try {
            device.name?.uppercase()
        } catch (_: SecurityException) {
            null
        }
        if (name != null && (name.contains("SOUND POCKET") || name.contains("MDZ-37-DB") || name.contains("XIAOMI SOUND"))) {
            return true
        }
        val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                device.alias?.uppercase()
            } catch (_: SecurityException) {
                null
            }
        } else {
            null
        }
        return alias != null && (alias.contains("SOUND POCKET") || alias.contains("MDZ-37-DB"))
    }

    @SuppressLint("MissingPermission")
    private fun isAirPodsDevice(device: BluetoothDevice?): Boolean {
        if (device == null) return false
        val uuids = try {
            device.uuids?.map { it.uuid }.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }
        if (APPLE_AIRPODS_UUID_1 in uuids || APPLE_AIRPODS_UUID_2 in uuids) {
            return true
        }
        val name = try {
            device.name?.uppercase()
        } catch (_: SecurityException) {
            null
        }
        if (name != null && name.contains("AIRPOD")) {
            return true
        }
        val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                device.alias?.uppercase()
            } catch (_: SecurityException) {
                null
            }
        } else {
            null
        }
        return alias != null && alias.contains("AIRPOD")
    }

    @SuppressLint("MissingPermission")
    private fun isSupportedAudioDevice(device: BluetoothDevice?): Boolean {
        return isSonyHeadset(device) || isXiaomiSoundPocket(device) || isAirPodsDevice(device)
    }

    @SuppressLint("MissingPermission")
    private fun isSonyHeadset(device: BluetoothDevice?): Boolean {
        if (device == null) return false
        val uuids = try {
            device.uuids?.map { it.uuid }.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }
        if (SONY_MDR_V2_UUID in uuids || SONY_MDR_V1_UUID in uuids) {
            return true
        }
        val name = try {
            device.name?.uppercase()
        } catch (_: SecurityException) {
            null
        } ?: return false
        return name.contains("WH-XB910N") || name.contains("XB910") ||
            name.contains("WH-CH720N") || name.contains("CH720") ||
            name.contains("WH-CH520") || name.contains("CH520") ||
            name.contains("WI-C100") || name.contains("WIC100") ||
            name.contains("WH-1000") || name.contains("WH-CH") ||
            name.contains("WI-C") || name.contains("ULT WEAR") ||
            name.contains("SONY")
    }

    private fun detectModelFromString(raw: String?): SonyHeadphoneModel? {
        if (raw.isNullOrBlank()) return null
        val up = raw.uppercase()
        return when {
            up.contains("AIRPOD") -> SonyHeadphoneModel.AIRPODS_3
            up.contains("SOUND POCKET") || up.contains("MDZ-37-DB") -> SonyHeadphoneModel.XIAOMI_SOUND_POCKET
            up.contains("WI-C100") || up.contains("WIC100") || up.contains("C100") -> SonyHeadphoneModel.WI_C100
            up.contains("WH-CH720") || up.contains("CH720") || up.contains("720N") -> SonyHeadphoneModel.WH_CH720N
            up.contains("WH-CH520") || up.contains("CH520") -> SonyHeadphoneModel.WH_CH520
            up.contains("WH-XB910") || up.contains("XB910") -> SonyHeadphoneModel.WH_XB910N
            else -> null
        }
    }

    @SuppressLint("MissingPermission")
    private fun detectModelFromDevice(device: BluetoothDevice?): SonyHeadphoneModel? {
        if (device == null) return null
        if (isXiaomiSoundPocket(device)) {
            return SonyHeadphoneModel.XIAOMI_SOUND_POCKET
        }
        if (isAirPodsDevice(device)) {
            return SonyHeadphoneModel.AIRPODS_3
        }
        val btName = try {
            device.name
        } catch (_: SecurityException) {
            null
        }
        detectModelFromString(btName)?.let { return it }

        val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                device.alias
            } catch (_: SecurityException) {
                null
            }
        } else {
            null
        }
        return detectModelFromString(alias)
    }

    private fun applyDetectedModel(model: SonyHeadphoneModel) {
        _state.update { cur ->
            val adjustedCodec = when {
                !model.usesSonyMdr -> model.defaultCodec
                !model.supportsLdac && cur.codec == CodecType.LDAC -> CodecType.AAC
                else -> cur.codec
            }
            cur.copy(
                model = model,
                codec = adjustedCodec,
                sampleRateLabel = if (!hasLiveA2dpSpecs) defaultSampleRate(adjustedCodec) else cur.sampleRateLabel,
                bitDepthLabel = if (!hasLiveA2dpSpecs) defaultBitDepth(adjustedCodec) else cur.bitDepthLabel
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolveDisplayName(
        device: BluetoothDevice?,
        fallbackModel: SonyHeadphoneModel = _state.value.model
    ): String {
        if (device == null) return fallbackModel.defaultDisplayName
        val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                device.alias
            } catch (_: SecurityException) {
                null
            }
        } else {
            null
        }
        if (!alias.isNullOrBlank()) return alias.trim()
        val name = try {
            device.name
        } catch (_: SecurityException) {
            null
        }
        return if (!name.isNullOrBlank()) name.trim() else fallbackModel.defaultDisplayName
    }

    private fun isDeviceConnected(device: BluetoothDevice): Boolean {
        return try {
            val method = device.javaClass.getMethod("isConnected")
            (method.invoke(device) as? Boolean) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun readStandardBattery(device: BluetoothDevice?) {
        if (device == null) return
        try {
            val method = device.javaClass.getMethod("getBatteryLevel")
            val level = method.invoke(device) as? Int ?: -1
            if (level in 0..100) {
                _state.update { it.copy(batteryLevel = level) }
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Reads current A2DP codec, sample rate (kHz) and bit depth (bit) strictly for connected
     * supported audio devices (Sony headsets & Xiaomi Sound Pocket).
     */
    @SuppressLint("MissingPermission")
    private fun refreshA2dpTelemetry() {
        val proxy = a2dpProxy ?: return
        val device = try {
            val connected = proxy.connectedDevices
            connected.firstOrNull { it.address == activeDeviceAddress && isSupportedAudioDevice(it) }
                ?: connected.firstOrNull { isSupportedAudioDevice(it) }
        } catch (_: Exception) {
            null
        } ?: return

        try {
            val getCodecStatus = proxy.javaClass.getMethod("getCodecStatus", BluetoothDevice::class.java)
            val statusObj = getCodecStatus.invoke(proxy, device) ?: return
            applyCodecStatusObject(statusObj, device)
        } catch (_: Exception) {
            // Some Android builds restrict getCodecStatus(); ACTION_CODEC_CONFIG_CHANGED still delivers live updates!
        }
    }

    private fun applyCodecStatusObject(statusObj: Any, device: BluetoothDevice?) {
        try {
            val codecTypeInt: Int
            val sampleRateInt: Int
            val bitsInt: Int

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && statusObj is BluetoothCodecStatus) {
                val cfg = statusObj.codecConfig ?: return
                codecTypeInt = cfg.codecType
                sampleRateInt = cfg.sampleRate
                bitsInt = cfg.bitsPerSample
            } else {
                val cfg = statusObj.javaClass.getMethod("getCodecConfig").invoke(statusObj) ?: return
                codecTypeInt = (cfg.javaClass.getMethod("getCodecType").invoke(cfg) as? Int) ?: -1
                sampleRateInt = (cfg.javaClass.getMethod("getSampleRate").invoke(cfg) as? Int) ?: 0
                bitsInt = (cfg.javaClass.getMethod("getBitsPerSample").invoke(cfg) as? Int) ?: 0
            }

            // Official BluetoothCodecConfig constants: 0=SBC, 1=AAC, 4=LDAC
            val mappedCodec = when (codecTypeInt) {
                4 -> CodecType.LDAC
                1 -> CodecType.AAC
                0 -> CodecType.SBC
                else -> _state.value.codec
            }

            val sampleLabel = when (sampleRateInt) {
                BluetoothCodecConfig.SAMPLE_RATE_44100 -> "44.1 kHz"
                BluetoothCodecConfig.SAMPLE_RATE_48000 -> "48 kHz"
                BluetoothCodecConfig.SAMPLE_RATE_88200 -> "88.2 kHz"
                BluetoothCodecConfig.SAMPLE_RATE_96000 -> "96 kHz"
                BluetoothCodecConfig.SAMPLE_RATE_176400 -> "176.4 kHz"
                BluetoothCodecConfig.SAMPLE_RATE_192000 -> "192 kHz"
                else -> null
            }

            val bitsLabel = when (bitsInt) {
                BluetoothCodecConfig.BITS_PER_SAMPLE_16 -> "16-bit"
                BluetoothCodecConfig.BITS_PER_SAMPLE_24 -> "24-bit"
                BluetoothCodecConfig.BITS_PER_SAMPLE_32 -> "32-bit"
                else -> null
            }

            if (sampleLabel != null || bitsLabel != null) {
                hasLiveA2dpSpecs = true
            }

            val detectedModel = detectModelFromDevice(device)
            _state.update { cur ->
                val resolvedModel = detectedModel ?: cur.model
                cur.copy(
                    model = resolvedModel,
                    isConnected = true,
                    isPoweredOff = false,
                    deviceName = if (device != null && isSupportedAudioDevice(device)) {
                        resolveDisplayName(device, resolvedModel)
                    } else {
                        cur.deviceName
                    },
                    codec = mappedCodec,
                    sampleRateLabel = sampleLabel ?: cur.sampleRateLabel,
                    bitDepthLabel = bitsLabel ?: cur.bitDepthLabel,
                    // On LDAC or non-Sony speakers, DSEE is never active
                    dseeEnabled = if (mappedCodec == CodecType.LDAC || !resolvedModel.usesSonyMdr) false else cur.dseeEnabled
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun defaultSampleRate(codec: CodecType): String =
        if (codec == CodecType.LDAC) "96 kHz" else "44.1 kHz"

    private fun defaultBitDepth(codec: CodecType): String =
        if (codec == CodecType.LDAC) "24-bit" else "16-bit"

    private fun queryCodecAndUpscalingOverMdr() {
        val output = activeOutput ?: return
        scope.launch {
            if (activeProtocol == ProtocolVersion.V2) {
                sendCommandWithAck(output, byteArrayOf(V2_COMMON_GET_STATUS.toByte(), V2_COMMON_TYPE_AUDIO_CODEC.toByte()))
                sendCommandWithAck(output, byteArrayOf(V2_COMMON_GET_STATUS.toByte(), V2_COMMON_TYPE_UPSCALING_EFFECT.toByte()))
            } else {
                sendCommandWithAck(output, byteArrayOf(V1_AUDIO_GET_CODEC.toByte(), 0x00))
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectMdrAsync(device: BluetoothDevice?) {
        if (device == null) return
        scope.launch {
            connectMutex.withLock {
                val previous = connectionJob
                if (previous != null) {
                    closeSocket()
                    previous.cancelAndJoin()
                }

                connectionJob = scope.launch {
                    hasReceivedInitialNc = false
                    hasReceivedUpscalingEffect = false
                    detectedNcInquiredType = null
                    outSeqNum = 0

                    var opened: Pair<BluetoothSocket, ProtocolVersion>? = null
                    for (attempt in 1..2) {
                        if (!isActive) return@launch
                        opened = openMdrSocket(device)
                        if (opened != null) break
                        delay(650)
                    }
                    if (opened == null || !isActive) {
                        try {
                            opened?.first?.close()
                        } catch (_: IOException) {
                        }
                        return@launch
                    }

                    val (socket, proto) = opened
                    rfcommSocket = socket
                    activeProtocol = proto

                    try {
                        val input = socket.inputStream
                        val output = socket.outputStream
                        activeOutput = output

                        val readerJob = launch { readLoop(input, output) }
                        // WH-XB910N RFCOMM needs a short settle window right after connect
                        delay(180L)

                        // 1. Sony MDR Handshake
                        sendCommandWithAck(output, byteArrayOf(CMD_CONNECT_GET_PROTOCOL_INFO.toByte(), 0x00))
                        sendCommandWithAck(output, byteArrayOf(CMD_CONNECT_GET_DEVICE_INFO.toByte(), 0x00))

                        if (proto == ProtocolVersion.V2) {
                            supportFunctionsDeferred = CompletableDeferred()
                            sendCommandWithAck(output, byteArrayOf(CMD_CONNECT_GET_SUPPORT_FUNCTION.toByte(), 0x00))
                            withTimeoutOrNull(750L) { supportFunctionsDeferred?.await() }

                            // 2. Battery
                            sendCommandWithAck(output, byteArrayOf(V2_POWER_GET_STATUS.toByte(), V2_POWER_TYPE_BATTERY.toByte()))
                            sendCommandWithAck(output, byteArrayOf(V2_POWER_GET_STATUS.toByte(), V2_POWER_TYPE_BATTERY_WITH_THRESHOLD.toByte()))

                            // 3. Active Codec + Real-Time DSEE Upscaling Effect Status
                            sendCommandWithAck(output, byteArrayOf(V2_COMMON_GET_STATUS.toByte(), V2_COMMON_TYPE_AUDIO_CODEC.toByte()))
                            sendCommandWithAck(output, byteArrayOf(V2_COMMON_GET_STATUS.toByte(), V2_COMMON_TYPE_UPSCALING_EFFECT.toByte()))

                            // 4. NC / Ambient Sound (probe real inquiredType: 0x16 for WH-XB910N, 0x17 for WH-CH720N/XM5)
                            if (detectedNcInquiredType != null || _state.value.model.supportsAnc) {
                                val probeTypes = buildList {
                                    if (_state.value.model == SonyHeadphoneModel.WH_XB910N) add(0x16)
                                    add(0x17)
                                    add(0x16)
                                    detectedNcInquiredType?.let { add(it) }
                                    add(0x15)
                                    add(0x13)
                                    add(0x14)
                                }.distinct()
                                for (t in probeTypes) {
                                    if (hasReceivedInitialNc) break
                                    sendCommandWithAck(output, byteArrayOf(CMD_NCASM_GET_PARAM.toByte(), t.toByte()))
                                    delay(140L)
                                }
                                if (hasReceivedInitialNc) {
                                    sendCommandWithAck(output, byteArrayOf(CMD_NCASM_GET_STATUS.toByte(), lastNcInquiredType.toByte()))
                                    delay(80L)
                                    sendCommandWithAck(output, byteArrayOf(CMD_NCASM_GET_CAPABILITY.toByte(), lastNcInquiredType.toByte()))
                                }
                            }

                            // 5. Multipoint Playback Controller Status & Track Metadata
                            sendCommandWithAck(output, byteArrayOf(CMD_PLAY_GET_STATUS.toByte(), detectedPlayInquiredType.toByte()))
                            sendCommandWithAck(output, byteArrayOf(CMD_PLAY_GET_PARAM.toByte(), detectedPlayInquiredType.toByte()))
                            if (detectedPlayInquiredType != 0x02) {
                                sendCommandWithAck(output, byteArrayOf(CMD_PLAY_GET_STATUS.toByte(), 0x02))
                                sendCommandWithAck(output, byteArrayOf(CMD_PLAY_GET_PARAM.toByte(), 0x02))
                            }
                        } else {
                            sendCommandWithAck(output, byteArrayOf(V1_COMMON_GET_BATTERY.toByte(), 0x00))
                            sendCommandWithAck(output, byteArrayOf(V1_AUDIO_GET_CODEC.toByte(), 0x00))
                            sendCommandWithAck(output, byteArrayOf(CMD_NCASM_GET_PARAM.toByte(), 0x02))
                            sendCommandWithAck(output, byteArrayOf(CMD_AUDIO_GET_PARAM.toByte(), 0x02))
                        }

                        // Light periodic refresh for codec + live DSEE status
                        val pollJob = launch {
                            try {
                                while (isActive && rfcommSocket === socket && socket.isConnected) {
                                    delay(4500L)
                                    if (!isActive || rfcommSocket !== socket) break
                                    if (proto == ProtocolVersion.V2) {
                                        sendCommandWithAck(output, byteArrayOf(V2_COMMON_GET_STATUS.toByte(), V2_COMMON_TYPE_AUDIO_CODEC.toByte()))
                                        sendCommandWithAck(output, byteArrayOf(V2_COMMON_GET_STATUS.toByte(), V2_COMMON_TYPE_UPSCALING_EFFECT.toByte()))
                                    } else {
                                        sendCommandWithAck(output, byteArrayOf(V1_AUDIO_GET_CODEC.toByte(), 0x00))
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.d(TAG, "MDR poll ended: ${e.message}")
                            }
                        }

                        readerJob.join()
                        pollJob.cancel()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG, "MDR RFCOMM session ended: ${e.message}")
                    } finally {
                        closeSocket(socket)
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openMdrSocket(device: BluetoothDevice): Pair<BluetoothSocket, ProtocolVersion>? {
        val advertised = try {
            device.uuids?.map { it.uuid }.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }

        val candidates = buildList {
            if (SONY_MDR_V2_UUID in advertised) add(SONY_MDR_V2_UUID to ProtocolVersion.V2)
            if (SONY_MDR_V1_UUID in advertised) add(SONY_MDR_V1_UUID to ProtocolVersion.V1)
            if (isEmpty()) {
                add(SONY_MDR_V2_UUID to ProtocolVersion.V2)
                add(SONY_MDR_V1_UUID to ProtocolVersion.V1)
            }
        }

        for ((uuid, proto) in candidates) {
            var sock: BluetoothSocket? = null
            try {
                sock = device.createRfcommSocketToServiceRecord(uuid)
                sock.connect()
                return sock to proto
            } catch (_: Exception) {
                try {
                    sock?.close()
                } catch (_: IOException) {
                }
            }
        }
        return null
    }

    private suspend fun sendCommandWithAck(output: OutputStream, payload: ByteArray) {
        sendMutex.withLock {
            recordDebugFrame("TX", payload)
            for (attempt in 0..1) {
                val deferred = CompletableDeferred<Int>()
                pendingAck = deferred
                if (!writePacket(output, DATA_TYPE_MDR, outSeqNum, payload)) {
                    pendingAck = null
                    return
                }

                val ackNextSeq = withTimeoutOrNull(850L) { deferred.await() }
                if (ackNextSeq != null) {
                    outSeqNum = ackNextSeq and 0x01
                    return
                }
                outSeqNum = 1 - (outSeqNum and 0x01)
            }
            pendingAck = null
        }
    }

    private suspend fun readLoop(input: InputStream, output: OutputStream) {
        val frameBuf = ByteArrayOutputStream()
        var inFrame = false
        var escaping = false
        val readChunk = ByteArray(512)

        try {
            while (currentCoroutineContext().isActive) {
                val count = input.read(readChunk)
                if (count < 0) break

                for (i in 0 until count) {
                    val b = readChunk[i].toInt() and 0xFF
                    when {
                        b == START_MARKER -> {
                            frameBuf.reset()
                            inFrame = true
                            escaping = false
                        }
                        b == END_MARKER && inFrame -> {
                            inFrame = false
                            handleUnescapedFrame(frameBuf.toByteArray(), output)
                        }
                        inFrame && b == ESCAPE_MARKER -> escaping = true
                        inFrame -> {
                            val actual = if (escaping) {
                                escaping = false
                                b or 0x10
                            } else {
                                b
                            }
                            frameBuf.write(actual)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Expected whenever the Bluetooth socket closes on disconnect, app exit, or reconnect
            Log.d(TAG, "MDR read loop closed: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected MDR read error: ${e.message}")
        }
    }

    private fun handleUnescapedFrame(frame: ByteArray, output: OutputStream) {
        if (frame.size < 7) return
        val dataType = frame[0].toInt() and 0xFF
        val seqNum = frame[1].toInt() and 0xFF
        val payloadLen = ((frame[2].toInt() and 0xFF) shl 24) or
            ((frame[3].toInt() and 0xFF) shl 16) or
            ((frame[4].toInt() and 0xFF) shl 8) or
            (frame[5].toInt() and 0xFF)

        if (payloadLen < 0 || frame.size < 6 + payloadLen + 1) return

        val expectedChecksum = frame[6 + payloadLen].toInt() and 0xFF
        var sum = 0
        for (i in 0 until (6 + payloadLen)) {
            sum = (sum + (frame[i].toInt() and 0xFF)) and 0xFF
        }
        if (sum != expectedChecksum) return

        when (dataType) {
            DATA_TYPE_ACK -> {
                pendingAck?.complete(seqNum and 0x01)
                pendingAck = null
            }

            DATA_TYPE_MDR -> {
                sendAck(output, 1 - (seqNum and 0x01))
                val payload = frame.copyOfRange(6, 6 + payloadLen)
                if (activeProtocol == ProtocolVersion.V2) {
                    parseV2Table1Payload(payload)
                } else {
                    parseV1Table1Payload(payload)
                }
            }

            DATA_TYPE_MDR_NO2 -> {
                sendAck(output, 1 - (seqNum and 0x01))
            }
        }
    }

    private fun parseDeviceInfoPayload(payload: ByteArray) {
        // [0x05, inquiredType(0x00 = MODEL_NAME), strLen, utf8...]
        if (payload.size < 4) return
        val inquiredType = payload[1].toInt() and 0xFF
        if (inquiredType != 0x00) return
        val len = payload[2].toInt() and 0xFF
        if (len <= 0 || 3 + len > payload.size) return
        val modelString = String(payload, 3, len, StandardCharsets.UTF_8).trim()
        detectModelFromString(modelString)?.let { applyDetectedModel(it) }
    }

    private fun parseV2Table1Payload(payload: ByteArray) {
        if (payload.isEmpty()) return
        recordDebugFrame("RX", payload)
        val cmd = payload[0].toInt() and 0xFF

        when (cmd) {
            CMD_CONNECT_RET_DEVICE_INFO -> {
                parseDeviceInfoPayload(payload)
            }

            CMD_CONNECT_RET_SUPPORT_FUNCTION -> {
                if (payload.size >= 3) {
                    val funcs = payload.drop(3).map { it.toInt() and 0xFF }.toSet()
                    detectedNcInquiredType = when {
                        0x6B in funcs -> 0x17
                        0x6D in funcs -> 0x19
                        0x69 in funcs -> 0x15
                        0x6A in funcs -> 0x16
                        0x67 in funcs -> 0x13
                        0x68 in funcs -> 0x14
                        0x65 in funcs -> 0x11
                        else -> null
                    }
                    detectedPlayInquiredType = when {
                        0xA2 in funcs -> 0x02
                        0xA3 in funcs -> 0x03
                        else -> 0x01
                    }
                }
                supportFunctionsDeferred?.complete(Unit)
            }

            V2_COMMON_RET_STATUS, V2_COMMON_NTFY_STATUS -> {
                if (payload.size < 3) return
                val inquiredType = payload[1].toInt() and 0xFF
                when (inquiredType) {
                    V2_COMMON_TYPE_AUDIO_CODEC -> {
                        applyCodecByte(payload[2].toInt() and 0xFF)
                    }
                    V2_COMMON_TYPE_UPSCALING_EFFECT -> {
                        // Real-time UpscalingEffectStatus: 0x00=OFF, 0x01=VALID (active now!), 0x02=INVALID (suspended e.g. LDAC)
                        if (payload.size >= 4) {
                            hasReceivedUpscalingEffect = true
                            val effectStatus = payload[3].toInt() and 0xFF
                            _state.update { it.copy(dseeEnabled = effectStatus == 0x01) }
                        }
                    }
                }
            }

            V2_POWER_RET_STATUS, V2_POWER_NTFY_STATUS -> {
                if (payload.size < 2) return
                val type = payload[1].toInt() and 0xFF
                when (type) {
                    V2_POWER_TYPE_BATTERY, V2_POWER_TYPE_BATTERY_WITH_THRESHOLD -> {
                        if (payload.size >= 4) {
                            val level = (payload[2].toInt() and 0xFF).coerceIn(0, 100)
                            val charging = (payload[3].toInt() and 0xFF) == 0x01
                            _state.update {
                                it.copy(
                                    isConnected = true,
                                    isPoweredOff = false,
                                    batteryLevel = level,
                                    isCharging = charging
                                )
                            }
                        }
                    }
                    V2_POWER_TYPE_POWER_OFF -> {
                        _state.update {
                            it.copy(
                                isConnected = false,
                                isPoweredOff = true,
                                remotePlayback = RemotePlaybackState(),
                                lastHudEvent = HudEvent(HudAction.POWER_OFF)
                            )
                        }
                    }
                }
            }

            CMD_NCASM_RET_PARAM, CMD_NCASM_NTFY_PARAM -> {
                parseV2NcAsm(cmd, payload)
            }

            CMD_AUDIO_RET_PARAM, CMD_AUDIO_NTFY_PARAM -> {
                // Only use setting fallback if UPSCALING_EFFECT hasn't been received AND codec is not LDAC
                if (payload.size >= 3 && (payload[1].toInt() and 0xFF) == 0x01) {
                    val settingOn = (payload[2].toInt() and 0xFF) != 0x00
                    if (!settingOn) {
                        _state.update { it.copy(dseeEnabled = false) }
                    } else if (!hasReceivedUpscalingEffect && _state.value.codec != CodecType.LDAC) {
                        _state.update { it.copy(dseeEnabled = true) }
                    }
                }
            }

            CMD_PLAY_RET_STATUS, CMD_PLAY_NTFY_STATUS -> {
                // [cmd, playInquiredType(0x01..0x03), EnableDisable, PlaybackStatus(1=PLAY, 2=PAUSE, 3=STOP)]
                if (payload.size >= 4) {
                    val type = payload[1].toInt() and 0xFF
                    if (type in 0x01..0x03) {
                        detectedPlayInquiredType = type
                        val pbStatus = payload[3].toInt() and 0xFF
                        val playing = pbStatus == 0x01
                        val stopped = pbStatus == 0x03
                        _state.update { cur ->
                            val rp = cur.remotePlayback
                            cur.copy(
                                remotePlayback = if (stopped) {
                                    RemotePlaybackState()
                                } else {
                                    rp.copy(
                                        isPlaying = playing,
                                        isActive = rp.title.isNotBlank() || playing
                                    )
                                }
                            )
                        }
                    }
                }
            }

            CMD_PLAY_RET_PARAM, CMD_PLAY_NTFY_PARAM -> {
                // [cmd, playInquiredType(0x01..0x03), 4x PlaybackName(status:1, len:1, utf8:len)]
                if (payload.size >= 4) {
                    val type = payload[1].toInt() and 0xFF
                    if (type in 0x01..0x03) {
                        detectedPlayInquiredType = type
                        val names = parseFourPlaybackNames(payload, startOffset = 2)
                        val title = names.getOrNull(0).orEmpty()
                        val album = names.getOrNull(1).orEmpty()
                        val artist = names.getOrNull(2).orEmpty()
                        _state.update { cur ->
                            val rp = cur.remotePlayback
                            cur.copy(
                                remotePlayback = rp.copy(
                                    isActive = title.isNotBlank(),
                                    title = title,
                                    album = album,
                                    artist = artist
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private fun parseFourPlaybackNames(payload: ByteArray, startOffset: Int): List<String> {
        val result = mutableListOf<String>()
        var idx = startOffset
        repeat(4) {
            if (idx + 2 > payload.size) {
                result.add("")
                return@repeat
            }
            val nameStatus = payload[idx].toInt() and 0xFF
            val len = payload[idx + 1].toInt() and 0xFF
            idx += 2
            if (idx + len > payload.size) {
                result.add("")
                return@repeat
            }
            val text = if (nameStatus == 0x02 && len > 0) {
                String(payload, idx, len, StandardCharsets.UTF_8).trim()
            } else {
                ""
            }
            idx += len
            result.add(text)
        }
        return result
    }

    private fun parseV2NcAsm(@Suppress("UNUSED_PARAMETER") cmd: Int, payload: ByteArray) {
        if (payload.size < 5) return
        val type = payload[1].toInt() and 0xFF
        lastNcInquiredType = type
        val totalEffectOn = (payload[3].toInt() and 0xFF) != 0x00
        val modeByte = payload[4].toInt() and 0xFF

        val newMode = when (type) {
            0x15, 0x16, 0x17, 0x18, 0x19 -> when {
                !totalEffectOn -> NcMode.OFF
                modeByte == 0x00 -> NcMode.ANC
                else -> NcMode.AMBIENT
            }
            0x11, 0x12, 0x13, 0x14 -> when {
                !totalEffectOn -> NcMode.OFF
                modeByte != 0x00 -> NcMode.ANC
                else -> NcMode.AMBIENT
            }
            0x01 -> if (totalEffectOn) NcMode.ANC else NcMode.OFF
            0x21, 0x22 -> if (totalEffectOn) NcMode.AMBIENT else NcMode.OFF
            else -> when {
                !totalEffectOn -> NcMode.OFF
                modeByte == 0x00 -> NcMode.ANC
                else -> NcMode.AMBIENT
            }
        }

        if (newMode == NcMode.AMBIENT) {
            // 0x16 (WH-XB910N) is 8 bytes: [cmd, 0x16, 0x01, effect, mode, 0x02(settingType), asmId, asmAmount]
            // 0x17 (WH-CH720N/XM5) is 7 bytes: [cmd, 0x17, 0x01, effect, mode, asmId, asmAmount]
            val isEightByteLayout = (type == 0x16 && payload.size >= 8)
            val rawAsmId = when {
                isEightByteLayout -> payload[6].toInt() and 0xFF
                payload.size >= 6 -> payload[5].toInt() and 0xFF
                else -> 0x00
            }
            val rawAmt = when {
                isEightByteLayout -> payload[7].toInt() and 0xFF
                payload.size >= 7 -> payload[6].toInt() and 0xFF
                else -> 20
            }
            if (rawAsmId in 0..1) lastAsmId = rawAsmId
            if (rawAmt in 1..20) lastAsmAmount = rawAmt

            // Automatically enforce Focus on Voice OFF (0x00) and max Ambient level (20/20)
            // on WH-CH720N (resets to 2/20 on reboot) & WH-XB910N (heals any corrupted flash value).
            val needsAmbientFix = (rawAsmId != 0x00) || (rawAmt != 20)
            val now = System.currentTimeMillis()
            if (needsAmbientFix && _state.value.model.supportsAnc && (now - lastAmbientEnforceMs > 1800L)) {
                lastAmbientEnforceMs = now
                scope.launch {
                    delay(120L)
                    val out = activeOutput ?: return@launch
                    if (_state.value.ncMode != NcMode.AMBIENT) return@launch
                    sendCommandWithAck(out, buildV2NcAsmSetPayload(type, NcMode.AMBIENT))
                }
            }
        } else {
            lastAmbientEnforceMs = 0L
        }

        hasReceivedInitialNc = true
        _state.update { current ->
            current.copy(ncMode = newMode)
        }
    }

    private fun parseV1Table1Payload(payload: ByteArray) {
        if (payload.isEmpty()) return
        recordDebugFrame("RX", payload)
        val cmd = payload[0].toInt() and 0xFF
        when (cmd) {
            CMD_CONNECT_RET_DEVICE_INFO -> {
                parseDeviceInfoPayload(payload)
            }
            V1_COMMON_RET_BATTERY, V1_COMMON_NTFY_BATTERY -> {
                if (payload.size >= 4) {
                    val level = (payload[2].toInt() and 0xFF).coerceIn(0, 100)
                    val charging = (payload[3].toInt() and 0xFF) == 0x01
                    _state.update {
                        it.copy(
                            isConnected = true,
                            isPoweredOff = false,
                            batteryLevel = level,
                            isCharging = charging
                        )
                    }
                }
            }
            V1_AUDIO_RET_CODEC, V1_AUDIO_NTFY_CODEC -> {
                if (payload.size >= 3) applyCodecByte(payload[2].toInt() and 0xFF)
            }
            CMD_NCASM_RET_PARAM, CMD_NCASM_NTFY_PARAM -> {
                if (payload.size >= 5) {
                    val effectOn = (payload[2].toInt() and 0xFF) != 0x00
                    val ncValue = payload[4].toInt() and 0xFF
                    val newMode = when {
                        !effectOn -> NcMode.OFF
                        ncValue != 0x00 -> NcMode.ANC
                        else -> NcMode.AMBIENT
                    }
                    if (newMode == NcMode.AMBIENT && payload.size >= 8) {
                        val rawAsmId = payload[6].toInt() and 0xFF
                        if (rawAsmId in 0..1) lastAsmId = rawAsmId
                        val amt = payload[7].toInt() and 0xFF
                        if (amt in 1..20) lastAsmAmount = amt
                    }
                    hasReceivedInitialNc = true
                    _state.update { cur ->
                        cur.copy(ncMode = newMode)
                    }
                }
            }
            CMD_AUDIO_RET_PARAM, CMD_AUDIO_NTFY_PARAM -> {
                if (payload.size >= 3 && (payload[1].toInt() and 0xFF) == 0x02) {
                    val enabled = (payload[2].toInt() and 0xFF) != 0x00
                    _state.update { it.copy(dseeEnabled = enabled && it.codec != CodecType.LDAC) }
                }
            }
            V1_COMMON_SET_POWER_OFF, V1_COMMON_NTFY_POWER_OFF -> {
                _state.update {
                    it.copy(
                        isConnected = false,
                        isPoweredOff = true,
                        remotePlayback = RemotePlaybackState(),
                        lastHudEvent = HudEvent(HudAction.POWER_OFF)
                    )
                }
            }
        }
    }

    private fun applyCodecByte(codecByte: Int) {
        val mapped = when (codecByte) {
            CODEC_LDAC -> CodecType.LDAC
            CODEC_AAC -> CodecType.AAC
            CODEC_SBC -> CodecType.SBC
            else -> return
        }
        val codecChanged = _state.value.codec != mapped
        if (codecChanged) {
            hasLiveA2dpSpecs = false
        }

        _state.update { cur ->
            cur.copy(
                codec = mapped,
                // Do NOT overwrite real A2DP sample rate / bit depth if A2DP already reported it for this codec!
                sampleRateLabel = if (!hasLiveA2dpSpecs || codecChanged) defaultSampleRate(mapped) else cur.sampleRateLabel,
                bitDepthLabel = if (!hasLiveA2dpSpecs || codecChanged) defaultBitDepth(mapped) else cur.bitDepthLabel,
                dseeEnabled = if (mapped == CodecType.LDAC) false else cur.dseeEnabled
            )
        }
        refreshA2dpTelemetry()

        // Re-check live DSEE upscaling effect whenever codec changes
        if (codecChanged && activeProtocol == ProtocolVersion.V2) {
            val out = activeOutput ?: return
            scope.launch {
                sendCommandWithAck(out, byteArrayOf(V2_COMMON_GET_STATUS.toByte(), V2_COMMON_TYPE_UPSCALING_EFFECT.toByte()))
            }
        }
    }

    private fun sendAck(output: OutputStream, seqNum: Int) {
        writePacket(output, DATA_TYPE_ACK, seqNum, ByteArray(0))
    }

    private fun writePacket(output: OutputStream, dataType: Int, seqNum: Int, payload: ByteArray): Boolean {
        val raw = ByteArrayOutputStream()
        raw.write(dataType)
        raw.write(seqNum)
        val len = payload.size
        raw.write((len shr 24) and 0xFF)
        raw.write((len shr 16) and 0xFF)
        raw.write((len shr 8) and 0xFF)
        raw.write(len and 0xFF)
        raw.write(payload)

        val rawBytes = raw.toByteArray()
        var checksum = 0
        for (b in rawBytes) {
            checksum = (checksum + (b.toInt() and 0xFF)) and 0xFF
        }

        val framed = ByteArrayOutputStream()
        framed.write(START_MARKER)
        for (b in rawBytes) {
            writeEscaped(framed, b.toInt() and 0xFF)
        }
        writeEscaped(framed, checksum)
        framed.write(END_MARKER)

        return synchronized(writeLock) {
            try {
                output.write(framed.toByteArray())
                output.flush()
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun writeEscaped(out: ByteArrayOutputStream, b: Int) {
        if (b == START_MARKER || b == END_MARKER || b == ESCAPE_MARKER) {
            out.write(ESCAPE_MARKER)
            out.write(b and 0xEF)
        } else {
            out.write(b)
        }
    }

    private fun closeSocket(targetSocket: BluetoothSocket? = null) {
        val current = rfcommSocket
        if (targetSocket != null && current !== targetSocket) {
            try {
                targetSocket.close()
            } catch (_: IOException) {
            }
            return
        }
        activeOutput = null
        pendingAck?.cancel()
        pendingAck = null
        supportFunctionsDeferred?.cancel()
        supportFunctionsDeferred = null
        try {
            current?.close()
        } catch (_: IOException) {
        }
        if (rfcommSocket === current) {
            rfcommSocket = null
        }
    }

    fun release() {
        connectionJob?.cancel()
        airPodsBleMonitor.stopScanning()
        airPodsSonarPlayer.stop()
        closeSocket()
        if (isReceiverRegistered) {
            try {
                context.unregisterReceiver(btReceiver)
            } catch (_: Exception) {
            }
            isReceiverRegistered = false
        }
        a2dpProxy?.let {
            try {
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.A2DP, it)
            } catch (_: Exception) {
            }
        }
        a2dpProxy = null
        scope.cancel()
    }
}
