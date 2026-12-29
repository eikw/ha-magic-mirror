package com.example.hamagicmirror.ui.compose

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.ha.CalendarEvent
import com.example.hamagicmirror.ha.CalendarEventParser
import com.example.hamagicmirror.ha.HaEntityState
import com.example.hamagicmirror.ha.TimerEntry
import com.example.hamagicmirror.ha.TimerUtils
import com.example.hamagicmirror.ha.TodoItem
import com.example.hamagicmirror.ha.WeatherForecastDay
import com.example.hamagicmirror.ha.WeatherParser
import com.example.hamagicmirror.icons.MdiIconMapper
import com.example.hamagicmirror.model.MirrorItemState
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.model.WidgetDisplayMode
import com.example.hamagicmirror.model.WidgetTheme
import com.example.hamagicmirror.ui.theme.LocalMonochromeMode
import com.example.hamagicmirror.ui.theme.LocalWidgetTheme
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorFonts
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
fun MirrorZoneWidgets(
    zone: MirrorZone,
    horizontalAlignment: Alignment.Horizontal,
    state: MirrorUiState,
    callbacks: MirrorWidgetCallbacks
) {
    if (state.widgets.isEmpty() && !state.haConfigured) {
        if (zone == MirrorZone.TOP_RIGHT) {
            MirrorItemRow(
                item = MirrorItemState("21.4 °C", "mdi:thermometer"),
                horizontalAlignment = horizontalAlignment,
                iconMapper = state.iconMapper,
                mdiFontFamily = state.mdiFontFamily,
                fontScale = state.fontScale
            )
            MirrorItemRow(
                item = MirrorItemState("Klar", "mdi:weather-night"),
                horizontalAlignment = horizontalAlignment,
                iconMapper = state.iconMapper,
                mdiFontFamily = state.mdiFontFamily,
                fontScale = state.fontScale
            )
        }
    } else {
        state.widgets.filter { it.zone == zone }.forEach { widget ->
            val entityState = state.entityStates[widget.entityId]
            CompositionLocalProvider(
                LocalWidgetTheme provides widget.resolvedTheme(state.widgetTheme)
            ) {
                when (widget.displayMode.resolve(widget.entityId)) {
                WidgetDisplayMode.CALENDAR_LIST -> MirrorCalendarListWidget(
                    widget = widget,
                    allEvents = state.calendarEvents[widget.entityId].orEmpty(),
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale
                )
                WidgetDisplayMode.COUNTDOWN -> MirrorCountdownWidget(
                    widget = widget,
                    entityState = entityState,
                    events = state.calendarEvents[widget.entityId].orEmpty(),
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale
                )
                WidgetDisplayMode.TODO_LIST -> MirrorTodoListWidget(
                    widget = widget,
                    allItems = state.todoItems[widget.entityId].orEmpty(),
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale,
                    touchModeEnabled = state.touchModeEnabled,
                    onCompleteItem = { itemId -> callbacks.onCompleteTodoItem(widget.entityId, itemId) }
                )
                WidgetDisplayMode.TIMER -> MirrorTimerWidget(
                    widget = widget,
                    entityState = entityState,
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale
                )
                WidgetDisplayMode.TIMER_LIST -> MirrorTimerListWidget(
                    widget = widget,
                    entityStates = state.entityStates,
                    timerListItems = state.timerListItems,
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale
                )
                WidgetDisplayMode.SPACER -> MirrorSpacerWidget(widget = widget)
                WidgetDisplayMode.MEDIA_PLAYER -> MirrorMediaPlayerWidget(
                    widget = widget,
                    entityState = entityState,
                    coverBitmaps = state.coverBitmaps,
                    resolvePictureUrl = callbacks.resolveMediaPictureUrl,
                    onRequestCover = callbacks.onRequestCover,
                    onMediaService = { service -> callbacks.onMediaService(widget.entityId, service) },
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale,
                    touchModeEnabled = state.touchModeEnabled
                )
                WidgetDisplayMode.WEATHER -> MirrorWeatherWidget(
                    widget = widget,
                    entityState = entityState,
                    forecast = state.weatherForecasts[widget.entityId].orEmpty(),
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale
                )
                WidgetDisplayMode.CLIMATE -> MirrorClimateWidget(
                    widget = widget,
                    entityState = entityState,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale,
                    touchModeEnabled = state.touchModeEnabled,
                    onSetTemp = { temp -> callbacks.onSetClimateTemp(widget.entityId, temp) }
                )
                WidgetDisplayMode.ACTION_TILE -> MirrorActionEntityWidget(
                    widget = widget,
                    entityState = entityState,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale,
                    touchModeEnabled = state.touchModeEnabled,
                    onTrigger = { callbacks.onTriggerAction(widget.entityId) }
                )
                WidgetDisplayMode.CAMERA_POPUP -> MirrorCameraRowWidget(
                    widget = widget,
                    entityState = entityState,
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale,
                    touchModeEnabled = state.touchModeEnabled,
                    onClick = { title, duration ->
                        callbacks.onShowCameraPopup(widget.entityId, title, duration)
                    }
                )
                WidgetDisplayMode.LIGHT_TOGGLE -> MirrorLightRowWidget(
                    widget = widget,
                    entityState = entityState,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale,
                    touchModeEnabled = state.touchModeEnabled,
                    onToggle = { callbacks.onToggleEntity(widget.entityId) }
                )
                WidgetDisplayMode.GRAPH -> MirrorGraphWidget(
                    widget = widget,
                    state = entityState,
                    points = state.historySeries[widget.entityId].orEmpty(),
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale
                )
                WidgetDisplayMode.VALUE, WidgetDisplayMode.AUTO -> MirrorValueWidget(
                    widget = widget,
                    state = entityState,
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = state.iconMapper,
                    mdiFontFamily = state.mdiFontFamily,
                    fontScale = state.fontScale
                )
            }
            }
        }
    }

    state.espHomeMessages[zone]?.let { msg ->
        MirrorItemRow(
            item = msg,
            horizontalAlignment = horizontalAlignment,
            iconMapper = state.iconMapper,
            mdiFontFamily = state.mdiFontFamily,
            fontScale = state.fontScale
        )
    }
}

@Composable
private fun MirrorWidgetHeader(
    text: String,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        color = MirrorColors.TextSecondary,
        fontFamily = MirrorFonts.Light,
        fontWeight = MirrorFonts.LightWeight,
        fontSize = (15f * fontScale).sp,
        modifier = modifier.padding(bottom = 4.dp)
    )
}

@Composable
fun MirrorCalendarListWidget(
    widget: MirrorWidgetConfig,
    allEvents: List<CalendarEvent>,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float
) {
    val maxEvents = widget.options["maxEvents"]?.toIntOrNull()?.coerceIn(1, 30) ?: 6
    val showEndTime = widget.options["showEndTime"] == "true"
    val showLocation = widget.options["showLocation"] != "false"
    val hideEmpty = widget.options["hideEmpty"] == "true"
    val daysAhead = widget.options["daysAhead"]?.toLongOrNull()
    val today = remember { LocalDate.now() }

    val events = allEvents
        .filter { ev ->
            if (daysAhead == null || ev.startDate == null) true
            else ChronoUnit.DAYS.between(today, ev.startDate) < daysAhead
        }
        .take(maxEvents)

    if (events.isEmpty() && hideEmpty) return

    Column(
        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
        horizontalAlignment = horizontalAlignment
    ) {
        if (widget.label.isNotEmpty()) {
            MirrorWidgetHeader(widget.label, fontScale)
        }
        if (events.isEmpty()) {
            Text(
                text = "Keine anstehenden Termine",
                color = MirrorColors.TextMuted,
                fontFamily = MirrorFonts.Light,
                fontWeight = MirrorFonts.LightWeight,
                fontSize = (17f * fontScale).sp
            )
            return@Column
        }
        val isMono = LocalMonochromeMode.current
        val iconName = widget.iconOverride.ifBlank { "mdi:calendar" }
        events.forEach { event ->
            Row(
                modifier = Modifier.padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MdiIcon(
                    icon = iconName,
                    iconMapper = iconMapper,
                    fontFamily = mdiFontFamily,
                    color = if (isMono) MirrorColors.TextSecondary else MirrorColors.ColorCalendar,
                    fontSize = (18f * fontScale).sp,
                    modifier = Modifier.padding(end = 8.dp)
                )
                val timeText = if (showEndTime && !event.isAllDay && event.endTimeDisplay.isNotEmpty()) {
                    "${event.startDisplay}–${event.endTimeDisplay}"
                } else event.startDisplay
                Text(
                    text = timeText,
                    color = MirrorColors.TextSecondary,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = MirrorFonts.LightWeight,
                    fontSize = (16f * fontScale).sp,
                    modifier = Modifier.padding(end = 10.dp)
                )
                Text(
                    text = if (showLocation && event.location.isNotEmpty()) {
                        "${event.summary} (${event.location})"
                    } else event.summary,
                    color = MirrorColors.TextPrimary,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = MirrorFonts.LightWeight,
                    fontSize = (18f * fontScale).sp
                )
            }
        }
    }
}

@Composable
fun MirrorCountdownWidget(
    widget: MirrorWidgetConfig,
    entityState: HaEntityState?,
    events: List<CalendarEvent>,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float
) {
    if (widget.entityId.startsWith("calendar.")) {
        val maxEvents = widget.options["maxEvents"]?.toIntOrNull()?.coerceIn(1, 30) ?: 6
        val showDate = widget.options["showDate"] == "true"
        val hideEmpty = widget.options["hideEmpty"] == "true"
        val shown = events.take(maxEvents)
        if (shown.isEmpty() && hideEmpty) return

        val isMono = LocalMonochromeMode.current
        val dateFmt = remember { DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN) }
        val iconName = widget.iconOverride.ifBlank { "mdi:calendar-clock" }
        Column(
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            horizontalAlignment = horizontalAlignment
        ) {
            if (widget.label.isNotEmpty()) MirrorWidgetHeader(widget.label, fontScale)
            if (shown.isEmpty()) {
                MirrorItemRow(
                    item = MirrorItemState("Keine Termine", "mdi:calendar-blank"),
                    horizontalAlignment = horizontalAlignment,
                    iconMapper = iconMapper,
                    mdiFontFamily = mdiFontFamily,
                    fontScale = fontScale
                )
                return@Column
            }
            shown.forEach { event ->
                Row(
                    modifier = Modifier.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MdiIcon(
                        icon = iconName,
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = if (isMono) MirrorColors.TextSecondary else MirrorColors.ColorCalendar,
                        fontSize = (18f * fontScale).sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    val cdBase = event.countdownDisplay()
                    val cdText = if (showDate && event.startDate != null) {
                        "$cdBase (${event.startDate.format(dateFmt)})"
                    } else cdBase
                    Text(
                        text = cdText,
                        color = MirrorColors.TextSecondary,
                        fontFamily = MirrorFonts.Light,
                        fontWeight = MirrorFonts.LightWeight,
                        fontSize = (16f * fontScale).sp,
                        modifier = Modifier.padding(end = 10.dp)
                    )
                    Text(
                        text = event.summary,
                        color = MirrorColors.TextPrimary,
                        fontFamily = MirrorFonts.Light,
                        fontWeight = MirrorFonts.LightWeight,
                        fontSize = (18f * fontScale).sp
                    )
                }
            }
        }
        return
    }

    val countdown = CalendarEventParser.formatCountdownFromRaw(entityState?.state.orEmpty())
    val icon = widget.iconOverride.ifBlank { entityState?.icon.orEmpty().ifBlank { "mdi:timer-sand" } }
    val text = if (widget.label.isNotEmpty()) "${widget.label}: $countdown" else countdown
    MirrorItemRow(
        item = MirrorItemState(text = text, icon = icon),
        horizontalAlignment = horizontalAlignment,
        iconMapper = iconMapper,
        mdiFontFamily = mdiFontFamily,
        fontScale = fontScale
    )
}

@Composable
fun MirrorWeatherWidget(
    widget: MirrorWidgetConfig,
    entityState: HaEntityState?,
    forecast: List<WeatherForecastDay>,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float
) {
    val condition = entityState?.state.orEmpty()
    val icon = widget.iconOverride.ifBlank { WeatherParser.mapConditionToMdi(condition) }
    val unit = entityState?.temperatureUnit.orEmpty().ifBlank { "°C" }
    val tempStr = entityState?.temperature?.let {
        if (it == it.toInt().toFloat()) "${it.toInt()} $unit" else String.format(Locale.GERMAN, "%.1f %s", it, unit)
    } ?: "—"

    val showCondition = widget.options["showCondition"] == "true"
    val showDetails = widget.options["showDetails"] == "true"
    val maxDays = widget.options["weatherDays"]?.toIntOrNull()?.coerceIn(0, 7) ?: 5
    val isHorizontal = widget.options["forecastLayout"].equals("HORIZONTAL", ignoreCase = true)

    val isMono = LocalMonochromeMode.current
    val widgetTheme = LocalWidgetTheme.current
    val condSuffix = if (showCondition && condition.isNotBlank()) " · ${translateWeather(condition)}" else ""
    val headerText = if (widget.label.isNotEmpty()) "${widget.label} $tempStr$condSuffix" else "$tempStr$condSuffix"

    if (widgetTheme == WidgetTheme.MATERIAL_EXPRESSIVE) {
        val cardShape = RoundedCornerShape(24.dp)
        val iconColor = if (isMono) MirrorColors.TextPrimary else weatherIconColor(condition)
        Column(
            modifier = modifierOrDefault(Modifier)
                .padding(top = 4.dp, bottom = 10.dp)
                .background(MirrorColors.ExpressiveSurface, cardShape)
                .border(1.dp, MirrorColors.ExpressiveOutline, cardShape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = horizontalAlignment
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size((46f * fontScale).dp)
                        .background(MirrorColors.ExpressiveSurfaceBadge, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    MdiIcon(
                        icon = icon,
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = iconColor,
                        fontSize = (28f * fontScale).sp
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.Start) {
                    if (widget.label.isNotEmpty() || (showCondition && condition.isNotBlank())) {
                        val sub = buildList {
                            if (widget.label.isNotEmpty()) add(widget.label)
                            if (showCondition && condition.isNotBlank()) add(translateWeather(condition))
                        }.joinToString(" · ")
                        Text(
                            text = sub,
                            color = MirrorColors.TextSecondary,
                            fontFamily = MirrorFonts.Light,
                            fontWeight = FontWeight.Medium,
                            fontSize = (13f * fontScale).sp
                        )
                    }
                    Text(
                        text = tempStr,
                        color = MirrorColors.TextPrimary,
                        fontFamily = MirrorFonts.Light,
                        fontWeight = FontWeight.Bold,
                        fontSize = (32f * fontScale).sp
                    )
                }
            }
            if (showDetails && entityState != null) {
                Row(modifier = Modifier.padding(top = 10.dp)) {
                    entityState.windSpeed?.let { w ->
                        val ws = if (w == w.toInt().toFloat()) "${w.toInt()}" else String.format(Locale.GERMAN, "%.1f", w)
                        Box(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .background(MirrorColors.ExpressiveSurfaceElevated, RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Wind $ws ${entityState.windSpeedUnit}",
                                color = MirrorColors.TextSecondary,
                                fontFamily = MirrorFonts.Light,
                                fontSize = (12f * fontScale).sp
                            )
                        }
                    }
                    entityState.humidity?.let { h ->
                        Box(
                            modifier = Modifier
                                .background(MirrorColors.ExpressiveSurfaceElevated, RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Luftf. $h %",
                                color = MirrorColors.TextSecondary,
                                fontFamily = MirrorFonts.Light,
                                fontSize = (12f * fontScale).sp
                            )
                        }
                    }
                }
            }
            val days = forecast.take(maxDays)
            if (days.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    days.forEachIndexed { idx, day ->
                        val hi = day.tempHigh?.toInt()?.let { "$it°" } ?: "—"
                        val lo = day.tempLow?.toInt()?.let { "$it°" } ?: "—"
                        val pillBg = if (idx == 0) MirrorColors.ExpressiveSurfaceBadge else MirrorColors.ExpressiveSurfaceElevated
                        Column(
                            modifier = Modifier
                                .padding(end = if (idx < days.lastIndex) 6.dp else 0.dp)
                                .background(pillBg, RoundedCornerShape(16.dp))
                                .padding(horizontal = 9.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = day.dayLabel,
                                color = if (idx == 0) MirrorColors.TextPrimary else MirrorColors.TextSecondary,
                                fontFamily = MirrorFonts.Light,
                                fontWeight = if (idx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = (12f * fontScale).sp
                            )
                            MdiIcon(
                                icon = WeatherParser.mapConditionToMdi(day.condition),
                                iconMapper = iconMapper,
                                fontFamily = mdiFontFamily,
                                color = if (isMono) MirrorColors.TextPrimary else weatherIconColor(day.condition),
                                fontSize = (18f * fontScale).sp,
                                modifier = Modifier.padding(vertical = 3.dp)
                            )
                            Text(
                                text = "$hi/$lo",
                                color = MirrorColors.TextPrimary,
                                fontFamily = MirrorFonts.Light,
                                fontWeight = FontWeight.Medium,
                                fontSize = (12f * fontScale).sp
                            )
                        }
                    }
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
        horizontalAlignment = horizontalAlignment
    ) {
        MirrorItemRow(
            item = MirrorItemState(text = headerText, icon = icon),
            horizontalAlignment = horizontalAlignment,
            iconMapper = iconMapper,
            mdiFontFamily = mdiFontFamily,
            fontScale = fontScale,
            iconColor = if (isMono) MirrorColors.TextPrimary else weatherIconColor(condition)
        )
        if (showDetails && entityState != null) {
            val parts = buildList {
                entityState.windSpeed?.let { w ->
                    val ws = if (w == w.toInt().toFloat()) "${w.toInt()}" else String.format(Locale.GERMAN, "%.1f", w)
                    add("Wind $ws ${entityState.windSpeedUnit}")
                }
                entityState.humidity?.let { h -> add("Luftf. $h %") }
            }
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString("  ·  "),
                    color = Color(0xFF999999),
                    fontFamily = MirrorFonts.Light,
                    fontWeight = MirrorFonts.LightWeight,
                    fontSize = (14f * fontScale).sp,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
        }
        val days = forecast.take(maxDays)
        if (isHorizontal && days.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                days.forEach { day ->
                    val hi = day.tempHigh?.toInt()?.let { "$it°" } ?: "—"
                    val lo = day.tempLow?.toInt()?.let { "$it°" } ?: "—"
                    Column(
                        modifier = Modifier.padding(horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(day.dayLabel, color = MirrorColors.TextSecondary, fontFamily = MirrorFonts.Light, fontSize = (13f * fontScale).sp)
                        MdiIcon(
                            icon = WeatherParser.mapConditionToMdi(day.condition),
                            iconMapper = iconMapper,
                            fontFamily = mdiFontFamily,
                            color = if (isMono) MirrorColors.TextPrimary else weatherIconColor(day.condition),
                            fontSize = (18f * fontScale).sp,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                        Text("$hi/$lo", color = MirrorColors.TextPrimary, fontFamily = MirrorFonts.Light, fontSize = (13f * fontScale).sp)
                    }
                }
            }
        } else {
            days.forEach { day ->
                val hi = day.tempHigh?.toInt()?.let { "$it°" } ?: "—"
                val lo = day.tempLow?.toInt()?.let { "$it°" } ?: "—"
                Row(
                    modifier = Modifier.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        day.dayLabel,
                        color = MirrorColors.TextSecondary,
                        fontFamily = MirrorFonts.Light,
                        fontSize = (16f * fontScale).sp,
                        modifier = Modifier.padding(end = 10.dp)
                    )
                    MdiIcon(
                        icon = WeatherParser.mapConditionToMdi(day.condition),
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = if (isMono) MirrorColors.TextPrimary else weatherIconColor(day.condition),
                        fontSize = (18f * fontScale).sp,
                        modifier = Modifier.padding(end = 10.dp)
                    )
                    Text("$hi / $lo", color = MirrorColors.TextPrimary, fontFamily = MirrorFonts.Light, fontSize = (16f * fontScale).sp)
                }
            }
        }
    }
}

@Composable
fun MirrorTodoListWidget(
    widget: MirrorWidgetConfig,
    allItems: List<TodoItem>,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    touchModeEnabled: Boolean = true,
    onCompleteItem: (String) -> Unit
) {
    val maxItems = widget.options["maxItems"]?.toIntOrNull()?.coerceIn(1, 100) ?: 10
    val showCompleted = widget.options["showCompleted"] != "false"
    val showDueDate = widget.options["showDueDate"] != "false"
    val dueFilter = widget.options["dueFilter"].orEmpty().trim().uppercase()
    val hideEmpty = widget.options["hideEmpty"] == "true"
    val todayEpoch = remember { LocalDate.now().toEpochDay() }

    val items = allItems
        .filter { item ->
            if (!showCompleted && item.isCompleted) return@filter false
            when (dueFilter) {
                "TODAY" -> item.dueSortKey() <= todayEpoch
                "TOMORROW" -> item.dueSortKey() <= todayEpoch + 1L
                else -> true
            }
        }
        .take(maxItems)

    if (items.isEmpty() && hideEmpty) return

    Column(
        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
        horizontalAlignment = horizontalAlignment
    ) {
        if (widget.label.isNotEmpty()) MirrorWidgetHeader(widget.label, fontScale)
        if (items.isEmpty()) {
            Text(
                text = "Keine offenen Aufgaben",
                color = MirrorColors.TextMuted,
                fontFamily = MirrorFonts.Light,
                fontSize = (17f * fontScale).sp
            )
            return@Column
        }
        items.forEach { item ->
            var optimisticDone by remember(item.identifier(), item.isCompleted) { mutableStateOf(item.isCompleted) }
            val scale by animateFloatAsState(
                targetValue = if (optimisticDone && !item.isCompleted) 1.2f else 1f,
                animationSpec = tween(150),
                label = "todoCheckScale"
            )
            val completed = item.isCompleted || optimisticDone
            val dueFormatted = item.formattedDue()

            Row(
                modifier = (if (touchModeEnabled && !completed) {
                    Modifier.clickable {
                        optimisticDone = true
                        onCompleteItem(item.identifier())
                    }
                } else {
                    Modifier
                }).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (touchModeEnabled) {
                    val isMono = LocalMonochromeMode.current
                    MdiIcon(
                        icon = if (completed) "mdi:checkbox-marked-outline" else "mdi:checkbox-blank-outline",
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = when {
                            completed -> Color(0xFF555555)
                            isMono -> MirrorColors.TextSecondary
                            else -> MirrorColors.ColorTodo
                        },
                        fontSize = (20f * fontScale).sp,
                        fallbackText = if (completed) "☑" else "☐",
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                    )
                }
                Text(
                    text = item.summary,
                    color = if (completed) Color(0xFF555555) else MirrorColors.TextPrimary,
                    fontFamily = MirrorFonts.Light,
                    fontSize = (18f * fontScale).sp,
                    textDecoration = if (completed) TextDecoration.LineThrough else TextDecoration.None
                )
                if (showDueDate && dueFormatted.isNotEmpty()) {
                    Text(
                        text = dueFormatted,
                        color = if (completed) Color(0xFF444444) else Color(0xFF777777),
                        fontFamily = MirrorFonts.Light,
                        fontSize = (14f * fontScale).sp,
                        textDecoration = if (completed) TextDecoration.LineThrough else TextDecoration.None,
                        modifier = Modifier.padding(start = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun MirrorTimerWidget(
    widget: MirrorWidgetConfig,
    entityState: HaEntityState?,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float
) {
    val hideWhenIdle = widget.options["hideWhenIdle"] == "true"
    val hideLabel = widget.options["hideLabel"] == "true"
    val entry = if (entityState != null) {
        TimerUtils.extractTimerEntries(entityState).firstOrNull()?.let {
            if (widget.label.isNotBlank()) it.copy(label = widget.label) else it
        } ?: TimerEntry(
            id = widget.entityId,
            label = widget.label.ifBlank { entityState.friendlyName.ifBlank { widget.entityId.substringAfter('.') } },
            state = entityState.state.lowercase(),
            duration = entityState.duration,
            remaining = entityState.remaining,
            finishesAt = entityState.finishesAt,
            finishesAtMs = TimerUtils.parseIsoTimestampMillis(entityState.finishesAt),
            icon = entityState.icon
        )
    } else {
        TimerEntry(id = widget.entityId, label = widget.label.ifBlank { widget.entityId.substringAfter('.') }, state = "idle")
    }
    val st = entry.state.lowercase()
    if (hideWhenIdle && st != "active" && st != "paused") return

    val iconName = widget.iconOverride.ifBlank {
        when (st) {
            "active" -> "mdi:timer-outline"
            "paused" -> "mdi:timer-pause-outline"
            else -> "mdi:timer-off-outline"
        }
    }
    MirrorTimerRow(
        entry = if (hideLabel) entry.copy(label = "") else entry,
        iconName = iconName,
        horizontalAlignment = horizontalAlignment,
        iconMapper = iconMapper,
        mdiFontFamily = mdiFontFamily,
        fontScale = fontScale
    )
}

@Composable
fun MirrorTimerListWidget(
    widget: MirrorWidgetConfig,
    entityStates: Map<String, HaEntityState>,
    timerListItems: Map<String, List<TimerEntry>>,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float
) {
    val ids = TimerUtils.expandEntityIds(widget.entityId)
    val matched = LinkedHashMap<String, HaEntityState>()
    for (token in ids) {
        when {
            token == "*" -> entityStates.values
                .filter { it.entityId.startsWith("timer.") || it.entityId.startsWith("timer_list.") }
                .forEach { matched[it.entityId] = it }
            token.equals("timer.*", ignoreCase = true) -> entityStates.values
                .filter { it.entityId.startsWith("timer.") }
                .forEach { matched[it.entityId] = it }
            token.equals("timer_list.*", ignoreCase = true) -> entityStates.values
                .filter { it.entityId.startsWith("timer_list.") }
                .forEach { matched[it.entityId] = it }
            else -> entityStates[token]?.let { matched[token] = it }
        }
    }
    val entries = ArrayList<TimerEntry>()
    for (st in matched.values) {
        val list = timerListItems[st.entityId]
        if (!list.isNullOrEmpty()) entries.addAll(list)
        else entries.addAll(TimerUtils.extractTimerEntries(st))
    }
    val hideIdle = widget.options["hideWhenIdle"] == "true"
    val shown = if (hideIdle) entries.filter { it.state.equals("active", true) || it.state.equals("paused", true) } else entries
    if (shown.isEmpty() && widget.options["hideEmpty"] == "true") return

    Column(
        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
        horizontalAlignment = horizontalAlignment
    ) {
        if (widget.label.isNotEmpty()) MirrorWidgetHeader(widget.label, fontScale)
        if (shown.isEmpty()) {
            Text("Keine Timer", color = MirrorColors.TextMuted, fontFamily = MirrorFonts.Light, fontSize = (17f * fontScale).sp)
        } else {
            shown.forEach { entry ->
                val icon = entry.icon.ifBlank {
                    when (entry.state.lowercase()) {
                        "active" -> "mdi:timer-outline"
                        "paused" -> "mdi:timer-pause-outline"
                        else -> "mdi:timer-off-outline"
                    }
                }
                MirrorTimerRow(entry, icon, horizontalAlignment, iconMapper, mdiFontFamily, fontScale)
            }
        }
    }
}

@Composable
private fun MirrorTimerRow(
    entry: TimerEntry,
    iconName: String,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val isActive = entry.state.equals("active", ignoreCase = true)
    LaunchedEffect(isActive) {
        while (isActive) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val rem = TimerUtils.computeRemainingSeconds(entry, nowMs)
    val display = when {
        rem != null -> TimerUtils.formatSeconds(rem)
        entry.remaining.isNotBlank() -> entry.remaining
        entry.duration.isNotBlank() -> entry.duration
        else -> "—"
    }
    val text = if (entry.label.isNotBlank()) "${entry.label}: $display" else display
    val isMono = LocalMonochromeMode.current
    val widgetTheme = LocalWidgetTheme.current
    val isUrgent = isActive && rem != null && rem <= 10L
    val isPaused = entry.state.equals("paused", ignoreCase = true)
    val rowColor = when {
        isUrgent && !isMono -> MirrorColors.ColorTimerUrgent
        isUrgent -> Color(0xFFFFB74D)
        isActive && !isMono -> MirrorColors.ColorTimerActive
        isActive -> MirrorColors.TextPrimary
        isPaused && !isMono -> MirrorColors.ColorTimerPaused
        else -> MirrorColors.TextSecondary
    }
    if (widgetTheme == WidgetTheme.MATERIAL_EXPRESSIVE) {
        Row(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .background(MirrorColors.ExpressiveSurface, RoundedCornerShape(999.dp))
                .border(
                    width = 1.dp,
                    color = if (isUrgent) rowColor else MirrorColors.ExpressiveOutline,
                    shape = RoundedCornerShape(999.dp)
                )
                .padding(start = 8.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size((32f * fontScale).dp)
                    .background(MirrorColors.ExpressiveSurfaceBadge, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                MdiIcon(
                    icon = iconName,
                    iconMapper = iconMapper,
                    fontFamily = mdiFontFamily,
                    color = rowColor,
                    fontSize = (18f * fontScale).sp
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            if (entry.label.isNotBlank()) {
                Text(
                    text = entry.label,
                    color = MirrorColors.TextSecondary,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = FontWeight.Medium,
                    fontSize = (14f * fontScale).sp,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }
            Text(
                text = display,
                color = rowColor,
                fontFamily = MirrorFonts.Light,
                fontWeight = FontWeight.Bold,
                fontSize = (20f * fontScale).sp
            )
        }
        return
    }
    MirrorItemRow(
        item = MirrorItemState(text = text, icon = iconName),
        horizontalAlignment = horizontalAlignment,
        iconMapper = iconMapper,
        mdiFontFamily = mdiFontFamily,
        fontScale = fontScale,
        textColor = rowColor,
        iconColor = rowColor
    )
}

@Composable
fun MirrorActionEntityWidget(
    widget: MirrorWidgetConfig,
    entityState: HaEntityState?,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    touchModeEnabled: Boolean = true,
    onTrigger: () -> Unit
) {
    val domain = widget.entityId.substringBefore('.', "")
    val isSwitch = domain == "switch" || domain == "input_boolean"
    val isOn = entityState?.state.equals("on", ignoreCase = true)
    val showStateText = widget.options["showStateText"] != "false"
    val iconOnly = widget.options["iconOnly"] == "true"
    val onText = widget.options["onText"].orEmpty().ifBlank { "An" }
    val offText = widget.options["offText"].orEmpty().ifBlank { "Aus" }
    val defaultIcon = when (domain) {
        "scene" -> "mdi:palette"
        "script" -> "mdi:script-text-play"
        "button", "input_button" -> "mdi:gesture-tap-button"
        else -> if (isOn) "mdi:toggle-switch" else "mdi:toggle-switch-off-outline"
    }
    val icon = widget.iconOverride.ifBlank { entityState?.icon.orEmpty().ifBlank { defaultIcon } }
    val name = widget.label.ifBlank { entityState?.friendlyName.orEmpty().ifBlank { widget.entityId } }
    val text = if (isSwitch && entityState != null && showStateText) "$name: ${if (isOn) onText else offText}" else name
    val isMono = LocalMonochromeMode.current
    val color = if (!isSwitch || isOn) MirrorColors.TextPrimary else MirrorColors.TextClose
    val iconColor = when {
        isMono -> color
        isSwitch && isOn -> MirrorColors.ColorLightOn
        !isSwitch -> MirrorColors.ColorAction
        else -> MirrorColors.TextClose
    }

    Row(
        modifier = (if (touchModeEnabled) Modifier.clickable(onClick = onTrigger) else Modifier)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MdiIcon(
            icon = icon,
            iconMapper = iconMapper,
            fontFamily = mdiFontFamily,
            color = iconColor,
            fontSize = ((if (iconOnly) 30f else 24f) * fontScale).sp,
            modifier = Modifier.padding(end = if (iconOnly) 0.dp else 10.dp)
        )
        if (!iconOnly) {
            Text(text = text, color = color, fontFamily = MirrorFonts.Light, fontSize = (20f * fontScale).sp)
        }
    }
}

@Composable
fun MirrorClimateWidget(
    widget: MirrorWidgetConfig,
    entityState: HaEntityState?,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    touchModeEnabled: Boolean = true,
    onSetTemp: (Float) -> Unit
) {
    val unit = entityState?.temperatureUnit.orEmpty().ifBlank { "°C" }
    val cur = entityState?.currentTemperature?.let { String.format(Locale.GERMAN, "%.1f", it) } ?: "—"
    val target = entityState?.temperature ?: 20.0f
    val targetStr = String.format(Locale.GERMAN, "%.1f", target)
    val name = widget.label.ifBlank { entityState?.friendlyName.orEmpty().ifBlank { "Klima" } }
    val icon = widget.iconOverride.ifBlank { entityState?.icon.orEmpty().ifBlank { "mdi:thermostat" } }
    val tempStep = widget.options["tempStep"]?.replace(',', '.')?.toFloatOrNull()?.coerceIn(0.1f, 5f) ?: 0.5f
    val readOnly = widget.options["readOnly"] == "true" || !touchModeEnabled
    val showCurrentTemp = widget.options["showCurrentTemp"] != "false"
    val tempDisplay = if (showCurrentTemp) "$cur → $targetStr $unit" else "$targetStr $unit"

    val isMono = LocalMonochromeMode.current
    val climateIconColor = when {
        isMono -> MirrorColors.TextPrimary
        entityState?.currentTemperature != null && entityState.currentTemperature < target - 0.1f -> MirrorColors.ColorClimateHeat
        entityState?.currentTemperature != null && entityState.currentTemperature > target + 0.1f -> MirrorColors.ColorClimateCool
        else -> MirrorColors.ColorClimateOk
    }

    Row(
        modifier = Modifier.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MdiIcon(
            icon = icon,
            iconMapper = iconMapper,
            fontFamily = mdiFontFamily,
            color = climateIconColor,
            fontSize = (24f * fontScale).sp,
            modifier = Modifier.padding(end = 8.dp)
        )
        Text(
            text = "$name: $tempDisplay",
            color = MirrorColors.TextPrimary,
            fontFamily = MirrorFonts.Light,
            fontSize = (19f * fontScale).sp,
            modifier = Modifier.padding(end = if (readOnly) 0.dp else 12.dp)
        )
        if (!readOnly) {
            Text(
                text = "−",
                color = MirrorColors.TextPrimary,
                fontFamily = MirrorFonts.Light,
                fontSize = (22f * fontScale).sp,
                modifier = Modifier
                    .clickable { onSetTemp(target - tempStep) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
            Text(
                text = "+",
                color = MirrorColors.TextPrimary,
                fontFamily = MirrorFonts.Light,
                fontSize = (22f * fontScale).sp,
                modifier = Modifier
                    .clickable { onSetTemp(target + tempStep) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun MirrorCameraRowWidget(
    widget: MirrorWidgetConfig,
    entityState: HaEntityState?,
    horizontalAlignment: Alignment.Horizontal,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    touchModeEnabled: Boolean = true,
    onClick: (title: String, durationSeconds: Int) -> Unit
) {
    val name = widget.label.ifBlank { entityState?.friendlyName.orEmpty().ifBlank { widget.entityId } }
    val icon = widget.iconOverride.ifBlank { entityState?.icon.orEmpty().ifBlank { "mdi:cctv" } }
    val iconOnly = widget.options["iconOnly"] == "true"
    val popupDuration = widget.options["popupDuration"]?.toIntOrNull() ?: 20
    val isMono = LocalMonochromeMode.current
    MirrorItemRow(
        item = MirrorItemState(text = if (iconOnly) "" else name, icon = icon),
        horizontalAlignment = horizontalAlignment,
        iconMapper = iconMapper,
        mdiFontFamily = mdiFontFamily,
        fontScale = fontScale,
        iconColor = if (isMono) MirrorColors.TextPrimary else MirrorColors.ColorCamera,
        modifier = if (touchModeEnabled) Modifier.clickable { onClick(name, popupDuration) } else Modifier
    )
}

@Composable
fun MirrorLightRowWidget(
    widget: MirrorWidgetConfig,
    entityState: HaEntityState?,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    touchModeEnabled: Boolean = true,
    onToggle: () -> Unit
) {
    val isOn = entityState?.state.equals("on", ignoreCase = true)
    val showStateText = widget.options["showStateText"] != "false"
    val iconOnly = widget.options["iconOnly"] == "true"
    val onText = widget.options["onText"].orEmpty().ifBlank { "An" }
    val offText = widget.options["offText"].orEmpty().ifBlank { "Aus" }
    val icon = widget.iconOverride.ifBlank {
        entityState?.icon.orEmpty().ifBlank { if (isOn) "mdi:lightbulb" else "mdi:lightbulb-outline" }
    }
    val name = widget.label.ifBlank { entityState?.friendlyName.orEmpty().ifBlank { widget.entityId } }
    val stateLabel = when {
        entityState == null -> "—"
        isOn -> onText
        else -> offText
    }
    val isMono = LocalMonochromeMode.current
    val widgetTheme = LocalWidgetTheme.current
    val color = if (isOn) MirrorColors.TextPrimary else MirrorColors.TextClose
    val iconColor = if (isOn && !isMono) MirrorColors.ColorLightOn else color

    if (widgetTheme == WidgetTheme.MATERIAL_EXPRESSIVE) {
        val targetBg = when {
            isOn && !isMono -> MirrorColors.ExpressiveLightOnSurface
            isOn -> MirrorColors.ExpressiveMonoActiveSurface
            else -> MirrorColors.ExpressiveSurface
        }
        val targetBorder = when {
            isOn && !isMono -> MirrorColors.ExpressiveLightOnBorder
            isOn -> MirrorColors.TextSecondary
            else -> MirrorColors.ExpressiveOutline
        }
        val bgColor by animateColorAsState(targetBg, tween(220), label = "lightBg")
        val borderColor by animateColorAsState(targetBorder, tween(220), label = "lightBorder")
        Row(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(bgColor, RoundedCornerShape(999.dp))
                .border(1.dp, borderColor, RoundedCornerShape(999.dp))
                .let { if (touchModeEnabled) it.clickable(onClick = onToggle) else it }
                .padding(start = 8.dp, end = if (iconOnly) 8.dp else 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size((34f * fontScale).dp)
                    .background(MirrorColors.ExpressiveSurfaceBadge, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                MdiIcon(
                    icon = icon,
                    iconMapper = iconMapper,
                    fontFamily = mdiFontFamily,
                    color = iconColor,
                    fontSize = (20f * fontScale).sp
                )
            }
            if (!iconOnly) {
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (showStateText) "$name: $stateLabel" else name,
                    color = color,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = (18f * fontScale).sp
                )
            }
        }
        return
    }

    Row(
        modifier = (if (touchModeEnabled) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MdiIcon(
            icon = icon,
            iconMapper = iconMapper,
            fontFamily = mdiFontFamily,
            color = iconColor,
            fontSize = ((if (iconOnly) 32f else 26f) * fontScale).sp,
            modifier = Modifier.padding(end = if (iconOnly) 0.dp else 10.dp)
        )
        if (!iconOnly) {
            Text(
                text = if (showStateText) "$name: $stateLabel" else name,
                color = color,
                fontFamily = MirrorFonts.Light,
                fontSize = (22f * fontScale).sp
            )
        }
    }
}

@Composable
fun MirrorMediaPlayerWidget(
    widget: MirrorWidgetConfig,
    entityState: HaEntityState?,
    coverBitmaps: Map<String, Bitmap>,
    resolvePictureUrl: (String) -> String,
    onRequestCover: (String) -> Unit,
    onMediaService: (String) -> Unit,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    touchModeEnabled: Boolean = true
) {
    val isPlaying = entityState?.state.equals("playing", ignoreCase = true)
    val isIdle = entityState == null ||
        entityState.state.equals("off", true) ||
        entityState.state.equals("idle", true) ||
        entityState.state.equals("standby", true) ||
        entityState.state.equals("unavailable", true)
    val isOff = entityState == null ||
        entityState.state.equals("off", true) ||
        entityState.state.equals("unavailable", true)

    val showCover = widget.options["showCover"] != "false"
    val coverSizeDp = widget.options["coverSize"]?.toIntOrNull()?.coerceIn(32, 128) ?: 72
    val showControls = widget.options["showControls"] != "false" && touchModeEnabled
    val hideWhenIdle = widget.options["hideWhenIdle"] == "true"
    val showArtist = widget.options["showArtist"] != "false"

    if (hideWhenIdle && isIdle) return

    val title = entityState?.mediaTitle.orEmpty().ifBlank {
        widget.label.ifBlank { entityState?.friendlyName.orEmpty().ifBlank { widget.entityId } }
    }
    val subtitle = entityState?.mediaArtist.orEmpty().ifBlank {
        when (entityState?.state?.lowercase()) {
            "playing" -> widget.label.ifBlank { "Wiedergabe" }
            "paused" -> "Pausiert"
            "idle" -> "Bereit"
            "off", "standby" -> "Aus"
            else -> entityState?.state.orEmpty().ifBlank { "—" }
        }
    }

    val widgetTheme = LocalWidgetTheme.current
    if (widgetTheme == WidgetTheme.MATERIAL_EXPRESSIVE) {
        val cardShape = RoundedCornerShape(22.dp)
        val coverShape = RoundedCornerShape(16.dp)
        val playBtnCorner by animateDpAsState(
            targetValue = if (isPlaying) 12.dp else 22.dp,
            animationSpec = tween(220),
            label = "playCorner"
        )
        Row(
            modifier = Modifier
                .padding(top = 6.dp, bottom = 10.dp)
                .background(MirrorColors.ExpressiveSurface, cardShape)
                .border(1.dp, MirrorColors.ExpressiveOutline, cardShape)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showCover) {
                val fullUrl = resolvePictureUrl(entityState?.entityPicture.orEmpty())
                val bmp = if (fullUrl.isNotEmpty()) coverBitmaps[fullUrl] else null
                LaunchedEffect(fullUrl, bmp == null) {
                    if (fullUrl.isNotEmpty() && bmp == null) onRequestCover(fullUrl)
                }
                val size = (coverSizeDp * fontScale).dp
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(size)
                            .clip(coverShape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(size)
                            .background(MirrorColors.ExpressiveSurfaceBadge, coverShape),
                        contentAlignment = Alignment.Center
                    ) {
                        MdiIcon(
                            icon = "mdi:music",
                            iconMapper = iconMapper,
                            fontFamily = mdiFontFamily,
                            color = MirrorColors.TextMuted,
                            fontSize = (28f * fontScale).sp,
                            fallbackText = "♪"
                        )
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
            }

            Column(modifier = Modifier.width((210f * fontScale).dp)) {
                Text(
                    text = title,
                    color = if (isOff) MirrorColors.TextClose else MirrorColors.TextPrimary,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (18f * fontScale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (showArtist) {
                    Text(
                        text = subtitle,
                        color = MirrorColors.TextSecondary,
                        fontFamily = MirrorFonts.Light,
                        fontSize = (14f * fontScale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (showControls) {
                    Row(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size((34f * fontScale).dp)
                                .clip(CircleShape)
                                .background(MirrorColors.ExpressiveSurfaceElevated, CircleShape)
                                .clickable { onMediaService("media_previous_track") },
                            contentAlignment = Alignment.Center
                        ) {
                            MdiIcon(
                                icon = "mdi:skip-previous",
                                iconMapper = iconMapper,
                                fontFamily = mdiFontFamily,
                                color = MirrorColors.TextPrimary,
                                fontSize = (20f * fontScale).sp,
                                fallbackText = "⏮"
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        val playBg = if (LocalMonochromeMode.current) {
                            MirrorColors.TextPrimary
                        } else {
                            MirrorColors.ColorAction
                        }
                        Box(
                            modifier = Modifier
                                .size((40f * fontScale).dp)
                                .clip(RoundedCornerShape(playBtnCorner))
                                .background(playBg, RoundedCornerShape(playBtnCorner))
                                .clickable { onMediaService("media_play_pause") },
                            contentAlignment = Alignment.Center
                        ) {
                            MdiIcon(
                                icon = if (isPlaying) "mdi:pause" else "mdi:play",
                                iconMapper = iconMapper,
                                fontFamily = mdiFontFamily,
                                color = MirrorColors.Background,
                                fontSize = (22f * fontScale).sp,
                                fallbackText = if (isPlaying) "⏸" else "▶"
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .size((34f * fontScale).dp)
                                .clip(CircleShape)
                                .background(MirrorColors.ExpressiveSurfaceElevated, CircleShape)
                                .clickable { onMediaService("media_next_track") },
                            contentAlignment = Alignment.Center
                        ) {
                            MdiIcon(
                                icon = "mdi:skip-next",
                                iconMapper = iconMapper,
                                fontFamily = mdiFontFamily,
                                color = MirrorColors.TextPrimary,
                                fontSize = (20f * fontScale).sp,
                                fallbackText = "⏭"
                            )
                        }
                    }
                }
            }
        }
        return
    }

    Row(
        modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showCover) {
            val fullUrl = resolvePictureUrl(entityState?.entityPicture.orEmpty())
            val bmp = if (fullUrl.isNotEmpty()) coverBitmaps[fullUrl] else null
            LaunchedEffect(fullUrl, bmp == null) {
                if (fullUrl.isNotEmpty() && bmp == null) onRequestCover(fullUrl)
            }
            val size = (coverSizeDp * fontScale).dp
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(size)
                        .background(MirrorColors.Surface),
                    contentAlignment = Alignment.Center
                ) {
                    MdiIcon(
                        icon = "mdi:music",
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = MirrorColors.TextMuted,
                        fontSize = (28f * fontScale).sp,
                        fallbackText = "♪"
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
        }

        Column(modifier = Modifier.width((230f * fontScale).dp)) {
            Text(
                text = title,
                color = if (isOff) MirrorColors.TextClose else MirrorColors.TextPrimary,
                fontFamily = MirrorFonts.Light,
                fontSize = (18f * fontScale).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showArtist) {
                Text(
                    text = subtitle,
                    color = MirrorColors.TextSecondary,
                    fontFamily = MirrorFonts.Light,
                    fontSize = (15f * fontScale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showControls) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MdiIcon(
                        icon = "mdi:skip-previous",
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = MirrorColors.TextPrimary,
                        fontSize = (26f * fontScale).sp,
                        fallbackText = "⏮",
                        modifier = Modifier
                            .clickable { onMediaService("media_previous_track") }
                            .padding(start = 4.dp, top = 4.dp, end = 18.dp, bottom = 4.dp)
                    )
                    MdiIcon(
                        icon = if (isPlaying) "mdi:pause" else "mdi:play",
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = MirrorColors.TextPrimary,
                        fontSize = (26f * fontScale).sp,
                        fallbackText = if (isPlaying) "⏸" else "▶",
                        modifier = Modifier
                            .clickable { onMediaService("media_play_pause") }
                            .padding(start = 4.dp, top = 4.dp, end = 18.dp, bottom = 4.dp)
                    )
                    MdiIcon(
                        icon = "mdi:skip-next",
                        iconMapper = iconMapper,
                        fontFamily = mdiFontFamily,
                        color = MirrorColors.TextPrimary,
                        fontSize = (26f * fontScale).sp,
                        fallbackText = "⏭",
                        modifier = Modifier
                            .clickable { onMediaService("media_next_track") }
                            .padding(start = 4.dp, top = 4.dp, end = 18.dp, bottom = 4.dp)
                    )
                }
            }
        }
    }
}

private fun modifierOrDefault(m: Modifier): Modifier = m

private fun weatherIconColor(raw: String): Color = when (raw.trim().lowercase()) {
    "sunny" -> MirrorColors.ColorSun
    "partlycloudy" -> MirrorColors.ColorPartlyCloudy
    "rainy", "pouring" -> MirrorColors.ColorRain
    "lightning", "lightning-rainy" -> MirrorColors.ColorLightning
    "snowy", "snowy-rainy", "hail" -> MirrorColors.ColorSnow
    "clear-night" -> MirrorColors.ColorNight
    "cloudy", "fog", "windy", "windy-variant" -> MirrorColors.ColorCloud
    else -> MirrorColors.TextPrimary
}

private fun translateWeather(raw: String): String = when (raw.trim().lowercase()) {
    "clear-night" -> "Klar"
    "sunny" -> "Sonnig"
    "partlycloudy" -> "Teils bewölkt"
    "cloudy" -> "Bewölkt"
    "rainy" -> "Regen"
    "pouring" -> "Starkregen"
    "lightning", "lightning-rainy" -> "Gewitter"
    "snowy", "snowy-rainy" -> "Schnee"
    "fog" -> "Nebel"
    "windy", "windy-variant" -> "Windig"
    "hail" -> "Hagel"
    else -> raw
}
