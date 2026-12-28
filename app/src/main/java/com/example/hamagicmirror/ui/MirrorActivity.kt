package com.example.hamagicmirror.ui

import android.app.Activity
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
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.VideoView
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
import com.example.hamagicmirror.web.MirrorWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class MirrorActivity :
    Activity(),
    HaWebSocketClient.Listener,
    HaCalendarClient.Listener,
    HaHistoryClient.Listener,
    EspHomeServer.Listener,
    MirrorWebServer.Listener {

    private lateinit var prefs: MirrorPreferences
    private lateinit var rootContainer: View
    private lateinit var contentContainer: View
    private lateinit var clockContainer: LinearLayout
    private lateinit var clockTime: TextClock
    private lateinit var clockDate: TextClock
    private lateinit var zoneTopLeft: LinearLayout
    private lateinit var zoneTopRight: LinearLayout
    private lateinit var zoneCenter: LinearLayout
    private lateinit var zoneBottomLeft: LinearLayout
    private lateinit var zoneBottomRight: LinearLayout
    private lateinit var demoPanel: View
    private lateinit var sampleListView: ListView
    private lateinit var notificationBannerContainer: LinearLayout
    private lateinit var importantOverlay: View
    private lateinit var importantOverlayContainer: LinearLayout
    private lateinit var statusText: TextView

    private var sampleAdapter: SampleListAdapter? = null

    private var iconMapper: MdiIconMapper? = null
    private var mdiTypeface: Typeface? = null

    private var haClient: HaWebSocketClient? = null
    private var haCalendarClient: HaCalendarClient? = null
    private var haHistoryClient: HaHistoryClient? = null
    private val announcementPlayer by lazy { AnnouncementPlayer(applicationContext) }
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
    private val activeNotifications = HashMap<Long, Pair<View, Runnable?>>()
    private val activeTimerViews = ArrayList<Pair<TimerEntry, TextView>>()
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
    private val timerTickRunnable = object : Runnable {
        override fun run() {
            if (!prefs.displayEnabled || !prefs.screenPowerEnabled || activeTimerViews.isEmpty()) {
                return
            }
            val nowMs = System.currentTimeMillis()
            var hasActive = false
            for ((entry, view) in activeTimerViews) {
                val rem = TimerUtils.computeRemainingSeconds(entry, nowMs)
                if (entry.state.equals("active", ignoreCase = true) && rem != null) {
                    hasActive = true
                    view.text = TimerUtils.formatSeconds(rem)
                    view.setTextColor(
                        if (rem <= 10L) Color.parseColor("#FFB74D") else Color.WHITE
                    )
                }
            }
            if (hasActive) {
                mainHandler.postDelayed(this, TIMER_TICK_INTERVAL_MS)
            }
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
        setContentView(R.layout.activity_mirror)

        prefs = MirrorPreferences(this)
        rootContainer = findViewById(R.id.rootContainer)
        contentContainer = findViewById(R.id.contentContainer)
        clockContainer = findViewById(R.id.clockContainer)
        clockTime = findViewById(R.id.clockTime)
        clockDate = findViewById(R.id.clockDate)
        zoneTopLeft = findViewById(R.id.zoneTopLeft)
        zoneTopRight = findViewById(R.id.zoneTopRight)
        zoneCenter = findViewById(R.id.zoneCenter)
        zoneBottomLeft = findViewById(R.id.zoneBottomLeft)
        zoneBottomRight = findViewById(R.id.zoneBottomRight)
        demoPanel = findViewById(R.id.demoPanel)
        sampleListView = findViewById(R.id.sampleListView)
        notificationBannerContainer = findViewById(R.id.notificationBannerContainer)
        importantOverlay = findViewById(R.id.importantOverlay)
        importantOverlayContainer = findViewById(R.id.importantOverlayContainer)
        statusText = findViewById(R.id.statusText)

        sampleAdapter = SampleListAdapter(buildSampleItems())
        sampleListView.adapter = sampleAdapter

        rootContainer.setOnLongClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }

        // Load MDI font & codepoint table off the main thread for instant startup
        Thread {
            val tf = MdiIconMapper.getTypeface(applicationContext)
            val mapper = MdiIconMapper.getInstance(applicationContext)
            runOnUiThread {
                mdiTypeface = tf
                iconMapper = mapper
                sampleAdapter?.notifyDataSetChanged()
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

        webServer = MirrorWebServer(prefs, MirrorWebServer.DEFAULT_PORT, this).also {
            it.start()
        }

        applyNotificationBannerPosition()
        schedulePixelShift()
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
        mainHandler.removeCallbacks(todoPollRunnable)
        if (prefs.isHaConfigured() &&
            widgets.any { it.displayMode.resolve(it.entityId) == WidgetDisplayMode.TODO_LIST }
        ) {
            mainHandler.postDelayed(todoPollRunnable, TODO_POLL_INTERVAL_MS)
        }

        if (prefs.isHaConfigured()) {
            demoPanel.visibility = View.GONE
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
            demoPanel.visibility = View.VISIBLE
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
        mainHandler.removeCallbacks(timerTickRunnable)
        activeTimerViews.clear()
        mainHandler.removeCallbacks(pixelShiftRunnable)
        mainHandler.removeCallbacks(todoPollRunnable)
        for ((_, runnable) in activeNotifications.values) {
            runnable?.let { mainHandler.removeCallbacks(it) }
        }
        activeNotifications.clear()
        notificationBannerContainer.removeAllViews()
        importantOverlayContainer.removeAllViews()
        importantOverlay.visibility = View.GONE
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
            newClockPosition = clockZone.name,
            newFontScale = prefs.fontScale,
            newMessagePosition = prefs.messagePosition,
            newLayoutProfile = prefs.activeProfile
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
            contentContainer.animate().cancel()
            contentContainer.alpha = 0f
            contentContainer.visibility = View.INVISIBLE
            isDisplayCurrentlyOn = false
            prefs.displayEnabled = false
            prefs.screenPowerEnabled = true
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
        val uiVisible = prefs.displayEnabled || contentContainer.visibility == View.VISIBLE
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
            newClockPosition = prefs.clockZone.name,
            newFontScale = prefs.fontScale,
            newMessagePosition = prefs.messagePosition,
            newLayoutProfile = prefs.activeProfile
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
            for (id in activeNotifications.keys.toList()) {
                dismissNotification(id)
            }
            importantOverlayContainer.removeAllViews()
            importantOverlay.visibility = View.GONE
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

        val bg = GradientDrawable().apply {
            setColor(Color.parseColor(if (isWarning) "#2B0B0B" else "#141414"))
            setStroke(
                dp(if (isWarning) 2 else 1),
                Color.parseColor(if (isWarning) "#FF5252" else "#333333")
            )
            cornerRadius = dpFloat(10f)
        }

        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(18), dp(12), dp(18), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { dismissNotification(notifId) }
        }

        val effectiveIcon = icon.ifBlank { if (isWarning) "mdi:alert" else "" }
        val glyph = iconMapper?.resolve(effectiveIcon).orEmpty()
        if (glyph.isNotEmpty() && mdiTypeface != null) {
            val iconView = TextView(this).apply {
                typeface = mdiTypeface
                this.text = glyph
                setTextColor(if (isWarning) Color.parseColor("#FF6B6B") else Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(if (isWarning) 26f else 24f))
                setPadding(0, 0, dp(12), 0)
            }
            banner.addView(iconView)
        }

        if (text.isNotEmpty()) {
            val textView = TextView(this).apply {
                typeface = if (isWarning) Typeface.DEFAULT_BOLD else lightTextTypeface
                this.text = text
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(if (isWarning) 21f else 20f))
            }
            banner.addView(textView)
        }

        if (requiresTap) {
            val closeGlyph = iconMapper?.resolve("mdi:close").orEmpty()
            val closeView = TextView(this).apply {
                if (mdiTypeface != null && closeGlyph.isNotEmpty()) {
                    typeface = mdiTypeface
                    this.text = closeGlyph
                } else {
                    this.text = "✕"
                }
                setTextColor(Color.parseColor(if (isWarning) "#FF8A8A" else "#888888"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                setPadding(dp(14), 0, 0, 0)
            }
            banner.addView(closeView)
        }

        val slideOffset = if (isBottom) dpFloat(70f) else -dpFloat(70f)
        banner.translationY = slideOffset
        banner.alpha = 0f

        if (isBottom) {
            notificationBannerContainer.addView(banner)
        } else {
            notificationBannerContainer.addView(banner, 0)
        }

        banner.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(280L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        val dismissRunnable = if (!requiresTap) {
            val r = Runnable { dismissNotification(notifId) }
            mainHandler.postDelayed(r, durationSeconds!! * 1000L)
            r
        } else {
            null
        }

        activeNotifications[notifId] = banner to dismissRunnable
    }

    private fun showImportantModal(text: String, icon: String) {
        ChimePlayer.playImportantChime()
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#141414"))
            setStroke(dp(1), Color.parseColor("#333333"))
            cornerRadius = dpFloat(10f)
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(18), dp(12), dp(18), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
            isClickable = true
            isFocusable = true
        }

        val glyph = iconMapper?.resolve(icon).orEmpty()
        if (glyph.isNotEmpty() && mdiTypeface != null) {
            val iconView = TextView(this).apply {
                typeface = mdiTypeface
                this.text = glyph
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(24f))
                setPadding(0, 0, dp(12), 0)
            }
            card.addView(iconView)
        }

        if (text.isNotEmpty()) {
            val textView = TextView(this).apply {
                typeface = lightTextTypeface
                this.text = text
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(20f))
            }
            card.addView(textView)
        }

        val closeGlyph = iconMapper?.resolve("mdi:close").orEmpty()
        val closeView = TextView(this).apply {
            if (mdiTypeface != null && closeGlyph.isNotEmpty()) {
                typeface = mdiTypeface
                this.text = closeGlyph
            } else {
                this.text = "✕"
            }
            setTextColor(Color.parseColor("#888888"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
            setPadding(dp(14), 0, 0, 0)
        }
        card.addView(closeView)

        card.setOnClickListener {
            card.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction {
                    importantOverlayContainer.removeView(card)
                    if (importantOverlayContainer.childCount == 0) {
                        importantOverlay.visibility = View.GONE
                    }
                }
                .start()
        }

        importantOverlay.visibility = View.VISIBLE
        card.alpha = 0f
        importantOverlayContainer.addView(card)
        card.animate()
            .alpha(1f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun dismissNotification(notifId: Long) {
        val entry = activeNotifications.remove(notifId) ?: return
        val (banner, runnable) = entry
        runnable?.let { mainHandler.removeCallbacks(it) }

        val isBottom = prefs.messagePosition == "BOTTOM"
        val slideOut = if (isBottom) dpFloat(70f) else -dpFloat(70f)
        banner.animate()
            .translationY(slideOut)
            .alpha(0f)
            .setDuration(240L)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                notificationBannerContainer.removeView(banner)
            }
            .start()
    }

    private fun applyNotificationBannerPosition() {
        val lp = notificationBannerContainer.layoutParams as? RelativeLayout.LayoutParams ?: return
        val isBottom = prefs.messagePosition == "BOTTOM"
        if (isBottom) {
            lp.removeRule(RelativeLayout.ALIGN_PARENT_TOP)
            lp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
            lp.bottomMargin = dp(24)
            lp.topMargin = 0
        } else {
            lp.removeRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
            lp.addRule(RelativeLayout.ALIGN_PARENT_TOP)
            lp.topMargin = dp(8)
            lp.bottomMargin = 0
        }
        notificationBannerContainer.layoutParams = lp
    }

    private fun schedulePixelShift() {
        mainHandler.removeCallbacks(pixelShiftRunnable)
        if (prefs.pixelShiftEnabled && prefs.displayEnabled && prefs.screenPowerEnabled) {
            mainHandler.postDelayed(pixelShiftRunnable, PIXEL_SHIFT_INTERVAL_MS)
        } else {
            contentContainer.translationX = 0f
            contentContainer.translationY = 0f
        }
    }

    private fun applyPixelShiftStep() {
        if (!prefs.pixelShiftEnabled || !prefs.displayEnabled || !prefs.screenPowerEnabled) {
            contentContainer.translationX = 0f
            contentContainer.translationY = 0f
            return
        }
        pixelShiftStep = (pixelShiftStep + 1) % pixelShiftOffsets.size
        val (dxDp, dyDp) = pixelShiftOffsets[pixelShiftStep]
        contentContainer.translationX = dpFloat(dxDp)
        contentContainer.translationY = dpFloat(dyDp)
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
        ScreenPowerController.setScreenPower(enabled, brightness)
    }

    private fun applyDisplayState(enabled: Boolean, brightness: Float) {
        if (prefs.screenPowerEnabled) {
            val lp = window.attributes
            lp.screenBrightness = brightness.coerceIn(0.01f, 1.0f)
            window.attributes = lp
        }

        val previous = isDisplayCurrentlyOn
        isDisplayCurrentlyOn = enabled
        if (previous == enabled) {
            contentContainer.visibility = if (enabled) View.VISIBLE else View.INVISIBLE
            return
        }

        contentContainer.animate().cancel()
        if (enabled) {
            contentContainer.visibility = View.VISIBLE
            contentContainer.alpha = 0f
            contentContainer.scaleX = 0.985f
            contentContainer.scaleY = 0.985f
            contentContainer.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(420L)
                .setInterpolator(DecelerateInterpolator(1.8f))
                .start()

            // Subtle organic stagger across visible zones
            val zones = listOf(zoneTopLeft, zoneTopRight, zoneCenter, zoneBottomLeft, zoneBottomRight)
            var delay = 0L
            for (zone in zones) {
                if (zone.childCount == 0) continue
                zone.animate().cancel()
                zone.alpha = 0f
                zone.translationY = dpFloat(10f)
                zone.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(delay)
                    .setDuration(380L)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .start()
                delay += 55L
            }
        } else {
            contentContainer.animate()
                .alpha(0f)
                .scaleX(0.985f)
                .scaleY(0.985f)
                .setDuration(280L)
                .setInterpolator(AccelerateInterpolator(1.5f))
                .withEndAction {
                    if (isDisplayCurrentlyOn == false) {
                        contentContainer.visibility = View.INVISIBLE
                        contentContainer.scaleX = 1f
                        contentContainer.scaleY = 1f
                    }
                }
                .start()
        }
    }

    private fun applyClockVisibility(visible: Boolean) {
        clockContainer.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun updateStatusText(text: String?) {
        if (text.isNullOrBlank()) {
            statusText.visibility = View.GONE
        } else {
            statusText.text = text
            statusText.visibility = View.VISIBLE
        }
    }

    private fun renderAllZones() {
        mainHandler.removeCallbacks(timerTickRunnable)
        activeTimerViews.clear()
        val grouped = HashMap<MirrorZone, MutableList<View>>()
        val zoneGravity = mapOf(
            MirrorZone.TOP_LEFT to Gravity.START,
            MirrorZone.TOP_RIGHT to Gravity.END,
            MirrorZone.CENTER to Gravity.CENTER_HORIZONTAL,
            MirrorZone.BOTTOM_LEFT to Gravity.START,
            MirrorZone.BOTTOM_RIGHT to Gravity.END
        )

        if (widgets.isEmpty() && !prefs.isHaConfigured()) {
            val g = Gravity.END
            grouped.getOrPut(MirrorZone.TOP_RIGHT) { mutableListOf() }.addAll(
                listOf(
                    createItemRow(MirrorItemState("21.4 °C", "mdi:thermometer"), g),
                    createItemRow(MirrorItemState("Klar", "mdi:weather-night"), g)
                )
            )
        } else {
            for (widget in widgets) {
                val g = zoneGravity[widget.zone] ?: Gravity.END
                val zoneList = grouped.getOrPut(widget.zone) { mutableListOf() }
                when (widget.displayMode.resolve(widget.entityId)) {
                    WidgetDisplayMode.CALENDAR_LIST -> zoneList.add(createCalendarListView(widget, g))
                    WidgetDisplayMode.COUNTDOWN -> zoneList.add(createCountdownView(widget, g))
                    WidgetDisplayMode.TODO_LIST -> zoneList.add(createTodoListView(widget, g))
                    WidgetDisplayMode.TIMER -> zoneList.add(createTimerView(widget, g))
                    WidgetDisplayMode.TIMER_LIST -> zoneList.add(createTimerListView(widget, g))
                    WidgetDisplayMode.SPACER -> zoneList.add(createSpacerView(widget))
                    WidgetDisplayMode.MEDIA_PLAYER -> zoneList.add(createMediaPlayerView(widget, g))
                    WidgetDisplayMode.WEATHER -> zoneList.add(createWeatherView(widget, g))
                    WidgetDisplayMode.CLIMATE -> zoneList.add(createClimateView(widget, g))
                    WidgetDisplayMode.ACTION_TILE -> zoneList.add(createActionTileView(widget, g))
                    WidgetDisplayMode.CAMERA_POPUP -> zoneList.add(createCameraRowView(widget, g))
                    WidgetDisplayMode.LIGHT_TOGGLE -> zoneList.add(createLightRow(widget, g))
                    WidgetDisplayMode.GRAPH -> zoneList.add(createGraphWidgetView(widget, g))
                    WidgetDisplayMode.VALUE, WidgetDisplayMode.AUTO -> {
                        zoneList.add(createValueWidgetView(widget, g))
                    }
                }
            }
        }

        for ((zone, msg) in espHomeMessages) {
            val g = zoneGravity[zone] ?: Gravity.CENTER_HORIZONTAL
            grouped.getOrPut(zone) { mutableListOf() }.add(createItemRow(msg, g))
        }

        val targetClockZone = prefs.clockZone
        clockTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(76f))
        clockDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(20f))
        (clockContainer.parent as? ViewGroup)?.removeView(clockContainer)
        clockContainer.gravity = zoneGravity[targetClockZone] ?: Gravity.START

        val zoneContainers = mapOf(
            MirrorZone.TOP_LEFT to zoneTopLeft,
            MirrorZone.TOP_RIGHT to zoneTopRight,
            MirrorZone.CENTER to zoneCenter,
            MirrorZone.BOTTOM_LEFT to zoneBottomLeft,
            MirrorZone.BOTTOM_RIGHT to zoneBottomRight
        )

        for ((zone, container) in zoneContainers) {
            container.removeAllViews()
            if (zone == targetClockZone) {
                container.addView(clockContainer)
            }
            for (v in grouped[zone].orEmpty()) {
                container.addView(v)
            }
        }
        scheduleTimerTickIfNeeded()
    }

    private fun scheduleTimerTickIfNeeded() {
        mainHandler.removeCallbacks(timerTickRunnable)
        if (!prefs.displayEnabled || !prefs.screenPowerEnabled || activeTimerViews.isEmpty()) return
        val hasActive = activeTimerViews.any { (entry, _) ->
            entry.state.equals("active", ignoreCase = true)
        }
        if (hasActive) {
            mainHandler.postDelayed(timerTickRunnable, TIMER_TICK_INTERVAL_MS)
        }
    }

    private fun createValueWidgetView(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
        val icon = widget.iconOverride.ifBlank { state?.icon.orEmpty() }
        val rawState = state?.state?.trim().orEmpty()

        // 6. Value mapping (e.g. "on=An, off=Aus, home=Zuhause")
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

        // 2. Decimals rounding
        val decimalsOpt = widget.options["decimals"].orEmpty().trim().lowercase()
        val numVal = if (mappedState == null) rawState.replace(',', '.').toDoubleOrNull() else null
        val displayState = when {
            rawState.isEmpty() -> "—"
            mappedState != null -> mappedState
            numVal != null && decimalsOpt in setOf("0", "1", "2") -> {
                val places = decimalsOpt.toInt()
                String.format(java.util.Locale.GERMANY, "%.${places}f", numVal)
            }
            else -> rawState
        }

        // 3. Unit override / hide
        val unitOverride = widget.options["unitOverride"].orEmpty().trim()
        val effectiveUnit = when {
            rawState.isEmpty() || mappedState != null -> ""
            unitOverride.equals("none", ignoreCase = true) || unitOverride == "-" -> ""
            unitOverride.isNotEmpty() -> unitOverride
            else -> state?.unit.orEmpty()
        }
        val valueText = if (effectiveUnit.isNotEmpty()) "$displayState $effectiveUnit" else displayState

        // 1. Display format (INLINE / VALUE_ONLY / STACKED)
        val format = widget.options["valueFormat"].orEmpty().trim().uppercase()
        if (format == "STACKED" && widget.label.isNotEmpty()) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setPadding(0, dp(3), 0, dp(5))
            }
            val labelView = TextView(this).apply {
                typeface = lightTextTypeface
                text = widget.label
                this.gravity = gravity
                setTextColor(Color.parseColor("#999999"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(14f))
            }
            col.addView(labelView)
            col.addView(createItemRow(MirrorItemState(text = valueText, icon = icon), gravity))
            return col
        }

        val text = if (format == "VALUE_ONLY" || widget.label.isEmpty()) {
            valueText
        } else {
            "${widget.label} $valueText"
        }
        return createItemRow(MirrorItemState(text = text, icon = icon), gravity)
    }

    private fun createSpacerView(widget: MirrorWidgetConfig): View {
        val fromOpt = widget.options["spacerHeight"]?.toIntOrNull()
        val fromLabel = widget.label.trim().lowercase().removeSuffix("dp").removeSuffix("px").trim().toIntOrNull()
        val fromEntity = widget.entityId.substringAfter(':', "").trim().toIntOrNull()
        val heightDp = (fromOpt ?: fromLabel ?: fromEntity ?: 24).coerceIn(1, 400)
        val showDivider = widget.options["showDivider"] == "true"

        if (!showDivider) {
            return View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(heightDp)
                )
                visibility = View.INVISIBLE
            }
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                dp(180),
                dp(heightDp)
            )
        }
        val line = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1).coerceAtLeast(1)
            )
            setBackgroundColor(Color.parseColor("#262626"))
        }
        container.addView(line)
        return container
    }

    private fun createTimerView(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
        val hideWhenIdle = widget.options["hideWhenIdle"] == "true"
        val hideLabel = widget.options["hideLabel"] == "true"
        val entry = if (state != null) {
            TimerUtils.extractTimerEntries(state).firstOrNull()?.let {
                if (widget.label.isNotBlank()) it.copy(label = widget.label) else it
            } ?: TimerEntry(
                id = widget.entityId,
                label = widget.label.ifBlank { state.friendlyName.ifBlank { widget.entityId.substringAfter('.') } },
                state = state.state.lowercase(),
                duration = state.duration,
                remaining = state.remaining,
                finishesAt = state.finishesAt,
                finishesAtMs = TimerUtils.parseIsoTimestampMillis(state.finishesAt),
                icon = state.icon
            )
        } else {
            TimerEntry(
                id = widget.entityId,
                label = widget.label.ifBlank { widget.entityId.substringAfter('.') },
                state = "idle"
            )
        }
        val st = entry.state.lowercase()
        if (hideWhenIdle && st != "active" && st != "paused") {
            return View(this).apply { visibility = View.GONE }
        }
        val iconName = widget.iconOverride.ifBlank {
            when (st) {
                "active" -> "mdi:timer-outline"
                "paused" -> "mdi:timer-pause-outline"
                else -> "mdi:timer-off-outline"
            }
        }
        return buildTimerRow(
            entry = if (hideLabel) entry.copy(label = "") else entry,
            iconName = iconName,
            gravity = gravity
        )
    }

    private fun createTimerListView(widget: MirrorWidgetConfig, gravity: Int): View {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = gravity
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(4), 0, dp(8))
        }

        if (widget.label.isNotEmpty()) {
            val header = TextView(this).apply {
                typeface = lightTextTypeface
                text = widget.label
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setTextColor(Color.parseColor("#AAAAAA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(15f))
                setPadding(0, 0, 0, dp(4))
            }
            block.addView(header)
        }

        val ids = TimerUtils.expandEntityIds(widget.entityId)
        val matchedStates = LinkedHashMap<String, HaEntityState>()
        for (token in ids) {
            when {
                token == "*" -> {
                    entityStates.values
                        .filter { it.entityId.startsWith("timer.") || it.entityId.startsWith("timer_list.") }
                        .forEach { matchedStates[it.entityId] = it }
                }
                token.equals("timer.*", ignoreCase = true) -> {
                    entityStates.values
                        .filter { it.entityId.startsWith("timer.") }
                        .forEach { matchedStates[it.entityId] = it }
                }
                token.equals("timer_list.*", ignoreCase = true) -> {
                    entityStates.values
                        .filter { it.entityId.startsWith("timer_list.") }
                        .forEach { matchedStates[it.entityId] = it }
                }
                else -> {
                    entityStates[token]?.let { matchedStates[it.entityId] = it }
                }
            }
        }

        val hideEmpty = widget.options["hideEmpty"] == "true"
        val maxItems = widget.options["maxItems"]?.toIntOrNull()?.coerceIn(1, 100) ?: 99
        val showPaused = widget.options["showPaused"] != "false"
        val sortByName = widget.options["sortBy"].equals("NAME", ignoreCase = true)

        val nowMs = System.currentTimeMillis()
        val filteredTimers = matchedStates.values
            .flatMap { state ->
                val fallbackLabel = state.friendlyName.ifBlank { state.entityId.substringAfter('.') }
                val rawEntries = timerListItems[state.entityId]
                    ?: TimerUtils.extractTimerEntries(state)
                rawEntries.map { entry ->
                    if (entry.label.isBlank()) entry.copy(label = fallbackLabel) else entry
                }
            }
            .filter {
                val s = it.state.lowercase()
                s == "active" || (showPaused && s == "paused")
            }

        val comparator = if (sortByName) {
            compareBy<TimerEntry> { it.label.lowercase() }
                .thenBy { TimerUtils.computeRemainingSeconds(it, nowMs) ?: Long.MAX_VALUE }
        } else {
            compareBy<TimerEntry> { if (it.state.equals("active", ignoreCase = true)) 0 else 1 }
                .thenBy { TimerUtils.computeRemainingSeconds(it, nowMs) ?: Long.MAX_VALUE }
        }
        val visibleTimers = filteredTimers.sortedWith(comparator).take(maxItems)

        if (visibleTimers.isEmpty()) {
            if (hideEmpty) {
                block.visibility = View.GONE
                return block
            }
            val emptyView = TextView(this).apply {
                typeface = lightTextTypeface
                text = "Keine aktiven Timer"
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setTextColor(Color.parseColor("#666666"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(17f))
            }
            block.addView(emptyView)
            return block
        }

        for (entry in visibleTimers) {
            val iconName = widget.iconOverride.ifBlank {
                entry.icon.ifBlank {
                    if (entry.state.equals("paused", ignoreCase = true)) "mdi:timer-pause-outline" else "mdi:timer-outline"
                }
            }
            block.addView(
                buildTimerRow(
                    entry = entry,
                    iconName = iconName,
                    gravity = gravity
                )
            )
        }

        return block
    }

    private fun buildTimerRow(
        entry: TimerEntry,
        iconName: String,
        gravity: Int
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(3), 0, dp(3))
        }

        val status = entry.state.lowercase()
        val isActive = status == "active"
        val isPaused = status == "paused"
        val remainingSeconds = TimerUtils.computeRemainingSeconds(entry)
        val timeText = when {
            remainingSeconds != null -> TimerUtils.formatSeconds(remainingSeconds)
            entry.duration.isNotBlank() -> {
                TimerUtils.parseDurationSeconds(entry.duration)?.let { TimerUtils.formatSeconds(it) } ?: "—"
            }
            else -> "Aus"
        }
        val textColor = when {
            isActive && (remainingSeconds ?: Long.MAX_VALUE) <= 10L -> Color.parseColor("#FFB74D")
            isActive -> Color.WHITE
            isPaused -> Color.parseColor("#BBBBBB")
            else -> Color.parseColor("#666666")
        }

        val glyph = iconMapper?.resolve(iconName).orEmpty()
        if (glyph.isNotEmpty() && mdiTypeface != null) {
            val iconView = TextView(this).apply {
                typeface = mdiTypeface
                text = glyph
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(20f))
                setPadding(0, 0, dp(8), 0)
            }
            row.addView(iconView)
        }

        if (entry.label.isNotEmpty()) {
            val labelView = TextView(this).apply {
                typeface = lightTextTypeface
                text = entry.label
                setTextColor(if (isActive) Color.parseColor("#CCCCCC") else Color.parseColor("#888888"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                setPadding(0, 0, dp(10), 0)
            }
            row.addView(labelView)
        }

        val valueView = TextView(this).apply {
            typeface = lightTextTypeface
            text = timeText
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(21f))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                fontFeatureSettings = "tnum"
            }
        }
        row.addView(valueView)

        if (isActive) {
            activeTimerViews.add(entry to valueView)
        }
        return row
    }

    private fun createCalendarListView(widget: MirrorWidgetConfig, gravity: Int): View {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = gravity
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(4), 0, dp(8))
        }

        if (widget.label.isNotEmpty()) {
            val header = TextView(this).apply {
                typeface = lightTextTypeface
                text = widget.label
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setTextColor(Color.parseColor("#AAAAAA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(15f))
                setPadding(0, 0, 0, dp(4))
            }
            block.addView(header)
        }

        val maxEvents = widget.options["maxEvents"]?.toIntOrNull()?.coerceIn(1, 30) ?: 6
        val showEndTime = widget.options["showEndTime"] == "true"
        val showLocation = widget.options["showLocation"] != "false"
        val hideEmpty = widget.options["hideEmpty"] == "true"
        val daysAhead = widget.options["daysAhead"]?.toLongOrNull()
        val today = java.time.LocalDate.now()

        val events = calendarEvents[widget.entityId].orEmpty()
            .filter { ev ->
                if (daysAhead == null || ev.startDate == null) true
                else {
                    val diff = java.time.temporal.ChronoUnit.DAYS.between(today, ev.startDate)
                    diff < daysAhead
                }
            }
            .take(maxEvents)

        if (events.isEmpty()) {
            if (hideEmpty) {
                block.visibility = View.GONE
                return block
            }
            val emptyView = TextView(this).apply {
                typeface = lightTextTypeface
                text = "Keine anstehenden Termine"
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setTextColor(Color.parseColor("#666666"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(17f))
            }
            block.addView(emptyView)
            return block
        }

        val iconName = widget.iconOverride.ifBlank { "mdi:calendar" }
        val glyph = iconMapper?.resolve(iconName).orEmpty()

        for (event in events) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                this.gravity = gravity or Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setPadding(0, dp(3), 0, dp(3))
            }

            if (glyph.isNotEmpty() && mdiTypeface != null) {
                val iconView = TextView(this).apply {
                    typeface = mdiTypeface
                    text = glyph
                    setTextColor(Color.parseColor("#AAAAAA"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                    setPadding(0, 0, dp(8), 0)
                }
                row.addView(iconView)
            }

            val timeText = if (showEndTime && !event.isAllDay && event.endTimeDisplay.isNotEmpty()) {
                "${event.startDisplay}–${event.endTimeDisplay}"
            } else {
                event.startDisplay
            }
            val timeView = TextView(this).apply {
                typeface = lightTextTypeface
                text = timeText
                setTextColor(Color.parseColor("#AAAAAA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(16f))
                setPadding(0, 0, dp(10), 0)
            }
            row.addView(timeView)

            val titleView = TextView(this).apply {
                typeface = lightTextTypeface
                text = if (showLocation && event.location.isNotEmpty()) {
                    "${event.summary} (${event.location})"
                } else {
                    event.summary
                }
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
            }
            row.addView(titleView)

            block.addView(row)
        }

        return block
    }

    private fun createWeatherView(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
        val condition = state?.state.orEmpty()
        val icon = widget.iconOverride.ifBlank { WeatherParser.mapConditionToMdi(condition) }
        val unit = state?.temperatureUnit.orEmpty().ifBlank { "°C" }
        val tempStr = state?.temperature?.let {
            if (it == it.toInt().toFloat()) "${it.toInt()} $unit" else String.format(java.util.Locale.GERMAN, "%.1f %s", it, unit)
        } ?: "—"

        val showCondition = widget.options["showCondition"] == "true"
        val showDetails = widget.options["showDetails"] == "true"
        val maxDays = widget.options["weatherDays"]?.toIntOrNull()?.coerceIn(0, 7) ?: 5
        val isHorizontal = widget.options["forecastLayout"].equals("HORIZONTAL", ignoreCase = true)

        val condSuffix = if (showCondition && condition.isNotBlank()) " · ${translateWeatherCondition(condition)}" else ""
        val headerText = if (widget.label.isNotEmpty()) "${widget.label} $tempStr$condSuffix" else "$tempStr$condSuffix"

        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = gravity
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(4), 0, dp(8))
        }
        block.addView(createItemRow(MirrorItemState(text = headerText, icon = icon), gravity))

        if (showDetails && state != null) {
            val detailParts = ArrayList<String>(2)
            state.windSpeed?.let { w ->
                val ws = if (w == w.toInt().toFloat()) "${w.toInt()}" else String.format(java.util.Locale.GERMAN, "%.1f", w)
                detailParts.add("Wind $ws ${state.windSpeedUnit}")
            }
            state.humidity?.let { h ->
                detailParts.add("Luftf. $h %")
            }
            if (detailParts.isNotEmpty()) {
                val detailView = TextView(this).apply {
                    typeface = lightTextTypeface
                    text = detailParts.joinToString("  ·  ")
                    this.gravity = gravity
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    setTextColor(Color.parseColor("#999999"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(14f))
                    setPadding(0, 0, 0, dp(4))
                }
                block.addView(detailView)
            }
        }

        val days = weatherForecasts[widget.entityId].orEmpty().take(maxDays)
        if (isHorizontal && days.isNotEmpty()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                this.gravity = gravity or Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setPadding(0, dp(4), 0, dp(2))
            }
            for (day in days) {
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    this.gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(6), 0, dp(6), 0)
                }
                col.addView(TextView(this).apply {
                    typeface = lightTextTypeface
                    text = day.dayLabel
                    setTextColor(Color.parseColor("#AAAAAA"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(13f))
                })
                val dayGlyph = iconMapper?.resolve(WeatherParser.mapConditionToMdi(day.condition)).orEmpty()
                if (dayGlyph.isNotEmpty() && mdiTypeface != null) {
                    col.addView(TextView(this).apply {
                        typeface = mdiTypeface
                        text = dayGlyph
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                        setPadding(0, dp(2), 0, dp(2))
                    })
                }
                val hi = day.tempHigh?.toInt()?.let { "$it°" } ?: "—"
                val lo = day.tempLow?.toInt()?.let { "$it°" } ?: "—"
                col.addView(TextView(this).apply {
                    typeface = lightTextTypeface
                    text = "$hi/$lo"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(13f))
                })
                row.addView(col)
            }
            block.addView(row)
        } else {
            for (day in days) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    this.gravity = gravity or Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    setPadding(0, dp(2), 0, dp(2))
                }
                val dayView = TextView(this).apply {
                    typeface = lightTextTypeface
                    text = day.dayLabel
                    setTextColor(Color.parseColor("#AAAAAA"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(16f))
                    setPadding(0, 0, dp(10), 0)
                }
                row.addView(dayView)

                val dayGlyph = iconMapper?.resolve(WeatherParser.mapConditionToMdi(day.condition)).orEmpty()
                if (dayGlyph.isNotEmpty() && mdiTypeface != null) {
                    val iconView = TextView(this).apply {
                        typeface = mdiTypeface
                        text = dayGlyph
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                        setPadding(0, 0, dp(10), 0)
                    }
                    row.addView(iconView)
                }

                val hi = day.tempHigh?.toInt()?.let { "$it°" } ?: "—"
                val lo = day.tempLow?.toInt()?.let { "$it°" } ?: "—"
                val tempView = TextView(this).apply {
                    typeface = lightTextTypeface
                    text = "$hi / $lo"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(16f))
                }
                row.addView(tempView)
                block.addView(row)
            }
        }
        return block
    }

    private fun translateWeatherCondition(raw: String): String {
        return when (raw.trim().lowercase()) {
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
    }

    private fun createCountdownView(widget: MirrorWidgetConfig, gravity: Int): View {
        if (widget.entityId.startsWith("calendar.")) {
            val maxEvents = widget.options["maxEvents"]?.toIntOrNull()?.coerceIn(1, 30) ?: 6
            val showDate = widget.options["showDate"] == "true"
            val hideEmpty = widget.options["hideEmpty"] == "true"
            val block = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setPadding(0, dp(4), 0, dp(8))
            }
            if (widget.label.isNotEmpty()) {
                val header = TextView(this).apply {
                    typeface = lightTextTypeface
                    text = widget.label
                    this.gravity = gravity
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    setTextColor(Color.parseColor("#AAAAAA"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(15f))
                    setPadding(0, 0, 0, dp(4))
                }
                block.addView(header)
            }
            val events = calendarEvents[widget.entityId].orEmpty().take(maxEvents)
            if (events.isEmpty()) {
                if (hideEmpty) {
                    block.visibility = View.GONE
                    return block
                }
                block.addView(createItemRow(MirrorItemState("Keine Termine", "mdi:calendar-blank"), gravity))
                return block
            }
            val iconName = widget.iconOverride.ifBlank { "mdi:calendar-clock" }
            val glyph = iconMapper?.resolve(iconName).orEmpty()
            val dateFmt = java.time.format.DateTimeFormatter.ofPattern("dd.MM.", java.util.Locale.GERMAN)
            for (event in events) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    this.gravity = gravity or Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    setPadding(0, dp(3), 0, dp(3))
                }
                if (glyph.isNotEmpty() && mdiTypeface != null) {
                    val iconView = TextView(this).apply {
                        typeface = mdiTypeface
                        text = glyph
                        setTextColor(Color.parseColor("#AAAAAA"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                        setPadding(0, 0, dp(8), 0)
                    }
                    row.addView(iconView)
                }
                val cdBase = event.countdownDisplay()
                val cdText = if (showDate && event.startDate != null) {
                    "$cdBase (${event.startDate.format(dateFmt)})"
                } else {
                    cdBase
                }
                val cdView = TextView(this).apply {
                    typeface = lightTextTypeface
                    text = cdText
                    setTextColor(Color.parseColor("#AAAAAA"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(16f))
                    setPadding(0, 0, dp(10), 0)
                }
                row.addView(cdView)
                val titleView = TextView(this).apply {
                    typeface = lightTextTypeface
                    text = event.summary
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                }
                row.addView(titleView)
                block.addView(row)
            }
            return block
        }

        val state = entityStates[widget.entityId]
        val countdown = CalendarEventParser.formatCountdownFromRaw(state?.state.orEmpty())
        val icon = widget.iconOverride.ifBlank { state?.icon.orEmpty().ifBlank { "mdi:timer-sand" } }
        val text = if (widget.label.isNotEmpty()) "${widget.label}: $countdown" else countdown
        return createItemRow(MirrorItemState(text = text, icon = icon), gravity)
    }

    private fun createActionTileView(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
        val domain = widget.entityId.substringBefore('.', "")
        val isSwitch = domain == "switch" || domain == "input_boolean"
        val isOn = state?.state.equals("on", ignoreCase = true)

        val showStateText = widget.options["showStateText"] != "false"
        val iconOnly = widget.options["iconOnly"] == "true"
        val onText = widget.options["onText"].orEmpty().ifBlank { "An" }
        val offText = widget.options["offText"].orEmpty().ifBlank { "Aus" }
        val tapFeedback = widget.options["tapFeedback"].orEmpty().uppercase()

        val defaultIcon = when (domain) {
            "scene" -> "mdi:palette"
            "script" -> "mdi:script-text-play"
            "button", "input_button" -> "mdi:gesture-tap-button"
            else -> if (isOn) "mdi:toggle-switch" else "mdi:toggle-switch-off-outline"
        }
        val icon = widget.iconOverride.ifBlank { state?.icon.orEmpty().ifBlank { defaultIcon } }
        val name = widget.label.ifBlank { state?.friendlyName.orEmpty().ifBlank { widget.entityId } }
        val text = if (isSwitch && state != null && showStateText) {
            "$name: ${if (isOn) onText else offText}"
        } else {
            name
        }
        val color = if (!isSwitch || isOn) Color.WHITE else Color.parseColor("#888888")

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(8), dp(8), dp(8), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { v ->
                if (tapFeedback == "PULSE") {
                    v.scaleX = 0.88f
                    v.scaleY = 0.88f
                    v.alpha = 0.35f
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220L).start()
                } else {
                    v.alpha = 0.4f
                    v.animate().alpha(1.0f).setDuration(150L).start()
                }
                haClient?.triggerActionEntity(widget.entityId)
            }
        }

        val glyph = iconMapper?.resolve(icon).orEmpty()
        if (glyph.isNotEmpty() && mdiTypeface != null) {
            val iconView = TextView(this).apply {
                typeface = mdiTypeface
                this.text = glyph
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(if (iconOnly) 30f else 24f))
                setPadding(0, 0, if (iconOnly) 0 else dp(10), 0)
            }
            row.addView(iconView)
        }
        if (!iconOnly || glyph.isEmpty() || mdiTypeface == null) {
            val textView = TextView(this).apply {
                typeface = lightTextTypeface
                this.text = text
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(20f))
            }
            row.addView(textView)
        }
        return row
    }

    private fun createClimateView(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
        val unit = state?.temperatureUnit.orEmpty().ifBlank { "°C" }
        val cur = state?.currentTemperature?.let { String.format(java.util.Locale.GERMAN, "%.1f", it) } ?: "—"
        val target = state?.temperature ?: 20.0f
        val targetStr = String.format(java.util.Locale.GERMAN, "%.1f", target)
        val name = widget.label.ifBlank { state?.friendlyName.orEmpty().ifBlank { "Klima" } }
        val icon = widget.iconOverride.ifBlank { state?.icon.orEmpty().ifBlank { "mdi:thermostat" } }

        val tempStep = widget.options["tempStep"]?.replace(',', '.')?.toFloatOrNull()?.coerceIn(0.1f, 5f) ?: 0.5f
        val readOnly = widget.options["readOnly"] == "true"
        val showCurrentTemp = widget.options["showCurrentTemp"] != "false"
        val showHvacStatus = widget.options["showHvacStatus"] == "true"

        val hvacText = if (showHvacStatus && state?.hvacAction?.isNotBlank() == true) {
            val translated = when (state.hvacAction.lowercase()) {
                "heating" -> "Heizt"
                "cooling" -> "Kühlt"
                "idle" -> "Inaktiv"
                "off" -> "Aus"
                "drying" -> "Entfeuchtet"
                "fan" -> "Lüfter"
                else -> state.hvacAction
            }
            " · $translated"
        } else ""

        val tempDisplay = if (showCurrentTemp) "$cur → $targetStr $unit" else "$targetStr $unit"

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(6), 0, dp(6))
        }

        val glyph = iconMapper?.resolve(icon).orEmpty()
        if (glyph.isNotEmpty() && mdiTypeface != null) {
            val iconView = TextView(this).apply {
                typeface = mdiTypeface
                text = glyph
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(24f))
                setPadding(0, 0, dp(8), 0)
            }
            row.addView(iconView)
        }

        val infoView = TextView(this).apply {
            typeface = lightTextTypeface
            text = "$name: $tempDisplay$hvacText"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(19f))
            setPadding(0, 0, if (readOnly) 0 else dp(12), 0)
        }
        row.addView(infoView)

        if (!readOnly) {
            fun makeStepBtn(label: String, delta: Float): TextView {
                return TextView(this).apply {
                    typeface = lightTextTypeface
                    text = label
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(22f))
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { v ->
                        v.alpha = 0.4f
                        v.animate().alpha(1.0f).setDuration(150L).start()
                        haClient?.setClimateTemperature(widget.entityId, target + delta)
                    }
                }
            }

            row.addView(makeStepBtn("−", -tempStep))
            row.addView(makeStepBtn("+", tempStep))
        }
        return row
    }

    private fun createCameraRowView(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
        val name = widget.label.ifBlank { state?.friendlyName.orEmpty().ifBlank { widget.entityId } }
        val icon = widget.iconOverride.ifBlank { state?.icon.orEmpty().ifBlank { "mdi:cctv" } }
        val iconOnly = widget.options["iconOnly"] == "true"
        val popupDuration = widget.options["popupDuration"]?.toIntOrNull() ?: 20
        val row = createItemRow(
            MirrorItemState(text = if (iconOnly) "" else name, icon = icon),
            gravity
        )
        row.isClickable = true
        row.isFocusable = true
        row.setOnClickListener { v ->
            v.alpha = 0.4f
            v.animate().alpha(1.0f).setDuration(150L).start()
            showCameraPopup(widget.entityId, name, popupDuration)
        }
        return row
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
            importantOverlayContainer.removeView(card)
            if (importantOverlayContainer.childCount == 0) {
                importantOverlay.visibility = View.GONE
            }
            loadedBmp?.recycle()
            loadedBmp = null
        }
        card.setOnClickListener {
            mainHandler.removeCallbacks(closeTask)
            closeTask.run()
        }
        importantOverlay.visibility = View.VISIBLE
        importantOverlayContainer.addView(card)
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

    private fun createLightRow(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
        val isOn = state?.state.equals("on", ignoreCase = true)

        val showStateText = widget.options["showStateText"] != "false"
        val iconOnly = widget.options["iconOnly"] == "true"
        val onText = widget.options["onText"].orEmpty().ifBlank { "An" }
        val offText = widget.options["offText"].orEmpty().ifBlank { "Aus" }

        val defaultIcon = if (isOn) "mdi:lightbulb" else "mdi:lightbulb-outline"
        val icon = widget.iconOverride.ifBlank { state?.icon.orEmpty().ifBlank { defaultIcon } }
        val name = widget.label.ifBlank { state?.friendlyName.orEmpty().ifBlank { widget.entityId } }
        val stateLabel = when {
            state == null -> "—"
            isOn -> onText
            else -> offText
        }
        val color = if (isOn) Color.WHITE else Color.parseColor("#888888")

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(8), dp(8), dp(8), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { view ->
                view.alpha = 0.45f
                view.animate().alpha(1.0f).setDuration(150L).start()
                haClient?.toggleEntity(widget.entityId)
            }
        }

        val glyph = iconMapper?.resolve(icon).orEmpty()
        if (glyph.isNotEmpty() && mdiTypeface != null) {
            val iconView = TextView(this).apply {
                typeface = mdiTypeface
                text = glyph
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(if (iconOnly) 32f else 26f))
                setPadding(0, 0, if (iconOnly) 0 else dp(10), 0)
            }
            row.addView(iconView)
        }

        if (!iconOnly || glyph.isEmpty() || mdiTypeface == null) {
            val textView = TextView(this).apply {
                typeface = lightTextTypeface
                text = if (showStateText) "$name: $stateLabel" else name
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(22f))
            }
            row.addView(textView)
        }

        return row
    }

    private fun createGraphWidgetView(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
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

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = gravity
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(6), 0, dp(10))
        }

        if (headerText.isNotEmpty()) {
            container.addView(createItemRow(MirrorItemState(text = headerText, icon = icon), gravity))
        }

        val graph = SensorGraphView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(graphW), dp(graphH)).apply {
                topMargin = dp(4)
            }
            setShowMinMax(showMinMax)
            setPoints(historySeries[widget.entityId].orEmpty())
        }
        container.addView(graph)
        return container
    }

    private fun createTodoListView(widget: MirrorWidgetConfig, gravity: Int): View {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = gravity
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(4), 0, dp(8))
        }

        if (widget.label.isNotEmpty()) {
            val header = TextView(this).apply {
                typeface = lightTextTypeface
                text = widget.label
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setTextColor(Color.parseColor("#AAAAAA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(15f))
                setPadding(0, 0, 0, dp(4))
            }
            block.addView(header)
        }

        val maxItems = widget.options["maxItems"]?.toIntOrNull()?.coerceIn(1, 100) ?: 10
        val showCompleted = widget.options["showCompleted"] != "false"
        val showDueDate = widget.options["showDueDate"] != "false"
        val dueFilter = widget.options["dueFilter"].orEmpty().trim().uppercase()
        val hideEmpty = widget.options["hideEmpty"] == "true"
        val todayEpoch = java.time.LocalDate.now().toEpochDay()

        val items = todoItems[widget.entityId].orEmpty()
            .filter { item ->
                if (!showCompleted && item.isCompleted) return@filter false
                when (dueFilter) {
                    "TODAY" -> item.dueSortKey() <= todayEpoch
                    "TOMORROW" -> item.dueSortKey() <= todayEpoch + 1L
                    else -> true
                }
            }
            .take(maxItems)

        if (items.isEmpty()) {
            if (hideEmpty) {
                block.visibility = View.GONE
                return block
            }
            val emptyView = TextView(this).apply {
                typeface = lightTextTypeface
                text = "Keine offenen Aufgaben"
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setTextColor(Color.parseColor("#666666"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(17f))
            }
            block.addView(emptyView)
            return block
        }

        val uncheckedGlyph = iconMapper?.resolve("mdi:checkbox-blank-outline").orEmpty()
        val checkedGlyph = iconMapper?.resolve("mdi:checkbox-marked-outline").orEmpty()

        for (item in items) {
            val completed = item.isCompleted
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                this.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setPadding(dp(6), dp(6), dp(6), dp(6))
                isClickable = !completed
                isFocusable = !completed
            }

            val iconView = TextView(this).apply {
                val targetGlyph = if (completed) checkedGlyph else uncheckedGlyph
                if (mdiTypeface != null && targetGlyph.isNotEmpty()) {
                    typeface = mdiTypeface
                    text = targetGlyph
                } else {
                    text = if (completed) "☑" else "☐"
                }
                setTextColor(Color.parseColor(if (completed) "#555555" else "#AAAAAA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(20f))
                setPadding(0, 0, dp(10), 0)
            }
            row.addView(iconView)

            val dueFormatted = item.formattedDue()
            val textView = TextView(this).apply {
                typeface = lightTextTypeface
                text = item.summary
                this.gravity = Gravity.START
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
                setTextColor(if (completed) Color.parseColor("#555555") else Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                if (completed) {
                    paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                }
            }
            row.addView(textView)

            var dueView: TextView? = null
            if (showDueDate && dueFormatted.isNotEmpty()) {
                dueView = TextView(this).apply {
                    typeface = lightTextTypeface
                    text = dueFormatted
                    this.gravity = Gravity.END
                    setTextColor(Color.parseColor(if (completed) "#444444" else "#777777"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(14f))
                    setPadding(dp(16), 0, 0, 0)
                    if (completed) {
                        paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                    }
                }
                row.addView(dueView)
            }

            if (!completed) {
                row.setOnClickListener { view ->
                    view.isClickable = false
                    if (checkedGlyph.isNotEmpty() && mdiTypeface != null) {
                        iconView.text = checkedGlyph
                    } else {
                        iconView.text = "☑"
                    }
                    iconView.setTextColor(Color.parseColor("#AAAAAA"))
                    iconView.animate()
                        .scaleX(1.28f)
                        .scaleY(1.28f)
                        .setDuration(110L)
                        .withEndAction {
                            iconView.animate()
                                .scaleX(1.0f)
                                .scaleY(1.0f)
                                .setDuration(110L)
                                .start()
                        }
                        .start()

                    textView.paintFlags = textView.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                    textView.setTextColor(Color.parseColor("#555555"))
                    dueView?.let { dv ->
                        dv.paintFlags = dv.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                        dv.setTextColor(Color.parseColor("#444444"))
                    }
                    view.animate()
                        .alpha(0.55f)
                        .translationX(dpFloat(6f))
                        .setDuration(220L)
                        .setInterpolator(DecelerateInterpolator())
                        .withEndAction {
                            view.animate().translationX(0f).alpha(1.0f).setDuration(150L).start()
                        }
                        .start()

                    haClient?.completeTodoItem(widget.entityId, item.identifier())
                    view.postDelayed({ haClient?.requestTodoItems(widget.entityId) }, 480L)
                }
            }

            block.addView(row)
        }

        return block
    }

    private fun createMediaPlayerView(widget: MirrorWidgetConfig, gravity: Int): View {
        val state = entityStates[widget.entityId]
        val isPlaying = state?.state.equals("playing", ignoreCase = true)
        val isIdle = state == null ||
            state.state.equals("off", ignoreCase = true) ||
            state.state.equals("idle", ignoreCase = true) ||
            state.state.equals("standby", ignoreCase = true) ||
            state.state.equals("unavailable", ignoreCase = true)
        val isOff = state == null || state.state.equals("off", ignoreCase = true) ||
            state.state.equals("unavailable", ignoreCase = true)

        val showCover = widget.options["showCover"] != "false"
        val coverSizeDp = widget.options["coverSize"]?.toIntOrNull()?.coerceIn(32, 128) ?: 72
        val showControls = widget.options["showControls"] != "false"
        val hideWhenIdle = widget.options["hideWhenIdle"] == "true"
        val showArtist = widget.options["showArtist"] != "false"

        if (hideWhenIdle && isIdle) {
            return View(this).apply { visibility = View.GONE }
        }

        val title = state?.mediaTitle.orEmpty().ifBlank {
            widget.label.ifBlank { state?.friendlyName.orEmpty().ifBlank { widget.entityId } }
        }
        val subtitle = state?.mediaArtist.orEmpty().ifBlank {
            when (state?.state?.lowercase()) {
                "playing" -> widget.label.ifBlank { "Wiedergabe" }
                "paused" -> "Pausiert"
                "idle" -> "Bereit"
                "off", "standby" -> "Aus"
                else -> state?.state.orEmpty().ifBlank { "—" }
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp(6), 0, dp(10))
        }

        if (showCover) {
            val coverSize = (dp(coverSizeDp) * prefs.fontScale).toInt()
            val picPath = state?.entityPicture.orEmpty()
            val fullCoverUrl = resolveMediaPictureUrl(picPath)
            val cachedCover = if (fullCoverUrl.isNotEmpty()) coverCache[fullCoverUrl] else null
            if (fullCoverUrl.isNotEmpty() && cachedCover == null) {
                fetchCoverAsync(fullCoverUrl)
            }

            val coverView: View = if (cachedCover != null) {
                ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(coverSize, coverSize).apply {
                        marginEnd = dp(14)
                    }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(cachedCover)
                }
            } else {
                val musicGlyph = iconMapper?.resolve("mdi:music").orEmpty()
                TextView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(coverSize, coverSize).apply {
                        marginEnd = dp(14)
                    }
                    setBackgroundColor(Color.parseColor("#141414"))
                    this.gravity = Gravity.CENTER
                    if (mdiTypeface != null && musicGlyph.isNotEmpty()) {
                        typeface = mdiTypeface
                        text = musicGlyph
                    } else {
                        text = "♪"
                    }
                    setTextColor(Color.parseColor("#666666"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(28f))
                }
            }
            root.addView(coverView)
        }

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                (dp(230) * prefs.fontScale).toInt(),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val titleView = TextView(this).apply {
            typeface = lightTextTypeface
            text = title
            setTextColor(if (isOff) Color.parseColor("#888888") else Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        infoCol.addView(titleView)

        if (showArtist) {
            val subtitleView = TextView(this).apply {
                typeface = lightTextTypeface
                text = subtitle
                setTextColor(Color.parseColor("#AAAAAA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(15f))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            infoCol.addView(subtitleView)
        }

        if (showControls) {
            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                this.gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, 0)
            }

            controls.addView(createMediaButton("mdi:skip-previous", "⏮") {
                haClient?.callMediaService(widget.entityId, "media_previous_track")
            })
            controls.addView(
                createMediaButton(
                    if (isPlaying) "mdi:pause" else "mdi:play",
                    if (isPlaying) "⏸" else "▶"
                ) {
                    haClient?.callMediaService(widget.entityId, "media_play_pause")
                }
            )
            controls.addView(createMediaButton("mdi:skip-next", "⏭") {
                haClient?.callMediaService(widget.entityId, "media_next_track")
            })
            infoCol.addView(controls)
        }

        root.addView(infoCol)
        return root
    }

    private fun createMediaButton(mdiIcon: String, fallback: String, onClick: () -> Unit): TextView {
        val glyph = iconMapper?.resolve(mdiIcon).orEmpty()
        return TextView(this).apply {
            if (mdiTypeface != null && glyph.isNotEmpty()) {
                typeface = mdiTypeface
                text = glyph
            } else {
                text = fallback
            }
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(26f))
            setPadding(dp(4), dp(4), dp(18), dp(4))
            isClickable = true
            isFocusable = true
            setOnClickListener { v ->
                v.alpha = 0.4f
                v.animate().alpha(1.0f).setDuration(150L).start()
                onClick()
            }
        }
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

    private fun createItemRow(item: MirrorItemState, gravity: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity or Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }

        val glyph = iconMapper?.resolve(item.icon).orEmpty()
        if (glyph.isNotEmpty() && mdiTypeface != null) {
            val iconView = TextView(this).apply {
                typeface = mdiTypeface
                this.text = glyph
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(26f))
                setPadding(0, 0, dp(10), 0)
            }
            row.addView(iconView)
        }

        if (item.text.isNotEmpty()) {
            val textView = TextView(this).apply {
                typeface = lightTextTypeface
                text = item.text
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(22f))
            }
            row.addView(textView)
        }

        return row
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

    private inner class SampleListAdapter(
        private val items: List<MirrorItemState>
    ) : BaseAdapter() {

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): MirrorItemState = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val holder: RowHolder
            val row: LinearLayout
            if (convertView == null) {
                row = LinearLayout(this@MirrorActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(10), 0, dp(10))
                }
                val iconView = TextView(this@MirrorActivity).apply {
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(22f))
                    setPadding(0, 0, dp(12), 0)
                }
                val textView = TextView(this@MirrorActivity).apply {
                    typeface = lightTextTypeface
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, spScaled(18f))
                }
                row.addView(iconView)
                row.addView(textView)
                holder = RowHolder(iconView, textView)
                row.tag = holder
            } else {
                row = convertView as LinearLayout
                holder = row.tag as RowHolder
            }

            val item = items[position]
            val glyph = iconMapper?.resolve(item.icon).orEmpty()
            if (glyph.isNotEmpty() && mdiTypeface != null) {
                holder.iconView.typeface = mdiTypeface
                holder.iconView.text = glyph
                holder.iconView.visibility = View.VISIBLE
            } else {
                holder.iconView.visibility = View.GONE
            }
            holder.textView.text = item.text
            return row
        }
    }

    private class RowHolder(
        val iconView: TextView,
        val textView: TextView
    )

    companion object {
        private const val PIXEL_SHIFT_INTERVAL_MS = 3 * 60 * 1000L
        private const val TODO_POLL_INTERVAL_MS = 30 * 1000L
        private const val WATCHDOG_INTERVAL_MS = 60 * 1000L
        private const val TIMER_TICK_INTERVAL_MS = 1000L
        private const val SOFT_POWER_ON_DELAY_MS = 120L
        private const val SOFT_POWER_OFF_DELAY_MS = 340L
    }
}
