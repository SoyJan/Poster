package com.soundconnect.poster.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import com.soundconnect.poster.R
import kotlin.math.min

/**
 * Lightweight high-DPI asset helpers for native Android RemoteViews Widgets and Notifications.
 * All text, cards, borders, and Sony NC/AMB/OFF vectors are rendered natively by Android at full
 * screen PPI — this helper only produces crisp dynamic battery fills, tinted wordmarks, and
 * the twin TWS Sound Pocket composition.
 */
object SurfaceCardRenderer {

    private const val COLOR_CHARGE_GREEN = 0xFF22C55E.toInt()
    private const val COLOR_LOW_RED = 0xFFEF4444.toInt()

    private val rawCache = mutableMapOf<Int, Bitmap>()
    @Volatile
    private var cachedTwinPocket: Bitmap? = null

    @Synchronized
    private fun loadRaw(context: Context, resId: Int, maxDim: Int = 520): Bitmap? {
        rawCache[resId]?.let { if (!it.isRecycled) return it }
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, opts)
            var sample = 1
            while (opts.outWidth / sample > maxDim * 2 || opts.outHeight / sample > maxDim * 2) {
                sample *= 2
            }
            val raw = BitmapFactory.decodeResource(
                context.resources,
                resId,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            ) ?: return null
            val scale = min(maxDim.toFloat() / raw.width, maxDim.toFloat() / raw.height)
            val result = if (scale < 0.95f) {
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
            rawCache[resId] = result
            result
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Crisp 120x64 battery icon bitmap with exact live fill percentage and optional charging bolt.
     */
    fun renderBatteryIcon(
        level: Int,
        isCharging: Boolean,
        strokeColor: Int,
        boltColor: Int
    ): Bitmap {
        val w = 120
        val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val clamped = level.coerceIn(0, 100)

        val bodyRect = RectF(5f, 7f, 100f, 57f)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6.2f
            color = withAlpha(strokeColor, 208)
        }
        canvas.drawRoundRect(bodyRect, 13f, 13f, strokePaint)

        // Terminal nub
        val nubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(strokeColor, 200)
        }
        canvas.drawRoundRect(RectF(105f, 21f, 115f, 43f), 4.5f, 4.5f, nubPaint)

        // Proportional fill
        val fillColor = when {
            isCharging -> COLOR_CHARGE_GREEN
            clamped <= 15 -> COLOR_LOW_RED
            else -> strokeColor
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
        val maxFillW = 77f
        val fillW = (maxFillW * (clamped / 100f)).coerceAtLeast(7f)
        canvas.drawRoundRect(RectF(14f, 16f, 14f + fillW, 48f), 5.5f, 5.5f, fillPaint)

        if (isCharging) {
            val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = boltColor }
            val cx = bodyRect.centerX()
            val cy = bodyRect.centerY()
            val bolt = Path().apply {
                moveTo(cx + 4f, cy - 17f)
                lineTo(cx - 10f, cy + 2f)
                lineTo(cx - 1f, cy + 2f)
                lineTo(cx - 4f, cy + 17f)
                lineTo(cx + 10f, cy - 2f)
                lineTo(cx + 1f, cy - 2f)
                close()
            }
            canvas.drawPath(bolt, boltPaint)
        }

        return bmp
    }

    /**
     * Renders a crisp tinted copy of a transparent silhouette drawable (brand wordmark or codec logo).
     */
    fun renderTintedAsset(context: Context, resId: Int, tintColor: Int, maxDim: Int = 360): Bitmap? {
        val src = loadRaw(context, resId, maxDim = maxDim) ?: return null
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /**
     * Renders the crisp overlapping twin Xiaomi Sound Pocket composition for TWS Stereo mode.
     */
    @Synchronized
    fun renderTwinSoundPocket(context: Context): Bitmap? {
        cachedTwinPocket?.let { if (!it.isRecycled) return it }
        val art = loadRaw(context, R.drawable.xiaomi_sound_pocket_official, maxDim = 480) ?: return null
        val w = 440
        val h = 480
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // Secondary speaker tucked behind on left
        canvas.save()
        val twinH = h * 0.80f
        val twinW = twinH * (art.width.toFloat() / art.height.toFloat())
        val twinCx = w * 0.34f
        val twinCy = h * 0.54f
        canvas.rotate(-6f, twinCx, twinCy)
        val twinPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 218 }
        canvas.drawBitmap(
            art,
            null,
            RectF(twinCx - twinW / 2f, twinCy - twinH / 2f, twinCx + twinW / 2f, twinCy + twinH / 2f),
            twinPaint
        )
        canvas.restore()

        // Primary speaker foreground on right
        canvas.save()
        val mainH = h * 0.90f
        val mainW = mainH * (art.width.toFloat() / art.height.toFloat())
        val mainCx = w * 0.64f
        val mainCy = h * 0.50f
        canvas.rotate(2.5f, mainCx, mainCy)
        val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            art,
            null,
            RectF(mainCx - mainW / 2f, mainCy - mainH / 2f, mainCx + mainW / 2f, mainCy + mainH / 2f),
            mainPaint
        )
        canvas.restore()

        cachedTwinPocket = out
        return out
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
    }
}
