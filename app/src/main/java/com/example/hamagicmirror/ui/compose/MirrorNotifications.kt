package com.example.hamagicmirror.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.icons.MdiIconMapper
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorFonts
import com.example.hamagicmirror.ui.theme.MirrorTheme

@Composable
fun NotificationBannerStack(
    notifications: List<NotificationUiModel>,
    isBottom: Boolean,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
    touchModeEnabled: Boolean = true
) {
    val slideOffsetPx = with(LocalDensity.current) {
        (if (isBottom) 70.dp else -70.dp).roundToPx()
    }
    Column(
        modifier = modifier.padding(
            top = if (isBottom) 0.dp else 8.dp,
            bottom = if (isBottom) 24.dp else 0.dp
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        notifications.forEach { notification ->
            key(notification.id) {
                val visibleState = remember {
                    MutableTransitionState(false).apply { targetState = true }
                }
                AnimatedVisibility(
                    visibleState = visibleState,
                    enter = slideInVertically(
                        initialOffsetY = { slideOffsetPx },
                        animationSpec = tween(durationMillis = 280, easing = LinearOutSlowInEasing)
                    ) + fadeIn(
                        animationSpec = tween(durationMillis = 280, easing = LinearOutSlowInEasing)
                    ),
                    exit = slideOutVertically(
                        targetOffsetY = { slideOffsetPx },
                        animationSpec = tween(durationMillis = 240, easing = FastOutLinearInEasing)
                    ) + fadeOut(
                        animationSpec = tween(durationMillis = 240, easing = FastOutLinearInEasing)
                    )
                ) {
                    NotificationBannerCard(
                        notification = notification,
                        iconMapper = iconMapper,
                        mdiFontFamily = mdiFontFamily,
                        fontScale = fontScale,
                        touchModeEnabled = touchModeEnabled,
                        onClick = { onDismiss(notification.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationBannerCard(
    notification: NotificationUiModel,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    touchModeEnabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val bgColor = if (notification.isWarning) MirrorColors.SurfaceWarning else MirrorColors.Surface
    val borderColor = if (notification.isWarning) MirrorColors.BorderWarning else MirrorColors.Border
    val borderWidth = if (notification.isWarning) 2.dp else 1.dp
    val effectiveIcon = notification.icon.ifBlank { if (notification.isWarning) "mdi:alert" else "" }

    Row(
        modifier = Modifier
            .padding(bottom = 8.dp)
            .background(color = bgColor, shape = shape)
            .border(width = borderWidth, color = borderColor, shape = shape)
            .let { if (touchModeEnabled) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (effectiveIcon.isNotEmpty()) {
            MdiIcon(
                icon = effectiveIcon,
                iconMapper = iconMapper,
                fontFamily = mdiFontFamily,
                color = if (notification.isWarning) MirrorColors.WarningIcon else MirrorColors.TextPrimary,
                fontSize = ((if (notification.isWarning) 26f else 24f) * fontScale).sp,
                modifier = Modifier.padding(end = 12.dp)
            )
        }
        if (notification.text.isNotEmpty()) {
            Text(
                text = notification.text,
                color = MirrorColors.TextPrimary,
                fontFamily = if (notification.isWarning) FontFamily.Default else MirrorFonts.Light,
                fontWeight = if (notification.isWarning) FontWeight.Bold else MirrorFonts.LightWeight,
                fontSize = ((if (notification.isWarning) 21f else 20f) * fontScale).sp
            )
        }
        if (notification.requiresTap && touchModeEnabled) {
            MdiIcon(
                icon = "mdi:close",
                iconMapper = iconMapper,
                fontFamily = mdiFontFamily,
                color = if (notification.isWarning) MirrorColors.WarningClose else MirrorColors.TextClose,
                fontSize = (18f * fontScale).sp,
                fallbackText = "✕",
                modifier = Modifier.padding(start = 14.dp)
            )
        }
    }
}

@Composable
fun ImportantModalOverlay(
    modals: List<ImportantModalUiModel>,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
    touchModeEnabled: Boolean = true
) {
    if (modals.isEmpty()) return
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            modals.forEach { modal ->
                key(modal.id) {
                    val visibleState = remember {
                        MutableTransitionState(false).apply { targetState = true }
                    }
                    AnimatedVisibility(
                        visibleState = visibleState,
                        enter = fadeIn(
                            animationSpec = tween(durationMillis = 220, easing = LinearOutSlowInEasing)
                        ),
                        exit = fadeOut(
                            animationSpec = tween(durationMillis = 180)
                        )
                    ) {
                        val shape = RoundedCornerShape(10.dp)
                        Row(
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .background(color = MirrorColors.Surface, shape = shape)
                                .border(width = 1.dp, color = MirrorColors.Border, shape = shape)
                                .let { if (touchModeEnabled) it.clickable { onDismiss(modal.id) } else it }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (modal.icon.isNotEmpty()) {
                                MdiIcon(
                                    icon = modal.icon,
                                    iconMapper = iconMapper,
                                    fontFamily = mdiFontFamily,
                                    color = MirrorColors.TextPrimary,
                                    fontSize = (24f * fontScale).sp,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            }
                            if (modal.text.isNotEmpty()) {
                                Text(
                                    text = modal.text,
                                    color = MirrorColors.TextPrimary,
                                    fontFamily = MirrorFonts.Light,
                                    fontWeight = MirrorFonts.LightWeight,
                                    fontSize = (20f * fontScale).sp
                                )
                            }
                            if (touchModeEnabled) {
                                MdiIcon(
                                    icon = "mdi:close",
                                    iconMapper = iconMapper,
                                    fontFamily = mdiFontFamily,
                                    color = MirrorColors.TextClose,
                                    fontSize = (18f * fontScale).sp,
                                    fallbackText = "✕",
                                    modifier = Modifier.padding(start = 14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Notification Banners")
@Composable
private fun NotificationBannerStackPreview() {
    MirrorTheme {
        NotificationBannerStack(
            notifications = listOf(
                NotificationUiModel(1L, "Waschmaschine ist fertig", "mdi:washing-machine", false, false),
                NotificationUiModel(2L, "Haustür steht offen", "mdi:alert", true, true)
            ),
            isBottom = false,
            iconMapper = null,
            mdiFontFamily = null,
            fontScale = 1.0f,
            onDismiss = {},
            modifier = Modifier
                .background(MirrorColors.Background)
                .padding(16.dp)
        )
    }
}
