package com.example.hamagicmirror.model

enum class MirrorZone {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    CENTER;

    companion object {
        fun fromString(raw: String?): MirrorZone {
            return entries.firstOrNull {
                it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: TOP_RIGHT
        }
    }
}

enum class WidgetDisplayMode {
    AUTO,
    VALUE,
    GRAPH,
    CALENDAR_LIST,
    COUNTDOWN,
    TODO_LIST,
    MEDIA_PLAYER,
    WEATHER,
    CLIMATE,
    ACTION_TILE,
    CAMERA_POPUP,
    LIGHT_TOGGLE,
    TIMER,
    TIMER_LIST,
    SPACER;

    fun resolve(entityId: String): WidgetDisplayMode {
        if (this != AUTO) return this
        val trimmed = entityId.trim()
        return when {
            trimmed.equals("spacer", ignoreCase = true) ||
                trimmed.startsWith("spacer:", ignoreCase = true) -> SPACER
            trimmed.startsWith("timer_list.") ||
                trimmed.equals("timer.*", ignoreCase = true) ||
                trimmed.equals("timer_list.*", ignoreCase = true) ||
                (trimmed.contains(",") && (trimmed.contains("timer.") || trimmed.contains("timer_list."))) -> TIMER_LIST
            trimmed.startsWith("timer.") -> TIMER
            trimmed.startsWith("calendar.") -> CALENDAR_LIST
            trimmed.startsWith("todo.") -> TODO_LIST
            trimmed.startsWith("media_player.") -> MEDIA_PLAYER
            trimmed.startsWith("weather.") -> WEATHER
            trimmed.startsWith("climate.") -> CLIMATE
            trimmed.startsWith("camera.") -> CAMERA_POPUP
            trimmed.startsWith("light.") -> LIGHT_TOGGLE
            trimmed.startsWith("switch.") ||
                trimmed.startsWith("scene.") ||
                trimmed.startsWith("script.") ||
                trimmed.startsWith("button.") ||
                trimmed.startsWith("input_boolean.") -> ACTION_TILE
            else -> VALUE
        }
    }

    companion object {
        fun fromString(raw: String?): WidgetDisplayMode {
            return entries.firstOrNull {
                it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: AUTO
        }
    }
}

enum class WidgetTheme(val displayName: String) {
    CLASSIC("Classic"),
    MATERIAL_EXPRESSIVE("Material Expressive");

    companion object {
        fun fromString(raw: String?): WidgetTheme {
            val trimmed = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.name.equals(trimmed, ignoreCase = true) ||
                    it.displayName.equals(trimmed, ignoreCase = true)
            } ?: CLASSIC
        }

        fun fromOptionOrFallback(raw: String?, fallback: WidgetTheme): WidgetTheme {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.equals("AUTO", ignoreCase = true)) return fallback
            return entries.firstOrNull {
                it.name.equals(trimmed, ignoreCase = true) ||
                    it.displayName.equals(trimmed, ignoreCase = true)
            } ?: fallback
        }
    }
}

data class MirrorWidgetConfig(
    val entityId: String,
    val label: String = "",
    val iconOverride: String = "",
    val zone: MirrorZone = MirrorZone.TOP_RIGHT,
    val displayMode: WidgetDisplayMode = WidgetDisplayMode.AUTO,
    val options: Map<String, String> = emptyMap()
) {
    fun resolvedTheme(globalTheme: WidgetTheme): WidgetTheme =
        WidgetTheme.fromOptionOrFallback(options["theme"], globalTheme)
}

data class MirrorItemState(
    val text: String,
    val icon: String
)
