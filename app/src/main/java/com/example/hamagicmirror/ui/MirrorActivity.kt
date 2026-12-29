package com.example.hamagicmirror.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.viewinterop.AndroidView
import com.example.hamagicmirror.ui.compose.SensorGraphCanvas
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import com.example.hamagicmirror.ui.compose.ImportantModalUiModel
import com.example.hamagicmirror.ui.compose.MirrorScreen
import com.example.hamagicmirror.ui.compose.MirrorUiState
import com.example.hamagicmirror.ui.compose.MirrorWidgetCallbacks
import com.example.hamagicmirror.ui.compose.MirrorZoneWidgets
import com.example.hamagicmirror.ui.compose.NotificationUiModel
import com.example.hamagicmirror.ui.theme.MirrorTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import com.example.hamagicmirror.R
import com.example.hamagicmirror.audio.AnnouncementPlayer
import com.example.hamagicmirror.audio.ChimePlayer
import com.example.hamagicmirror.config.MirrorPreferences
import com.example.hamagicmirror.esphome.DeviceMetricsProvider
import com.example.hamagicmirror.esphome.EspHomeNsdAdvertiser
import com.example.hamagicmirror.esphome.EspHomeServer
import com.example.hamagicmirror.ha.CalendarEvent
import com.example.hamagicmirror.ha.CalendarEventParser
import com.example.hamagicmirror.ha.HaCalendarClient
import com.example.hamagicmirror.ha.HaEntityState
import com.example.hamagicmirror.ha.HaHistoryClient
import com.example.hamagicmirror.ha.HaMessageParser
import com.example.hamagicmirror.ha.HaWebSocketClient
import com.example.hamagicmirror.ha.TimerEntry
import com.example.hamagicmirror.ha.TimerUtils
import com.example.hamagicmirror.ha.TodoItem
import com.example.hamagicmirror.ha.WeatherForecastDay
import com.example.hamagicmirror.ha.WeatherParser
import com.example.hamagicmirror.hardware.ScreenPowerController
import com.example.hamagicmirror.icons.MdiIconMapper
import com.example.hamagicmirror.model.MirrorItemState
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.model.WidgetDisplayMode
import com.example.hamagicmirror.model.WidgetTheme
import com.example.hamagicmirror.update.AppUpdater
import com.example.hamagicmirror.update.UpdateState
import com.example.hamagicmirror.web.MirrorWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class MirrorActivity :
    ComponentActivity(),
    HaWebSocketClient.Listener,
    HaCalendarClient.Listener,
    HaHistoryClient.Listener,
    EspHomeServer.Listener,
    MirrorWebServer.Listener {

    private lateinit var prefs: MirrorPreferences
    private val uiStateFlow = MutableStateFlow(MirrorUiState())
    private lateinit var cameraOverlayContainer: FrameLayout
    private val notificationTimers = HashMap<Long, Runnable>()

    private var iconMapper: MdiIconMapper? = null
    private var mdiTypeface: Typeface? = null

    private var haClient: HaWebSocketClient? = null
    private var haCalendarClient: HaCalendarClient? = null
    private var haHistoryClient: HaHistoryClient? = null
    private val announcementPlayer by lazy { AnnouncementPlayer(applicationContext) }
    private val appUpdater by lazy {
        AppUpdater(applicationContext) { state ->
            espHomeServer?.updateAppUpdateState(state)
        }
    }
    private var espHomeServer: EspHomeServer? = null
    private var nsdAdvertiser: EspHomeNsdAdvertiser? = null
    private var webServer: MirrorWebServer? = null
    private var haConnected: Boolean = false
    private var haStatusSummary: String = "Nicht konfiguriert"

    private var widgets: List<MirrorWidgetConfig> = emptyList()
    private val entityStates = HashMap<String, HaEntityState>()
    private val calendarEvents = HashMap<String, List<CalendarEvent>>()
    private val todoItems = HashMap<String, List<TodoItem>>()
    private val timerListItems = HashMap<String, List<TimerEntry>>()
    private val weatherForecasts = HashMap<String, List<WeatherForecastDay>>()
    private val historySeries = HashMap<String, MutableList<Float>>()
    private val espHomeMessages = HashMap<MirrorZone, MirrorItemState>()
    private var activeCameraStreamTarget: Pair<String, (String) -> Unit>? = null
    private var nextNotificationId = 1L
    private var isDisplayCurrentlyOn: Boolean? = null
    private var pendingSoftPowerRunnable: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pixelShiftStep = 0
    private val pixelShiftOffsets = arrayOf(
        0f to 0f, 3f to 0f, 3f to 3f, 0f to 3f, -3f to 3f,
        -3f to 0f, -3f to -3f, 0f to -3f, 3f to -3f
    )
    private val pixelShiftRunnable = object : Runnable {
        override fun run() {
            applyPixelShiftStep()
            mainHandler.postDelayed(this, PIXEL_SHIFT_INTERVAL_MS)
        }
    }
    private val todoPollRunnable = object : Runnable {
        override fun run() {
            if (haConnected) {
                widgets
                    .filter { it.displayMode.resolve(it.entityId) == WidgetDisplayMode.TODO_LIST }
                    .map { it.entityId }
                    .distinct()
                    .forEach { haClient?.requestTodoItems(it) }
            }
            mainHandler.postDelayed(this, TODO_POLL_INTERVAL_MS)
        }
    }
    private val watchdogRunnable = object : Runnable {
        override fun run() {
            runWatchdogCheck()
            mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
    }
    private val updateCheckRunnable = object : Runnable {
        override fun run() {
            appUpdater.checkForUpdateAsync()
            mainHandler.postDelayed(this, UPDATE_CHECK_INTERVAL_MS)
        }
    }
    private val coverCache = HashMap<String, Bitmap>()
    private val coverLoading = HashSet<String>()
    private val coverHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val lightTextTypeface by lazy { Typeface.create("sans-serif-light", Typeface.NORMAL) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = MirrorPreferences(this)
        cameraOverlayContainer = FrameLayout(this)

        uiStateFlow.update {
            it.copy(
                displayEnabled = prefs.displayEnabled,
                screenPowerEnabled = prefs.screenPowerEnabled,
                clockVisible = prefs.clockVisible,
                clockZone = prefs.clockZone,
                touchModeEnabled = prefs.touchModeEnabled,
                monochromeModeEnabled = prefs.monochromeModeEnabled,
                widgetTheme = prefs.widgetTheme,
                fontScale = prefs.fontScale,
                messagePosition = prefs.messagePosition,
                sampleItems = buildSampleItems(),
                haConfigured = prefs.isHaConfigured()
            )
        }

        val widgetCallbacks = MirrorWidgetCallbacks(
            onToggleEntity = { entityId -> haClient?.toggleEntity(entityId) },
            onTriggerAction = { entityId -> haClient?.triggerActionEntity(entityId) },
            onSetClimateTemp = { entityId, temp -> haClient?.setClimateTemperature(entityId, temp) },
            onShowCameraPopup = { entityId, title, duration ->
                showCameraPopup(entityId, title, duration)
            },
            onCompleteTodoItem = { entityId, itemId ->
                haClient?.completeTodoItem(entityId, itemId)
                mainHandler.postDelayed({ haClient?.requestTodoItems(entityId) }, 480L)
            },
            onMediaService = { entityId, service -> haClient?.callMediaService(entityId, service) },
            onRequestCover = { url -> fetchCoverAsync(url) },
            resolveMediaPictureUrl = { path -> resolveMediaPictureUrl(path) }
        )

        setContent {
            val state by uiStateFlow.collectAsState()
            MirrorTheme(
                monochromeMode = state.monochromeModeEnabled,
                widgetTheme = state.widgetTheme
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    MirrorScreen(
                        state = state,
                        onOpenSettings = {
                            startActivity(Intent(this@MirrorActivity, SettingsActivity::class.java))
                        },
                        onDismissNotification = { id -> dismissNotification(id) },
                        onDismissModal = { id -> dismissImportantModal(id) },
                        zoneContent = { zone, alignment ->
                            MirrorZoneWidgets(
                                zone = zone,
                                horizontalAlignment = alignment,
                                state = state,
                                callbacks = widgetCallbacks
                            )
                        }
                    )
                    AndroidView(
                        factory = {
                            (cameraOverlayContainer.parent as? ViewGroup)?.removeView(cameraOverlayContainer)
                            cameraOverlayContainer
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Load MDI font & codepoint table off the main thread for instant startup
        Thread {
            val tf = MdiIconMapper.getTypeface(applicationContext)
            val mapper = MdiIconMapper.getInstance(applicationContext)
            runOnUiThread {
                mdiTypeface = tf
                iconMapper = mapper
                uiStateFlow.update {
                    it.copy(
                        mdiFontFamily = FontFamily(tf),
                        iconMapper = mapper
                    )
                }
                renderAllZones()
            }
        }.apply {
            isDaemon = true
            start()
        }

        applyDisplayState(prefs.displayEnabled, prefs.brightness)
        applyScreenPowerState(prefs.screenPowerEnabled, prefs.brightness)
        applyClockVisibility(prefs.clockVisible)
        applyImmersiveMode()
    }

    override fun onStart() {
        super.onStart()
        startServices()
    }

    override fun onStop() {
        super.onStop()
        stopServices()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveMode()
        }
    }

    private fun startServices() {
        widgets = prefs.getWidgets()
        val deviceName = prefs.deviceName
        val port = prefs.esphomePort
        val mac = prefs.getOrCreateMacAddress()
        val encryptionKey = prefs.getOrCreateEncryptionKey()
        android.util.Log.i("EspHomeServer", "Encryption key: $encryptionKey")

        espHomeServer = EspHomeServer(
            deviceName = deviceName,
            macAddress = mac,
            port = port,
            encryptionKeyBase64 = encryptionKey,
            initialDisplayEnabled = prefs.displayEnabled,
            initialBrightness = prefs.brightness,
            initialClockVisible = prefs.clockVisible,
            initialScreenPowerEnabled = prefs.screenPowerEnabled,
            initialPixelShiftEnabled = prefs.pixelShiftEnabled,
            initialTouchModeEnabled = prefs.touchModeEnabled,
            initialMonochromeModeEnabled = prefs.monochromeModeEnabled,
            initialClockPosition = prefs.clockZone.name,
            initialFontScale = prefs.fontScale,
            initialMessagePosition = prefs.messagePosition,
            initialLayoutProfile = prefs.activeProfile,
            initialWidgetTheme = prefs.widgetTheme.displayName,
            initialSpeakerVolumePercent = getSpeakerVolumePercent(),
            webserverPort = MirrorWebServer.DEFAULT_PORT,
            metricsProvider = DeviceMetricsProvider(applicationContext),
            listener = this
        ).also { it.start() }

        nsdAdvertiser = EspHomeNsdAdvertiser(applicationContext).also {
            it.start(deviceName, port, mac)
        }

        webServer = MirrorWebServer(prefs, MirrorWebServer.DEFAULT_PORT, this).also {
            it.start()
        }

        applyNotificationBannerPosition()
        schedulePixelShift()
        espHomeServer?.updateAppUpdateState(appUpdater.state)
        mainHandler.removeCallbacks(updateCheckRunnable)
        mainHandler.postDelayed(updateCheckRunnable, UPDATE_INITIAL_DELAY_MS)
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
        mainHandler.removeCallbacks(todoPollRunnable)
        if (prefs.isHaConfigured() &&
            widgets.any { it.displayMode.resolve(it.entityId) == WidgetDisplayMode.TODO_LIST }
        ) {
            mainHandler.postDelayed(todoPollRunnable, TODO_POLL_INTERVAL_MS)
        }

        if (prefs.isHaConfigured()) {
            uiStateFlow.update { it.copy(showDemoPanel = false) }
            haStatusSummary = "Verbinde…"
            val subscribed = widgets
                .filter { it.displayMode.resolve(it.entityId) != WidgetDisplayMode.SPACER }
                .flatMap { TimerUtils.expandEntityIds(it.entityId) }
                .toSet()
            haClient = HaWebSocketClient(this).also {
                it.start(prefs.haUrl, prefs.haToken, subscribed)
            }
            val calendarWidgets = widgets
                .filter {
                    val m = it.displayMode.resolve(it.entityId)
                    m == WidgetDisplayMode.CALENDAR_LIST ||
                        (m == WidgetDisplayMode.COUNTDOWN && it.entityId.startsWith("calendar."))
                }
            val calendarIds = calendarWidgets.map { it.entityId }.distinct()
            val calendarDays = calendarWidgets.associate { w ->
                w.entityId to (w.options["daysAhead"]?.toLongOrNull() ?: 14L)
            }
            val calendarMax = calendarWidgets.associate { w ->
                w.entityId to (w.options["maxEvents"]?.toIntOrNull() ?: 10)
            }
            if (calendarIds.isNotEmpty()) {
                haCalendarClient = HaCalendarClient(this).also {
                    it.start(prefs.haUrl, prefs.haToken, calendarIds, calendarDays, calendarMax)
                }
            }
            val graphWidgets = widgets
                .filter { it.displayMode.resolve(it.entityId) == WidgetDisplayMode.GRAPH }
            val graphIds = graphWidgets.map { it.entityId }.distinct()
            val graphHours = graphWidgets.associate { w ->
                w.entityId to (w.options["graphHours"]?.toLongOrNull() ?: 24L)
            }
            if (graphIds.isNotEmpty()) {
                haHistoryClient = HaHistoryClient(this).also {
                    it.start(prefs.haUrl, prefs.haToken, graphIds, graphHours)
                }
            }
            updateStatusText(getString(R.string.ha_connecting))
        } else {
            uiStateFlow.update { it.copy(showDemoPanel = true) }
            haStatusSummary = "Nicht konfiguriert (Demo-Modus)"
            val ip = MirrorWebServer.getLocalIpAddress()
            val hint = if (ip != null) {
                "Demo-Modus • Long-Press oder http://$ip:${MirrorWebServer.DEFAULT_PORT}"
            } else {
                getString(R.string.demo_hint)
            }
            updateStatusText(hint)
        }

        renderAllZones()
    }

    private fun stopServices() {
        cancelPendingSoftPower()
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.removeCallbacks(updateCheckRunnable)
        mainHandler.removeCallbacks(pixelShiftRunnable)
        mainHandler.removeCallbacks(todoPollRunnable)
        for (runnable in notificationTimers.values) {
            mainHandler.removeCallbacks(runnable)
        }
        notificationTimers.clear()
        uiStateFlow.update {
            it.copy(notifications = emptyList(), importantModals = emptyList())
        }
        cameraOverlayContainer.removeAllViews()
        announcementPlayer.stop()
        webServer?.stop()
        webServer = null
        haHistoryClient?.stop()
        haHistoryClient = null
        haCalendarClient?.stop()
        haCalendarClient = null
        haClient?.stop()
        haClient = null
        nsdAdvertiser?.stop()
        nsdAdvertiser = null
        espHomeServer?.stop()
        espHomeServer = null
    }

    override fun onConnectionStateChanged(connected: Boolean, statusText: String?) {
        haConnected = connected
        haStatusSummary = if (connected) "Verbunden" else (statusText ?: "Getrennt")
        updateStatusText(statusText)
        if (connected) {
            widgets
                .filter { it.displayMode.resolve(it.entityId) == WidgetDisplayMode.TODO_LIST }
                .map { it.entityId }
                .distinct()
                .forEach { haClient?.requestTodoItems(it) }
            widgets
                .filter { it.displayMode.resolve(it.entityId) == WidgetDisplayMode.WEATHER }
                .map { it.entityId }
                .distinct()
                .forEach { haClient?.requestWeatherForecast(it) }
            widgets
                .flatMap { TimerUtils.expandEntityIds(it.entityId) }
                .filter { it.startsWith("timer_list.") && !it.equals("timer_list.*", ignoreCase = true) }
                .distinct()
                .forEach { haClient?.requestTimerList(it) }
        }
    }

    override fun onConfigUpdated() {
        stopServices()
        entityStates.clear()
        calendarEvents.clear()
        todoItems.clear()
        timerListItems.clear()
        weatherForecasts.clear()
        historySeries.clear()
        startServices()
    }

    override fun onDisplayControlUpdated(
        displayEnabled: Boolean,
        brightness: Float,
        clockVisible: Boolean,
        clockZone: MirrorZone
    ) {
        cancelPendingSoftPower()
        applyDisplayState(displayEnabled, brightness)
        applyScreenPowerState(prefs.screenPowerEnabled, brightness)
        applyClockVisibility(clockVisible)
        applyNotificationBannerPosition()
        schedulePixelShift()
        espHomeServer?.updateAppUpdateState(appUpdater.state)
        mainHandler.removeCallbacks(updateCheckRunnable)
        mainHandler.postDelayed(updateCheckRunnable, UPDATE_INITIAL_DELAY_MS)
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
        mainHandler.removeCallbacks(todoPollRunnable)
        if (prefs.isHaConfigured() &&
            widgets.any { it.displayMode.resolve(it.entityId) == WidgetDisplayMode.TODO_LIST }
        ) {
            mainHandler.postDelayed(todoPollRunnable, TODO_POLL_INTERVAL_MS)
        }
        renderAllZones()
        espHomeServer?.updateAndBroadcast(
            newDisplayEnabled = displayEnabled,
            newBrightness = brightness,
            newClockVisible = clockVisible,
            newScreenPowerEnabled = prefs.screenPowerEnabled,
            newPixelShiftEnabled = prefs.pixelShiftEnabled,
            newTouchModeEnabled = prefs.touchModeEnabled,
            newMonochromeModeEnabled = prefs.monochromeModeEnabled,
            newClockPosition = clockZone.name,
            newFontScale = prefs.fontScale,
            newMessagePosition = prefs.messagePosition,
            newLayoutProfile = prefs.activeProfile,
            newWidgetTheme = prefs.widgetTheme.displayName
        )
    }

    override fun getHaConnectionStatus(): String = haStatusSummary

    override fun onPlayAudio(audioBytes: ByteArray) {
        announcementPlayer.playBytes(audioBytes)
    }

    override fun onPlayAudioUrl(
        url: String,
        volume: String,
        text: String,
        durationSeconds: Int?
    ) {
        val parsedVol = AnnouncementPlayer.parseVolume(volume)
        if (url.isNotBlank()) {
            announcementPlayer.playUrl(
                rawUrl = url,
                haBaseUrl = prefs.haUrl,
                haToken = prefs.haToken,
                volume = parsedVol
            )
        }
        if (text.isNotBlank()) {
            showBannerNotification(
                text = text,
                icon = "mdi:bullhorn-outline",
                durationSeconds = durationSeconds ?: 10,
                isWarning = false
            )
        }
    }

    override fun onEntityStatesUpdated(states: List<HaEntityState>) {
        var calendarChanged = false
        for (state in states) {
            val prev = entityStates[state.entityId]
            entityStates[state.entityId] = state
            if (state.entityId.startsWith("calendar.")) {
                calendarChanged = true
            }
            if (state.entityId.startsWith("todo.")) {
                haClient?.requestTodoItems(state.entityId)
            }
            if (state.entityId.startsWith("timer_list.")) {
                haClient?.requestTimerList(state.entityId)
            }
            if (state.entityId.startsWith("weather.")) {
                haClient?.requestWeatherForecast(state.entityId)
            }
            if (state.entityId.startsWith("camera.") && prev != null && prev.state != state.state) {
                val camWidget = widgets.firstOrNull {
                    it.entityId == state.entityId &&
                        it.displayMode.resolve(it.entityId) == WidgetDisplayMode.CAMERA_POPUP
                }
                if (camWidget?.options?.get("autoOpenOnChange") != "false") {
                    val dur = camWidget?.options?.get("popupDuration")?.toIntOrNull() ?: 20
                    showCameraPopup(state.entityId, state.friendlyName.ifBlank { state.entityId }, dur)
                }
            }
            val numeric = state.state.toFloatOrNull()
            if (numeric != null && numeric.isFinite()) {
                val series = historySeries[state.entityId]
                if (series != null) {
                    series.add(numeric)
                    if (series.size > 120) series.removeAt(0)
                }
            }
        }
        if (calendarChanged) {
            haCalendarClient?.refreshNow()
        }
        renderAllZones()
    }

    override fun onCalendarEventsUpdated(entityId: String, events: List<CalendarEvent>) {
        calendarEvents[entityId] = events
        renderAllZones()
    }

    override fun onHistoryUpdated(entityId: String, points: List<Float>) {
        historySeries[entityId] = points.toMutableList()
        renderAllZones()
    }

    override fun onTodoItemsUpdated(itemsByEntity: Map<String, List<TodoItem>>) {
        for ((entityId, items) in itemsByEntity) {
            todoItems[entityId] = items
        }
        renderAllZones()
    }

    override fun onTimerListUpdated(timersByEntity: Map<String, List<TimerEntry>>) {
        for ((entityId, timers) in timersByEntity) {
            timerListItems[entityId] = timers
        }
        renderAllZones()
    }

    override fun onWeatherForecastsUpdated(forecastsByEntity: Map<String, List<WeatherForecastDay>>) {
        for ((entityId, days) in forecastsByEntity) {
            weatherForecasts[entityId] = days
        }
        renderAllZones()
    }

    override fun onCameraStreamReady(entityId: String, streamUrl: String) {
        val target = activeCameraStreamTarget ?: return
        if (target.first == entityId) {
            target.second(streamUrl)
        }
    }

    override fun onDisplayStateChanged(enabled: Boolean, brightness: Float) {
        cancelPendingSoftPower()
        prefs.displayEnabled = enabled
        prefs.brightness = brightness
        applyDisplayState(enabled, brightness)
        if (prefs.screenPowerEnabled) {
            ScreenPowerController.setScreenPower(true, brightness)
        }
        schedulePixelShift()
    }

    override fun onScreenPowerChanged(enabled: Boolean) {
        cancelPendingSoftPower()
        prefs.screenPowerEnabled = enabled
        applyScreenPowerState(enabled, prefs.brightness)
        schedulePixelShift()
    }

    override fun onSoftPowerOn() {
        cancelPendingSoftPower()
        if (!prefs.screenPowerEnabled) {
            isDisplayCurrentlyOn = false
            prefs.displayEnabled = false
            prefs.screenPowerEnabled = true
            uiStateFlow.update { it.copy(displayEnabled = false, screenPowerEnabled = true) }
            applyScreenPowerState(true, prefs.brightness)
            broadcastCurrentDisplayStates()

            val runnable = Runnable {
                pendingSoftPowerRunnable = null
                prefs.displayEnabled = true
                applyDisplayState(true, prefs.brightness)
                schedulePixelShift()
                broadcastCurrentDisplayStates()
            }
            pendingSoftPowerRunnable = runnable
            mainHandler.postDelayed(runnable, SOFT_POWER_ON_DELAY_MS)
        } else {
            prefs.displayEnabled = true
            applyDisplayState(true, prefs.brightness)
            schedulePixelShift()
            broadcastCurrentDisplayStates()
        }
    }

    override fun onSoftPowerOff() {
        cancelPendingSoftPower()
        val uiVisible = prefs.displayEnabled || isDisplayCurrentlyOn == true
        if (uiVisible) {
            prefs.displayEnabled = false
            applyDisplayState(false, prefs.brightness)
            schedulePixelShift()
            broadcastCurrentDisplayStates()

            val runnable = Runnable {
                pendingSoftPowerRunnable = null
                prefs.screenPowerEnabled = false
                applyScreenPowerState(false, prefs.brightness)
                schedulePixelShift()
                broadcastCurrentDisplayStates()
            }
            pendingSoftPowerRunnable = runnable
            mainHandler.postDelayed(runnable, SOFT_POWER_OFF_DELAY_MS)
        } else {
            prefs.screenPowerEnabled = false
            applyScreenPowerState(false, prefs.brightness)
            schedulePixelShift()
            broadcastCurrentDisplayStates()
        }
    }

    override fun onRestartApp() {
        android.util.Log.i("MirrorActivity", "Restarting app via ESPHome button")
        val launchIntent = Intent(this, MirrorActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(launchIntent)
        mainHandler.postDelayed({
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 300L)
    }

    override fun onShutdownDevice() {
        android.util.Log.i("MirrorActivity", "Shutting down device via ESPHome button")
        Thread({
            try {
                val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "svc power shutdown || reboot -p"))
                process.waitFor()
            } catch (e: Exception) {
                android.util.Log.w("MirrorActivity", "Device shutdown failed", e)
            }
        }, "device-shutdown").apply {
            isDaemon = true
            start()
        }
    }

    private fun runWatchdogCheck() {
        if (espHomeServer?.isHealthy() == false) {
            android.util.Log.w("Watchdog", "EspHomeServer unhealthy — restarting")
            val deviceName = prefs.deviceName
            val port = prefs.esphomePort
            val mac = prefs.getOrCreateMacAddress()
            val encryptionKey = prefs.getOrCreateEncryptionKey()
            nsdAdvertiser?.stop()
            espHomeServer?.stop()
            espHomeServer = EspHomeServer(
                deviceName = deviceName,
                macAddress = mac,
                port = port,
                encryptionKeyBase64 = encryptionKey,
                initialDisplayEnabled = prefs.displayEnabled,
                initialBrightness = prefs.brightness,
                initialClockVisible = prefs.clockVisible,
                initialScreenPowerEnabled = prefs.screenPowerEnabled,
                initialPixelShiftEnabled = prefs.pixelShiftEnabled,
                initialTouchModeEnabled = prefs.touchModeEnabled,
                initialMonochromeModeEnabled = prefs.monochromeModeEnabled,
                initialClockPosition = prefs.clockZone.name,
                initialFontScale = prefs.fontScale,
                initialMessagePosition = prefs.messagePosition,
                initialLayoutProfile = prefs.activeProfile,
                initialSpeakerVolumePercent = getSpeakerVolumePercent(),
                webserverPort = MirrorWebServer.DEFAULT_PORT,
                metricsProvider = DeviceMetricsProvider(applicationContext),
                listener = this
            ).also { it.start() }
            nsdAdvertiser = EspHomeNsdAdvertiser(applicationContext).also {
                it.start(deviceName, port, mac)
            }
        }
        if (prefs.isHaConfigured() && haClient?.isHealthy() == false) {
            android.util.Log.w("Watchdog", "HaWebSocketClient unhealthy — restarting")
            val subscribed = widgets
                .filter { it.displayMode.resolve(it.entityId) != WidgetDisplayMode.SPACER }
                .flatMap { TimerUtils.expandEntityIds(it.entityId) }
                .toSet()
            haClient?.stop()
            haClient = HaWebSocketClient(this).also {
                it.start(prefs.haUrl, prefs.haToken, subscribed)
            }
        }
    }

    private fun cancelPendingSoftPower() {
        pendingSoftPowerRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSoftPowerRunnable = null
    }

    private fun broadcastCurrentDisplayStates() {
        espHomeServer?.updateAndBroadcast(
            newDisplayEnabled = prefs.displayEnabled,
            newBrightness = prefs.brightness,
            newClockVisible = prefs.clockVisible,
            newScreenPowerEnabled = prefs.screenPowerEnabled,
            newPixelShiftEnabled = prefs.pixelShiftEnabled,
            newTouchModeEnabled = prefs.touchModeEnabled,
            newClockPosition = prefs.clockZone.name,
            newFontScale = prefs.fontScale,
            newMessagePosition = prefs.messagePosition,
            newLayoutProfile = prefs.activeProfile,
            newWidgetTheme = prefs.widgetTheme.displayName
        )
    }

    override fun onClockVisibleChanged(visible: Boolean) {
        prefs.clockVisible = visible
        applyClockVisibility(visible)
    }

    override fun onPixelShiftChanged(enabled: Boolean) {
        prefs.pixelShiftEnabled = enabled
        schedulePixelShift()
    }

    override fun onTouchModeChanged(enabled: Boolean) {
        prefs.touchModeEnabled = enabled
        renderAllZones()
    }

    override fun onMonochromeModeChanged(enabled: Boolean) {
        prefs.monochromeModeEnabled = enabled
        renderAllZones()
    }

    override fun onWidgetThemeChanged(themeName: String) {
        prefs.widgetTheme = WidgetTheme.fromString(themeName)
        renderAllZones()
    }

    override fun onCheckForAppUpdate() {
        appUpdater.checkForUpdateAsync()
    }

    override fun onInstallAppUpdate() {
        appUpdater.installLatestAsync()
    }

    override fun getAppUpdateState(): UpdateState = appUpdater.state

    override fun onClockPositionChanged(zoneName: String) {
        prefs.clockZone = MirrorZone.fromString(zoneName)
        renderAllZones()
    }

    override fun onFontScaleChanged(scale: Float) {
        prefs.fontScale = scale
        renderAllZones()
    }

    override fun onMessagePositionChanged(position: String) {
        prefs.messagePosition = position
        applyNotificationBannerPosition()
    }

    override fun onLayoutProfileChanged(profile: String) {
        val normalized = MirrorPreferences.normalizeProfileName(profile)
        if (prefs.activeProfile == normalized) return
        prefs.activeProfile = normalized
        onConfigUpdated()
    }

    override fun onSpeakerVolumeChanged(percent: Float) {
        setSpeakerVolumePercent(percent)
    }

    private fun getSpeakerVolumePercent(): Float {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 50f
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        return Math.round(cur * 100f / max).toFloat()
    }

    private fun setSpeakerVolumePercent(percent: Float) {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = Math.round(percent.coerceIn(0f, 100f) * max / 100f).coerceIn(0, max)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    }

    override fun onShowMessage(
        text: String,
        icon: String,
        durationSeconds: Int?,
        type: String
    ) {
        if (text.isBlank() && icon.isBlank()) {
            for (runnable in notificationTimers.values) {
                mainHandler.removeCallbacks(runnable)
            }
            notificationTimers.clear()
            uiStateFlow.update {
                it.copy(notifications = emptyList(), importantModals = emptyList())
            }
            cameraOverlayContainer.removeAllViews()
            return
        }

        val normalizedType = type.trim().lowercase()
        when (normalizedType) {
            "important", "wichtig" -> showImportantModal(text, icon)
            "warning", "warnung" -> showBannerNotification(text, icon, durationSeconds, isWarning = true)
            else -> showBannerNotification(text, icon, durationSeconds, isWarning = false)
        }
    }

    private fun showBannerNotification(
        text: String,
        icon: String,
        durationSeconds: Int?,
        isWarning: Boolean
    ) {
        applyNotificationBannerPosition()
        val isBottom = prefs.messagePosition == "BOTTOM"
        val notifId = nextNotificationId++
        val requiresTap = durationSeconds == null || durationSeconds <= 0
        val model = NotificationUiModel(
            id = notifId,
            text = text,
            icon = icon,
            isWarning = isWarning,
            requiresTap = requiresTap
        )
        uiStateFlow.update { state ->
            val updated = if (isBottom) state.notifications + model else listOf(model) + state.notifications
            state.copy(notifications = updated, messagePosition = prefs.messagePosition)
        }
        if (!requiresTap) {
            val r = Runnable { dismissNotification(notifId) }
            notificationTimers[notifId] = r
            mainHandler.postDelayed(r, durationSeconds * 1000L)
        }
    }

    private fun showImportantModal(text: String, icon: String) {
        ChimePlayer.playImportantChime()
        val modalId = nextNotificationId++
        val model = ImportantModalUiModel(id = modalId, text = text, icon = icon)
        uiStateFlow.update { state ->
            state.copy(importantModals = state.importantModals + model)
        }
    }

    private fun dismissImportantModal(modalId: Long) {
        uiStateFlow.update { state ->
            state.copy(importantModals = state.importantModals.filterNot { it.id == modalId })
        }
    }

    private fun dismissNotification(notifId: Long) {
        notificationTimers.remove(notifId)?.let { mainHandler.removeCallbacks(it) }
        uiStateFlow.update { state ->
            state.copy(notifications = state.notifications.filterNot { it.id == notifId })
        }
    }

    private fun applyNotificationBannerPosition() {
        uiStateFlow.update { it.copy(messagePosition = prefs.messagePosition) }
    }

    private fun schedulePixelShift() {
        mainHandler.removeCallbacks(pixelShiftRunnable)
        if (prefs.pixelShiftEnabled && prefs.displayEnabled && prefs.screenPowerEnabled) {
            mainHandler.postDelayed(pixelShiftRunnable, PIXEL_SHIFT_INTERVAL_MS)
        } else {
            uiStateFlow.update { it.copy(pixelShiftOffsetDp = 0f to 0f) }
        }
    }

    private fun applyPixelShiftStep() {
        if (!prefs.pixelShiftEnabled || !prefs.displayEnabled || !prefs.screenPowerEnabled) {
            uiStateFlow.update { it.copy(pixelShiftOffsetDp = 0f to 0f) }
            return
        }
        pixelShiftStep = (pixelShiftStep + 1) % pixelShiftOffsets.size
        uiStateFlow.update { it.copy(pixelShiftOffsetDp = pixelShiftOffsets[pixelShiftStep]) }
    }

    private fun applyScreenPowerState(enabled: Boolean, brightness: Float) {
        val lp = window.attributes
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            lp.screenBrightness = brightness.coerceIn(0.01f, 1.0f)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            lp.screenBrightness = 0.01f
        }
        window.attributes = lp
        uiStateFlow.update { it.copy(screenPowerEnabled = enabled) }
        ScreenPowerController.setScreenPower(enabled, brightness)
    }

    private fun applyDisplayState(enabled: Boolean, brightness: Float) {
        if (prefs.screenPowerEnabled) {
            val lp = window.attributes
            lp.screenBrightness = brightness.coerceIn(0.01f, 1.0f)
            window.attributes = lp
        }
        isDisplayCurrentlyOn = enabled
        uiStateFlow.update { it.copy(displayEnabled = enabled) }
    }

    private fun applyClockVisibility(visible: Boolean) {
        uiStateFlow.update { it.copy(clockVisible = visible) }
    }

    private fun updateStatusText(text: String?) {
        uiStateFlow.update { it.copy(statusText = text?.takeIf { s -> s.isNotBlank() }) }
    }

    private fun renderAllZones() {
        uiStateFlow.update {
            it.copy(
                clockZone = prefs.clockZone,
                clockVisible = prefs.clockVisible,
                touchModeEnabled = prefs.touchModeEnabled,
                monochromeModeEnabled = prefs.monochromeModeEnabled,
                widgetTheme = prefs.widgetTheme,
                fontScale = prefs.fontScale,
                messagePosition = prefs.messagePosition,
                haConfigured = prefs.isHaConfigured(),
                widgets = widgets.toList(),
                entityStates = HashMap(entityStates),
                calendarEvents = HashMap(calendarEvents),
                todoItems = HashMap(todoItems),
                timerListItems = HashMap(timerListItems),
                weatherForecasts = HashMap(weatherForecasts),
                historySeries = historySeries.mapValues { entry -> entry.value.toList() },
                coverBitmaps = HashMap(coverCache),
                espHomeMessages = HashMap(espHomeMessages),
                zoneContentVersion = it.zoneContentVersion + 1
            )
        }
    }

    private fun showCameraPopup(entityId: String, title: String, durationSeconds: Int = 20) {
        val rawHaUrl = prefs.haUrl
        val token = prefs.haToken
        if (rawHaUrl.isBlank() || token.isBlank()) return

        val wsUrl = HaMessageParser.normalizeWebSocketUrl(rawHaUrl)
        val httpBase = wsUrl
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)
            .removeSuffix("/api/websocket")

        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#141414"))
            setStroke(dp(1), Color.parseColor("#333333"))
            cornerRadius = dpFloat(10f)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = bg
            setPadding(dp(14), dp(12), dp(14), dp(14))
            isClickable = true
            isFocusable = true
        }
        val header = TextView(this).apply {
            typeface = lightTextTypeface
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(17f))
            setPadding(0, 0, 0, dp(8))
        }
        card.addView(header)

        val statusView = TextView(this).apply {
            typeface = lightTextTypeface
            text = "Lade Kamera-Stream…"
            setTextColor(Color.parseColor("#AAAAAA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(15f))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        card.addView(statusView)

        var loadedBmp: Bitmap? = null
        var videoView: VideoView? = null
        var webView: WebView? = null
        val closeTask = Runnable {
            activeCameraStreamTarget = null
            videoView?.stopPlayback()
            webView?.apply {
                loadUrl("about:blank")
                destroy()
            }
            webView = null
            cameraOverlayContainer.removeView(card)
            loadedBmp?.recycle()
            loadedBmp = null
        }
        card.setOnClickListener {
            mainHandler.removeCallbacks(closeTask)
            closeTask.run()
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        cameraOverlayContainer.addView(card, lp)
        if (durationSeconds > 0) {
            mainHandler.postDelayed(closeTask, durationSeconds * 1000L)
        }

        // 1) Try WebRTC live view via on-demand WebView (supports Google Nest & modern HA cameras)
        val wv = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(440), dp(260))
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.domStorageEnabled = true
        }
        webView = wv
        card.removeView(statusView)
        card.addView(wv)
        val webrtcHtml = buildWebRtcCameraHtml(wsUrl, token, entityId)
        wv.loadDataWithBaseURL(httpBase, webrtcHtml, "text/html", "UTF-8", null)
    }

    private fun buildWebRtcCameraHtml(wsUrl: String, token: String, entityId: String): String {
        val safeWs = wsUrl.replace("\\", "\\\\").replace("'", "\\'")
        val safeToken = token.replace("\\", "\\\\").replace("'", "\\'")
        val safeEntity = entityId.replace("\\", "\\\\").replace("'", "\\'")
        return """
<!DOCTYPE html>
<html>
<head><meta charset="utf-8">
<style>
  html,body { margin:0; padding:0; width:100%; height:100%; background:#000; overflow:hidden; display:flex; align-items:center; justify-content:center; }
  video { width:100%; height:100%; object-fit:contain; background:#000; }
  #msg { position:absolute; color:#aaa; font-family:sans-serif; font-size:14px; text-align:center; padding:12px; }
</style>
</head>
<body>
<div id="msg">Verbinde Kamera-Stream…</div>
<video id="v" autoplay muted playsinline poster="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"></video>
<script>
(async function() {
  const msg = document.getElementById('msg');
  const video = document.getElementById('v');
  const ws = new WebSocket('$safeWs');
  let id = 1;
  let sessionId = null;
  let pc = null;
  const pendingCandidates = [];

  ws.onmessage = async (ev) => {
    const data = JSON.parse(ev.data);
    if (data.type === 'auth_required') {
      ws.send(JSON.stringify({ type: 'auth', access_token: '$safeToken' }));
    } else if (data.type === 'auth_ok') {
      pc = new RTCPeerConnection({ iceServers: [{ urls: 'stun:stun.l.google.com:19302' }] });
      pc.ontrack = (e) => {
        if (e.streams && e.streams[0]) {
          video.srcObject = e.streams[0];
          msg.style.display = 'none';
        }
      };
      pc.onicecandidate = (e) => {
        if (!e.candidate) return;
        const cand = e.candidate.toJSON ? e.candidate.toJSON() : {
          candidate: e.candidate.candidate,
          sdpMid: e.candidate.sdpMid,
          sdpMLineIndex: e.candidate.sdpMLineIndex
        };
        if (sessionId) {
          ws.send(JSON.stringify({
            id: id++, type: 'camera/webrtc/candidate',
            entity_id: '$safeEntity', session_id: sessionId, candidate: cand
          }));
        } else {
          pendingCandidates.push(cand);
        }
      };
      if (pc.addTransceiver) {
        pc.addTransceiver('audio', { direction: 'recvonly' });
        pc.addTransceiver('video', { direction: 'recvonly' });
      }
      pc.createDataChannel('data');
      const offer = await pc.createOffer({ offerToReceiveAudio: true, offerToReceiveVideo: true });
      await pc.setLocalDescription(offer);
      ws.send(JSON.stringify({
        id: id++, type: 'camera/webrtc/offer',
        entity_id: '$safeEntity', offer: offer.sdp
      }));
    } else if (data.type === 'result') {
      if (!data.success) {
        msg.textContent = 'Stream nicht verfügbar, lade Snapshot…';
        video.style.display = 'none';
        const img = document.createElement('img');
        img.src = '/api/camera_proxy/$safeEntity?t=' + Date.now();
        img.style.cssText = 'width:100%;height:100%;object-fit:contain;';
        img.onload = () => { msg.style.display = 'none'; };
        document.body.appendChild(img);
        return;
      }
      if (data.result && data.result.id) {
        sessionId = data.result.id;
        while (pendingCandidates.length) {
          const c = pendingCandidates.shift();
          ws.send(JSON.stringify({
            id: id++, type: 'camera/webrtc/candidate',
            entity_id: '$safeEntity', session_id: sessionId, candidate: c
          }));
        }
      }
    } else if (data.type === 'event' && data.event) {
      if (data.event.type === 'answer' && pc) {
        await pc.setRemoteDescription({ type: 'answer', sdp: data.event.answer });
      } else if (data.event.type === 'candidate' && pc && data.event.candidate) {
        await pc.addIceCandidate(data.event.candidate);
      } else if (data.event.type === 'session' && data.event.session_id) {
        sessionId = data.event.session_id;
      } else if (data.event.type === 'error') {
        msg.textContent = data.event.message || 'Kamera-Fehler';
      }
    }
  };
  ws.onerror = () => { msg.textContent = 'WebSocket-Fehler'; };
})();
</script>
</body>
</html>
        """.trimIndent()
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxW: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        var sample = 1
        while (opts.outWidth / sample > maxW * 2) {
            sample *= 2
        }
        return BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    private fun readFirstJpegFromMjpeg(input: java.io.InputStream?): ByteArray? {
        if (input == null) return null
        val out = java.io.ByteArrayOutputStream(65_536)
        var prev = -1
        var started = false
        var count = 0
        while (count < 2_000_000) {
            val b = input.read()
            if (b == -1) break
            count++
            if (!started) {
                if (prev == 0xFF && b == 0xD8) {
                    started = true
                    out.write(0xFF)
                    out.write(0xD8)
                }
            } else {
                out.write(b)
                if (prev == 0xFF && b == 0xD9) {
                    return out.toByteArray()
                }
            }
            prev = b
        }
        return null
    }

    private fun resolveMediaPictureUrl(entityPicture: String): String {
        if (entityPicture.isBlank()) return ""
        if (entityPicture.startsWith("http://", ignoreCase = true) ||
            entityPicture.startsWith("https://", ignoreCase = true)
        ) {
            return entityPicture
        }
        val rawHaUrl = prefs.haUrl
        if (rawHaUrl.isBlank()) return ""
        val wsUrl = HaMessageParser.normalizeWebSocketUrl(rawHaUrl)
        val httpBase = wsUrl
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)
            .removeSuffix("/api/websocket")
        return if (entityPicture.startsWith("/")) "$httpBase$entityPicture" else "$httpBase/$entityPicture"
    }

    private fun fetchCoverAsync(url: String) {
        if (!coverLoading.add(url)) return
        Thread({
            try {
                val reqBuilder = Request.Builder().url(url)
                if (url.contains("/api/")) {
                    val token = prefs.haToken
                    if (token.isNotBlank()) {
                        reqBuilder.header("Authorization", "Bearer $token")
                    }
                }
                coverHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val bytes = resp.body?.bytes() ?: return@use
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    val targetPx = dp(96).coerceAtLeast(96)
                    var sample = 1
                    while (opts.outWidth / sample > targetPx * 2 && opts.outHeight / sample > targetPx * 2) {
                        sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return@use
                    val scaled = Bitmap.createScaledBitmap(bmp, targetPx, targetPx, true)
                    if (scaled !== bmp) bmp.recycle()
                    runOnUiThread {
                        if (coverCache.size >= 4) coverCache.clear()
                        coverCache[url] = scaled
                        coverLoading.remove(url)
                        renderAllZones()
                    }
                    return@Thread
                }
            } catch (_: Exception) {
            }
            runOnUiThread { coverLoading.remove(url) }
        }, "media-cover-load").apply {
            isDaemon = true
            start()
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun dpFloat(value: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics
        )
    }

    private fun spScaled(baseSp: Float): Float = baseSp * prefs.fontScale

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        }
    }

    private fun buildSampleItems(): List<MirrorItemState> {
        val base = listOf(
            MirrorItemState("Wohnzimmer: 22.1 °C", "mdi:sofa"),
            MirrorItemState("Küche: 21.5 °C", "mdi:silverware-fork-knife"),
            MirrorItemState("Schlafzimmer: 18.8 °C", "mdi:bed"),
            MirrorItemState("Badezimmer: 23.0 °C • 58 %", "mdi:shower"),
            MirrorItemState("Flur: Licht aus", "mdi:lightbulb-outline"),
            MirrorItemState("Haustür: Geschlossen", "mdi:door-closed"),
            MirrorItemState("Balkontür: Geschlossen", "mdi:window-closed-variant"),
            MirrorItemState("PV-Anlage: 1.840 W", "mdi:solar-power"),
            MirrorItemState("Netzbezug: 120 W", "mdi:transmission-tower"),
            MirrorItemState("Batterie: 84 %", "mdi:battery-80"),
            MirrorItemState("Waschmaschine: Fertig", "mdi:washing-machine"),
            MirrorItemState("Keller: 15.2 °C • 62 %", "mdi:home-floor-b"),
            MirrorItemState("Briefkasten: Leer", "mdi:mailbox-outline"),
            MirrorItemState("CO₂ Wohnzimmer: 540 ppm", "mdi:molecule-co2"),
            MirrorItemState("WLAN: Verbunden (5 GHz)", "mdi:wifi"),
            MirrorItemState("Nächster Termin: 09:30 Uhr", "mdi:calendar-clock")
        )
        return (1..3).flatMap { round ->
            base.mapIndexed { idx, item ->
                if (round == 1) item else item.copy(text = "${item.text} (#${(round - 1) * base.size + idx + 1})")
            }
        }
    }

    companion object {
        private const val PIXEL_SHIFT_INTERVAL_MS = 3 * 60 * 1000L
        private const val TODO_POLL_INTERVAL_MS = 30 * 1000L
        private const val WATCHDOG_INTERVAL_MS = 60 * 1000L
        private const val UPDATE_INITIAL_DELAY_MS = 30 * 1000L
        private const val UPDATE_CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L
        private const val SOFT_POWER_ON_DELAY_MS = 120L
        private const val SOFT_POWER_OFF_DELAY_MS = 340L
    }
}
