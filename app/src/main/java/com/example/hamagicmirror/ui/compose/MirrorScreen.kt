package com.example.hamagicmirror.ui.compose

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.model.MirrorItemState
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorFonts
import com.example.hamagicmirror.ui.theme.MirrorTheme

@Composable
fun MirrorScreen(
    state: MirrorUiState,
    onOpenSettings: () -> Unit,
    onDismissNotification: (Long) -> Unit,
    onDismissModal: (Long) -> Unit,
    modifier: Modifier = Modifier,
    zoneContent: @Composable (MirrorZone, Alignment.Horizontal) -> Unit
) {
    val density = LocalDensity.current
    val shiftXPx = with(density) { state.pixelShiftOffsetDp.first.dp.toPx() }
    val shiftYPx = with(density) { state.pixelShiftOffsetDp.second.dp.toPx() }

    val displayAlpha by animateFloatAsState(
        targetValue = if (state.displayEnabled) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (state.displayEnabled) 420 else 280,
            easing = FastOutSlowInEasing
        ),
        label = "displayAlpha"
    )
    val displayScale by animateFloatAsState(
        targetValue = if (state.displayEnabled) 1f else 0.985f,
        animationSpec = tween(
            durationMillis = if (state.displayEnabled) 420 else 280,
            easing = FastOutSlowInEasing
        ),
        label = "displayScale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MirrorColors.Background)
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { onOpenSettings() }
                )
            }
    ) {
        if (displayAlpha > 0f || state.displayEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = shiftXPx
                        translationY = shiftYPx
                        alpha = displayAlpha
                        scaleX = displayScale
                        scaleY = displayScale
                    }
                    .padding(28.dp)
            ) {
                // Top-Left Zone
                MirrorZoneColumn(
                    zone = MirrorZone.TOP_LEFT,
                    horizontalAlignment = Alignment.Start,
                    state = state,
                    zoneContent = zoneContent,
                    modifier = Modifier.align(Alignment.TopStart)
                )

                // Top-Right Zone
                MirrorZoneColumn(
                    zone = MirrorZone.TOP_RIGHT,
                    horizontalAlignment = Alignment.End,
                    state = state,
                    zoneContent = zoneContent,
                    modifier = Modifier.align(Alignment.TopEnd)
                )

                // Center Zone
                MirrorZoneColumn(
                    zone = MirrorZone.CENTER,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    state = state,
                    zoneContent = zoneContent,
                    modifier = Modifier.align(Alignment.Center)
                )

                // Demo Panel
                if (state.showDemoPanel) {
                    DemoPanel(
                        sampleItems = state.sampleItems,
                        iconMapper = state.iconMapper,
                        mdiFontFamily = state.mdiFontFamily,
                        fontScale = state.fontScale,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }

                // Bottom-Left Zone
                MirrorZoneColumn(
                    zone = MirrorZone.BOTTOM_LEFT,
                    horizontalAlignment = Alignment.Start,
                    state = state,
                    zoneContent = zoneContent,
                    modifier = Modifier.align(Alignment.BottomStart)
                )

                // Bottom-Right Zone
                MirrorZoneColumn(
                    zone = MirrorZone.BOTTOM_RIGHT,
                    horizontalAlignment = Alignment.End,
                    state = state,
                    zoneContent = zoneContent,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )

                // Subtle Status Line
                val status = state.statusText
                if (!status.isNullOrBlank()) {
                    Text(
                        text = status,
                        color = MirrorColors.TextMuted,
                        fontFamily = MirrorFonts.Light,
                        fontWeight = MirrorFonts.LightWeight,
                        fontSize = (13f * state.fontScale).sp,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }

                // Notification Banner Container (TOP or BOTTOM)
                val isBottom = state.messagePosition == "BOTTOM"
                NotificationBannerStack(
                    notifications = state.notifications,
                    isBottom = isBottom,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale,
                    onDismiss = onDismissNotification,
                    touchModeEnabled = state.touchModeEnabled,
                    modifier = Modifier.align(
                        if (isBottom) Alignment.BottomCenter else Alignment.TopCenter
                    )
                )

                // Center Important Notification Overlay
                ImportantModalOverlay(
                    modals = state.importantModals,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale,
                    onDismiss = onDismissModal,
                    touchModeEnabled = state.touchModeEnabled
                )
            }
        }
    }
}

@Composable
private fun MirrorZoneColumn(
    zone: MirrorZone,
    horizontalAlignment: Alignment.Horizontal,
    state: MirrorUiState,
    zoneContent: @Composable (MirrorZone, Alignment.Horizontal) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = horizontalAlignment
    ) {
        if (state.clockVisible && state.clockZone == zone) {
            MirrorClock(
                horizontalAlignment = horizontalAlignment,
                fontScale = state.fontScale
            )
        }
        zoneContent(zone, horizontalAlignment)
    }
}

@Preview(name = "Mirror Screen", widthDp = 960, heightDp = 540)
@Composable
private fun MirrorScreenPreview() {
    MirrorTheme {
        MirrorScreen(
            state = MirrorUiState(
                showDemoPanel = true,
                sampleItems = listOf(
                    MirrorItemState("Wohnzimmer: 22.1 °C", "mdi:sofa"),
                    MirrorItemState("Küche: 21.5 °C", "mdi:silverware-fork-knife"),
                    MirrorItemState("PV-Anlage: 1.840 W", "mdi:solar-power")
                ),
                statusText = "Demo-Modus • Long-Press für Einstellungen",
                notifications = listOf(
                    NotificationUiModel(1L, "Waschmaschine ist fertig", "mdi:washing-machine", false, false)
                )
            ),
            onOpenSettings = {},
            onDismissNotification = {},
            onDismissModal = {},
            zoneContent = { zone, alignment ->
                if (zone == MirrorZone.TOP_RIGHT) {
                    Column(horizontalAlignment = alignment) {
                        Text("21.4 °C", color = MirrorColors.TextPrimary, fontSize = 22.sp)
                        Text("Klar", color = MirrorColors.TextSecondary, fontSize = 18.sp)
                    }
                }
            }
        )
    }
}
