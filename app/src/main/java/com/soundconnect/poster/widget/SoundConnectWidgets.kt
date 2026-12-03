package com.soundconnect.poster.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.soundconnect.poster.MainActivity
import com.soundconnect.poster.R
import com.soundconnect.poster.SoundConnectController
import com.soundconnect.poster.model.AudioBrand
import com.soundconnect.poster.model.CodecType
import com.soundconnect.poster.model.HeadphoneUiState
import com.soundconnect.poster.model.NcMode
import com.soundconnect.poster.model.PosterTheme
import com.soundconnect.poster.model.SonyHeadphoneModel

class PosterWidget4x2Provider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        SoundConnectController.ensureStarted(context)
        val state = SoundConnectController.currentState(context)
        SoundConnectWidgetUpdater.update4x2(context, appWidgetManager, appWidgetIds, state)
    }
}

class CompactWidget4x1Provider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        SoundConnectController.ensureStarted(context)
        val state = SoundConnectController.currentState(context)
        SoundConnectWidgetUpdater.update4x1(context, appWidgetManager, appWidgetIds, state)
    }
}

class MiniTileWidget2x2Provider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        SoundConnectController.ensureStarted(context)
        val state = SoundConnectController.currentState(context)
        SoundConnectWidgetUpdater.update2x2(context, appWidgetManager, appWidgetIds, state)
    }
}

class SoundConnectActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SET_NC_ANC = "com.soundconnect.poster.action.SET_NC_ANC"
        const val ACTION_SET_NC_AMBIENT = "com.soundconnect.poster.action.SET_NC_AMBIENT"
        const val ACTION_SET_NC_OFF = "com.soundconnect.poster.action.SET_NC_OFF"
        const val ACTION_TOGGLE_TWS = "com.soundconnect.poster.action.TOGGLE_TWS"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        SoundConnectController.ensureStarted(context)
        when (action) {
            ACTION_SET_NC_ANC -> SoundConnectController.setNcMode(context, NcMode.ANC)
            ACTION_SET_NC_AMBIENT -> SoundConnectController.setNcMode(context, NcMode.AMBIENT)
            ACTION_SET_NC_OFF -> SoundConnectController.setNcMode(context, NcMode.OFF)
            ACTION_TOGGLE_TWS -> SoundConnectController.toggleTwsStereoMode(context)
            BluetoothDevice.ACTION_ACL_CONNECTED,
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                SoundConnectController.refresh(context)
            }
        }
    }
}

/**
 * Populates the 2x2 Home Screen Widget using native Android TextViews and fitCenter ImageViews
 * for razor-sharp rendering on QHD+/xxxhdpi One UI screens. (4x1 and 4x2 widgets disabled.)
 */
object SoundConnectWidgetUpdater {

    private const val INK_LIGHT = 0xFF141416.toInt()
    private const val INK_DARK = 0xFFF4F5F7.toInt()
    private const val EMBER_BRIGHT = 0xFFFF8A2B.toInt()
    private const val ICON_IDLE_DARK = 0x99141416.toInt()

    fun updateAll(context: Context, state: HeadphoneUiState) {
        val manager = AppWidgetManager.getInstance(context) ?: return

        val ids2x2 = manager.getAppWidgetIds(ComponentName(context, MiniTileWidget2x2Provider::class.java))
        if (ids2x2.isNotEmpty()) update2x2(context, manager, ids2x2, state)
    }

    fun update4x2(context: Context, manager: AppWidgetManager, ids: IntArray, state: HeadphoneUiState) {
        if (ids.isEmpty()) return
        try {
            val isCarbon = state.model.theme == PosterTheme.CARBON_EMBER
            val isXiaomi = state.model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET
            val isAirPods = state.model == SonyHeadphoneModel.AIRPODS_3
            val ink = if (isCarbon) INK_DARK else INK_LIGHT
            val batBmp = SurfaceCardRenderer.renderBatteryIcon(
                level = state.batteryLevel,
                isCharging = state.isCharging,
                strokeColor = ink,
                boltColor = if (isCarbon) 0xFF101116.toInt() else Color.WHITE
            )
            val wordmarkBmp = SurfaceCardRenderer.renderTintedAsset(
                context,
                wordmarkRes(state.model.brand),
                if (isCarbon) 0xEBF4F5F7.toInt() else 0xD4141416.toInt()
            )
            val codecBmp = if (isCarbon) {
                SurfaceCardRenderer.renderTintedAsset(context, codecRes(state.codec), INK_DARK, maxDim = 240)
            } else {
                null
            }
            val openPending = openAppPendingIntent(context)

            ids.forEach { appWidgetId ->
                val views = RemoteViews(context.packageName, R.layout.widget_poster_4x2).apply {
                    setInt(R.id.widget_root, "setBackgroundResource", widgetBgRes(state.model.theme))
                    setOnClickPendingIntent(R.id.widget_root, openPending)

                    applyProductArt(context, this, R.id.w_art, state)
                    setImageViewResource(R.id.w_dot, dotRes(state, isCarbon))
                    if (wordmarkBmp != null) setImageViewBitmap(R.id.w_wordmark, wordmarkBmp)
                    setImageViewBitmap(R.id.w_bat_icon, batBmp)
                    setTextViewText(R.id.w_bat_pct, "${state.batteryLevel.coerceIn(0, 100)}%")
                    setTextColor(R.id.w_bat_pct, ink)

                    setTextViewText(R.id.w_name, displayName(state))
                    setTextColor(R.id.w_name, ink)

                    if (codecBmp != null) {
                        setImageViewBitmap(R.id.w_codec_logo, codecBmp)
                    } else {
                        setImageViewResource(R.id.w_codec_logo, codecRes(state.codec))
                    }

                    setTextViewText(R.id.w_specs, state.codecSpecsText)
                    setTextColor(R.id.w_specs, if (isCarbon) 0xDCF4F5F7.toInt() else 0xD4141416.toInt())
                    setInt(R.id.w_specs, "setBackgroundResource", if (isCarbon) R.drawable.bg_specs_hairline_dark else R.drawable.bg_specs_hairline_light)

                    when {
                        isXiaomi -> {
                            setViewVisibility(R.id.action_row_anc, View.GONE)
                            setViewVisibility(R.id.action_row_status, View.GONE)
                            setViewVisibility(R.id.action_row_tws, View.VISIBLE)
                            val tws = state.isTwsStereoMode
                            setInt(R.id.action_row_tws, "setBackgroundResource", if (tws) R.drawable.bg_pill_tws_active else R.drawable.bg_pill_tws_idle)
                            setImageViewResource(R.id.tws_pill_dot, if (tws) R.drawable.bg_status_dot_orange else R.drawable.bg_status_dot_green)
                            setTextViewText(R.id.btn_tws_label, if (tws) "10W · TWS L+R" else "5W · IP67  (TWS)")
                            setTextColor(R.id.btn_tws_label, if (tws) EMBER_BRIGHT else INK_DARK)
                            setOnClickPendingIntent(
                                R.id.action_row_tws,
                                broadcastPendingIntent(context, SoundConnectActionReceiver.ACTION_TOGGLE_TWS, 301)
                            )
                        }

                        state.model.supportsAnc -> {
                            setViewVisibility(R.id.action_row_anc, View.VISIBLE)
                            setViewVisibility(R.id.action_row_tws, View.GONE)
                            setViewVisibility(R.id.action_row_status, View.GONE)

                            styleAncButton(this, R.id.ic_nc_anc, state.ncMode == NcMode.ANC)
                            styleAncButton(this, R.id.ic_nc_ambient, state.ncMode == NcMode.AMBIENT)
                            styleAncButton(this, R.id.ic_nc_off, state.ncMode == NcMode.OFF)

                            setOnClickPendingIntent(R.id.btn_nc_anc, broadcastPendingIntent(context, SoundConnectActionReceiver.ACTION_SET_NC_ANC, 302))
                            setOnClickPendingIntent(R.id.btn_nc_ambient, broadcastPendingIntent(context, SoundConnectActionReceiver.ACTION_SET_NC_AMBIENT, 303))
                            setOnClickPendingIntent(R.id.btn_nc_off, broadcastPendingIntent(context, SoundConnectActionReceiver.ACTION_SET_NC_OFF, 304))
                        }

                        isAirPods -> {
                            setViewVisibility(R.id.action_row_anc, View.GONE)
                            setViewVisibility(R.id.action_row_tws, View.GONE)
                            setViewVisibility(R.id.action_row_status, View.VISIBLE)
                            setViewVisibility(R.id.w_dsee_logo, View.GONE)
                            setTextViewText(
                                R.id.w_status_text,
                                when {
                                    state.airPods.hasLiveBle -> state.airPods.compactBatterySummary
                                    state.isConnected -> "Conectado · BLE"
                                    else -> "Desconectado"
                                }
                            )
                        }

                        else -> {
                            setViewVisibility(R.id.action_row_anc, View.GONE)
                            setViewVisibility(R.id.action_row_tws, View.GONE)
                            setViewVisibility(R.id.action_row_status, View.VISIBLE)
                            setViewVisibility(R.id.w_dsee_logo, if (state.dseeEnabled) View.VISIBLE else View.GONE)
                            setTextViewText(
                                R.id.w_status_text,
                                when {
                                    state.dseeEnabled -> "Activo"
                                    state.isConnected -> "Conectado"
                                    else -> "Desconectado"
                                }
                            )
                        }
                    }
                }
                manager.updateAppWidget(appWidgetId, views)
            }
        } catch (_: Exception) {
        }
    }

    fun update4x1(context: Context, manager: AppWidgetManager, ids: IntArray, state: HeadphoneUiState) {
        if (ids.isEmpty()) return
        try {
            val isCarbon = state.model.theme == PosterTheme.CARBON_EMBER
            val isXiaomi = state.model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET
            val isAirPods = state.model == SonyHeadphoneModel.AIRPODS_3
            val ink = if (isCarbon) INK_DARK else INK_LIGHT
            val batBmp = SurfaceCardRenderer.renderBatteryIcon(
                level = state.batteryLevel,
                isCharging = state.isCharging,
                strokeColor = ink,
                boltColor = if (isCarbon) 0xFF101116.toInt() else Color.WHITE
            )
            val openPending = openAppPendingIntent(context)

            val pillText = when {
                isXiaomi && state.isTwsStereoMode -> "TWS · 10W"
                isXiaomi -> "5W · IP67"
                isAirPods && state.airPods.isLidOpen -> "ABIERTO"
                isAirPods && state.airPods.inEarCount > 0 -> "EN OÍDO"
                state.model.supportsAnc -> when (state.ncMode) {
                    NcMode.ANC -> "ANC"
                    NcMode.AMBIENT -> "AMBIENTE"
                    NcMode.OFF -> "NC OFF"
                }
                state.dseeEnabled -> "DSEE"
                else -> state.codec.name
            }

            ids.forEach { appWidgetId ->
                val views = RemoteViews(context.packageName, R.layout.widget_compact_4x1).apply {
                    setInt(R.id.widget_root, "setBackgroundResource", widgetBgRes(state.model.theme))
                    setOnClickPendingIntent(R.id.widget_root, openPending)

                    applyProductArt(context, this, R.id.w_art, state)
                    setImageViewResource(R.id.w_dot, dotRes(state, isCarbon))
                    setTextViewText(R.id.w_name, displayName(state))
                    setTextColor(R.id.w_name, ink)

                    val subText = if (isAirPods && state.airPods.hasLiveBle) {
                        state.airPods.compactBatterySummary
                    } else {
                        "${state.codec.name} · ${state.codecSpecsText}"
                    }
                    setTextViewText(R.id.w_sub, subText)
                    setTextColor(R.id.w_sub, if (isCarbon) 0xB8F4F5F7.toInt() else 0xB3141416.toInt())

                    setImageViewBitmap(R.id.w_bat_icon, batBmp)
                    setTextViewText(R.id.w_bat_pct, "${state.batteryLevel.coerceIn(0, 100)}%")
                    setTextColor(R.id.w_bat_pct, ink)

                    setTextViewText(R.id.w_pill, pillText)
                    val isTwsBadge = isXiaomi && state.isTwsStereoMode
                    setInt(
                        R.id.w_pill,
                        "setBackgroundResource",
                        when {
                            isTwsBadge -> R.drawable.bg_pill_tws_active
                            isCarbon -> R.drawable.bg_pill_soft_dark
                            else -> R.drawable.bg_pill_soft_light
                        }
                    )
                    setTextColor(R.id.w_pill, if (isTwsBadge) EMBER_BRIGHT else ink)
                }
                manager.updateAppWidget(appWidgetId, views)
            }
        } catch (_: Exception) {
        }
    }

    fun update2x2(context: Context, manager: AppWidgetManager, ids: IntArray, state: HeadphoneUiState) {
        if (ids.isEmpty()) return
        try {
            val isCarbon = state.model.theme == PosterTheme.CARBON_EMBER
            val isXiaomi = state.model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET
            val ink = if (isCarbon) INK_DARK else INK_LIGHT
            val batBmp = SurfaceCardRenderer.renderBatteryIcon(
                level = state.batteryLevel,
                isCharging = state.isCharging,
                strokeColor = ink,
                boltColor = if (isCarbon) 0xFF101116.toInt() else Color.WHITE
            )
            val wordmarkBmp = SurfaceCardRenderer.renderTintedAsset(
                context,
                wordmarkRes(state.model.brand),
                if (isCarbon) 0xEBF4F5F7.toInt() else 0xD4141416.toInt()
            )
            val openPending = openAppPendingIntent(context)

            ids.forEach { appWidgetId ->
                val views = RemoteViews(context.packageName, R.layout.widget_mini_2x2).apply {
                    setInt(R.id.widget_root, "setBackgroundResource", widgetBgRes(state.model.theme))
                    setOnClickPendingIntent(R.id.widget_root, openPending)

                    setImageViewResource(R.id.w_dot, dotRes(state, isCarbon))
                    setImageViewBitmap(R.id.w_bat_icon, batBmp)
                    setTextViewText(R.id.w_bat_pct, "${state.batteryLevel.coerceIn(0, 100)}%")
                    setTextColor(R.id.w_bat_pct, ink)

                    applyProductArt(context, this, R.id.w_art, state)

                    if (wordmarkBmp != null) setImageViewBitmap(R.id.w_wordmark, wordmarkBmp)
                    val tag = if (isXiaomi && state.isTwsStereoMode) "TWS" else state.codec.name
                    setTextViewText(R.id.w_tag, tag)
                    setTextColor(R.id.w_tag, if (isXiaomi && state.isTwsStereoMode) EMBER_BRIGHT else ink)
                }
                manager.updateAppWidget(appWidgetId, views)
            }
        } catch (_: Exception) {
        }
    }

    private fun widgetBgRes(theme: PosterTheme): Int = when (theme) {
        PosterTheme.CARBON_EMBER -> R.drawable.bg_widget_carbon
        PosterTheme.CUPERTINO_GLASS -> R.drawable.bg_widget_cupertino
        PosterTheme.STUDIO_POSTER -> R.drawable.bg_widget_poster
    }

    private fun styleAncButton(views: RemoteViews, iconViewId: Int, active: Boolean) {
        views.setInt(
            iconViewId,
            "setBackgroundResource",
            if (active) R.drawable.bg_anc_circle_active else R.drawable.bg_anc_circle_idle
        )
        views.setInt(
            iconViewId,
            "setColorFilter",
            if (active) 0xFFF4F3EF.toInt() else ICON_IDLE_DARK
        )
    }

    private fun applyProductArt(context: Context, views: RemoteViews, viewId: Int, state: HeadphoneUiState) {
        if (state.model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET && state.isTwsStereoMode) {
            val twin = SurfaceCardRenderer.renderTwinSoundPocket(context)
            if (twin != null) {
                views.setImageViewBitmap(viewId, twin)
                return
            }
        }
        views.setImageViewResource(viewId, productRes(state))
    }

    private fun displayName(state: HeadphoneUiState): String {
        return if (state.model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET && state.isTwsStereoMode) {
            "${state.deviceName} · TWS"
        } else {
            state.deviceName
        }
    }

    private fun dotRes(state: HeadphoneUiState, isCarbon: Boolean): Int = when {
        state.isPoweredOff || !state.isConnected -> R.drawable.bg_status_dot_off
        isCarbon -> R.drawable.bg_status_dot_orange
        else -> R.drawable.bg_status_dot_green
    }

    private fun productRes(state: HeadphoneUiState): Int = when (state.model) {
        SonyHeadphoneModel.WH_XB910N -> R.drawable.xb910n_official
        SonyHeadphoneModel.WH_CH720N -> R.drawable.wh_ch720n_official
        SonyHeadphoneModel.WH_CH520 -> R.drawable.wh_ch520_official
        SonyHeadphoneModel.WI_C100 -> R.drawable.wi_c100_official
        SonyHeadphoneModel.XIAOMI_SOUND_POCKET -> R.drawable.xiaomi_sound_pocket_official
        SonyHeadphoneModel.AIRPODS_3 -> when (state.airPods.artVariant) {
            com.soundconnect.poster.model.AirPodsArtVariant.BOTH_IN_EAR -> R.drawable.airpods_3_normal_use
            com.soundconnect.poster.model.AirPodsArtVariant.LEFT_ONLY -> R.drawable.airpods_3_left
            com.soundconnect.poster.model.AirPodsArtVariant.RIGHT_ONLY -> R.drawable.airpods_3_right
            com.soundconnect.poster.model.AirPodsArtVariant.ON_CASE -> R.drawable.airpods_3_on_case
        }
    }

    private fun wordmarkRes(brand: AudioBrand): Int = when (brand) {
        AudioBrand.SONY -> R.drawable.brand_sony_wordmark
        AudioBrand.XIAOMI -> R.drawable.brand_xiaomi_wordmark
        AudioBrand.APPLE -> R.drawable.brand_apple_logo
    }

    private fun codecRes(codec: CodecType): Int = when (codec) {
        CodecType.LDAC -> R.drawable.logo_ldac
        CodecType.AAC -> R.drawable.logo_aac
        CodecType.SBC -> R.drawable.logo_sbc
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            300,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcastPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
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
