package com.example.hamagicmirror.ui.compose

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.font.FontFamily
import com.example.hamagicmirror.ha.CalendarEvent
import com.example.hamagicmirror.ha.HaEntityState
import com.example.hamagicmirror.ha.TimerEntry
import com.example.hamagicmirror.ha.TodoItem
import com.example.hamagicmirror.ha.WeatherForecastDay
import com.example.hamagicmirror.icons.MdiIconMapper
import com.example.hamagicmirror.model.MirrorItemState
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.model.WidgetTheme

@Immutable
data class NotificationUiModel(
    val id: Long,
    val text: String,
    val icon: String,
    val isWarning: Boolean,
    val requiresTap: Boolean
)

@Immutable
data class ImportantModalUiModel(
    val id: Long,
    val text: String,
    val icon: String
)

@Immutable
data class MirrorWidgetCallbacks(
    val onToggleEntity: (String) -> Unit = {},
    val onTriggerAction: (String) -> Unit = {},
    val onSetClimateTemp: (String, Float) -> Unit = { _, _ -> },
    val onShowCameraPopup: (entityId: String, title: String, durationSeconds: Int) -> Unit = { _, _, _ -> },
    val onCompleteTodoItem: (entityId: String, itemId: String) -> Unit = { _, _ -> },
    val onMediaService: (entityId: String, service: String) -> Unit = { _, _ -> },
    val onRequestCover: (url: String) -> Unit = {},
    val resolveMediaPictureUrl: (path: String) -> String = { "" }
)

@Immutable
data class MirrorUiState(
    val displayEnabled: Boolean = true,
    val screenPowerEnabled: Boolean = true,
    val clockVisible: Boolean = true,
    val clockZone: MirrorZone = MirrorZone.TOP_LEFT,
    val touchModeEnabled: Boolean = true,
    val monochromeModeEnabled: Boolean = true,
    val widgetTheme: WidgetTheme = WidgetTheme.CLASSIC,
    val fontScale: Float = 1.0f,
    val messagePosition: String = "TOP",
    val pixelShiftOffsetDp: Pair<Float, Float> = 0f to 0f,
    val statusText: String? = null,
    val showDemoPanel: Boolean = false,
    val sampleItems: List<MirrorItemState> = emptyList(),
    val widgets: List<MirrorWidgetConfig> = emptyList(),
    val haConfigured: Boolean = false,
    val entityStates: Map<String, HaEntityState> = emptyMap(),
    val calendarEvents: Map<String, List<CalendarEvent>> = emptyMap(),
    val todoItems: Map<String, List<TodoItem>> = emptyMap(),
    val timerListItems: Map<String, List<TimerEntry>> = emptyMap(),
    val weatherForecasts: Map<String, List<WeatherForecastDay>> = emptyMap(),
    val historySeries: Map<String, List<Float>> = emptyMap(),
    val coverBitmaps: Map<String, Bitmap> = emptyMap(),
    val espHomeMessages: Map<MirrorZone, MirrorItemState> = emptyMap(),
    val notifications: List<NotificationUiModel> = emptyList(),
    val importantModals: List<ImportantModalUiModel> = emptyList(),
    val mdiFontFamily: FontFamily? = null,
    val iconMapper: MdiIconMapper? = null,
    val zoneContentVersion: Int = 0
)
