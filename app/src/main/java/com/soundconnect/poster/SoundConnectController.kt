package com.soundconnect.poster

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.soundconnect.poster.bluetooth.SonyMdrClient
import com.soundconnect.poster.model.HeadphoneUiState
import com.soundconnect.poster.model.NcMode
import com.soundconnect.poster.notification.DeviceNotificationManager
import com.soundconnect.poster.widget.SoundConnectWidgetUpdater
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Process-wide singleton bridging MainActivity, Home Screen Widgets, and the Persistent
 * Notification onto a single shared SonyMdrClient Bluetooth session.
 */
object SoundConnectController {

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> }
    )

    @Volatile
    private var client: SonyMdrClient? = null
    @Volatile
    private var observerJob: Job? = null

    fun getClient(context: Context): SonyMdrClient {
        val existing = client
        if (existing != null) return existing
        return synchronized(this) {
            client ?: SonyMdrClient(context.applicationContext).also { created ->
                client = created
                startObservingSurfaces(context.applicationContext, created)
            }
        }
    }

    fun stateFlow(context: Context): StateFlow<HeadphoneUiState> = getClient(context).state

    fun currentState(context: Context): HeadphoneUiState = getClient(context).state.value

    fun ensureStarted(context: Context) {
        val appCtx = context.applicationContext
        val mdr = getClient(appCtx)
        if (hasBluetoothPermission(appCtx)) {
            mdr.start()
        }
    }

    fun refresh(context: Context, forceReconnect: Boolean = false) {
        val appCtx = context.applicationContext
        val mdr = getClient(appCtx)
        if (hasBluetoothPermission(appCtx)) {
            mdr.scanAndConnect(forceReconnect = forceReconnect)
        }
    }

    fun setNcMode(context: Context, mode: NcMode) {
        val appCtx = context.applicationContext
        val mdr = getClient(appCtx)
        if (hasBluetoothPermission(appCtx)) {
            mdr.setNcMode(mode)
        }
    }

    fun toggleTwsStereoMode(context: Context) {
        getClient(context).toggleTwsStereoMode()
    }

    fun toggleAirPodsAutoPause(context: Context) {
        getClient(context).toggleAirPodsAutoPause()
    }

    fun pingAirPod(context: Context, side: String) {
        getClient(context).pingAirPod(side)
    }

    fun ensureBleMonitorRunning(context: Context) {
        getClient(context).ensureBleMonitorRunning()
    }

    fun refreshBleMonitor(context: Context) {
        getClient(context).refreshBleMonitor()
    }

    fun syncSurfacesNow(context: Context) {
        val appCtx = context.applicationContext
        val snapshot = currentState(appCtx)
        scope.launch {
            SoundConnectWidgetUpdater.updateAll(appCtx, snapshot)
            DeviceNotificationManager.update(appCtx, snapshot)
        }
    }

    private fun startObservingSurfaces(appCtx: Context, mdr: SonyMdrClient) {
        if (observerJob?.isActive == true) return
        observerJob = scope.launch {
            mdr.state.collectLatest { state ->
                // Lightweight coalesce window avoids redundant bitmap renders during rapid handshake frames
                delay(120L)
                SoundConnectWidgetUpdater.updateAll(appCtx, state)
                DeviceNotificationManager.update(appCtx, state)
            }
        }
    }

    private fun hasBluetoothPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
