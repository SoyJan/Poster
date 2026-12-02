package com.soundconnect.poster.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.soundconnect.poster.model.HudAction

/**
 * Authentic Sony Clarendon slab-serif wordmark rendered via exact vector paths.
 */
@Composable
fun SonyWordmark(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF141416)
) {
    val paths = remember {
        val sPath = PathParser().parsePathString(
            "M98.5,6.8 H108.5 V31.5 H99.2 C96.2,19.6 83.2,13.4 63.0,13.4 C43.5,13.4 33.4,18.0 33.4,24.4 C33.4,31.0 42.4,33.4 65.8,35.8 C94.2,38.6 113.4,43.2 113.4,59.8 C113.4,76.2 95.8,84.5 66.2,84.5 C46.8,84.5 32.0,80.4 23.0,75.0 L21.0,82.0 H10.8 V53.0 H20.4 C24.0,67.2 39.2,75.6 64.5,75.6 C83.8,75.6 95.8,70.8 95.8,63.2 C95.8,55.6 86.0,52.8 62.6,50.6 C34.5,47.8 15.8,43.0 15.8,27.0 C15.8,12.2 33.5,3.6 61.5,3.6 C77.6,3.6 89.2,6.6 96.4,11.4 L98.5,6.8 Z"
        ).toPath()

        val oPath = PathParser().parsePathString(
            "M196.0,3.6 C234.8,3.6 260.2,19.8 260.2,44.0 C260.2,68.4 234.8,84.5 196.0,84.5 C157.2,84.5 131.8,68.4 131.8,44.0 C131.8,19.8 157.2,3.6 196.0,3.6 Z M196.0,12.6 C168.5,12.6 154.0,24.8 154.0,44.0 C154.0,63.2 168.5,75.5 196.0,75.5 C223.5,75.5 238.0,63.2 238.0,44.0 C238.0,24.8 223.5,12.6 196.0,12.6 Z"
        ).toPath().apply { fillType = PathFillType.EvenOdd }

        val nPath = PathParser().parsePathString(
            "M276.0,6.5 H310.5 L359.5,55.2 V22.4 C359.5,16.4 356.2,14.4 348.5,14.4 H342.5 V6.5 H388.5 V14.4 H382.5 C374.8,14.4 371.6,16.4 371.6,22.4 V82.0 H357.8 L302.0,27.6 V66.0 C302.0,72.0 305.2,74.0 313.0,74.0 H319.5 V82.0 H276.0 V74.0 H282.5 C289.8,74.0 293.0,72.0 293.0,66.0 V22.4 C293.0,16.4 289.8,14.4 282.5,14.4 H276.0 V6.5 Z"
        ).toPath()

        val yPath = PathParser().parsePathString(
            "M402.0,6.5 H451.0 V14.4 H444.5 C439.0,14.4 437.4,16.4 440.2,20.6 L457.8,45.2 L475.2,20.6 C478.0,16.4 476.4,14.4 470.8,14.4 H464.0 V6.5 H504.0 V14.4 H498.5 C492.0,14.4 488.5,16.8 483.8,23.0 L464.0,50.6 V66.0 C464.0,72.0 467.2,74.0 475.0,74.0 H482.5 V82.0 H428.5 V74.0 H436.0 C443.8,74.0 447.0,72.0 447.0,66.0 V50.8 L423.8,21.8 C419.2,16.2 415.8,14.4 408.8,14.4 H402.0 V6.5 Z"
        ).toPath()

        listOf(sPath, oPath, nPath, yPath)
    }

    Canvas(modifier = modifier) {
        val sx = size.width / 510f
        val sy = size.height / 88f
        withTransform({ scale(sx, sy, pivot = Offset.Zero) }) {
            paths.forEach { drawPath(path = it, color = color) }
        }
    }
}

/**
 * Precision battery icon with live proportional fill and optional charging bolt.
 */
@Composable
fun BatteryVectorIcon(
    level: Int,
    isCharging: Boolean,
    fillColor: Color,
    strokeColor: Color = Color(0xFF141416),
    boltColor: Color = Color.White,
    width: Dp = 23.dp,
    height: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    val clamped = level.coerceIn(0, 100)
    Canvas(modifier = modifier.size(width = width, height = height)) {
        val sx = size.width / 38f
        val sy = size.height / 20f

        // Outer body
        drawRoundRect(
            color = strokeColor.copy(alpha = 0.80f),
            topLeft = Offset(1.4f * sx, 2.2f * sy),
            size = Size(30.4f * sx, 15.6f * sy),
            cornerRadius = CornerRadius(4.2f * sx, 4.2f * sy),
            style = Stroke(width = 2.1f * sx)
        )

        // Positive terminal nub
        drawRoundRect(
            color = strokeColor.copy(alpha = 0.78f),
            topLeft = Offset(33.6f * sx, 6.6f * sy),
            size = Size(3.2f * sx, 6.8f * sy),
            cornerRadius = CornerRadius(1.5f * sx, 1.5f * sy)
        )

        // Live fill level
        val fillW = (23.6f * (clamped / 100f)).coerceAtLeast(2.4f)
        drawRoundRect(
            color = fillColor,
            topLeft = Offset(4.8f * sx, 5.4f * sy),
            size = Size(fillW * sx, 9.2f * sy),
            cornerRadius = CornerRadius(1.8f * sx, 1.8f * sy)
        )

        // Charging bolt overlay
        if (isCharging) {
            val bolt = Path().apply {
                moveTo(18.4f * sx, 2.8f * sy)
                lineTo(12.4f * sx, 11.0f * sy)
                lineTo(16.6f * sx, 11.0f * sy)
                lineTo(15.6f * sx, 17.2f * sy)
                lineTo(21.6f * sx, 9.0f * sy)
                lineTo(17.4f * sx, 9.0f * sy)
                close()
            }
            drawPath(path = bolt, color = boltColor)
        }
    }
}

/**
 * Minimalist Pause icon (two rounded vertical bars).
 */
@Composable
fun PauseIcon(
    color: Color,
    size: Dp = 15.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 16f
        val sy = this.size.height / 16f
        drawRoundRect(
            color = color,
            topLeft = Offset(3.1f * sx, 2.2f * sy),
            size = Size(3.4f * sx, 11.6f * sy),
            cornerRadius = CornerRadius(1.1f * sx, 1.1f * sy)
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(9.5f * sx, 2.2f * sy),
            size = Size(3.4f * sx, 11.6f * sy),
            cornerRadius = CornerRadius(1.1f * sx, 1.1f * sy)
        )
    }
}

/**
 * Minimalist Play triangle icon.
 */
@Composable
fun PlayIcon(
    color: Color,
    size: Dp = 15.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 16f
        val sy = this.size.height / 16f
        val tri = Path().apply {
            moveTo(4.2f * sx, 2.4f * sy)
            lineTo(13.4f * sx, 8.0f * sy)
            lineTo(4.2f * sx, 13.6f * sy)
            close()
        }
        drawPath(path = tri, color = color)
    }
}

/**
 * Minimalist Skip Previous icon.
 */
@Composable
fun SkipPreviousIcon(
    color: Color,
    size: Dp = 15.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 16f
        val sy = this.size.height / 16f
        drawRoundRect(
            color = color,
            topLeft = Offset(2.6f * sx, 3.0f * sy),
            size = Size(2.1f * sx, 10.0f * sy),
            cornerRadius = CornerRadius(0.8f * sx, 0.8f * sy)
        )
        val tri = Path().apply {
            moveTo(13.2f * sx, 3.1f * sy)
            lineTo(5.6f * sx, 8.0f * sy)
            lineTo(13.2f * sx, 12.9f * sy)
            close()
        }
        drawPath(path = tri, color = color)
    }
}

/**
 * Minimalist Skip Next icon.
 */
@Composable
fun SkipNextIcon(
    color: Color,
    size: Dp = 15.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 16f
        val sy = this.size.height / 16f
        val tri = Path().apply {
            moveTo(2.8f * sx, 3.1f * sy)
            lineTo(10.4f * sx, 8.0f * sy)
            lineTo(2.8f * sx, 12.9f * sy)
            close()
        }
        drawPath(path = tri, color = color)
        drawRoundRect(
            color = color,
            topLeft = Offset(11.3f * sx, 3.0f * sy),
            size = Size(2.1f * sx, 10.0f * sy),
            cornerRadius = CornerRadius(0.8f * sx, 0.8f * sy)
        )
    }
}

/**
 * Official Sony Sound Connect Ambient Sound Control glyphs:
 * - ANC: Solid protective acoustic dome over person silhouette
 * - AMBIENT: Permeable dotted acoustic dome over person silhouette
 * - OFF: Clean minimalist open circle
 */
@Composable
fun SonyAncModeIcon(
    mode: com.soundconnect.poster.model.NcMode,
    color: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 28f
        val sy = this.size.height / 28f
        val stroke = Stroke(width = 1.85f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (mode) {
            com.soundconnect.poster.model.NcMode.ANC -> {
                // Solid protective outer acoustic arc
                drawArc(
                    color = color,
                    startAngle = 152f,
                    sweepAngle = 236f,
                    useCenter = false,
                    topLeft = Offset(6.2f * sx, 4.4f * sy),
                    size = Size(15.6f * sx, 15.6f * sy),
                    style = stroke
                )
                // Person head
                drawCircle(
                    color = color,
                    radius = 2.75f * sx,
                    center = Offset(14f * sx, 11.7f * sy),
                    style = stroke
                )
                // Person shoulders
                val shoulders = Path().apply {
                    moveTo(9.3f * sx, 20.6f * sy)
                    cubicTo(9.8f * sx, 17.6f * sy, 11.7f * sx, 16.3f * sy, 14f * sx, 16.3f * sy)
                    cubicTo(16.3f * sx, 16.3f * sy, 18.2f * sx, 17.6f * sy, 18.7f * sx, 20.6f * sy)
                    close()
                }
                drawPath(path = shoulders, color = color, style = stroke)
            }

            com.soundconnect.poster.model.NcMode.AMBIENT -> {
                // Permeable dotted outer arc (11 crisp dots matching Sony Sound Connect)
                val cx = 14f * sx
                val cy = 12.2f * sy
                val r = 7.9f * sx
                val dotR = 0.95f * sx
                val startDeg = 152.0
                val endDeg = 388.0
                val count = 11
                for (i in 0 until count) {
                    val deg = startDeg + (endDeg - startDeg) * i / (count - 1)
                    val rad = Math.toRadians(deg)
                    drawCircle(
                        color = color,
                        radius = dotR,
                        center = Offset(
                            cx + (r * kotlin.math.cos(rad)).toFloat(),
                            cy + (r * kotlin.math.sin(rad)).toFloat()
                        )
                    )
                }
                // Person head
                drawCircle(
                    color = color,
                    radius = 2.65f * sx,
                    center = Offset(14f * sx, 12.0f * sy),
                    style = stroke
                )
                // Person shoulders
                val shoulders = Path().apply {
                    moveTo(9.4f * sx, 20.6f * sy)
                    cubicTo(9.9f * sx, 17.7f * sy, 11.7f * sx, 16.4f * sy, 14f * sx, 16.4f * sy)
                    cubicTo(16.3f * sx, 16.4f * sy, 18.1f * sx, 17.7f * sy, 18.6f * sx, 20.6f * sy)
                    close()
                }
                drawPath(path = shoulders, color = color, style = stroke)
            }

            com.soundconnect.poster.model.NcMode.OFF -> {
                // Clean minimalist open circle
                drawCircle(
                    color = color,
                    radius = 5.4f * sx,
                    center = Offset(14f * sx, 14f * sy),
                    style = Stroke(width = 1.9f * sx)
                )
            }
        }
    }
}

/**
 * Pastel icon badge rendered inside the centered icon-only Studio Poster HUD.
 */
@Composable
fun PastelHudIconBadge(action: HudAction) {
    val (bgColor, iconTint) = when (action) {
        HudAction.ANC -> Color(0x5793C5FD) to Color(0xFF5B8DEF)       // Pastel sky blue
        HudAction.AMBIENT -> Color(0x576EE7B7) to Color(0xFF3EA882)   // Pastel mint
        HudAction.NC_OFF -> Color(0x4DC4B5FD) to Color(0xFF8577B3)    // Pastel lavender
        HudAction.POWER_OFF -> Color(0x57FDA4AF) to Color(0xFFDE6B78) // Pastel rose coral
        HudAction.POWER_ON -> Color(0x576EE7B7) to Color(0xFF3EA882)  // Pastel mint
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val sx = size.width / 24f
            val sy = size.height / 24f
            val stroke = Stroke(width = 2.15f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round)

            when (action) {
                HudAction.ANC -> {
                    // Noise cancelling headset + diagonal cancel slash
                    val arc = Path().apply {
                        moveTo(5f * sx, 14f * sy)
                        lineTo(5f * sx, 10.5f * sy)
                        cubicTo(5f * sx, 6.4f * sy, 8.1f * sx, 3.5f * sy, 12f * sx, 3.5f * sy)
                        cubicTo(15.9f * sx, 3.5f * sy, 19f * sx, 6.4f * sy, 19f * sx, 10.5f * sy)
                        lineTo(19f * sx, 14f * sy)
                    }
                    drawPath(arc, color = iconTint, style = stroke)
                    drawRoundRect(
                        color = iconTint,
                        topLeft = Offset(4.5f * sx, 12.2f * sy),
                        size = Size(3.6f * sx, 6.4f * sy),
                        cornerRadius = CornerRadius(1.8f * sx, 1.8f * sy),
                        style = stroke
                    )
                    drawRoundRect(
                        color = iconTint,
                        topLeft = Offset(15.9f * sx, 12.2f * sy),
                        size = Size(3.6f * sx, 6.4f * sy),
                        cornerRadius = CornerRadius(1.8f * sx, 1.8f * sy),
                        style = stroke
                    )
                    drawLine(
                        color = iconTint.copy(alpha = 0.9f),
                        start = Offset(3.5f * sx, 3.5f * sy),
                        end = Offset(20.5f * sx, 20.5f * sy),
                        strokeWidth = 2.1f * sx,
                        cap = StrokeCap.Round
                    )
                }

                HudAction.AMBIENT -> {
                    // Ambient sound open waveform bars
                    val bars = listOf(
                        Triple(2.5f, 10f, 14f),
                        Triple(6.3f, 6.5f, 17.5f),
                        Triple(10.1f, 3.5f, 20.5f),
                        Triple(13.9f, 8f, 16f),
                        Triple(17.7f, 5.5f, 18.5f),
                        Triple(21.5f, 10f, 14f)
                    )
                    bars.forEach { (x, y1, y2) ->
                        drawLine(
                            color = iconTint,
                            start = Offset(x * sx, y1 * sy),
                            end = Offset(x * sx, y2 * sy),
                            strokeWidth = 2.15f * sx,
                            cap = StrokeCap.Round
                        )
                    }
                }

                HudAction.NC_OFF -> {
                    // Clean minimal off ring + diagonal bar
                    drawCircle(
                        color = iconTint,
                        radius = 8.8f * sx,
                        center = Offset(12f * sx, 12f * sy),
                        style = stroke
                    )
                    drawLine(
                        color = iconTint,
                        start = Offset(6.4f * sx, 17.6f * sy),
                        end = Offset(17.6f * sx, 6.4f * sy),
                        strokeWidth = 2.15f * sx,
                        cap = StrokeCap.Round
                    )
                }

                HudAction.POWER_OFF, HudAction.POWER_ON -> {
                    // Clean power symbol
                    drawLine(
                        color = iconTint,
                        start = Offset(12f * sx, 2.8f * sy),
                        end = Offset(12f * sx, 11.4f * sy),
                        strokeWidth = 2.25f * sx,
                        cap = StrokeCap.Round
                    )
                    drawArc(
                        color = iconTint,
                        startAngle = -52f,
                        sweepAngle = 284f,
                        useCenter = false,
                        topLeft = Offset(3.5f * sx, 4.2f * sy),
                        size = Size(17f * sx, 17f * sy),
                        style = Stroke(width = 2.25f * sx, cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}
