package com.example.hamagicmirror.esphome

/**
 * ESPHome Native API message type IDs and lightweight Protobuf serializers/deserializers
 * matching Home Assistant's `aioesphomeapi` (`api.proto`).
 */
object EspHomeMessages {
    const val MSG_HELLO_REQUEST = 1
    const val MSG_HELLO_RESPONSE = 2
    const val MSG_CONNECT_REQUEST = 3
    const val MSG_CONNECT_RESPONSE = 4
    const val MSG_DISCONNECT_REQUEST = 5
    const val MSG_DISCONNECT_RESPONSE = 6
    const val MSG_PING_REQUEST = 7
    const val MSG_PING_RESPONSE = 8
    const val MSG_DEVICE_INFO_REQUEST = 9
    const val MSG_DEVICE_INFO_RESPONSE = 10
    const val MSG_LIST_ENTITIES_REQUEST = 11
    const val MSG_LIST_ENTITIES_LIGHT_RESPONSE = 15
    const val MSG_LIST_ENTITIES_SENSOR_RESPONSE = 16
    const val MSG_LIST_ENTITIES_SWITCH_RESPONSE = 17
    const val MSG_LIST_ENTITIES_DONE_RESPONSE = 19
    const val MSG_SUBSCRIBE_STATES_REQUEST = 20
    const val MSG_LIGHT_STATE_RESPONSE = 24
    const val MSG_SENSOR_STATE_RESPONSE = 25
    const val MSG_SWITCH_STATE_RESPONSE = 26
    const val MSG_LIGHT_COMMAND_REQUEST = 32
    const val MSG_SWITCH_COMMAND_REQUEST = 33
    const val MSG_LIST_ENTITIES_SERVICES_RESPONSE = 41
    const val MSG_EXECUTE_SERVICE_REQUEST = 42
    const val MSG_LIST_ENTITIES_NUMBER_RESPONSE = 49
    const val MSG_NUMBER_STATE_RESPONSE = 50
    const val MSG_NUMBER_COMMAND_REQUEST = 51
    const val MSG_LIST_ENTITIES_SELECT_RESPONSE = 52
    const val MSG_SELECT_STATE_RESPONSE = 53
    const val MSG_SELECT_COMMAND_REQUEST = 54
    const val MSG_LIST_ENTITIES_BUTTON_RESPONSE = 61
    const val MSG_BUTTON_COMMAND_REQUEST = 62
    const val MSG_LIST_ENTITIES_UPDATE_RESPONSE = 109
    const val MSG_UPDATE_STATE_RESPONSE = 110
    const val MSG_UPDATE_COMMAND_REQUEST = 111

    // Entity & Service keys
    const val KEY_DISPLAY_LIGHT = 1
    const val KEY_CLOCK_SWITCH = 2
    const val KEY_PIXEL_SHIFT_SWITCH = 3
    const val KEY_SCREEN_POWER_SWITCH = 4
    const val KEY_TOUCH_MODE_SWITCH = 5
    const val KEY_MONOCHROME_MODE_SWITCH = 6
    const val KEY_SENSOR_APP_RAM = 10
    const val KEY_SENSOR_FREE_RAM = 11
    const val KEY_SENSOR_WIFI_RSSI = 12
    const val KEY_SENSOR_BATTERY = 13
    const val KEY_CLOCK_POSITION_SELECT = 20
    const val KEY_FONT_SIZE_SELECT = 21
    const val KEY_MESSAGE_POSITION_SELECT = 22
    const val KEY_LAYOUT_PROFILE_SELECT = 23
    const val KEY_WIDGET_THEME_SELECT = 24
    const val KEY_SOFT_POWER_ON_BUTTON = 30
    const val KEY_SOFT_POWER_OFF_BUTTON = 31
    const val KEY_RESTART_APP_BUTTON = 32
    const val KEY_SHUTDOWN_DEVICE_BUTTON = 33
    const val KEY_SPEAKER_VOLUME_NUMBER = 40
    const val KEY_APP_UPDATE = 50
    const val KEY_SERVICE_SHOW_MESSAGE = 100
    const val KEY_SERVICE_PLAY_AUDIO = 101

    // Sensor state classes (api.proto SensorStateClass)
    const val STATE_CLASS_MEASUREMENT = 1

    // Light color modes (api.proto ColorMode)
    const val COLOR_MODE_ON_OFF = 1
    const val COLOR_MODE_BRIGHTNESS = 2

    // Service argument types (api.proto ServiceArgType)
    const val SERVICE_ARG_STRING = 3

    // Number modes (api.proto NumberMode)
    const val NUMBER_MODE_SLIDER = 2

    // Entity categories (api.proto EntityCategory)
    const val ENTITY_CATEGORY_CONFIG = 1

    // Update commands (api.proto UpdateCommand)
    const val UPDATE_COMMAND_UPDATE = 1
    const val UPDATE_COMMAND_CHECK = 2

    data class HelloRequest(
        val clientInfo: String = "",
        val apiVersionMajor: Int = 0,
        val apiVersionMinor: Int = 0
    )

    data class LightCommand(
        val key: Int = 0,
        val hasState: Boolean = false,
        val state: Boolean = false,
        val hasBrightness: Boolean = false,
        val brightness: Float = 1.0f
    )

    data class SwitchCommand(
        val key: Int = 0,
        val state: Boolean = false
    )

    data class ExecuteServiceCommand(
        val key: Int = 0,
        val stringArgs: List<String> = emptyList()
    )

    data class SelectCommand(
        val key: Int = 0,
        val state: String = ""
    )

    data class ButtonCommand(
        val key: Int = 0
    )

    data class NumberCommand(
        val key: Int = 0,
        val state: Float = 0f
    )

    data class UpdateCommand(
        val key: Int = 0,
        val command: Int = 0
    )

    fun decodeHelloRequest(data: ByteArray): HelloRequest {
        val reader = ProtoWire.Reader(data)
        var clientInfo = ""
        var major = 0
        var minor = 0
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> clientInfo = reader.readString()
                2 -> major = reader.readVarint()
                3 -> minor = reader.readVarint()
                else -> reader.skipField(wire)
            }
        }
        return HelloRequest(clientInfo, major, minor)
    }

    fun encodeHelloResponse(deviceName: String): ByteArray {
        val w = ProtoWire.Writer()
        w.writeVarintField(1, 1) // api_version_major
        w.writeVarintField(2, 10) // api_version_minor
        w.writeStringField(3, "ha-magic-mirror 0.4.1")
        w.writeStringField(4, deviceName)
        return w.toByteArray()
    }

    fun encodeConnectResponse(invalidPassword: Boolean = false): ByteArray {
        val w = ProtoWire.Writer()
        w.writeBoolField(1, invalidPassword)
        return w.toByteArray()
    }

    fun encodeDeviceInfoResponse(
        deviceName: String,
        macAddress: String,
        model: String,
        webserverPort: Int = 0
    ): ByteArray {
        val w = ProtoWire.Writer()
        w.writeBoolField(1, false) // uses_password
        w.writeStringField(2, deviceName)
        w.writeStringField(3, macAddress)
        w.writeStringField(4, "2025.2.0") // esphome_version compatibility
        w.writeStringField(6, model)
        if (webserverPort > 0) {
            w.writeVarintField(10, webserverPort) // webserver_port
        }
        w.writeStringField(12, "Android")
        w.writeStringField(13, deviceName)
        return w.toByteArray()
    }

    fun encodeListEntitiesDisplayLight(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "mirror_display")
        w.writeFixed32Field(2, KEY_DISPLAY_LIGHT)
        w.writeStringField(3, "Mirror Controls (UI)")
        w.writeStringField(4, "ha_mirror_display_light")
        w.writeBoolField(5, true) // legacy_supports_brightness
        w.writeStringField(11, "mdi:mirror")
        w.writeVarintField(12, COLOR_MODE_BRIGHTNESS)
        return w.toByteArray()
    }

    fun encodeListEntitiesScreenPowerSwitch(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "screen_power")
        w.writeFixed32Field(2, KEY_SCREEN_POWER_SWITCH)
        w.writeStringField(3, "Screen Power")
        w.writeStringField(4, "ha_mirror_screen_power")
        w.writeStringField(5, "mdi:monitor")
        return w.toByteArray()
    }

    fun encodeListEntitiesClockSwitch(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "show_clock")
        w.writeFixed32Field(2, KEY_CLOCK_SWITCH)
        w.writeStringField(3, "Show Clock")
        w.writeStringField(4, "ha_mirror_show_clock")
        w.writeStringField(5, "mdi:clock-outline")
        return w.toByteArray()
    }

    fun encodeListEntitiesPixelShiftSwitch(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "pixel_shift")
        w.writeFixed32Field(2, KEY_PIXEL_SHIFT_SWITCH)
        w.writeStringField(3, "Burn-In Protection")
        w.writeStringField(4, "ha_mirror_pixel_shift")
        w.writeStringField(5, "mdi:fit-to-screen-outline")
        return w.toByteArray()
    }

    fun encodeListEntitiesTouchModeSwitch(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "touch_mode")
        w.writeFixed32Field(2, KEY_TOUCH_MODE_SWITCH)
        w.writeStringField(3, "Touch Mode")
        w.writeStringField(4, "ha_mirror_touch_mode")
        w.writeStringField(5, "mdi:gesture-tap")
        return w.toByteArray()
    }

    fun encodeListEntitiesMonochromeModeSwitch(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "monochrome_mode")
        w.writeFixed32Field(2, KEY_MONOCHROME_MODE_SWITCH)
        w.writeStringField(3, "Black & White Mode")
        w.writeStringField(4, "ha_mirror_monochrome_mode")
        w.writeStringField(5, "mdi:contrast-circle")
        return w.toByteArray()
    }

    fun encodeListEntitiesSelect(
        objectId: String,
        key: Int,
        name: String,
        uniqueId: String,
        icon: String,
        options: List<String>
    ): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, objectId)
        w.writeFixed32Field(2, key)
        w.writeStringField(3, name)
        w.writeStringField(4, uniqueId)
        w.writeStringField(5, icon)
        for (opt in options) {
            w.writeStringField(6, opt)
        }
        return w.toByteArray()
    }

    fun encodeSelectState(key: Int, state: String): ByteArray {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, key)
        w.writeStringField(2, state)
        return w.toByteArray()
    }

    fun decodeSelectCommand(data: ByteArray): SelectCommand {
        val reader = ProtoWire.Reader(data)
        var key = 0
        var state = ""
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> key = reader.readFixed32()
                2 -> state = reader.readString()
                else -> reader.skipField(wire)
            }
        }
        return SelectCommand(key, state)
    }

    fun encodeListEntitiesNumber(
        objectId: String,
        key: Int,
        name: String,
        uniqueId: String,
        icon: String,
        minValue: Float,
        maxValue: Float,
        step: Float,
        unit: String = "",
        mode: Int = NUMBER_MODE_SLIDER
    ): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, objectId)
        w.writeFixed32Field(2, key)
        w.writeStringField(3, name)
        w.writeStringField(4, uniqueId)
        w.writeStringField(5, icon)
        w.writeFloatField(6, minValue)
        w.writeFloatField(7, maxValue)
        w.writeFloatField(8, step)
        if (unit.isNotEmpty()) {
            w.writeStringField(11, unit)
        }
        w.writeVarintField(12, mode)
        return w.toByteArray()
    }

    fun encodeNumberState(key: Int, state: Float): ByteArray {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, key)
        w.writeFloatField(2, state)
        return w.toByteArray()
    }

    fun decodeNumberCommand(data: ByteArray): NumberCommand {
        val reader = ProtoWire.Reader(data)
        var key = 0
        var state = 0f
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> key = reader.readFixed32()
                2 -> state = reader.readFloat()
                else -> reader.skipField(wire)
            }
        }
        return NumberCommand(key, state)
    }

    fun encodeListEntitiesButton(
        objectId: String,
        key: Int,
        name: String,
        uniqueId: String,
        icon: String
    ): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, objectId)
        w.writeFixed32Field(2, key)
        w.writeStringField(3, name)
        w.writeStringField(4, uniqueId)
        w.writeStringField(5, icon)
        return w.toByteArray()
    }

    fun decodeButtonCommand(data: ByteArray): ButtonCommand {
        val reader = ProtoWire.Reader(data)
        var key = 0
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> key = reader.readFixed32()
                else -> reader.skipField(wire)
            }
        }
        return ButtonCommand(key)
    }

    fun encodeListEntitiesShowMessageService(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "show_message")
        w.writeFixed32Field(2, KEY_SERVICE_SHOW_MESSAGE)
        for (argName in listOf("text", "icon", "duration", "type")) {
            val arg = ProtoWire.Writer()
            arg.writeStringField(1, argName)
            arg.writeVarintField(2, SERVICE_ARG_STRING)
            w.writeMessageField(3, arg)
        }
        return w.toByteArray()
    }

    fun encodeListEntitiesPlayAudioService(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "play_audio")
        w.writeFixed32Field(2, KEY_SERVICE_PLAY_AUDIO)
        for (argName in listOf("url", "volume", "text", "duration")) {
            val arg = ProtoWire.Writer()
            arg.writeStringField(1, argName)
            arg.writeVarintField(2, SERVICE_ARG_STRING)
            w.writeMessageField(3, arg)
        }
        return w.toByteArray()
    }

    fun encodeLightState(state: Boolean, brightness: Float): ByteArray {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, KEY_DISPLAY_LIGHT)
        w.writeBoolFieldAlways(2, state)
        w.writeFloatField(3, brightness.coerceIn(0f, 1f))
        w.writeVarintField(11, COLOR_MODE_BRIGHTNESS)
        return w.toByteArray()
    }

    fun encodeSwitchState(key: Int, state: Boolean): ByteArray {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, key)
        w.writeBoolFieldAlways(2, state)
        return w.toByteArray()
    }

    fun encodeListEntitiesSensor(
        objectId: String,
        key: Int,
        name: String,
        uniqueId: String,
        icon: String,
        unit: String,
        accuracyDecimals: Int,
        deviceClass: String = ""
    ): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, objectId)
        w.writeFixed32Field(2, key)
        w.writeStringField(3, name)
        w.writeStringField(4, uniqueId)
        w.writeStringField(5, icon)
        w.writeStringField(6, unit)
        w.writeVarintField(7, accuracyDecimals)
        if (deviceClass.isNotEmpty()) {
            w.writeStringField(9, deviceClass)
        }
        w.writeVarintField(10, STATE_CLASS_MEASUREMENT)
        return w.toByteArray()
    }

    fun encodeSensorState(key: Int, value: Float?): ByteArray {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, key)
        if (value != null && value.isFinite()) {
            w.writeFloatField(2, value)
        } else {
            w.writeBoolFieldAlways(3, true) // missing_state
        }
        return w.toByteArray()
    }

    fun encodeListEntitiesAppUpdate(): ByteArray {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "app_update")
        w.writeFixed32Field(2, KEY_APP_UPDATE)
        w.writeStringField(3, "App Update")
        w.writeStringField(4, "ha_mirror_app_update")
        w.writeStringField(5, "mdi:update")
        w.writeVarintField(7, ENTITY_CATEGORY_CONFIG)
        return w.toByteArray()
    }

    fun encodeUpdateState(
        key: Int,
        inProgress: Boolean,
        hasProgress: Boolean,
        progress: Float,
        currentVersion: String,
        latestVersion: String,
        title: String,
        releaseSummary: String,
        releaseUrl: String
    ): ByteArray {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, key)
        w.writeBoolField(3, inProgress)
        w.writeBoolField(4, hasProgress)
        if (hasProgress) {
            w.writeFloatField(5, progress.coerceIn(0f, 100f))
        }
        w.writeStringField(6, currentVersion)
        w.writeStringField(7, latestVersion)
        w.writeStringField(8, title)
        w.writeStringField(9, releaseSummary)
        w.writeStringField(10, releaseUrl)
        return w.toByteArray()
    }

    fun decodeUpdateCommand(data: ByteArray): UpdateCommand {
        val reader = ProtoWire.Reader(data)
        var key = 0
        var command = 0
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> key = reader.readFixed32()
                2 -> command = reader.readVarint()
                else -> reader.skipField(wire)
            }
        }
        return UpdateCommand(key, command)
    }

    fun decodeLightCommand(data: ByteArray): LightCommand {
        val reader = ProtoWire.Reader(data)
        var key = 0
        var hasState = false
        var state = false
        var hasBrightness = false
        var brightness = 1.0f
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> key = reader.readFixed32()
                2 -> hasState = reader.readBool()
                3 -> state = reader.readBool()
                4 -> hasBrightness = reader.readBool()
                5 -> brightness = reader.readFloat()
                else -> reader.skipField(wire)
            }
        }
        return LightCommand(key, hasState, state, hasBrightness, brightness)
    }

    fun decodeSwitchCommand(data: ByteArray): SwitchCommand {
        val reader = ProtoWire.Reader(data)
        var key = 0
        var state = false
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> key = reader.readFixed32()
                2 -> state = reader.readBool()
                else -> reader.skipField(wire)
            }
        }
        return SwitchCommand(key, state)
    }

    fun decodeExecuteServiceRequest(data: ByteArray): ExecuteServiceCommand {
        val reader = ProtoWire.Reader(data)
        var key = 0
        val stringArgs = ArrayList<String>(4)
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> key = reader.readFixed32()
                2 -> stringArgs.add(decodeServiceStringArg(reader.readBytes()))
                else -> reader.skipField(wire)
            }
        }
        return ExecuteServiceCommand(key, stringArgs)
    }

    private fun decodeServiceStringArg(argBytes: ByteArray): String {
        val reader = ProtoWire.Reader(argBytes)
        var value = ""
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                4 -> value = reader.readString()
                else -> reader.skipField(wire)
            }
        }
        return value
    }
}
