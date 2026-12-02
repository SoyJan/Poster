package com.soundconnect.poster.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.ui.graphics.Color
import com.soundconnect.poster.model.MediaSource
import com.soundconnect.poster.model.NowPlayingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object MediaRepository {
    private val _nowPlaying = MutableStateFlow(NowPlayingState())
    val nowPlaying: StateFlow<NowPlayingState> = _nowPlaying.asStateFlow()

    @Volatile
    private var activeController: MediaController? = null

    fun updateController(
        controller: MediaController?,
        appIcon: Bitmap? = null,
        isMonochromeIcon: Boolean = true
    ) {
        activeController = controller
        if (controller == null) {
            _nowPlaying.value = NowPlayingState(isActive = false, isPlaying = false, source = MediaSource.NONE)
            return
        }
        publishFromController(controller, appIcon, isMonochromeIcon)
    }

    fun publishFromController(
        controller: MediaController,
        appIcon: Bitmap? = null,
        isMonochromeIcon: Boolean = true
    ) {
        activeController = controller
        val meta = controller.metadata
        val pbState = controller.playbackState

        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""

        val rawArt: Bitmap? = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        val art: Bitmap? = rawArt?.takeIf { !it.isRecycled }?.let { bmp ->
            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                    bmp.config == Bitmap.Config.HARDWARE
                ) {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    bmp
                }
            } catch (_: Exception) {
                null
            }
        }

        val stateCode = pbState?.state ?: PlaybackState.STATE_NONE
        val isPlaying = stateCode == PlaybackState.STATE_PLAYING || stateCode == PlaybackState.STATE_BUFFERING
        val hasTrack = title.isNotBlank() && stateCode != PlaybackState.STATE_STOPPED && stateCode != PlaybackState.STATE_NONE

        if (!hasTrack) {
            _nowPlaying.value = NowPlayingState(isActive = false, isPlaying = false, source = MediaSource.NONE)
            return
        }

        val current = _nowPlaying.value
        val sameArt = try {
            art != null && current.albumArt != null && !current.albumArt.isRecycled && art.sameAs(current.albumArt)
        } catch (_: Exception) {
            false
        }
        val resolvedIcon = appIcon ?: if (current.sourcePackageName == controller.packageName) current.sourceAppIcon else null
        val resolvedMono = if (appIcon != null) isMonochromeIcon else current.sourceIconIsMonochrome

        _nowPlaying.value = current.copy(
            isActive = true,
            isPlaying = isPlaying,
            source = MediaSource.LOCAL_APP,
            sourcePackageName = controller.packageName,
            sourceAppIcon = resolvedIcon,
            sourceIconIsMonochrome = resolvedMono,
            title = title,
            artist = artist,
            albumArt = art
        )

        if (art != null && !sameArt) {
            val styled = AlbumArtFetcher.buildArtworkWithPalette(art)
            _nowPlaying.value = _nowPlaying.value.copy(
                bgStart = styled.bgStart,
                bgMid = styled.bgMid,
                bgEnd = styled.bgEnd,
                glowColor = styled.glowColor
            )
        } else if (art == null) {
            _nowPlaying.value = _nowPlaying.value.copy(
                bgStart = Color(0xFF141820),
                bgMid = Color(0xFF202733),
                bgEnd = Color(0xFF12161E),
                glowColor = Color(0x4060708A)
            )
        }
    }

    fun togglePlayPause() {
        val controller = activeController ?: return
        val state = controller.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) {
            controller.transportControls.pause()
        } else {
            controller.transportControls.play()
        }
    }

    fun skipToPrevious() {
        activeController?.transportControls?.skipToPrevious()
    }

    fun skipToNext() {
        activeController?.transportControls?.skipToNext()
    }

    fun isNotificationAccessGranted(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabledListeners.contains(context.packageName)
    }
}

/**
 * NotificationListenerService reading active media metadata + the monochrome source app icon
 * (Spotify, Apple Music, YouTube Music, Tidal, Poweramp, etc.) directly from Android.
 */
class MediaNotificationListener : NotificationListenerService() {

    private val lock = Any()
    private val iconCache = mutableMapOf<String, Pair<Bitmap?, Boolean>>()
    private var sessionManager: MediaSessionManager? = null
    private var currentController: MediaController? = null

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val active = synchronized(lock) { currentController } ?: return
            publishWithIcon(active)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            val active = synchronized(lock) { currentController } ?: return
            publishWithIcon(active)
        }

        override fun onSessionDestroyed() {
            refreshActiveSessions()
        }
    }

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            selectPrimaryController(controllers)
        }

    override fun onListenerConnected() {
        super.onListenerConnected()
        sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        val component = ComponentName(this, MediaNotificationListener::class.java)
        try {
            sessionManager?.addOnActiveSessionsChangedListener(sessionsChangedListener, component)
            refreshActiveSessions()
        } catch (_: SecurityException) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        refreshActiveSessions()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        refreshActiveSessions()
    }

    private fun refreshActiveSessions() {
        val component = ComponentName(this, MediaNotificationListener::class.java)
        try {
            val controllers = sessionManager?.getActiveSessions(component)
            selectPrimaryController(controllers)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun selectPrimaryController(controllers: List<MediaController>?) {
        val chosen = controllers
            ?.firstOrNull {
                val st = it.playbackState?.state
                st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
            }
            ?: controllers?.firstOrNull {
                val title = it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                !title.isNullOrBlank()
            }

        val active: MediaController? = synchronized(lock) {
            if (chosen?.sessionToken != currentController?.sessionToken) {
                try {
                    currentController?.unregisterCallback(controllerCallback)
                } catch (_: Exception) {
                }
                currentController = chosen
                try {
                    currentController?.registerCallback(controllerCallback)
                } catch (_: Exception) {
                }
            }
            currentController
        }

        if (active != null) {
            publishWithIcon(active)
        } else {
            MediaRepository.updateController(null)
        }
    }

    private fun publishWithIcon(controller: MediaController) {
        val (iconBmp, isMono) = resolveSourceAppIcon(controller.packageName)
        MediaRepository.publishFromController(controller, iconBmp, isMono)
    }

    /**
     * Prefers the active notification's crisp monochrome smallIcon (ideal for the 14dp Studio Poster
     * top-right badge), falling back to the installed app launcher icon if unavailable.
     */
    private fun resolveSourceAppIcon(packageName: String?): Pair<Bitmap?, Boolean> {
        if (packageName.isNullOrBlank()) return null to true
        synchronized(iconCache) {
            val cached = iconCache[packageName]
            if (cached != null && cached.first != null && !cached.first!!.isRecycled) {
                return cached
            }
        }
        val resolved: Pair<Bitmap?, Boolean> = run {
            try {
                val notif = activeNotifications?.firstOrNull { it.packageName == packageName }?.notification
                val smallIconDrawable = notif?.smallIcon?.loadDrawable(this)
                if (smallIconDrawable != null) {
                    return@run drawableToBitmap(smallIconDrawable, 64) to true
                }
            } catch (_: Exception) {
            }
            try {
                val appDrawable = packageManager.getApplicationIcon(packageName)
                drawableToBitmap(appDrawable, 64) to false
            } catch (_: Exception) {
                null to true
            }
        }
        if (resolved.first != null) {
            synchronized(iconCache) {
                if (iconCache.size > 24) iconCache.clear()
                iconCache[packageName] = resolved
            }
        }
        return resolved
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bmp
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        synchronized(lock) {
            try {
                currentController?.unregisterCallback(controllerCallback)
            } catch (_: Exception) {
            }
            currentController = null
        }
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Exception) {
        }
    }
}
