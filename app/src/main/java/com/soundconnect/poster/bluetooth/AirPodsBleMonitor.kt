package com.soundconnect.poster.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.soundconnect.poster.media.MediaRepository
import com.soundconnect.poster.model.AirPodPlacement
import com.soundconnect.poster.model.AirPodsTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Passive, root-free Apple Continuity BLE Proximity Pairing (0x004C · type 0x07 · len 0x19)
 * scanner and decoder for Apple AirPods (3rd generation, Model ID 0x1320).
 *
 * Self-adapting multi-strategy BLE scanner modeled on CAPod / OpenPods:
 *  1. APPLE_BATCH   — Hardware 0x004C APCF filter + Legacy 1M PHY + Hardware Batching (1000ms)
 *  2. PROXIMITY_27B — OpenPods 27-byte [0x07, 0x19] hardware filter + Legacy 1M PHY + Direct (0ms)
 *  3. APPLE_DIRECT  — Hardware 0x004C APCF filter + Legacy 1M PHY + Direct (0ms)
 *  4. OPEN_LEGACY   — Software-only empty filter list + Legacy 1M PHY + Direct (0ms)
 *
 * Automatically rotates every 7s while waiting for telemetry (respecting Android's 5-scans/30s
 * throttle), locks onto and persists the winning strategy once genuine AirPods packets arrive,
 * parses raw AD bytes directly so duplicate 0x004C blocks are never dropped, and strictly filters
 * out non-AirPods models (e.g. Beats Flex 0x1020).
 */
class AirPodsBleMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val adapterProvider: () -> BluetoothAdapter?,
    private val isAirPodsConnectedProvider: () -> Boolean,
    private val isAutoPauseEnabledProvider: () -> Boolean,
    private val onTelemetryUpdate: (AirPodsTelemetry) -> Unit,
    private val onDebugLog: (String) -> Unit
) {
    enum class ScanStrategy {
        APPLE_DIRECT,
        PROXIMITY_27B,
        OPEN_LEGACY,
        APPLE_BATCH
    }

    companion object {
        private const val TAG = "AirPodsBleMonitor"
        private const val PREFS_NAME = "poster_airpods_ble"
        private const val KEY_WINNING_STRATEGY = "winning_strategy_v2"

        private const val APPLE_MANUFACTURER_ID = 0x004C
        private const val PROXIMITY_PAIRING_TYPE = 0x07
        private const val MIN_PROXIMITY_LEN = 0x08

        // Genuine Apple dual-pod AirPods Continuity Model IDs (explicitly excludes Beats Flex 0x1020,
        // BeatsX 0x0520, AirPods Max 0x0A20, etc.)
        private const val MODEL_AIRPODS_3 = 0x1320
        private val ALLOWED_AIRPODS_MODELS = setOf(
            0x1320, // AirPods (3rd generation)
            0x0220, // AirPods (1st generation)
            0x0F20, // AirPods (2nd generation)
            0x1920, // AirPods (4th generation)
            0x1B20, // AirPods (4th generation with ANC)
            0x0E20, // AirPods Pro (1st generation)
            0x1420, // AirPods Pro (2nd generation Lightning)
            0x2420  // AirPods Pro (2nd generation USB-C)
        )

        private const val MIN_ACCEPTABLE_RSSI = -100
        private const val STRONGEST_RSSI_TTL_MS = 12_000L
        private const val MULTI_BEACON_RSSI_WINDOW_DB = 18
        private const val AUTO_RESUME_WINDOW_MS = 90_000L
        private const val EAR_DEBOUNCE_MS = 120L
        private const val MIN_RESTART_INTERVAL_MS = 6_000L
        private const val STRATEGY_ROTATE_TIMEOUT_MS = 7_500L

        fun hasBleScanPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_SCAN
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
    }

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Volatile
    private var isScanning = false
    private var scanner: BluetoothLeScanner? = null
    private var lastScanStartMs: Long = 0L

    @Volatile
    var activeStrategy: ScanStrategy = loadSavedStrategy()
        private set
    private var strategyLocked: Boolean = false
    private var strategyWatchdogJob: Job? = null

    // Per-scan diagnostics counters
    private var totalCallbacksInWindow = 0
    private var applePacketsInWindow = 0
    private var proximityPacketsInWindow = 0
    private var sawAnyBlePacket = false

    // Multi-beacon merge state (pods in case vs pods in ear have separate randomized MACs)
    private var strongestRecentRssi: Int = -110
    private var strongestRssiSeenAtMs: Long = 0L
    private var hasSeenExactGen3: Boolean = false
    private var hasLiveAirPodsPacket: Boolean = false

    private var lastKnownCaseBattery: Int? = null
    private var lastKnownLeftBattery: Int? = null
    private var lastKnownRightBattery: Int? = null
    private var lastKnownLidOpen: Boolean = false

    private var lastLoggedHexPrefix: String = ""
    private var loggedSkippedModels = mutableSetOf<Int>()
    private var loggedCloseAppleKeys = mutableSetOf<String>()
    private var loggedFarAppleTypes = mutableSetOf<Int>()

    // Debounced Auto-Pause / Auto-Play state machine
    private var stableInEarCount: Int = -1
    private var pendingInEarCount: Int = -1
    private var earDebounceJob: Job? = null
    private var pausedByAutoAtMs: Long = 0L
    private var resumeTargetInEarCount: Int = 2

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { handleScanResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.w(TAG, "BLE scan failed with code=$errorCode in mode=$activeStrategy")
            isScanning = false
            onDebugLog("BLE ERR code=$errorCode ($activeStrategy)")
        }
    }

    private fun loadSavedStrategy(): ScanStrategy {
        val saved = prefs.getString(KEY_WINNING_STRATEGY, null)
        return ScanStrategy.entries.firstOrNull { it.name == saved } ?: ScanStrategy.APPLE_DIRECT
    }

    private fun saveWinningStrategy(strategy: ScanStrategy) {
        if (!strategyLocked || activeStrategy != strategy) {
            strategyLocked = true
            prefs.edit().putString(KEY_WINNING_STRATEGY, strategy.name).apply()
            onDebugLog("BLE LOCKED strategy=${strategy.name}")
        }
    }

    @SuppressLint("MissingPermission")
    fun startScanning(forceRestart: Boolean = false) {
        if (!hasBleScanPermission(context)) {
            onDebugLog("BLE SKIP (sin permiso BLUETOOTH_SCAN)")
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (isScanning) {
            if (!forceRestart) return
            if ((now - lastScanStartMs) < MIN_RESTART_INTERVAL_MS) return
            // If user manually tapped refresh while still waiting, advance to the next strategy
            if (!hasLiveAirPodsPacket) {
                activeStrategy = nextStrategy(activeStrategy)
            }
            stopScanningInternal(cancelWatchdog = true)
        }

        startWithStrategy(activeStrategy)
    }

    @SuppressLint("MissingPermission")
    private fun startWithStrategy(strategy: ScanStrategy) {
        val adapter = adapterProvider() ?: return
        if (!adapter.isEnabled) return
        val leScanner = adapter.bluetoothLeScanner ?: return

        val offloadFilter = try {
            adapter.isOffloadedFilteringSupported
        } catch (_: Exception) {
            false
        }
        val offloadBatch = try {
            adapter.isOffloadedScanBatchingSupported
        } catch (_: Exception) {
            false
        }

        val effectiveStrategy = if (strategy == ScanStrategy.APPLE_BATCH && !offloadBatch) {
            ScanStrategy.PROXIMITY_27B
        } else {
            strategy
        }
        activeStrategy = effectiveStrategy

        val filters = buildFiltersFor(effectiveStrategy)
        val settings = buildSettingsFor(effectiveStrategy, offloadBatch)

        try {
            leScanner.startScan(filters, settings, scanCallback)
            scanner = leScanner
            isScanning = true
            lastScanStartMs = SystemClock.elapsedRealtime()
            totalCallbacksInWindow = 0
            applePacketsInWindow = 0
            proximityPacketsInWindow = 0
            sawAnyBlePacket = false
            loggedSkippedModels.clear()
            loggedCloseAppleKeys.clear()
            loggedFarAppleTypes.clear()

            onDebugLog(
                "BLE ON [${effectiveStrategy.name}] offF=$offloadFilter offB=$offloadBatch API=${Build.VERSION.SDK_INT}"
            )
            scheduleStrategyWatchdog()
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing BLE scan permission", e)
            isScanning = false
            onDebugLog("BLE ERR SecurityException")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start BLE scan ($effectiveStrategy): ${e.message}")
            isScanning = false
            onDebugLog("BLE ERR ${effectiveStrategy.name}: ${e.javaClass.simpleName}")
            // Fallback immediately to OPEN_LEGACY if hardware filter rejected
            if (effectiveStrategy != ScanStrategy.OPEN_LEGACY) {
                startWithStrategy(ScanStrategy.OPEN_LEGACY)
            }
        }
    }

    private fun buildFiltersFor(strategy: ScanStrategy): List<ScanFilter>? {
        return when (strategy) {
            ScanStrategy.APPLE_BATCH,
            ScanStrategy.APPLE_DIRECT -> listOf(
                ScanFilter.Builder()
                    .setManufacturerData(APPLE_MANUFACTURER_ID, byteArrayOf())
                    .build()
            )
            ScanStrategy.PROXIMITY_27B -> {
                // Classic OpenPods / CAPod 27-byte hardware APCF filter for Apple Proximity Pairing
                val data = ByteArray(27)
                val mask = ByteArray(27)
                data[0] = PROXIMITY_PAIRING_TYPE.toByte()
                data[1] = 0x19.toByte()
                mask[0] = 0xFF.toByte()
                mask[1] = 0xFF.toByte()
                listOf(
                    ScanFilter.Builder()
                        .setManufacturerData(APPLE_MANUFACTURER_ID, data, mask)
                        .build()
                )
            }
            ScanStrategy.OPEN_LEGACY -> emptyList()
        }
    }

    private fun buildSettingsFor(strategy: ScanStrategy, offloadBatch: Boolean): ScanSettings {
        val reportDelay = if (strategy == ScanStrategy.APPLE_BATCH && offloadBatch) 1000L else 0L
        return ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setLegacy(true)
            .setReportDelay(reportDelay)
            .build()
    }

    private fun scheduleStrategyWatchdog() {
        strategyWatchdogJob?.cancel()
        if (hasLiveAirPodsPacket) return
        strategyWatchdogJob = scope.launch {
            delay(STRATEGY_ROTATE_TIMEOUT_MS)
            if (!isScanning || hasLiveAirPodsPacket || !isAirPodsConnectedProvider()) return@launch
            val prev = activeStrategy
            val next = nextStrategy(prev)
            onDebugLog(
                "BLE ROTATE $prev -> $next (rx=$totalCallbacksInWindow apple=$applePacketsInWindow prox=$proximityPacketsInWindow)"
            )
            stopScanningInternal(cancelWatchdog = false)
            startWithStrategy(next)
        }
    }

    private fun nextStrategy(current: ScanStrategy): ScanStrategy {
        val values = ScanStrategy.entries
        return values[(current.ordinal + 1) % values.size]
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {
        stopScanningInternal(cancelWatchdog = true)
        hasLiveAirPodsPacket = false
        hasSeenExactGen3 = false
        strongestRecentRssi = -110
        strongestRssiSeenAtMs = 0L
        lastLoggedHexPrefix = ""
        earDebounceJob?.cancel()
        earDebounceJob = null
        stableInEarCount = -1
        pendingInEarCount = -1
        pausedByAutoAtMs = 0L
    }

    @SuppressLint("MissingPermission")
    private fun stopScanningInternal(cancelWatchdog: Boolean) {
        if (cancelWatchdog) {
            strategyWatchdogJob?.cancel()
            strategyWatchdogJob = null
        }
        if (!isScanning) return
        try {
            scanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        isScanning = false
    }

    fun clearManualPauseOverride() {
        pausedByAutoAtMs = 0L
    }

    private fun handleScanResult(result: ScanResult) {
        totalCallbacksInWindow++
        if (!sawAnyBlePacket) {
            sawAnyBlePacket = true
            onDebugLog("BLE RADIO OK (${activeStrategy.name})")
        }

        val record = result.scanRecord ?: return
        val rssi = result.rssi

        // Parse ALL 0x004C manufacturer blocks from raw AD bytes so duplicate 0xFF 4C 00 entries
        // are never overwritten by ScanRecord's SparseArray.
        val appleBlocks = extractAllAppleManufacturerBlocks(record.bytes, record.getManufacturerSpecificData(APPLE_MANUFACTURER_ID))
        if (appleBlocks.isEmpty()) return

        applePacketsInWindow++

        for (appleData in appleBlocks) {
            if (appleData.size < 4) continue

            val proximityFrame = extractProximityPairingFrame(appleData)
            if (proximityFrame == null) {
                logNonProximityApplePacket(appleData, rssi)
                continue
            }

            proximityPacketsInWindow++
            processProximityFrame(proximityFrame, rssi)
        }
    }

    private fun logNonProximityApplePacket(appleData: ByteArray, rssi: Int) {
        val firstType = appleData[0].toInt() and 0xFF
        val sample = appleData.take(12).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        if (rssi >= -72) {
            val key = "%02X:%d:%02X".format(
                firstType,
                appleData.size,
                if (appleData.size > 2) (appleData[2].toInt() and 0xFF) else 0
            )
            if (loggedCloseAppleKeys.size < 8 && loggedCloseAppleKeys.add(key)) {
                onDebugLog("BLE 004C CLOSE[len=${appleData.size}]: $sample (rssi=$rssi)")
            }
        } else if (loggedFarAppleTypes.size < 3 && loggedFarAppleTypes.add(firstType)) {
            onDebugLog("BLE 004C far[len=${appleData.size}]: $sample (rssi=$rssi)")
        }
    }

    private fun processProximityFrame(proximityFrame: ByteArray, rssi: Int) {
        // Layout: [0x07, len(0x19), mode(0x01=paired, 0x00=pairing), modelHi, modelLo, status, batLR, chgCase, lid, color, ...]
        if (proximityFrame.size < 10) return
        val pairingMode = proximityFrame[2].toInt() and 0xFF
        val modelHi = proximityFrame[3].toInt() and 0xFF
        val modelLo = proximityFrame[4].toInt() and 0xFF
        val modelId = (modelHi shl 8) or modelLo
        val modelHex = "%04X".format(modelId)

        if (modelId !in ALLOWED_AIRPODS_MODELS) {
            if (loggedSkippedModels.add(modelId)) {
                val sample = proximityFrame.take(10).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                onDebugLog("BLE 07 skip(0x$modelHex rssi=$rssi): $sample")
            }
            return
        }

        if (rssi < MIN_ACCEPTABLE_RSSI) {
            if (loggedSkippedModels.add(0x10000 or modelId)) {
                onDebugLog("BLE 07 weak(0x$modelHex rssi=$rssi)")
            }
            return
        }

        // Ignore pairing-mode-only packets (0x00) for telemetry decoding, but log them for visibility
        if (pairingMode != 0x01) {
            val sample = proximityFrame.take(12).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
            onDebugLog("BLE 07 mode=$pairingMode(0x$modelHex rssi=$rssi): $sample")
            return
        }

        val isExactGen3 = (modelId == MODEL_AIRPODS_3)
        val now = SystemClock.elapsedRealtime()
        val windowExpired = (now - strongestRssiSeenAtMs) > STRONGEST_RSSI_TTL_MS
        if (windowExpired) {
            strongestRecentRssi = rssi
            strongestRssiSeenAtMs = now
            hasSeenExactGen3 = isExactGen3
        } else {
            if (hasSeenExactGen3 && !isExactGen3) return
            if (isExactGen3 && !hasSeenExactGen3) {
                hasSeenExactGen3 = true
                strongestRecentRssi = rssi
                strongestRssiSeenAtMs = now
            } else if (rssi >= strongestRecentRssi) {
                strongestRecentRssi = rssi
                strongestRssiSeenAtMs = now
            } else if (rssi < (strongestRecentRssi - MULTI_BEACON_RSSI_WINDOW_DB)) {
                // Much farther away than our own AirPods -> neighbor's pair
                return
            }
        }

        // Genuine AirPods packet received — cancel rotation watchdog and lock this scan strategy
        if (!hasLiveAirPodsPacket) {
            hasLiveAirPodsPacket = true
            strategyWatchdogJob?.cancel()
            strategyWatchdogJob = null
        }
        saveWinningStrategy(activeStrategy)

        val status = proximityFrame[5].toInt() and 0xFF
        val batByte = proximityFrame[6].toInt() and 0xFF
        val chgCaseByte = proximityFrame[7].toInt() and 0xFF
        val lidByte = proximityFrame[8].toInt() and 0xFF

        // Bit 5 (0x20) of status indicates Left is the primary broadcasting pod.
        // Primary pod battery is in the LOW nibble (0x0F); secondary is in the HIGH nibble (>> 4).
        val isPrimaryLeft = (status and 0x20) != 0
        val lowBatNibble = batByte and 0x0F
        val highBatNibble = (batByte shr 4) and 0x0F
        val rawLeftBat = if (isPrimaryLeft) lowBatNibble else highBatNibble
        val rawRightBat = if (isPrimaryLeft) highBatNibble else lowBatNibble
        val rawCaseBat = chgCaseByte and 0x0F

        val chgFlags = (chgCaseByte shr 4) and 0x0F
        val leftCharging = (chgFlags and (if (isPrimaryLeft) 0x01 else 0x02)) != 0
        val rightCharging = (chgFlags and (if (isPrimaryLeft) 0x02 else 0x01)) != 0
        val caseCharging = (chgFlags and 0x04) != 0

        // Status in-case bits:
        //  bit 6 (0x40): primary broadcasting pod is in case
        //  bit 4 (0x10): at least one pod is in case
        //  bit 2 (0x04): both pods are in case
        val primaryInCase = (status and 0x40) != 0
        val oneInCase = (status and 0x10) != 0
        val bothInCase = (status and 0x04) != 0
        val otherInCase = bothInCase || (oneInCase && !primaryInCase)
        val leftInCase = bothInCase || if (isPrimaryLeft) primaryInCase else otherInCase
        val rightInCase = bothInCase || if (isPrimaryLeft) otherInCase else primaryInCase
        val anyInCase = leftInCase || rightInCase

        // In-ear bits: primary = bit 1 (0x02), secondary = bit 3 (0x08). Never in-ear while in-case.
        val leftInEar = !leftInCase && ((status and (if (isPrimaryLeft) 0x02 else 0x08)) != 0)
        val rightInEar = !rightInCase && ((status and (if (isPrimaryLeft) 0x08 else 0x02)) != 0)

        val leftBat = decodeBatteryNibble(rawLeftBat)?.also { lastKnownLeftBattery = it }
            ?: lastKnownLeftBattery
        val rightBat = decodeBatteryNibble(rawRightBat)?.also { lastKnownRightBattery = it }
            ?: lastKnownRightBattery
        val caseBat = decodeBatteryNibble(rawCaseBat)?.also { lastKnownCaseBattery = it }
            ?: lastKnownCaseBattery

        // Lid open bit is bit 3 (0x08): 0 = open, 1 = closed.
        // Only valid while at least one pod is physically in the case reporting case telemetry;
        // once both pods leave the case (or lid closes), never leave isLidOpen stuck true.
        val isLidOpen = anyInCase && rawCaseBat in 0..10 && (lidByte and 0x08) == 0
        lastKnownLidOpen = isLidOpen

        val leftPlacement = resolvePlacement(
            inEar = leftInEar,
            inCase = leftInCase,
            isCharging = leftCharging,
            rawBatteryNibble = rawLeftBat
        )
        val rightPlacement = resolvePlacement(
            inEar = rightInEar,
            inCase = rightInCase,
            isCharging = rightCharging,
            rawBatteryNibble = rawRightBat
        )

        val prefixHex = proximityFrame.take(11).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        if (prefixHex != lastLoggedHexPrefix) {
            lastLoggedHexPrefix = prefixHex
            onDebugLog(
                "BLE $prefixHex (rssi=$rssi L=${leftBat ?: "-"} R=${rightBat ?: "-"} C=${caseBat ?: "-"} ear=${if (leftInEar) "L" else ""}${if (rightInEar) "R" else ""} lid=${if (isLidOpen) "OPEN" else "CLS"}:%02X)".format(lidByte)
            )
        }

        val telemetry = AirPodsTelemetry(
            hasLiveBle = true,
            leftBattery = leftBat,
            rightBattery = rightBat,
            caseBattery = caseBat,
            leftCharging = leftCharging,
            rightCharging = rightCharging,
            caseCharging = caseCharging,
            leftPlacement = leftPlacement,
            rightPlacement = rightPlacement,
            isLidOpen = isLidOpen,
            autoPauseEnabled = isAutoPauseEnabledProvider(),
            rssi = rssi,
            modelHex = modelHex,
            lastPacketAtMs = System.currentTimeMillis()
        )
        onTelemetryUpdate(telemetry)
        evaluateAutoPause(telemetry.inEarCount)
    }

    /**
     * Parses raw BLE AD structures `[len][adType][payload...]` to recover every 0xFF Manufacturer
     * Specific Data block belonging to Apple (little-endian 0x4C 0x00). Falls back to
     * `ScanRecord.getManufacturerSpecificData(0x004C)` if raw bytes are unavailable.
     */
    private fun extractAllAppleManufacturerBlocks(
        rawBytes: ByteArray?,
        fallbackAppleData: ByteArray?
    ): List<ByteArray> {
        val blocks = mutableListOf<ByteArray>()
        if (rawBytes != null && rawBytes.isNotEmpty()) {
            var idx = 0
            while (idx < rawBytes.size) {
                val adLen = rawBytes[idx].toInt() and 0xFF
                if (adLen == 0) break
                val nextIdx = idx + 1 + adLen
                if (nextIdx > rawBytes.size) break
                val adType = rawBytes[idx + 1].toInt() and 0xFF
                // AD Type 0xFF = Manufacturer Specific Data; first 2 payload bytes = little-endian Company ID
                if (adType == 0xFF && adLen >= 3) {
                    val compLo = rawBytes[idx + 2].toInt() and 0xFF
                    val compHi = rawBytes[idx + 3].toInt() and 0xFF
                    val companyId = compLo or (compHi shl 8)
                    if (companyId == APPLE_MANUFACTURER_ID && adLen > 3) {
                        blocks.add(rawBytes.copyOfRange(idx + 4, nextIdx))
                    }
                }
                idx = nextIdx
            }
        }
        if (blocks.isEmpty() && fallbackAppleData != null && fallbackAppleData.isNotEmpty()) {
            blocks.add(fallbackAppleData)
        }
        return blocks
    }

    /**
     * Walks Continuity TLV entries inside Apple's 0x004C Manufacturer Data and returns the
     * Proximity Pairing sub-frame `[0x07, len, mode, modelHi, modelLo, ...]` if present.
     */
    private fun extractProximityPairingFrame(data: ByteArray): ByteArray? {
        var idx = 0
        while (idx + 2 <= data.size) {
            val type = data[idx].toInt() and 0xFF
            val len = data[idx + 1].toInt() and 0xFF
            if (type == PROXIMITY_PAIRING_TYPE && len >= MIN_PROXIMITY_LEN) {
                val end = (idx + 2 + len).coerceAtMost(data.size)
                if (end - idx >= 10) {
                    return data.copyOfRange(idx, end)
                }
            }
            if (len <= 0) break
            idx += 2 + len
        }
        return null
    }

    private fun decodeBatteryNibble(nibble: Int): Int? {
        return when (nibble) {
            in 0..10 -> (nibble * 10).coerceIn(0, 100)
            else -> null
        }
    }

    private fun resolvePlacement(
        inEar: Boolean,
        inCase: Boolean,
        isCharging: Boolean,
        rawBatteryNibble: Int
    ): AirPodPlacement {
        return when {
            inEar -> AirPodPlacement.IN_EAR
            inCase || isCharging -> AirPodPlacement.IN_CASE
            rawBatteryNibble == 0x0F -> AirPodPlacement.IN_CASE
            else -> AirPodPlacement.OUT_OF_EAR
        }
    }

    private fun evaluateAutoPause(newInEarCount: Int) {
        if (!isAirPodsConnectedProvider() || !isAutoPauseEnabledProvider()) {
            stableInEarCount = newInEarCount
            pendingInEarCount = newInEarCount
            earDebounceJob?.cancel()
            return
        }

        if (stableInEarCount < 0) {
            stableInEarCount = newInEarCount
            pendingInEarCount = newInEarCount
            return
        }

        if (newInEarCount == stableInEarCount) {
            pendingInEarCount = newInEarCount
            earDebounceJob?.cancel()
            return
        }

        if (newInEarCount == pendingInEarCount && earDebounceJob?.isActive == true) {
            return
        }

        pendingInEarCount = newInEarCount
        earDebounceJob?.cancel()
        earDebounceJob = scope.launch {
            delay(EAR_DEBOUNCE_MS)
            val prev = stableInEarCount
            val next = pendingInEarCount
            stableInEarCount = next

            if (!isAirPodsConnectedProvider() || !isAutoPauseEnabledProvider()) return@launch

            val now = SystemClock.elapsedRealtime()
            if (prev > 0 && next < prev) {
                if (MediaRepository.pausePlayback()) {
                    pausedByAutoAtMs = now
                    resumeTargetInEarCount = prev
                    onDebugLog("AUTO-PAUSE ($prev -> $next in-ear)")
                }
            } else if (next > prev && pausedByAutoAtMs > 0L) {
                val withinWindow = (now - pausedByAutoAtMs) <= AUTO_RESUME_WINDOW_MS
                if (withinWindow && (next >= resumeTargetInEarCount || next == 2)) {
                    if (MediaRepository.resumePlayback()) {
                        onDebugLog("AUTO-PLAY ($prev -> $next in-ear)")
                    }
                    pausedByAutoAtMs = 0L
                }
            }
        }
    }
}
