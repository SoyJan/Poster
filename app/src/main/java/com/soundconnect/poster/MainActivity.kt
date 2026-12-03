package com.soundconnect.poster

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.soundconnect.poster.media.AlbumArtFetcher
import com.soundconnect.poster.media.FetchedArtwork
import com.soundconnect.poster.media.MediaRepository
import com.soundconnect.poster.model.MediaSource
import com.soundconnect.poster.model.NowPlayingState
import com.soundconnect.poster.model.PosterTheme
import com.soundconnect.poster.notification.DeviceNotificationManager
import com.soundconnect.poster.ui.PosterScreen

class MainActivity : ComponentActivity() {

    private var hasBluetoothPermission by mutableStateOf(false)
    private var hasBleScanPermission by mutableStateOf(false)
    private var hasNotificationListenerPermission by mutableStateOf(false)

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasBluetoothPermission = granted
        if (granted) {
            SoundConnectController.ensureStarted(applicationContext)
        }
    }

    private val bleScanPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasBleScanPermission = com.soundconnect.poster.bluetooth.AirPodsBleMonitor.hasBleScanPermission(this)
        if (hasBleScanPermission) {
            SoundConnectController.refreshBleMonitor(applicationContext)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        refreshPermissions()
        if (hasBluetoothPermission) {
            SoundConnectController.ensureStarted(applicationContext)
        }

        val mdrClient = SoundConnectController.getClient(applicationContext)

        setContent {
            val headphoneState by mdrClient.state.collectAsState()
            val mdrDebugLogs by mdrClient.debugLogs.collectAsState()
            val localNowPlaying by MediaRepository.nowPlaying.collectAsState()
            val remote = headphoneState.remotePlayback

            // Sync Android system status/navigation bar icon colors with active device theme
            LaunchedEffect(headphoneState.model.theme) {
                val isDarkTheme = headphoneState.model.theme == PosterTheme.CARBON_EMBER
                if (isDarkTheme) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
                    )
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    )
                }
            }

            // Detect whether active audio is coming from a Multipoint device (e.g. laptop)
            // vs a local Android app on this phone
            val isRemotePrimary = remember(localNowPlaying, remote) {
                when {
                    localNowPlaying.isPlaying -> false
                    remote.isActive && remote.isPlaying -> true
                    !localNowPlaying.isActive && remote.isActive -> true
                    remote.isActive && remote.title.isNotBlank() &&
                        !remote.title.equals(localNowPlaying.title, ignoreCase = true) -> true
                    else -> false
                }
            }

            // Automatically fetch album art + Palette gradient for Multipoint remote tracks
            var remoteArtwork by remember { mutableStateOf<FetchedArtwork?>(null) }
            LaunchedEffect(isRemotePrimary, remote.title, remote.artist) {
                if (isRemotePrimary && remote.title.isNotBlank()) {
                    remoteArtwork = AlbumArtFetcher.fetchForTrack(remote.title, remote.artist)
                } else {
                    remoteArtwork = null
                }
            }

            val effectiveNowPlaying = remember(isRemotePrimary, localNowPlaying, remote, remoteArtwork) {
                if (isRemotePrimary) {
                    val art = remoteArtwork
                    NowPlayingState(
                        isActive = remote.isActive,
                        isPlaying = remote.isPlaying,
                        source = MediaSource.MULTIPOINT,
                        title = remote.title,
                        artist = remote.artist,
                        albumArt = art?.bitmap,
                        bgStart = art?.bgStart ?: androidx.compose.ui.graphics.Color(0xFF181C24),
                        bgMid = art?.bgMid ?: androidx.compose.ui.graphics.Color(0xFF262D3B),
                        bgEnd = art?.bgEnd ?: androidx.compose.ui.graphics.Color(0xFF141820),
                        glowColor = art?.glowColor ?: androidx.compose.ui.graphics.Color(0x477891B9)
                    )
                } else {
                    localNowPlaying
                }
            }

            PosterScreen(
                headphoneState = headphoneState,
                nowPlaying = effectiveNowPlaying,
                hasBluetoothPermission = hasBluetoothPermission,
                hasBleScanPermission = hasBleScanPermission,
                hasNotificationPermission = hasNotificationListenerPermission,
                hasPostNotificationPermission = true,
                onRequestBluetoothPermission = { requestBluetoothConnect() },
                onRequestBleScanPermission = { requestBleScanPermissions() },
                onOpenNotificationSettings = { openNotificationAccessSettings() },
                onRequestPostNotificationPermission = {},
                onSelectNcMode = { mode ->
                    SoundConnectController.setNcMode(applicationContext, mode)
                },
                onToggleTwsStereo = {
                    SoundConnectController.toggleTwsStereoMode(applicationContext)
                },
                onTogglePlayPause = {
                    mdrClient.notifyManualPlaybackToggle()
                    if (isRemotePrimary) {
                        mdrClient.sendRemotePlayPause(effectiveNowPlaying.isPlaying)
                    } else {
                        MediaRepository.togglePlayPause()
                    }
                },
                onSkipPrevious = {
                    if (isRemotePrimary) {
                        mdrClient.sendRemotePrevious()
                    } else {
                        MediaRepository.skipToPrevious()
                    }
                },
                onSkipNext = {
                    if (isRemotePrimary) {
                        mdrClient.sendRemoteNext()
                    } else {
                        MediaRepository.skipToNext()
                    }
                },
                onReconnectTap = {
                    if (hasBluetoothPermission) {
                        SoundConnectController.refresh(applicationContext, forceReconnect = true)
                    } else {
                        requestBluetoothConnect()
                    }
                },
                mdrDebugHeader = mdrClient.debugSummaryHeader(),
                mdrDebugLogs = mdrDebugLogs,
                onQueryNcDebug = {
                    if (headphoneState.model == com.soundconnect.poster.model.SonyHeadphoneModel.AIRPODS_3) {
                        SoundConnectController.refreshBleMonitor(applicationContext)
                    } else {
                        mdrClient.queryNcAsmNow()
                    }
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
        if (hasBluetoothPermission) {
            SoundConnectController.ensureStarted(applicationContext)
            SoundConnectController.syncSurfacesNow(applicationContext)
        }
        if (hasBleScanPermission) {
            SoundConnectController.ensureBleMonitorRunning(applicationContext)
        }
    }

    private fun refreshPermissions() {
        hasBluetoothPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        hasBleScanPermission = com.soundconnect.poster.bluetooth.AirPodsBleMonitor.hasBleScanPermission(this)
        hasNotificationListenerPermission = MediaRepository.isNotificationAccessGranted(this)
    }

    private fun requestBluetoothConnect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            hasBluetoothPermission = true
            SoundConnectController.ensureStarted(applicationContext)
        }
    }

    private fun requestBleScanPermissions() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        bleScanPermissionLauncher.launch(perms)
    }

    private fun openNotificationAccessSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: Exception) {
        }
    }
}
