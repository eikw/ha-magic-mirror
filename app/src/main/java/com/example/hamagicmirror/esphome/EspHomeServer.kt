package com.example.hamagicmirror.esphome

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import com.example.hamagicmirror.update.UpdateState
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.PushbackInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight ESPHome Native API TCP server (default port 6053).
 * Exposes controllable mirror entities (Display Light, Clock Switch) and
 * a `show_message` service to Home Assistant without heavy Protobuf dependencies.
 */
class EspHomeServer(
    private val deviceName: String,
    private val macAddress: String,
    private val port: Int,
    encryptionKeyBase64: String,
    initialDisplayEnabled: Boolean,
    initialBrightness: Float,
    initialClockVisible: Boolean,
    initialScreenPowerEnabled: Boolean = true,
    initialPixelShiftEnabled: Boolean = true,
    initialTouchModeEnabled: Boolean = true,
    initialMonochromeModeEnabled: Boolean = true,
    initialClockPosition: String = "TOP_LEFT",
    initialFontScale: Float = 1.0f,
    initialMessagePosition: String = "TOP",
    initialLayoutProfile: String = "Alltag",
    initialWidgetTheme: String = "Classic",
    initialSpeakerVolumePercent: Float = 50f,
    private val webserverPort: Int = 0,
    private val metricsProvider: DeviceMetricsProvider? = null,
    private val listener: Listener
) {

    private val pskBytes: ByteArray? = try {
        val decoded = Base64.decode(encryptionKeyBase64.trim(), Base64.DEFAULT)
        if (decoded.size == 32) decoded else null
    } catch (_: Exception) {
        null
    }

    interface Listener {
        fun onDisplayStateChanged(enabled: Boolean, brightness: Float)
        fun onScreenPowerChanged(enabled: Boolean) {}
        fun onSoftPowerOn() {}
        fun onSoftPowerOff() {}
        fun onRestartApp() {}
        fun onShutdownDevice() {}
        fun onClockVisibleChanged(visible: Boolean)
        fun onPixelShiftChanged(enabled: Boolean) {}
        fun onTouchModeChanged(enabled: Boolean) {}
        fun onMonochromeModeChanged(enabled: Boolean) {}
        fun onClockPositionChanged(zoneName: String) {}
        fun onFontScaleChanged(scale: Float) {}
        fun onMessagePositionChanged(position: String) {}
        fun onLayoutProfileChanged(profile: String) {}
        fun onWidgetThemeChanged(themeName: String) {}
        fun onSpeakerVolumeChanged(percent: Float) {}
        fun onCheckForAppUpdate() {}
        fun onInstallAppUpdate() {}
        fun onShowMessage(
            text: String,
            icon: String,
            durationSeconds: Int? = null,
            type: String = "info"
        )
        fun onPlayAudioUrl(
            url: String,
            volume: String,
            text: String,
            durationSeconds: Int?
        ) {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val clients = CopyOnWriteArrayList<ClientSession>()

    @Volatile
    var displayEnabled: Boolean = initialDisplayEnabled
        private set

    @Volatile
    var screenPowerEnabled: Boolean = initialScreenPowerEnabled
        private set

    @Volatile
    var brightness: Float = initialBrightness.coerceIn(0f, 1f)
        private set

    @Volatile
    var clockVisible: Boolean = initialClockVisible
        private set

    @Volatile
    var pixelShiftEnabled: Boolean = initialPixelShiftEnabled
        private set

    @Volatile
    var touchModeEnabled: Boolean = initialTouchModeEnabled
        private set

    @Volatile
    var monochromeModeEnabled: Boolean = initialMonochromeModeEnabled
        private set

    @Volatile
    var clockPosition: String = initialClockPosition
        private set

    @Volatile
    var fontSizeOption: String = scaleToOption(initialFontScale)
        private set

    @Volatile
    var messagePosition: String = initialMessagePosition
        private set

    @Volatile
    var layoutProfile: String = initialLayoutProfile
        private set

    @Volatile
    var widgetTheme: String = initialWidgetTheme
        private set

    @Volatile
    var speakerVolumePercent: Float = initialSpeakerVolumePercent.coerceIn(0f, 100f)
        private set

    @Volatile
    private var updateState: UpdateState = UpdateState()

    private val metricsRunnable = object : Runnable {
        override fun run() {
            if (!running.get()) return
            if (clients.any { it.subscribedStates }) {
                Thread({
                    broadcastSensors()
                }, "esphome-metrics").apply {
                    isDaemon = true
                    start()
                }
            }
            mainHandler.postDelayed(this, METRICS_INTERVAL_MS)
        }
    }

    fun isHealthy(): Boolean {
        val ss = serverSocket
        val t = acceptThread
        return running.get() && ss != null && !ss.isClosed && (t?.isAlive == true)
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        mainHandler.postDelayed(metricsRunnable, METRICS_INTERVAL_MS)
        acceptThread = Thread({
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = ss
                Log.i(TAG, "ESPHome server listening on port $port")
                while (running.get()) {
                    val socket = ss.accept()
                    val session = ClientSession(socket)
                    clients.add(session)
                    Thread(session, "esphome-client-${socket.port}").apply {
                        isDaemon = true
                        start()
                    }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    Log.w(TAG, "ESPHome server accept error", e)
                }
            }
        }, "esphome-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        mainHandler.removeCallbacks(metricsRunnable)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        for (client in clients) {
            client.close()
        }
        clients.clear()
    }

    fun updateAndBroadcast(
        newDisplayEnabled: Boolean,
        newBrightness: Float,
        newClockVisible: Boolean,
        newScreenPowerEnabled: Boolean = screenPowerEnabled,
        newPixelShiftEnabled: Boolean = pixelShiftEnabled,
        newTouchModeEnabled: Boolean = touchModeEnabled,
        newMonochromeModeEnabled: Boolean = monochromeModeEnabled,
        newClockPosition: String = clockPosition,
        newFontScale: Float = optionToScale(fontSizeOption),
        newMessagePosition: String = messagePosition,
        newLayoutProfile: String = layoutProfile,
        newWidgetTheme: String = widgetTheme
    ) {
        displayEnabled = newDisplayEnabled
        brightness = newBrightness.coerceIn(0.01f, 1f)
        clockVisible = newClockVisible
        screenPowerEnabled = newScreenPowerEnabled
        pixelShiftEnabled = newPixelShiftEnabled
        touchModeEnabled = newTouchModeEnabled
        monochromeModeEnabled = newMonochromeModeEnabled
        clockPosition = newClockPosition
        fontSizeOption = scaleToOption(newFontScale)
        messagePosition = newMessagePosition
        layoutProfile = newLayoutProfile
        widgetTheme = newWidgetTheme
        broadcastStates()
    }

    fun broadcastStates() {
        val lightPayload = EspHomeMessages.encodeLightState(displayEnabled, brightness)
        val screenPowerPayload = EspHomeMessages.encodeSwitchState(
            EspHomeMessages.KEY_SCREEN_POWER_SWITCH,
            screenPowerEnabled
        )
        val clockSwitchPayload = EspHomeMessages.encodeSwitchState(
            EspHomeMessages.KEY_CLOCK_SWITCH,
            clockVisible
        )
        val pixelShiftPayload = EspHomeMessages.encodeSwitchState(
            EspHomeMessages.KEY_PIXEL_SHIFT_SWITCH,
            pixelShiftEnabled
        )
        val touchModePayload = EspHomeMessages.encodeSwitchState(
            EspHomeMessages.KEY_TOUCH_MODE_SWITCH,
            touchModeEnabled
        )
        val monochromeModePayload = EspHomeMessages.encodeSwitchState(
            EspHomeMessages.KEY_MONOCHROME_MODE_SWITCH,
            monochromeModeEnabled
        )
        val clockPosPayload = EspHomeMessages.encodeSelectState(
            EspHomeMessages.KEY_CLOCK_POSITION_SELECT,
            clockPosition
        )
        val fontSizePayload = EspHomeMessages.encodeSelectState(
            EspHomeMessages.KEY_FONT_SIZE_SELECT,
            fontSizeOption
        )
        val msgPosPayload = EspHomeMessages.encodeSelectState(
            EspHomeMessages.KEY_MESSAGE_POSITION_SELECT,
            messagePosition
        )
        val layoutProfilePayload = EspHomeMessages.encodeSelectState(
            EspHomeMessages.KEY_LAYOUT_PROFILE_SELECT,
            layoutProfile
        )
        val widgetThemePayload = EspHomeMessages.encodeSelectState(
            EspHomeMessages.KEY_WIDGET_THEME_SELECT,
            widgetTheme
        )
        val volumePayload = EspHomeMessages.encodeNumberState(
            EspHomeMessages.KEY_SPEAKER_VOLUME_NUMBER,
            speakerVolumePercent
        )
        for (client in clients) {
            if (client.subscribedStates) {
                client.send(EspHomeMessages.MSG_LIGHT_STATE_RESPONSE, lightPayload)
                client.send(EspHomeMessages.MSG_SWITCH_STATE_RESPONSE, screenPowerPayload)
                client.send(EspHomeMessages.MSG_SWITCH_STATE_RESPONSE, clockSwitchPayload)
                client.send(EspHomeMessages.MSG_SWITCH_STATE_RESPONSE, pixelShiftPayload)
                client.send(EspHomeMessages.MSG_SWITCH_STATE_RESPONSE, touchModePayload)
                client.send(EspHomeMessages.MSG_SWITCH_STATE_RESPONSE, monochromeModePayload)
                client.send(EspHomeMessages.MSG_SELECT_STATE_RESPONSE, clockPosPayload)
                client.send(EspHomeMessages.MSG_SELECT_STATE_RESPONSE, fontSizePayload)
                client.send(EspHomeMessages.MSG_SELECT_STATE_RESPONSE, msgPosPayload)
                client.send(EspHomeMessages.MSG_SELECT_STATE_RESPONSE, layoutProfilePayload)
                client.send(EspHomeMessages.MSG_SELECT_STATE_RESPONSE, widgetThemePayload)
                client.send(EspHomeMessages.MSG_NUMBER_STATE_RESPONSE, volumePayload)
            }
        }
    }

    fun updateAppUpdateState(state: UpdateState) {
        updateState = state
        broadcastUpdateState()
    }

    private fun broadcastUpdateState() {
        val st = updateState
        val payload = EspHomeMessages.encodeUpdateState(
            key = EspHomeMessages.KEY_APP_UPDATE,
            inProgress = st.inProgress,
            hasProgress = st.hasProgress,
            progress = st.progress,
            currentVersion = st.currentVersion,
            latestVersion = st.latestVersion,
            title = st.title,
            releaseSummary = st.releaseSummary,
            releaseUrl = st.releaseUrl
        )
        for (client in clients) {
            if (client.subscribedStates) {
                client.send(EspHomeMessages.MSG_UPDATE_STATE_RESPONSE, payload)
            }
        }
    }

    fun broadcastSensors() {
        val provider = metricsProvider ?: return
        val metrics = provider.collect()
        val payloads = listOf(
            EspHomeMessages.encodeSensorState(EspHomeMessages.KEY_SENSOR_APP_RAM, metrics.appRamMb),
            EspHomeMessages.encodeSensorState(EspHomeMessages.KEY_SENSOR_FREE_RAM, metrics.availableRamMb),
            EspHomeMessages.encodeSensorState(EspHomeMessages.KEY_SENSOR_WIFI_RSSI, metrics.wifiRssiDbm),
            EspHomeMessages.encodeSensorState(EspHomeMessages.KEY_SENSOR_BATTERY, metrics.batteryPercent)
        )
        for (client in clients) {
            if (client.subscribedStates) {
                for (p in payloads) {
                    client.send(EspHomeMessages.MSG_SENSOR_STATE_RESPONSE, p)
                }
            }
        }
    }

    private inner class ClientSession(private val socket: Socket) : Runnable {
        private val outLock = Any()
        private var output: BufferedOutputStream? = null
        private var noiseSession: EspHomeNoiseSession? = null

        @Volatile
        var subscribedStates = false

        override fun run() {
            try {
                socket.tcpNoDelay = true
                socket.soTimeout = 120_000
                val rawInput = PushbackInputStream(BufferedInputStream(socket.getInputStream()), 1)
                val out = BufferedOutputStream(socket.getOutputStream())
                output = out

                val firstByte = rawInput.read()
                if (firstByte == -1) return

                if (firstByte == 0x01 && pskBytes != null) {
                    val session = EspHomeNoiseSession(pskBytes)
                    session.performServerHandshake(rawInput, out, deviceName, macAddress)
                    noiseSession = session
                } else {
                    rawInput.unread(firstByte)
                }

                while (running.get() && !socket.isClosed) {
                    val frame = noiseSession?.readEncryptedFrame(rawInput)
                        ?: ProtoWire.readFrame(rawInput)
                        ?: break
                    handleFrame(frame)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Client session ended: ${e.message}")
            } finally {
                close()
                clients.remove(this)
            }
        }

        private fun handleFrame(frame: ProtoWire.Frame) {
            when (frame.messageType) {
                EspHomeMessages.MSG_HELLO_REQUEST -> {
                    EspHomeMessages.decodeHelloRequest(frame.payload)
                    send(
                        EspHomeMessages.MSG_HELLO_RESPONSE,
                        EspHomeMessages.encodeHelloResponse(deviceName)
                    )
                }

                EspHomeMessages.MSG_CONNECT_REQUEST -> {
                    send(
                        EspHomeMessages.MSG_CONNECT_RESPONSE,
                        EspHomeMessages.encodeConnectResponse(invalidPassword = false)
                    )
                }

                EspHomeMessages.MSG_DISCONNECT_REQUEST -> {
                    send(EspHomeMessages.MSG_DISCONNECT_RESPONSE, ByteArray(0))
                    close()
                }

                EspHomeMessages.MSG_PING_REQUEST -> {
                    send(EspHomeMessages.MSG_PING_RESPONSE, ByteArray(0))
                }

                EspHomeMessages.MSG_DEVICE_INFO_REQUEST -> {
                    send(
                        EspHomeMessages.MSG_DEVICE_INFO_RESPONSE,
                        EspHomeMessages.encodeDeviceInfoResponse(
                            deviceName = deviceName,
                            macAddress = macAddress,
                            model = Build.MODEL ?: "Android",
                            webserverPort = webserverPort
                        )
                    )
                }

                EspHomeMessages.MSG_LIST_ENTITIES_REQUEST -> {
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_LIGHT_RESPONSE,
                        EspHomeMessages.encodeListEntitiesDisplayLight()
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SWITCH_RESPONSE,
                        EspHomeMessages.encodeListEntitiesScreenPowerSwitch()
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_BUTTON_RESPONSE,
                        EspHomeMessages.encodeListEntitiesButton(
                            objectId = "soft_power_on",
                            key = EspHomeMessages.KEY_SOFT_POWER_ON_BUTTON,
                            name = "Soft Power On",
                            uniqueId = "ha_mirror_soft_power_on",
                            icon = "mdi:power-on"
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_BUTTON_RESPONSE,
                        EspHomeMessages.encodeListEntitiesButton(
                            objectId = "soft_power_off",
                            key = EspHomeMessages.KEY_SOFT_POWER_OFF_BUTTON,
                            name = "Soft Power Off",
                            uniqueId = "ha_mirror_soft_power_off",
                            icon = "mdi:power-off"
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_BUTTON_RESPONSE,
                        EspHomeMessages.encodeListEntitiesButton(
                            objectId = "restart_app",
                            key = EspHomeMessages.KEY_RESTART_APP_BUTTON,
                            name = "Restart App",
                            uniqueId = "ha_mirror_restart_app",
                            icon = "mdi:restart"
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_BUTTON_RESPONSE,
                        EspHomeMessages.encodeListEntitiesButton(
                            objectId = "shutdown_device",
                            key = EspHomeMessages.KEY_SHUTDOWN_DEVICE_BUTTON,
                            name = "Shutdown Device",
                            uniqueId = "ha_mirror_shutdown_device",
                            icon = "mdi:power"
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_NUMBER_RESPONSE,
                        EspHomeMessages.encodeListEntitiesNumber(
                            objectId = "speaker_volume",
                            key = EspHomeMessages.KEY_SPEAKER_VOLUME_NUMBER,
                            name = "Speaker Volume",
                            uniqueId = "ha_mirror_speaker_volume",
                            icon = "mdi:volume-high",
                            minValue = 0f,
                            maxValue = 100f,
                            step = 5f,
                            unit = "%"
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SWITCH_RESPONSE,
                        EspHomeMessages.encodeListEntitiesClockSwitch()
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SWITCH_RESPONSE,
                        EspHomeMessages.encodeListEntitiesPixelShiftSwitch()
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SWITCH_RESPONSE,
                        EspHomeMessages.encodeListEntitiesTouchModeSwitch()
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SWITCH_RESPONSE,
                        EspHomeMessages.encodeListEntitiesMonochromeModeSwitch()
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SELECT_RESPONSE,
                        EspHomeMessages.encodeListEntitiesSelect(
                            objectId = "clock_position",
                            key = EspHomeMessages.KEY_CLOCK_POSITION_SELECT,
                            name = "Clock Position",
                            uniqueId = "ha_mirror_clock_position",
                            icon = "mdi:clock-outline",
                            options = listOf("TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT", "CENTER")
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SELECT_RESPONSE,
                        EspHomeMessages.encodeListEntitiesSelect(
                            objectId = "font_size",
                            key = EspHomeMessages.KEY_FONT_SIZE_SELECT,
                            name = "Font Size",
                            uniqueId = "ha_mirror_font_size",
                            icon = "mdi:format-size",
                            options = listOf("Klein", "Normal", "Groß")
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SELECT_RESPONSE,
                        EspHomeMessages.encodeListEntitiesSelect(
                            objectId = "message_position",
                            key = EspHomeMessages.KEY_MESSAGE_POSITION_SELECT,
                            name = "Message Position",
                            uniqueId = "ha_mirror_message_position",
                            icon = "mdi:message-text-outline",
                            options = listOf("TOP", "BOTTOM")
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SELECT_RESPONSE,
                        EspHomeMessages.encodeListEntitiesSelect(
                            objectId = "layout_profile",
                            key = EspHomeMessages.KEY_LAYOUT_PROFILE_SELECT,
                            name = "Layout Profile",
                            uniqueId = "ha_mirror_layout_profile",
                            icon = "mdi:view-dashboard-outline",
                            options = listOf("Alltag", "Morgen", "Nacht")
                        )
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SELECT_RESPONSE,
                        EspHomeMessages.encodeListEntitiesSelect(
                            objectId = "widget_theme",
                            key = EspHomeMessages.KEY_WIDGET_THEME_SELECT,
                            name = "Widget Theme",
                            uniqueId = "ha_mirror_widget_theme",
                            icon = "mdi:palette-outline",
                            options = listOf("Classic", "Material Expressive")
                        )
                    )
                    if (metricsProvider != null) {
                        send(
                            EspHomeMessages.MSG_LIST_ENTITIES_SENSOR_RESPONSE,
                            EspHomeMessages.encodeListEntitiesSensor(
                                objectId = "app_ram_mb",
                                key = EspHomeMessages.KEY_SENSOR_APP_RAM,
                                name = "App RAM",
                                uniqueId = "ha_mirror_app_ram",
                                icon = "mdi:memory",
                                unit = "MB",
                                accuracyDecimals = 1,
                                deviceClass = "data_size"
                            )
                        )
                        send(
                            EspHomeMessages.MSG_LIST_ENTITIES_SENSOR_RESPONSE,
                            EspHomeMessages.encodeListEntitiesSensor(
                                objectId = "system_free_ram_mb",
                                key = EspHomeMessages.KEY_SENSOR_FREE_RAM,
                                name = "System Available RAM",
                                uniqueId = "ha_mirror_free_ram",
                                icon = "mdi:chip",
                                unit = "MB",
                                accuracyDecimals = 0,
                                deviceClass = "data_size"
                            )
                        )
                        send(
                            EspHomeMessages.MSG_LIST_ENTITIES_SENSOR_RESPONSE,
                            EspHomeMessages.encodeListEntitiesSensor(
                                objectId = "wifi_rssi",
                                key = EspHomeMessages.KEY_SENSOR_WIFI_RSSI,
                                name = "WiFi Signal",
                                uniqueId = "ha_mirror_wifi_rssi",
                                icon = "mdi:wifi",
                                unit = "dBm",
                                accuracyDecimals = 0,
                                deviceClass = "signal_strength"
                            )
                        )
                        send(
                            EspHomeMessages.MSG_LIST_ENTITIES_SENSOR_RESPONSE,
                            EspHomeMessages.encodeListEntitiesSensor(
                                objectId = "battery_level",
                                key = EspHomeMessages.KEY_SENSOR_BATTERY,
                                name = "Battery",
                                uniqueId = "ha_mirror_battery",
                                icon = "mdi:battery",
                                unit = "%",
                                accuracyDecimals = 0,
                                deviceClass = "battery"
                            )
                        )
                    }
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SERVICES_RESPONSE,
                        EspHomeMessages.encodeListEntitiesShowMessageService()
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_SERVICES_RESPONSE,
                        EspHomeMessages.encodeListEntitiesPlayAudioService()
                    )
                    send(
                        EspHomeMessages.MSG_LIST_ENTITIES_UPDATE_RESPONSE,
                        EspHomeMessages.encodeListEntitiesAppUpdate()
                    )
                    send(EspHomeMessages.MSG_LIST_ENTITIES_DONE_RESPONSE, ByteArray(0))
                }

                EspHomeMessages.MSG_SUBSCRIBE_STATES_REQUEST -> {
                    subscribedStates = true
                    send(
                        EspHomeMessages.MSG_LIGHT_STATE_RESPONSE,
                        EspHomeMessages.encodeLightState(displayEnabled, brightness)
                    )
                    send(
                        EspHomeMessages.MSG_SWITCH_STATE_RESPONSE,
                        EspHomeMessages.encodeSwitchState(
                            EspHomeMessages.KEY_SCREEN_POWER_SWITCH,
                            screenPowerEnabled
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SWITCH_STATE_RESPONSE,
                        EspHomeMessages.encodeSwitchState(
                            EspHomeMessages.KEY_CLOCK_SWITCH,
                            clockVisible
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SWITCH_STATE_RESPONSE,
                        EspHomeMessages.encodeSwitchState(
                            EspHomeMessages.KEY_PIXEL_SHIFT_SWITCH,
                            pixelShiftEnabled
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SWITCH_STATE_RESPONSE,
                        EspHomeMessages.encodeSwitchState(
                            EspHomeMessages.KEY_TOUCH_MODE_SWITCH,
                            touchModeEnabled
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SWITCH_STATE_RESPONSE,
                        EspHomeMessages.encodeSwitchState(
                            EspHomeMessages.KEY_MONOCHROME_MODE_SWITCH,
                            monochromeModeEnabled
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SELECT_STATE_RESPONSE,
                        EspHomeMessages.encodeSelectState(
                            EspHomeMessages.KEY_CLOCK_POSITION_SELECT,
                            clockPosition
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SELECT_STATE_RESPONSE,
                        EspHomeMessages.encodeSelectState(
                            EspHomeMessages.KEY_FONT_SIZE_SELECT,
                            fontSizeOption
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SELECT_STATE_RESPONSE,
                        EspHomeMessages.encodeSelectState(
                            EspHomeMessages.KEY_MESSAGE_POSITION_SELECT,
                            messagePosition
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SELECT_STATE_RESPONSE,
                        EspHomeMessages.encodeSelectState(
                            EspHomeMessages.KEY_LAYOUT_PROFILE_SELECT,
                            layoutProfile
                        )
                    )
                    send(
                        EspHomeMessages.MSG_SELECT_STATE_RESPONSE,
                        EspHomeMessages.encodeSelectState(
                            EspHomeMessages.KEY_WIDGET_THEME_SELECT,
                            widgetTheme
                        )
                    )
                    send(
                        EspHomeMessages.MSG_NUMBER_STATE_RESPONSE,
                        EspHomeMessages.encodeNumberState(
                            EspHomeMessages.KEY_SPEAKER_VOLUME_NUMBER,
                            speakerVolumePercent
                        )
                    )
                    broadcastUpdateState()
                    broadcastSensors()
                }

                EspHomeMessages.MSG_LIGHT_COMMAND_REQUEST -> {
                    val cmd = EspHomeMessages.decodeLightCommand(frame.payload)
                    if (cmd.key == EspHomeMessages.KEY_DISPLAY_LIGHT) {
                        val newEnabled = if (cmd.hasState) cmd.state else displayEnabled
                        val newBrightness = if (cmd.hasBrightness) cmd.brightness.coerceIn(0.01f, 1f) else brightness
                        displayEnabled = newEnabled
                        brightness = newBrightness
                        mainHandler.post {
                            listener.onDisplayStateChanged(newEnabled, newBrightness)
                        }
                        broadcastStates()
                    }
                }

                EspHomeMessages.MSG_SWITCH_COMMAND_REQUEST -> {
                    val cmd = EspHomeMessages.decodeSwitchCommand(frame.payload)
                    when (cmd.key) {
                        EspHomeMessages.KEY_SCREEN_POWER_SWITCH -> {
                            screenPowerEnabled = cmd.state
                            mainHandler.post {
                                listener.onScreenPowerChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                        EspHomeMessages.KEY_CLOCK_SWITCH -> {
                            clockVisible = cmd.state
                            mainHandler.post {
                                listener.onClockVisibleChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                        EspHomeMessages.KEY_PIXEL_SHIFT_SWITCH -> {
                            pixelShiftEnabled = cmd.state
                            mainHandler.post {
                                listener.onPixelShiftChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                        EspHomeMessages.KEY_TOUCH_MODE_SWITCH -> {
                            touchModeEnabled = cmd.state
                            mainHandler.post {
                                listener.onTouchModeChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                        EspHomeMessages.KEY_MONOCHROME_MODE_SWITCH -> {
                            monochromeModeEnabled = cmd.state
                            mainHandler.post {
                                listener.onMonochromeModeChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                    }
                }

                EspHomeMessages.MSG_SELECT_COMMAND_REQUEST -> {
                    val cmd = EspHomeMessages.decodeSelectCommand(frame.payload)
                    when (cmd.key) {
                        EspHomeMessages.KEY_CLOCK_POSITION_SELECT -> {
                            clockPosition = cmd.state
                            mainHandler.post {
                                listener.onClockPositionChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                        EspHomeMessages.KEY_FONT_SIZE_SELECT -> {
                            fontSizeOption = cmd.state
                            val scale = optionToScale(cmd.state)
                            mainHandler.post {
                                listener.onFontScaleChanged(scale)
                            }
                            broadcastStates()
                        }
                        EspHomeMessages.KEY_MESSAGE_POSITION_SELECT -> {
                            messagePosition = cmd.state
                            mainHandler.post {
                                listener.onMessagePositionChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                        EspHomeMessages.KEY_LAYOUT_PROFILE_SELECT -> {
                            layoutProfile = cmd.state
                            mainHandler.post {
                                listener.onLayoutProfileChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                        EspHomeMessages.KEY_WIDGET_THEME_SELECT -> {
                            widgetTheme = cmd.state
                            mainHandler.post {
                                listener.onWidgetThemeChanged(cmd.state)
                            }
                            broadcastStates()
                        }
                    }
                }

                EspHomeMessages.MSG_NUMBER_COMMAND_REQUEST -> {
                    val cmd = EspHomeMessages.decodeNumberCommand(frame.payload)
                    if (cmd.key == EspHomeMessages.KEY_SPEAKER_VOLUME_NUMBER) {
                        val clamped = cmd.state.coerceIn(0f, 100f)
                        speakerVolumePercent = clamped
                        mainHandler.post {
                            listener.onSpeakerVolumeChanged(clamped)
                        }
                        broadcastStates()
                    }
                }

                EspHomeMessages.MSG_BUTTON_COMMAND_REQUEST -> {
                    val cmd = EspHomeMessages.decodeButtonCommand(frame.payload)
                    when (cmd.key) {
                        EspHomeMessages.KEY_SOFT_POWER_ON_BUTTON -> {
                            mainHandler.post {
                                listener.onSoftPowerOn()
                            }
                        }
                        EspHomeMessages.KEY_SOFT_POWER_OFF_BUTTON -> {
                            mainHandler.post {
                                listener.onSoftPowerOff()
                            }
                        }
                        EspHomeMessages.KEY_RESTART_APP_BUTTON -> {
                            mainHandler.post {
                                listener.onRestartApp()
                            }
                        }
                        EspHomeMessages.KEY_SHUTDOWN_DEVICE_BUTTON -> {
                            mainHandler.post {
                                listener.onShutdownDevice()
                            }
                        }
                    }
                }

                EspHomeMessages.MSG_UPDATE_COMMAND_REQUEST -> {
                    val cmd = EspHomeMessages.decodeUpdateCommand(frame.payload)
                    if (cmd.key == EspHomeMessages.KEY_APP_UPDATE) {
                        when (cmd.command) {
                            EspHomeMessages.UPDATE_COMMAND_CHECK -> mainHandler.post {
                                listener.onCheckForAppUpdate()
                            }
                            EspHomeMessages.UPDATE_COMMAND_UPDATE -> mainHandler.post {
                                listener.onInstallAppUpdate()
                            }
                        }
                    }
                }

                EspHomeMessages.MSG_EXECUTE_SERVICE_REQUEST -> {
                    val cmd = EspHomeMessages.decodeExecuteServiceRequest(frame.payload)
                    when (cmd.key) {
                        EspHomeMessages.KEY_SERVICE_SHOW_MESSAGE -> {
                            val text = cmd.stringArgs.getOrElse(0) { "" }
                            val icon = cmd.stringArgs.getOrElse(1) { "" }
                            val duration = cmd.stringArgs.getOrNull(2)?.trim()?.toIntOrNull()
                            val type = cmd.stringArgs.getOrElse(3) { "info" }
                            mainHandler.post {
                                listener.onShowMessage(text, icon, duration, type)
                            }
                        }
                        EspHomeMessages.KEY_SERVICE_PLAY_AUDIO -> {
                            val url = cmd.stringArgs.getOrElse(0) { "" }
                            val volume = cmd.stringArgs.getOrElse(1) { "" }
                            val text = cmd.stringArgs.getOrElse(2) { "" }
                            val duration = cmd.stringArgs.getOrNull(3)?.trim()?.toIntOrNull()
                            mainHandler.post {
                                listener.onPlayAudioUrl(url, volume, text, duration)
                            }
                        }
                    }
                }
            }
        }

        fun send(messageType: Int, payload: ByteArray) {
            val out = output ?: return
            synchronized(outLock) {
                try {
                    val session = noiseSession
                    if (session != null) {
                        session.writeEncryptedFrame(out, messageType, payload)
                    } else {
                        ProtoWire.writeFrame(out, messageType, payload)
                    }
                } catch (_: Exception) {
                    close()
                }
            }
        }

        fun close() {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val TAG = "EspHomeServer"
        private const val METRICS_INTERVAL_MS = 30_000L

        fun scaleToOption(scale: Float): String {
            return when {
                scale <= 0.9f -> "Klein"
                scale >= 1.1f -> "Groß"
                else -> "Normal"
            }
        }

        fun optionToScale(option: String): Float {
            return when (option.trim().lowercase()) {
                "klein" -> 0.82f
                "groß", "gross" -> 1.22f
                else -> 1.0f
            }
        }
    }
}
