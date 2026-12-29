package com.example.hamagicmirror.ui.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.ha.HaEntityState
import com.example.hamagicmirror.icons.MdiIconMapper
import com.example.hamagicmirror.model.MirrorItemState
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.WidgetTheme
import com.example.hamagicmirror.ui.theme.LocalWidgetTheme
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorFonts
import java.util.Locale

@Composable
fun MirrorItemRow(
    item: MirrorItemState,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    modifier: Modifier = Modifier,
    textColor: Color = MirrorColors.TextPrimary,
    iconColor: Color = MirrorColors.TextPrimary
) {
    Row(
        modifier = modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (horizontalAlignment == Alignment.End) {
            if (item.text.isNotEmpty()) {
                Text(
                    text = item.text,
                    color = textColor,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = MirrorFonts.LightWeight,
                    fontSize = (22f * fontScale).sp
                )
            }
            if (item.icon.isNotEmpty()) {
                MdiIcon(
                    icon = item.icon,
                    iconMapper = iconMapper,
                    fontFamily = mdiFontFamily,
                    color = iconColor,
                    fontSize = (26f * fontScale).sp,
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
        } else {
            if (item.icon.isNotEmpty()) {
                MdiIcon(
                    icon = item.icon,
                    iconMapper = iconMapper,
                    fontFamily = mdiFontFamily,
                    color = iconColor,
                    fontSize = (26f * fontScale).sp,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }
            if (item.text.isNotEmpty()) {
                Text(
                    text = item.text,
                    color = textColor,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = MirrorFonts.LightWeight,
                    fontSize = (22f * fontScale).sp
                )
            }
        }
    }
}

@Composable
fun MirrorValueWidget(
    widget: MirrorWidgetConfig,
    state: HaEntityState?,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    val icon = widget.iconOverride.ifBlank { state?.icon.orEmpty() }
    val rawState = state?.state?.trim().orEmpty()

    val valueMapRaw = widget.options["valueMap"].orEmpty().trim()
    val mappedState = if (rawState.isNotEmpty() && valueMapRaw.isNotEmpty()) {
        val mappings = valueMapRaw.split(",")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else pair.substring(0, idx).trim().lowercase() to pair.substring(idx + 1).trim()
            }
            .toMap()
        mappings[rawState.lowercase()]
    } else null

    val decimalsOpt = widget.options["decimals"].orEmpty().trim().lowercase()
    val numVal = if (mappedState == null) rawState.replace(',', '.').toDoubleOrNull() else null
    val displayState = when {
        rawState.isEmpty() -> "—"
        mappedState != null -> mappedState
        numVal != null && decimalsOpt in setOf("0", "1", "2") -> {
            val places = decimalsOpt.toInt()
            String.format(Locale.GERMANY, "%.${places}f", numVal)
        }
        else -> rawState
    }

    val unitOverride = widget.options["unitOverride"].orEmpty().trim()
    val effectiveUnit = when {
        rawState.isEmpty() || mappedState != null -> ""
        unitOverride.equals("none", ignoreCase = true) || unitOverride == "-" -> ""
        unitOverride.isNotEmpty() -> unitOverride
        else -> state?.unit.orEmpty()
    }
    val valueText = if (effectiveUnit.isNotEmpty()) "$displayState $effectiveUnit" else displayState
    val widgetTheme = LocalWidgetTheme.current

    if (widgetTheme == WidgetTheme.MATERIAL_EXPRESSIVE) {
        val cardShape = RoundedCornerShape(20.dp)
        Row(
            modifier = modifier
                .padding(vertical = 4.dp)
                .background(MirrorColors.ExpressiveSurface, cardShape)
                .border(1.dp, MirrorColors.ExpressiveOutline, cardShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size((36f * fontScale).dp)
                        .background(MirrorColors.ExpressiveSurfaceBadge, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    MdiIcon(
                        icon = icon,
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = MirrorColors.TextPrimary,
                        fontSize = (20f * fontScale).sp
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(horizontalAlignment = horizontalAlignment) {
                if (widget.label.isNotEmpty()) {
                    Text(
                        text = widget.label,
                        color = MirrorColors.TextSecondary,
                        fontFamily = MirrorFonts.Light,
                        fontWeight = FontWeight.Medium,
                        fontSize = (12f * fontScale).sp
                    )
                }
                Text(
                    text = valueText,
                    color = MirrorColors.TextPrimary,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (22f * fontScale).sp
                )
            }
        }
        return
    }

    val format = widget.options["valueFormat"].orEmpty().trim().uppercase()
    if (format == "STACKED" && widget.label.isNotEmpty()) {
        Column(
            modifier = modifier.padding(top = 3.dp, bottom = 5.dp),
            horizontalAlignment = horizontalAlignment
        ) {
            Text(
                text = widget.label,
                color = Color(0xFF999999),
                fontFamily = MirrorFonts.Light,
                fontWeight = MirrorFonts.LightWeight,
                fontSize = (14f * fontScale).sp
            )
            MirrorItemRow(
                item = MirrorItemState(text = valueText, icon = icon),
                horizontalAlignment = horizontalAlignment,
                iconMapper = iconMapper,
                mdiFontFamily = mdiFontFamily,
                fontScale = fontScale
            )
        }
    } else {
        val text = if (format == "VALUE_ONLY" || widget.label.isEmpty()) {
            valueText
        } else {
            "${widget.label} $valueText"
        }
        MirrorItemRow(
            item = MirrorItemState(text = text, icon = icon),
            horizontalAlignment = horizontalAlignment,
            iconMapper = iconMapper,
            mdiFontFamily = mdiFontFamily,
            fontScale = fontScale,
            modifier = modifier
        )
    }
}

@Composable
fun MirrorSpacerWidget(
    widget: MirrorWidgetConfig,
    modifier: Modifier = Modifier
) {
    val fromOpt = widget.options["spacerHeight"]?.toIntOrNull()
    val fromLabel = widget.label.trim().lowercase().removeSuffix("dp").removeSuffix("px").trim().toIntOrNull()
    val fromEntity = widget.entityId.substringAfter(':', "").trim().toIntOrNull()
    val heightDp = (fromOpt ?: fromLabel ?: fromEntity ?: 24).coerceIn(1, 400)
    val showDivider = widget.options["showDivider"] == "true"

    if (!showDivider) {
        Spacer(modifier = modifier.height(heightDp.dp))
    } else {
        Box(
            modifier = modifier
                .width(180.dp)
                .height(heightDp.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF262626))
            )
        }
    }
}

@Composable
fun MirrorGraphWidget(
    widget: MirrorWidgetConfig,
    state: HaEntityState?,
    points: List<Float>,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    val icon = widget.iconOverride.ifBlank { state?.icon.orEmpty().ifBlank { "mdi:chart-line" } }
    val showCurrent = widget.options["showCurrent"] != "false"
    val showMinMax = widget.options["showMinMax"] != "false"
    val (graphW, graphH) = when (widget.options["graphSize"]?.uppercase()) {
        "COMPACT" -> 220 to 70
        "LARGE" -> 360 to 135
        else -> 280 to 96
    }

    val valueText = state?.formattedValue() ?: "—"
    val headerText = when {
        showCurrent && widget.label.isNotEmpty() -> "${widget.label}: $valueText"
        showCurrent -> valueText
        else -> widget.label
    }

    Column(
        modifier = modifier.padding(top = 6.dp, bottom = 10.dp),
        horizontalAlignment = horizontalAlignment
    ) {
        if (headerText.isNotEmpty()) {
            MirrorItemRow(
                item = MirrorItemState(text = headerText, icon = icon),
                horizontalAlignment = horizontalAlignment,
                iconMapper = iconMapper,
                mdiFontFamily = mdiFontFamily,
                fontScale = fontScale
            )
        }
        SensorGraphCanvas(
            points = points,
            showMinMax = showMinMax,
            modifier = Modifier
                .padding(top = 4.dp)
                .width(graphW.dp)
                .height(graphH.dp)
        )
    }
}

@Composable
fun MirrorActionTileWidget(
    label: String,
    icon: String,
    isActive: Boolean,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 0.65f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "tileAlpha"
    )
    val shape = RoundedCornerShape(10.dp)
    val bgColor = if (isActive) Color(0xFF1F1F1F) else MirrorColors.Surface
    val borderColor = if (isActive) MirrorColors.AccentActive else MirrorColors.Border

    Row(
        modifier = modifier
            .padding(vertical = 4.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(bgColor, shape)
            .border(1.dp, borderColor, shape)
            .clickable {
                pressed = true
                onClick()
                pressed = false
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon.isNotEmpty()) {
            MdiIcon(
                icon = icon,
                iconMapper = iconMapper,
                fontFamily = mdiFontFamily,
                color = if (isActive) MirrorColors.AccentActive else MirrorColors.TextPrimary,
                fontSize = (22f * fontScale).sp,
                modifier = Modifier.padding(end = 10.dp)
            )
        }
        Text(
            text = label,
            color = MirrorColors.TextPrimary,
            fontFamily = MirrorFonts.Light,
            fontWeight = if (isActive) FontWeight.Medium else MirrorFonts.LightWeight,
            fontSize = (18f * fontScale).sp
        )
    }
}
