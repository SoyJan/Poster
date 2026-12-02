package com.soundconnect.poster.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundconnect.poster.R
import com.soundconnect.poster.model.AudioBrand
import com.soundconnect.poster.model.CodecType
import com.soundconnect.poster.model.HeadphoneUiState
import com.soundconnect.poster.model.HudAction
import com.soundconnect.poster.model.MediaSource
import com.soundconnect.poster.model.NcMode
import com.soundconnect.poster.model.NowPlayingState
import com.soundconnect.poster.model.PosterTheme
import com.soundconnect.poster.model.SonyHeadphoneModel
import kotlinx.coroutines.delay

private enum class MediaIndicatorPhase {
    PAUSED,
    GAP,
    PLAY_FLASH,
    BARS
}

// Studio Poster (Sony) palette
private val PosterBgTop = Color(0xFFF4F3EF)
private val PosterBgMid = Color(0xFFEFECE6)
private val PosterBgBottom = Color(0xFFEAE7E0)
private val PosterInk = Color(0xFF141416)
private val PosterCardBg = Color(0xD9FFFFFF)
private val PosterCardBorder = Color(0x1A141416)
private val PosterPillBg = Color(0x14141416)

// Carbon Ember (Xiaomi Sound Pocket) palette
private val CarbonBgTop = Color(0xFF17191F)
private val CarbonBgMid = Color(0xFF101116)
private val CarbonBgBottom = Color(0xFF0A0B0E)
private val CarbonInk = Color(0xFFF4F5F7)
private val CarbonCardBg = Color(0x11FFFFFF)
private val CarbonCardBorder = Color(0x1EFFFFFF)
private val CarbonPillBg = Color(0x17FFFFFF)
private val CarbonPillBorder = Color(0x24FFFFFF)
private val CarbonTitanium = Color(0xFFB7BFCE)
private val CarbonEmberOrange = Color(0xFFFF6900)
private val CarbonEmberBright = Color(0xFFFF8A2B)
private val CarbonEmberDeep = Color(0xFFFF5500)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterScreen(
    headphoneState: HeadphoneUiState,
    nowPlaying: NowPlayingState,
    hasBluetoothPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasPostNotificationPermission: Boolean,
    onRequestBluetoothPermission: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit,
    onSelectNcMode: (NcMode) -> Unit,
    onToggleTwsStereo: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onReconnectTap: () -> Unit,
    mdrDebugHeader: String = "",
    mdrDebugLogs: List<String> = emptyList(),
    onQueryNcDebug: () -> Unit = {}
) {
    val isCarbonEmber = headphoneState.model.theme == PosterTheme.CARBON_EMBER
    val isXiaomiSpeaker = headphoneState.model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET
    val isTwsStereoMode = headphoneState.isTwsStereoMode
    var showMdrDebugDialog by remember { mutableStateOf(false) }

    // Smooth animated theme colors when switching between Sony (Studio Poster) and Xiaomi (Carbon Ember)
    val themeAnimSpec = tween<Color>(480, easing = FastOutSlowInEasing)
    val bgTop by animateColorAsState(if (isCarbonEmber) CarbonBgTop else PosterBgTop, themeAnimSpec, label = "bgTop")
    val bgMid by animateColorAsState(if (isCarbonEmber) CarbonBgMid else PosterBgMid, themeAnimSpec, label = "bgMid")
    val bgBottom by animateColorAsState(if (isCarbonEmber) CarbonBgBottom else PosterBgBottom, themeAnimSpec, label = "bgBottom")
    val inkColor by animateColorAsState(if (isCarbonEmber) CarbonInk else PosterInk, themeAnimSpec, label = "ink")
    val cardBg by animateColorAsState(if (isCarbonEmber) CarbonCardBg else PosterCardBg, themeAnimSpec, label = "cardBg")
    val cardBorder by animateColorAsState(if (isCarbonEmber) CarbonCardBorder else PosterCardBorder, themeAnimSpec, label = "cardBorder")
    val pillBg by animateColorAsState(if (isCarbonEmber) CarbonPillBg else PosterPillBg, themeAnimSpec, label = "pillBg")
    val pillBorder by animateColorAsState(if (isCarbonEmber) CarbonPillBorder else PosterCardBorder, themeAnimSpec, label = "pillBorder")

    val weaveAlpha by animateFloatAsState(
        targetValue = if (isCarbonEmber) 1f else 0f,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "weaveAlpha"
    )
    val emberGlowStrength by animateFloatAsState(
        targetValue = when {
            !isCarbonEmber -> 0f
            headphoneState.isPoweredOff -> 0.25f
            nowPlaying.isPlaying -> 1f
            else -> 0.55f
        },
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "emberGlowStrength"
    )

    // Centered Icon-Only Pastel HUD auto-dismiss state (2000ms inactivity timer)
    var hudVisible by remember { mutableStateOf(false) }
    var displayedHudAction by remember { mutableStateOf(HudAction.ANC) }

    LaunchedEffect(headphoneState.lastHudEvent?.id) {
        val event = headphoneState.lastHudEvent ?: return@LaunchedEffect
        if (event.action == HudAction.ANC ||
            event.action == HudAction.AMBIENT ||
            event.action == HudAction.NC_OFF
        ) {
            return@LaunchedEffect
        }
        displayedHudAction = event.action
        hudVisible = true
        delay(2000L)
        hudVisible = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgMid, bgBottom)))
    ) {
        // Tactile micro-woven acoustic mesh texture (Carbon Ember theme)
        if (weaveAlpha > 0.01f) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(weaveAlpha)
            ) {
                val step = 10.dp.toPx()
                val radius = 0.85.dp.toPx()
                val dotPrimary = Color.White.copy(alpha = 0.052f)
                val dotSecondary = Color.White.copy(alpha = 0.028f)
                var y = 0f
                var row = 0
                while (y < size.height) {
                    val xOffset = if (row % 2 == 0) 0f else step * 0.5f
                    var x = xOffset
                    while (x < size.width) {
                        drawCircle(
                            color = if (row % 2 == 0) dotPrimary else dotSecondary,
                            radius = radius,
                            center = Offset(x, y)
                        )
                        x += step
                    }
                    y += step * 0.65f
                    row++
                }
            }
        }

        // Studio lighting & Acústico Intenso Ember Glow behind the hero canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (isCarbonEmber) {
                val emberCenter = Offset(size.width * 0.44f, size.height * 0.41f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to CarbonEmberOrange.copy(alpha = 0.40f * emberGlowStrength),
                            0.48f to Color(0xFFE05C10).copy(alpha = 0.14f * emberGlowStrength),
                            1.0f to Color.Transparent
                        ),
                        center = emberCenter,
                        radius = size.width * 0.78f
                    ),
                    radius = size.width * 0.78f,
                    center = emberCenter
                )
                val titaniumCenter = Offset(size.width * 0.74f, size.height * 0.06f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF9EAAC2).copy(alpha = 0.15f), Color.Transparent),
                        center = titaniumCenter,
                        radius = size.width * 0.62f
                    ),
                    radius = size.width * 0.62f,
                    center = titaniumCenter
                )
            } else {
                val studioCenter = Offset(size.width * 0.5f, size.height * 0.40f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xB8FFFFFF), Color.Transparent),
                        center = studioCenter,
                        radius = size.width * 0.85f
                    ),
                    radius = size.width * 0.85f,
                    center = studioCenter
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(top = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // TOP HEADER: Brand Wordmark + Name (Left) | Media Pill + Compact Battery (Right)
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp, top = 2.dp)
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onReconnectTap,
                                onLongClick = { showMdrDebugDialog = true }
                            )
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val dotColor = when {
                                headphoneState.isPoweredOff -> Color(0xFFDE6B78)
                                isCarbonEmber && nowPlaying.isPlaying -> CarbonEmberOrange
                                isCarbonEmber && headphoneState.isConnected -> CarbonEmberOrange.copy(alpha = 0.80f)
                                nowPlaying.isPlaying -> Color(0xFF16A34A)
                                headphoneState.isConnected -> Color(0xFF16A34A).copy(alpha = 0.65f)
                                else -> inkColor.copy(alpha = 0.30f)
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))

                            Crossfade(
                                targetState = headphoneState.model.brand,
                                animationSpec = tween(320),
                                label = "brandWordmark"
                            ) { brand ->
                                when (brand) {
                                    AudioBrand.SONY -> {
                                        Image(
                                            painter = painterResource(id = R.drawable.brand_sony_wordmark),
                                            contentDescription = "SONY",
                                            contentScale = ContentScale.Fit,
                                            colorFilter = ColorFilter.tint(inkColor.copy(alpha = 0.82f)),
                                            modifier = Modifier.height(11.dp)
                                        )
                                    }

                                    AudioBrand.XIAOMI -> {
                                        Image(
                                            painter = painterResource(id = R.drawable.brand_xiaomi_wordmark),
                                            contentDescription = "xiaomi",
                                            contentScale = ContentScale.Fit,
                                            colorFilter = ColorFilter.tint(inkColor.copy(alpha = 0.92f)),
                                            modifier = Modifier.height(11.5.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isXiaomiSpeaker && isTwsStereoMode) {
                                "${headphoneState.deviceName} · TWS"
                            } else {
                                headphoneState.deviceName
                            },
                            color = inkColor,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Top-Right Column: Unified Media Pill + Compact Battery Directly Below
                    Column(horizontalAlignment = Alignment.End) {
                        MediaStatusPill(
                            nowPlaying = nowPlaying,
                            inkColor = inkColor,
                            pillBg = pillBg,
                            pillBorder = pillBorder,
                            isCarbonEmber = isCarbonEmber,
                            onClick = onTogglePlayPause
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        CompactBatteryBadge(
                            level = headphoneState.batteryLevel,
                            isCharging = headphoneState.isCharging,
                            inkColor = inkColor,
                            isDarkTheme = isCarbonEmber,
                            modifier = Modifier.padding(end = 3.dp)
                        )
                    }
                }

                // Discreet setup pills (shown ONLY until the user grants permissions)
                if (!hasBluetoothPermission || !hasNotificationPermission || !hasPostNotificationPermission) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!hasBluetoothPermission) {
                            PermissionChip(
                                label = "Permitir Bluetooth",
                                inkColor = inkColor,
                                onClick = onRequestBluetoothPermission
                            )
                        }
                        if (!hasNotificationPermission) {
                            PermissionChip(
                                label = "Now Playing",
                                inkColor = inkColor,
                                onClick = onOpenNotificationSettings
                            )
                        }
                        if (!hasPostNotificationPermission) {
                            PermissionChip(
                                label = "Notificación",
                                inkColor = inkColor,
                                onClick = onRequestPostNotificationPermission
                            )
                        }
                    }
                }
            }

            // HERO STAGE: Giant Official Product Art + Minimalist NC/AMB/OFF Capsule Directly Below (Sony ANC models)
            HeroHeadphoneStage(
                model = headphoneState.model,
                ncMode = headphoneState.ncMode,
                isPlaying = nowPlaying.isPlaying,
                isPoweredOff = headphoneState.isPoweredOff,
                isNowPlayingVisible = nowPlaying.isActive,
                isCarbonEmber = isCarbonEmber,
                isTwsStereoMode = isXiaomiSpeaker && isTwsStereoMode,
                onSelectNcMode = onSelectNcMode,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )

            // BOTTOM STACK: Dynamic Now Playing Pill (never hidden for controls!) + Codec/Tech Card
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedVisibility(
                    visible = nowPlaying.isActive,
                    enter = fadeIn(tween(320)) + expandVertically(tween(340)),
                    exit = fadeOut(tween(280)) + shrinkVertically(tween(320))
                ) {
                    NowPlayingPill(
                        state = nowPlaying,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext
                    )
                }

                CodecCard(
                    model = headphoneState.model,
                    codec = headphoneState.codec,
                    dseeEnabled = headphoneState.dseeEnabled,
                    specsText = headphoneState.codecSpecsText,
                    isCarbonEmber = isCarbonEmber,
                    isTwsStereoMode = isXiaomiSpeaker && isTwsStereoMode,
                    onToggleTwsStereo = {
                        if (isXiaomiSpeaker) {
                            onToggleTwsStereo()
                        }
                    },
                    inkColor = inkColor,
                    cardBg = cardBg,
                    cardBorder = cardBorder
                )
            }
        }

        // CENTERED ICON-ONLY PASTEL HARDWARE HUD (Theme-adaptive, borderless, 2s auto fade-out)
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            AnimatedVisibility(
                visible = hudVisible,
                enter = fadeIn(tween(280, easing = FastOutSlowInEasing)) +
                    scaleIn(initialScale = 0.90f, animationSpec = tween(280, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(380, easing = FastOutSlowInEasing)) +
                    scaleOut(targetScale = 0.94f, animationSpec = tween(380, easing = FastOutSlowInEasing))
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .shadow(
                            elevation = 16.dp,
                            shape = RoundedCornerShape(26.dp),
                            ambientColor = Color(0x4D000000),
                            spotColor = Color(0x4D000000)
                        )
                        .clip(RoundedCornerShape(26.dp))
                        .background(if (isCarbonEmber) Color(0xEB1A1C22) else Color(0xF0F4F3EF)),
                    contentAlignment = Alignment.Center
                ) {
                    PastelHudIconBadge(action = displayedHudAction)
                }
            }
        }

        if (showMdrDebugDialog) {
            val clipboard = LocalClipboardManager.current
            var copied by remember { mutableStateOf(false) }
            val fullDump = remember(mdrDebugHeader, mdrDebugLogs) {
                buildString {
                    appendLine(mdrDebugHeader)
                    if (mdrDebugLogs.isEmpty()) {
                        appendLine("(Sin paquetes NCASM todavía — toca Leer NC o el botón físico)")
                    } else {
                        mdrDebugLogs.forEach { appendLine(it) }
                    }
                }.trimEnd()
            }
            AlertDialog(
                onDismissRequest = { showMdrDebugDialog = false },
                title = {
                    Text(
                        text = "Sony MDR Hex Monitor",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = mdrDebugHeader,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (mdrDebugLogs.isEmpty()) {
                                "Sin paquetes todavía. Toca «Leer NC» o presiona el botón físico de tus audífonos."
                            } else {
                                mdrDebugLogs.joinToString("\n")
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            lineHeight = 14.sp
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(fullDump))
                            copied = true
                        }
                    ) {
                        Text(if (copied) "¡Copiado!" else "Copiar log")
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onQueryNcDebug) {
                            Text("Leer NC")
                        }
                        TextButton(onClick = { showMdrDebugDialog = false }) {
                            Text("Cerrar")
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun CompactBatteryBadge(
    level: Int,
    isCharging: Boolean,
    inkColor: Color,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val clamped = level.coerceIn(0, 100)
    val fillColor = when {
        isCharging -> Color(0xFF22C55E)
        clamped <= 15 -> Color(0xFFEF4444)
        clamped <= 25 -> Color(0xFFF59E0B)
        else -> inkColor
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        BatteryVectorIcon(
            level = clamped,
            isCharging = isCharging,
            fillColor = fillColor,
            strokeColor = inkColor,
            boltColor = if (isDarkTheme) Color(0xFF101116) else Color.White,
            width = 23.dp,
            height = 12.dp
        )
        Text(
            text = "$clamped%",
            color = inkColor.copy(alpha = 0.88f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp
        )
    }
}

@Composable
private fun PermissionChip(
    label: String,
    inkColor: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = inkColor.copy(alpha = 0.09f)
    ) {
        Text(
            text = label,
            color = inkColor.copy(alpha = 0.85f),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

/**
 * Top-right unified pill with generous 21dp equalizer slot so all 4 bars display completely:
 * [Source App Logo / Multipoint BT Icon (14dp)] | [Pause -> FadeIn Play -> FadeIn 4 Bars (21dp)]
 */
@Composable
private fun MediaStatusPill(
    nowPlaying: NowPlayingState,
    inkColor: Color,
    pillBg: Color,
    pillBorder: Color,
    isCarbonEmber: Boolean,
    onClick: () -> Unit
) {
    val isPlaying = nowPlaying.isPlaying
    var phase by remember {
        mutableStateOf(if (isPlaying) MediaIndicatorPhase.BARS else MediaIndicatorPhase.PAUSED)
    }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(isPlaying) {
        if (!initialized) {
            initialized = true
            phase = if (isPlaying) MediaIndicatorPhase.BARS else MediaIndicatorPhase.PAUSED
            return@LaunchedEffect
        }

        if (!isPlaying) {
            phase = MediaIndicatorPhase.GAP
            delay(120L)
            phase = MediaIndicatorPhase.PAUSED
        } else {
            phase = MediaIndicatorPhase.GAP
            delay(120L)
            phase = MediaIndicatorPhase.PLAY_FLASH
            delay(820L)
            phase = MediaIndicatorPhase.GAP
            delay(130L)
            phase = MediaIndicatorPhase.BARS
        }
    }

    val pauseAlpha by animateFloatAsState(
        targetValue = if (phase == MediaIndicatorPhase.PAUSED) 1f else 0f,
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "pauseAlpha"
    )
    val pauseScale by animateFloatAsState(
        targetValue = if (phase == MediaIndicatorPhase.PAUSED) 1f else 0.84f,
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "pauseScale"
    )

    val playAlpha by animateFloatAsState(
        targetValue = if (phase == MediaIndicatorPhase.PLAY_FLASH) 1f else 0f,
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "playAlpha"
    )
    val playScale by animateFloatAsState(
        targetValue = if (phase == MediaIndicatorPhase.PLAY_FLASH) 1f else 0.84f,
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "playScale"
    )

    val barsAlpha by animateFloatAsState(
        targetValue = if (phase == MediaIndicatorPhase.BARS) 1f else 0f,
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "barsAlpha"
    )
    val barsScale by animateFloatAsState(
        targetValue = if (phase == MediaIndicatorPhase.BARS) 1f else 0.84f,
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "barsScale"
    )

    val hasSourceBadge = nowPlaying.isActive && (
        nowPlaying.source == MediaSource.MULTIPOINT ||
            (nowPlaying.source == MediaSource.LOCAL_APP && nowPlaying.sourceAppIcon != null)
        )

    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(pillBg)
            .border(1.dp, pillBorder, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        if (hasSourceBadge) {
            when (nowPlaying.source) {
                MediaSource.MULTIPOINT -> {
                    Image(
                        painter = painterResource(id = R.drawable.ic_source_multipoint),
                        contentDescription = "Dispositivo Multipoint",
                        contentScale = ContentScale.Fit,
                        colorFilter = if (isCarbonEmber) ColorFilter.tint(inkColor) else null,
                        modifier = Modifier.height(14.dp)
                    )
                }

                MediaSource.LOCAL_APP -> {
                    val bmp = nowPlaying.sourceAppIcon
                    val imgBitmap = remember(bmp) {
                        if (bmp != null && !bmp.isRecycled) bmp.asImageBitmap() else null
                    }
                    if (imgBitmap != null) {
                        Image(
                            bitmap = imgBitmap,
                            contentDescription = "App multimedia",
                            contentScale = ContentScale.Fit,
                            colorFilter = if (nowPlaying.sourceIconIsMonochrome) {
                                ColorFilter.tint(inkColor)
                            } else {
                                null
                            },
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                MediaSource.NONE -> Unit
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(12.dp)
                    .background(inkColor.copy(alpha = 0.20f))
            )
        }

        // Wide 21dp slot guarantees all 4 equalizer bars (17.5dp total) never clip
        Box(
            modifier = Modifier.size(width = 21.dp, height = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            if (pauseAlpha > 0.01f) {
                PauseIcon(
                    color = inkColor,
                    size = 14.dp,
                    modifier = Modifier
                        .alpha(pauseAlpha)
                        .scale(pauseScale)
                )
            }
            if (playAlpha > 0.01f) {
                PlayIcon(
                    color = inkColor,
                    size = 14.dp,
                    modifier = Modifier
                        .alpha(playAlpha)
                        .scale(playScale)
                )
            }
            if (barsAlpha > 0.01f) {
                AnimatedEqualizerBars(
                    inkColor = inkColor,
                    useEmberGradient = isCarbonEmber,
                    modifier = Modifier
                        .alpha(barsAlpha)
                        .scale(barsScale)
                )
            }
        }
    }
}

@Composable
private fun AnimatedEqualizerBars(
    inkColor: Color,
    useEmberGradient: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "eqBars")
    val b1 by infinite.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(460, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b1"
    )
    val b2 by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(340, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b2"
    )
    val b3 by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(530, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b3"
    )
    val b4 by infinite.animateFloat(
        initialValue = 0.90f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(tween(400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b4"
    )

    val emberBrush = remember {
        Brush.verticalGradient(listOf(CarbonEmberBright, CarbonEmberDeep))
    }

    Row(
        modifier = modifier.height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        listOf(b1, b2, b3, b4).forEach { frac ->
            val barModifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight(frac)
                .clip(CircleShape)
            Box(
                modifier = if (useEmberGradient) {
                    barModifier.background(emberBrush)
                } else {
                    barModifier.background(inkColor)
                }
            )
        }
    }
}

@Composable
private fun HeroHeadphoneStage(
    model: SonyHeadphoneModel,
    ncMode: NcMode,
    isPlaying: Boolean,
    isPoweredOff: Boolean,
    isNowPlayingVisible: Boolean,
    isCarbonEmber: Boolean,
    isTwsStereoMode: Boolean,
    onSelectNcMode: (NcMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "heroFloat")
    val floatOffset by infinite.animateFloat(
        initialValue = 0f,
        targetValue = -6f,
        animationSpec = infiniteRepeatable(tween(2800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "floatY"
    )
    val pulseProgress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse"
    )

    val isXiaomiSpeaker = model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET
    val showAncCapsule = model.supportsAnc && !isPoweredOff

    val artMaxHeight by animateDpAsState(
        targetValue = when {
            isXiaomiSpeaker && isTwsStereoMode -> if (isNowPlayingVisible) 318.dp else 356.dp
            isXiaomiSpeaker -> if (isNowPlayingVisible) 346.dp else 388.dp
            showAncCapsule -> if (isNowPlayingVisible) 236.dp else 284.dp
            else -> if (isNowPlayingVisible) 292.dp else 340.dp
        },
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "artHeight"
    )
    val imgAlpha by animateFloatAsState(
        targetValue = if (isPoweredOff) 0.38f else 1f,
        animationSpec = tween(320),
        label = "imgAlpha"
    )
    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.1f) })
    }

    // Smooth TWS twin speaker choreography for Xiaomi Sound Pocket
    val mainOffsetX by animateDpAsState(
        targetValue = if (isTwsStereoMode) 46.dp else 0.dp,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "twsMainX"
    )
    val mainScale by animateFloatAsState(
        targetValue = if (isTwsStereoMode) 0.96f else 1f,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "twsMainScale"
    )
    val mainRotation by animateFloatAsState(
        targetValue = if (isTwsStereoMode) 2.5f else 0f,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "twsMainRot"
    )
    val twinAlpha by animateFloatAsState(
        targetValue = if (isTwsStereoMode) (if (isPoweredOff) 0.30f else 0.86f) else 0f,
        animationSpec = tween(440, easing = FastOutSlowInEasing),
        label = "twsTwinAlpha"
    )
    val twinOffsetX by animateDpAsState(
        targetValue = if (isTwsStereoMode) (-60).dp else 0.dp,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "twsTwinX"
    )
    val twinScale by animateFloatAsState(
        targetValue = if (isTwsStereoMode) 0.88f else 0.72f,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "twsTwinScale"
    )
    val twinRotation by animateFloatAsState(
        targetValue = if (isTwsStereoMode) -6f else 0f,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "twsTwinRot"
    )

    val ringBaseColor = if (isCarbonEmber) CarbonEmberOrange else PosterInk
    val ringMaxAlpha = if (isCarbonEmber) 0.34f else 0.16f

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            // Subtle expanding acoustic ring when playing
            if (isPlaying && !isPoweredOff) {
                val scale = 0.92f + pulseProgress * 0.30f
                val ringAlpha = ((1f - pulseProgress) * ringMaxAlpha).coerceIn(0f, ringMaxAlpha)
                Box(
                    modifier = Modifier
                        .size(if (isXiaomiSpeaker) 276.dp else if (showAncCapsule) 210.dp else 236.dp)
                        .scale(scale)
                        .border(1.dp, ringBaseColor.copy(alpha = ringAlpha), CircleShape)
                )
            }

            // Secondary twin Xiaomi Sound Pocket speaker in TWS Stereo mode
            if (twinAlpha > 0.01f) {
                Image(
                    painter = painterResource(id = R.drawable.xiaomi_sound_pocket_official),
                    contentDescription = "Xiaomi Sound Pocket Estéreo",
                    contentScale = ContentScale.Fit,
                    colorFilter = if (isPoweredOff) grayscaleFilter else null,
                    modifier = Modifier
                        .height(artMaxHeight)
                        .aspectRatio(606f / 1040f)
                        .offset(
                            x = twinOffsetX,
                            y = 14.dp + (if (isPlaying && !isPoweredOff) (floatOffset * 0.7f).dp else 0.dp)
                        )
                        .scale(twinScale)
                        .rotate(twinRotation)
                        .alpha(twinAlpha)
                )
            }

            // Primary Official Product Artwork (ZERO blurred dot beneath it!)
            Crossfade(
                targetState = model,
                animationSpec = tween(380, easing = FastOutSlowInEasing),
                label = "heroModelArt"
            ) { currentModel ->
                val drawableRes = when (currentModel) {
                    SonyHeadphoneModel.WH_XB910N -> R.drawable.xb910n_official
                    SonyHeadphoneModel.WH_CH720N -> R.drawable.wh_ch720n_official
                    SonyHeadphoneModel.WH_CH520 -> R.drawable.wh_ch520_official
                    SonyHeadphoneModel.WI_C100 -> R.drawable.wi_c100_official
                    SonyHeadphoneModel.XIAOMI_SOUND_POCKET -> R.drawable.xiaomi_sound_pocket_official
                }
                val isSpeaker = currentModel == SonyHeadphoneModel.XIAOMI_SOUND_POCKET
                Image(
                    painter = painterResource(id = drawableRes),
                    contentDescription = currentModel.defaultDisplayName,
                    contentScale = ContentScale.Fit,
                    colorFilter = if (isPoweredOff) grayscaleFilter else null,
                    modifier = (if (isSpeaker) {
                        Modifier.height(artMaxHeight).aspectRatio(606f / 1040f)
                    } else {
                        Modifier.fillMaxWidth().height(artMaxHeight)
                    })
                        .offset(
                            x = mainOffsetX,
                            y = if (isPlaying && !isPoweredOff) floatOffset.dp else 0.dp
                        )
                        .scale(mainScale)
                        .rotate(mainRotation)
                        .alpha(imgAlpha)
                )
            }
        }

        // Minimalist Sony Translucent Editorial Icon-Only NC/AMB/OFF Capsule directly beneath headphones
        AnimatedVisibility(
            visible = showAncCapsule,
            enter = fadeIn(tween(280)) + expandVertically(tween(300)),
            exit = fadeOut(tween(220)) + shrinkVertically(tween(260))
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(14.dp))
                SonyAncControlCapsule(
                    activeMode = ncMode,
                    onSelectMode = onSelectNcMode
                )
            }
        }
    }
}

/**
 * Minimalist frosted translucent capsule with Editorial dark-ink active circle and icon-only
 * official Sony Sound Connect NC / Ambient / Off glyphs.
 */
@Composable
private fun SonyAncControlCapsule(
    activeMode: NcMode,
    onSelectMode: (NcMode) -> Unit
) {
    val modes = remember { listOf(NcMode.ANC, NcMode.AMBIENT, NcMode.OFF) }

    Row(
        modifier = Modifier
            .shadow(
                elevation = 10.dp,
                shape = CircleShape,
                ambientColor = Color(0x1C141416),
                spotColor = Color(0x1C141416)
            )
            .clip(CircleShape)
            .background(Color(0xBDFFFFFF))
            .border(1.dp, Color(0x15141416), CircleShape)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        modes.forEach { mode ->
            val isSelected = mode == activeMode
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) PosterInk else Color(0x08141416),
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                label = "ancBg_${mode.name}"
            )
            val iconColor by animateColorAsState(
                targetValue = if (isSelected) PosterBgTop else PosterInk.copy(alpha = 0.56f),
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                label = "ancFg_${mode.name}"
            )
            val borderColor by animateColorAsState(
                targetValue = if (isSelected) PosterInk else PosterInk.copy(alpha = 0.24f),
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                label = "ancBorder_${mode.name}"
            )
            val scale by animateFloatAsState(
                targetValue = if (isSelected) 1.05f else 1f,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "ancScale_${mode.name}"
            )

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .background(bgColor)
                    .border(1.35.dp, borderColor, CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelectMode(mode) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                SonyAncModeIcon(
                    mode = mode,
                    color = iconColor,
                    size = 23.dp
                )
            }
        }
    }
}

@Composable
private fun NowPlayingPill(
    state: NowPlayingState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = state.bgStart.copy(alpha = 0.45f),
                spotColor = state.bgStart.copy(alpha = 0.45f)
            )
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(state.bgStart, state.bgMid, state.bgEnd)
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
    ) {
        // Soft warm center-bottom radial glow
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(state.glowColor, Color.Transparent),
                        center = Offset(340f, 160f),
                        radius = 360f
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Rounded square album art
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color.Black.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = state.albumArt
                val imgBitmap = remember(bmp) {
                    if (bmp != null && !bmp.isRecycled) bmp.asImageBitmap() else null
                }
                if (imgBitmap != null) {
                    Image(
                        bitmap = imgBitmap,
                        contentDescription = state.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .border(1.6.dp, Color.White.copy(alpha = 0.78f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .border(1.4.dp, Color.White.copy(alpha = 0.78f), CircleShape)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Middle: Bold Title + Light Artist
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.15).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.artist.isNotBlank()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = state.artist,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Light,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Right: Minimalist Previous / Play-Pause / Next controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onSkipPrevious),
                    contentAlignment = Alignment.Center
                ) {
                    SkipPreviousIcon(color = Color.White.copy(alpha = 0.82f), size = 14.dp)
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isPlaying) {
                        PauseIcon(color = Color.White.copy(alpha = 0.92f), size = 16.dp)
                    } else {
                        PlayIcon(color = Color.White.copy(alpha = 0.92f), size = 16.dp)
                    }
                }

                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onSkipNext),
                    contentAlignment = Alignment.Center
                ) {
                    SkipNextIcon(color = Color.White.copy(alpha = 0.82f), size = 14.dp)
                }
            }
        }
    }
}

@Composable
private fun CodecCard(
    model: SonyHeadphoneModel,
    codec: CodecType,
    dseeEnabled: Boolean,
    specsText: String,
    isCarbonEmber: Boolean,
    isTwsStereoMode: Boolean,
    onToggleTwsStereo: () -> Unit,
    inkColor: Color,
    cardBg: Color,
    cardBorder: Color
) {
    val isXiaomi = model == SonyHeadphoneModel.XIAOMI_SOUND_POCKET
    val shape = RoundedCornerShape(16.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg)
            .border(1.dp, cardBorder, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Official LDAC, AAC, or SBC logo (tinted crisp white on Carbon Ember)
                val codecTint = if (isCarbonEmber) ColorFilter.tint(CarbonInk) else null
                when (codec) {
                    CodecType.LDAC -> {
                        Image(
                            painter = painterResource(id = R.drawable.logo_ldac),
                            contentDescription = "LDAC",
                            contentScale = ContentScale.Fit,
                            colorFilter = codecTint,
                            modifier = Modifier.height(22.dp)
                        )
                    }
                    CodecType.AAC -> {
                        Image(
                            painter = painterResource(id = R.drawable.logo_aac),
                            contentDescription = "AAC",
                            contentScale = ContentScale.Fit,
                            colorFilter = codecTint,
                            modifier = Modifier.height(28.dp)
                        )
                    }
                    CodecType.SBC -> {
                        Image(
                            painter = painterResource(id = R.drawable.logo_sbc),
                            contentDescription = "SBC",
                            contentScale = ContentScale.Fit,
                            colorFilter = codecTint,
                            modifier = Modifier.height(22.dp)
                        )
                    }
                }

                if (isXiaomi) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(15.dp)
                            .background(inkColor.copy(alpha = 0.20f))
                    )
                    if (isTwsStereoMode) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CarbonEmberOrange.copy(alpha = 0.18f))
                                .border(0.8.dp, CarbonEmberOrange.copy(alpha = 0.38f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(CarbonEmberOrange)
                            )
                            Text(
                                text = "TWS · L+R",
                                color = CarbonEmberBright,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                        }
                    } else {
                        Text(
                            text = "BT 5.4",
                            color = CarbonTitanium,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        )
                    }
                } else if (dseeEnabled) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(16.dp)
                            .background(inkColor.copy(alpha = 0.20f))
                    )
                    Image(
                        painter = painterResource(id = R.drawable.logo_dsee),
                        contentDescription = "DSEE",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .height(15.dp)
                            .alpha(0.92f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(7.dp))

            // Working kHz · bit enclosed in an ultra-thin hairline outline
            val outlineColor = if (isCarbonEmber) {
                CarbonTitanium.copy(alpha = 0.45f)
            } else {
                PosterInk.copy(alpha = 0.72f)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .border(
                        width = 0.6.dp,
                        color = outlineColor,
                        shape = RoundedCornerShape(5.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = specsText,
                    color = inkColor.copy(alpha = 0.84f),
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = (-0.2).sp
                )
            }
        }

        // Right Anchor: Xiaomi interactive 5W/IP67 <-> 10W/STEREO badge OR Sony Hi-Res emblem
        if (isXiaomi) {
            Spacer(modifier = Modifier.width(10.dp))
            XiaomiAcousticBadge(
                isTwsStereoMode = isTwsStereoMode,
                onClick = onToggleTwsStereo
            )
        } else if (codec.isHiRes) {
            Spacer(modifier = Modifier.width(10.dp))
            Image(
                painter = painterResource(id = R.drawable.logo_hires),
                contentDescription = "Hi-Res Audio Wireless",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
        }
    }
}

/**
 * Interactive brushed-titanium / tangerine badge on Xiaomi Sound Pocket card.
 * Tapping toggles between 1 speaker (5W / IP67) and TWS Stereo Pair (10W / STEREO).
 */
@Composable
private fun XiaomiAcousticBadge(
    isTwsStereoMode: Boolean,
    onClick: () -> Unit
) {
    val badgeShape = RoundedCornerShape(11.dp)
    val bgBrush = if (isTwsStereoMode) {
        Brush.linearGradient(
            listOf(CarbonEmberOrange.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
        )
    } else {
        Brush.linearGradient(
            listOf(Color(0xFFB4BED2).copy(alpha = 0.14f), Color.White.copy(alpha = 0.04f))
        )
    }
    val borderColor = if (isTwsStereoMode) {
        CarbonEmberOrange.copy(alpha = 0.42f)
    } else {
        CarbonTitanium.copy(alpha = 0.28f)
    }

    Column(
        modifier = Modifier
            .size(48.dp)
            .clip(badgeShape)
            .background(bgBrush)
            .border(1.dp, borderColor, badgeShape)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = if (isTwsStereoMode) "10W" else "5W",
            color = if (isTwsStereoMode) CarbonEmberBright else Color(0xFFE8ECF4),
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.2).sp,
            lineHeight = 13.sp
        )
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(0.8.dp)
                .background(Color.White.copy(alpha = 0.16f))
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = if (isTwsStereoMode) "STEREO" else "IP67",
            color = if (isTwsStereoMode) Color.White.copy(alpha = 0.80f) else CarbonTitanium,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            lineHeight = 9.sp
        )
    }
}
