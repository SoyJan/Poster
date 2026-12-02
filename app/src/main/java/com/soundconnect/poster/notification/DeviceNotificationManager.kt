package com.soundconnect.poster.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.soundconnect.poster.MainActivity
import com.soundconnect.poster.R
import com.soundconnect.poster.model.AudioBrand
import com.soundconnect.poster.model.HeadphoneUiState
import com.soundconnect.poster.model.NcMode
import com.soundconnect.poster.model.PosterTheme
import com.soundconnect.poster.model.SonyHeadphoneModel
import com.soundconnect.poster.widget.SoundConnectActionReceiver
import com.soundconnect.poster.widget.SurfaceCardRenderer

/**
 * Native One UI / Android 12–15 DecoratedCustomViewStyle persistent notification.
 * Uses transparent DayNight-adaptive RemoteViews so it blends seamlessly edge-to-edge
 * inside Samsung One UI's native notification bubble with crisp system typography.
 */
object DeviceNotificationManager {

    private const val CHANNEL_ID = "soundconnect_device_live"
    private const val NOTIFICATION_ID = 1042

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Dispositivo conectado",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Muestra batería, códec y controles rápidos de tus audífonos o bocinas."
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun update(context: Context, state: HeadphoneUiState) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        if (!state.isConnected || state.isPoweredOff) {
            manager.cancel(NOTIFICATION_ID)
            return
        }

        if (!hasNotificationPermission(context)) return

        try {
            ensureChannel(manager)

            val isNightMode = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val primaryInk = if (isNightMode) 0xFFF4F5F7.toInt() else 0xFF141416.toInt()
            val activeBgText = if (isNightMode) 0xFF141416.toInt() else 0xFFF4F3EF.toInt()

            val isCarbon = state.model.theme == PosterTheme.CARBON_EMBER
            val isXiaomi = state.model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET
            val displayName = if (isXiaomi && state.isTwsStereoMode) {
                "${state.deviceName} · TWS"
            } else {
                state.deviceName
            }
            val dotRes = if (isCarbon) R.drawable.bg_status_dot_orange else R.drawable.bg_status_dot_green

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                100,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val modeSuffix = when {
                isXiaomi && state.isTwsStereoMode -> " · TWS L+R"
                state.model.supportsAnc -> when (state.ncMode) {
                    NcMode.ANC -> " · NC"
                    NcMode.AMBIENT -> " · Ambiente"
                    NcMode.OFF -> " · Off"
                }
                state.dseeEnabled -> " · DSEE"
                else -> ""
            }

            // 1. Collapsed native transparent view
            val collapsedViews = RemoteViews(context.packageName, R.layout.notification_device_collapsed).apply {
                setImageViewResource(R.id.nc_dot, dotRes)
                setTextViewText(R.id.nc_title, displayName)
                setTextViewText(R.id.nc_subtitle, "${state.batteryLevel}% · ${state.codec.name} · ${state.codecSpecsText}$modeSuffix")
                applyProductArt(context, this, R.id.nc_art, state)
                setOnClickPendingIntent(R.id.notif_collapsed_root, openPending)
            }

            // 2. Expanded native transparent view
            val batBmp = SurfaceCardRenderer.renderBatteryIcon(
                level = state.batteryLevel,
                isCharging = state.isCharging,
                strokeColor = primaryInk,
                boltColor = if (isNightMode) 0xFF141416.toInt() else Color.WHITE
            )
            val expandedViews = RemoteViews(context.packageName, R.layout.notification_device_expanded).apply {
                setOnClickPendingIntent(R.id.notif_expanded_root, openPending)
                applyProductArt(context, this, R.id.ne_art, state)
                setImageViewResource(R.id.ne_dot, dotRes)
                setTextViewText(R.id.ne_brand, if (state.model.brand == AudioBrand.XIAOMI) "XIAOMI" else "SONY")
                setImageViewBitmap(R.id.ne_bat_icon, batBmp)
                setTextViewText(R.id.ne_bat_pct, "${state.batteryLevel}%")
                setTextViewText(R.id.ne_title, displayName)
                setTextViewText(R.id.ne_specs, "${state.codec.name} · ${state.codecSpecsText}${if (state.dseeEnabled) " · DSEE" else ""}")

                if (isXiaomi) {
                    setViewVisibility(R.id.notif_actions_anc, View.GONE)
                    setViewVisibility(R.id.notif_actions_tws, View.VISIBLE)
                    val tws = state.isTwsStereoMode
                    setInt(R.id.notif_btn_tws, "setBackgroundResource", if (tws) R.drawable.bg_pill_tws_active else R.drawable.bg_notif_btn_idle)
                    setTextViewText(R.id.notif_txt_tws, if (tws) "● 10W · TWS L+R" else "5W · IP67 (Activar TWS)")
                    setTextColor(R.id.notif_txt_tws, if (tws) 0xFFFF8A2B.toInt() else primaryInk)
                    setOnClickPendingIntent(
                        R.id.notif_btn_tws,
                        actionPendingIntent(context, SoundConnectActionReceiver.ACTION_TOGGLE_TWS, 201)
                    )
                    setOnClickPendingIntent(R.id.notif_btn_open, openPending)
                } else if (state.model.supportsAnc) {
                    setViewVisibility(R.id.notif_actions_anc, View.VISIBLE)
                    setViewVisibility(R.id.notif_actions_tws, View.GONE)

                    styleNotifAncButton(this, R.id.notif_btn_anc, R.id.notif_ic_anc, R.id.notif_txt_anc, state.ncMode == NcMode.ANC, primaryInk, activeBgText)
                    styleNotifAncButton(this, R.id.notif_btn_ambient, R.id.notif_ic_ambient, R.id.notif_txt_ambient, state.ncMode == NcMode.AMBIENT, primaryInk, activeBgText)
                    styleNotifAncButton(this, R.id.notif_btn_off, R.id.notif_ic_off, R.id.notif_txt_off, state.ncMode == NcMode.OFF, primaryInk, activeBgText)

                    setOnClickPendingIntent(R.id.notif_btn_anc, actionPendingIntent(context, SoundConnectActionReceiver.ACTION_SET_NC_ANC, 202))
                    setOnClickPendingIntent(R.id.notif_btn_ambient, actionPendingIntent(context, SoundConnectActionReceiver.ACTION_SET_NC_AMBIENT, 203))
                    setOnClickPendingIntent(R.id.notif_btn_off, actionPendingIntent(context, SoundConnectActionReceiver.ACTION_SET_NC_OFF, 204))
                } else {
                    setViewVisibility(R.id.notif_actions_anc, View.GONE)
                    setViewVisibility(R.id.notif_actions_tws, View.GONE)
                }
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_soundconnect)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setContentTitle("$displayName · ${state.batteryLevel}%")
                .setContentText("${state.codec.name} · ${state.codecSpecsText}")
                .setContentIntent(openPending)
                .setCustomContentView(collapsedViews)
                .setCustomBigContentView(expandedViews)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: Exception) {
        }
    }

    private fun styleNotifAncButton(
        views: RemoteViews,
        containerId: Int,
        iconId: Int,
        textId: Int,
        active: Boolean,
        idleInk: Int,
        activeInk: Int
    ) {
        views.setInt(
            containerId,
            "setBackgroundResource",
            if (active) R.drawable.bg_notif_btn_active else R.drawable.bg_notif_btn_idle
        )
        val fg = if (active) activeInk else idleInk
        views.setInt(iconId, "setColorFilter", fg)
        views.setTextColor(textId, fg)
    }

    private fun applyProductArt(context: Context, views: RemoteViews, viewId: Int, state: HeadphoneUiState) {
        if (state.model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET && state.isTwsStereoMode) {
            val twin = SurfaceCardRenderer.renderTwinSoundPocket(context)
            if (twin != null) {
                views.setImageViewBitmap(viewId, twin)
                return
            }
        }
        val resId = when (state.model) {
            SonyHeadphoneModel.WH_XB910N -> R.drawable.xb910n_official
            SonyHeadphoneModel.WH_CH720N -> R.drawable.wh_ch720n_official
            SonyHeadphoneModel.WH_CH520 -> R.drawable.wh_ch520_official
            SonyHeadphoneModel.WI_C100 -> R.drawable.wi_c100_official
            SonyHeadphoneModel.XIAOMI_SOUND_POCKET -> R.drawable.xiaomi_sound_pocket_official
        }
        views.setImageViewResource(viewId, resId)
    }

    private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, SoundConnectActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
