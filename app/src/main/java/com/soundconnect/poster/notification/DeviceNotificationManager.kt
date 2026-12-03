package com.soundconnect.poster.notification

import android.app.NotificationManager
import android.content.Context
import com.soundconnect.poster.model.HeadphoneUiState

/**
 * Persistent device notifications are disabled by design in Poster v1.7+.
 * Cancels any previously posted notification from older app versions on startup/update.
 */
object DeviceNotificationManager {

    private const val NOTIFICATION_ID = 1042

    fun hasNotificationPermission(context: Context): Boolean = true

    fun update(context: Context, state: HeadphoneUiState) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        try {
            manager.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }
}
