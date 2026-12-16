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
    LIGHT_TOGGLE;

    fun resolve(entityId: String): WidgetDisplayMode {
        if (this != AUTO) return this
        return when {
            entityId.startsWith("calendar.") -> CALENDAR_LIST
            entityId.startsWith("todo.") -> TODO_LIST
            entityId.startsWith("media_player.") -> MEDIA_PLAYER
            entityId.startsWith("weather.") -> WEATHER
            entityId.startsWith("climate.") -> CLIMATE
            entityId.startsWith("camera.") -> CAMERA_POPUP
            entityId.startsWith("light.") -> LIGHT_TOGGLE
            entityId.startsWith("switch.") ||
                entityId.startsWith("scene.") ||
                entityId.startsWith("script.") ||
                entityId.startsWith("button.") ||
                entityId.startsWith("input_boolean.") -> ACTION_TILE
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

data class MirrorWidgetConfig(
    val entityId: String,
    val label: String = "",
    val iconOverride: String = "",
    val zone: MirrorZone = MirrorZone.TOP_RIGHT,
    val displayMode: WidgetDisplayMode = WidgetDisplayMode.AUTO
)

data class MirrorItemState(
    val text: String,
    val icon: String
)
