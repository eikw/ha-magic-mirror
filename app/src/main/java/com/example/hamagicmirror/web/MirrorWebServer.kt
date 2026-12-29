package com.example.hamagicmirror.web

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.hamagicmirror.config.MirrorPreferences
import com.example.hamagicmirror.ha.HaMessageParser
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.model.WidgetDisplayMode
import com.example.hamagicmirror.model.WidgetTheme
import com.example.hamagicmirror.update.UpdateState
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ultra-lightweight embedded HTTP configuration server (default port 8080)
 * using plain ServerSocket with zero external web-framework dependencies.
 */
class MirrorWebServer(
    private val prefs: MirrorPreferences,
    private val port: Int = DEFAULT_PORT,
    private val listener: Listener
) {

    interface Listener {
        fun onConfigUpdated()
        fun onDisplayControlUpdated(
            displayEnabled: Boolean,
            brightness: Float,
            clockVisible: Boolean,
            clockZone: MirrorZone
        )
        fun onSoftPowerOn() {}
        fun onSoftPowerOff() {}
        fun onPlayAudio(audioBytes: ByteArray) {}
        fun onPlayAudioUrl(url: String, volume: String, text: String, durationSeconds: Int?) {}
        fun onCheckForAppUpdate() {}
        fun onInstallAppUpdate() {}
        fun getAppUpdateState(): UpdateState = UpdateState()
        fun getHaConnectionStatus(): String
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acceptThread = Thread({
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = ss
                Log.i(TAG, "Web interface listening on port $port")
                while (running.get()) {
                    val socket = ss.accept()
                    Thread({ handleClient(socket) }, "mirror-web-${socket.port}").apply {
                        isDaemon = true
                        start()
                    }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    Log.w(TAG, "Web server error", e)
                }
            }
        }, "mirror-web-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore("?")

            var contentLength = 0
            while (true) {
                val header = readAsciiLine(input) ?: break
                if (header.isEmpty()) break
                val colon = header.indexOf(':')
                if (colon > 0) {
                    val name = header.substring(0, colon).trim()
                    if (name.equals("Content-Length", ignoreCase = true)) {
                        contentLength = header.substring(colon + 1).trim().toIntOrNull() ?: 0
                    }
                }
            }

            val rawBodyBytes = if (contentLength > 0 && contentLength <= MAX_BODY_BYTES) {
                val buf = ByteArray(contentLength)
                var offset = 0
                while (offset < contentLength) {
                    val r = input.read(buf, offset, contentLength - offset)
                    if (r == -1) break
                    offset += r
                }
                buf.copyOf(offset)
            } else {
                ByteArray(0)
            }
            val body = String(rawBodyBytes, Charsets.UTF_8)

            when {
                method == "GET" && path == "/" -> {
                    writeResponse(output, 200, "text/html; charset=utf-8", HTML_PAGE)
                }
                method == "GET" && path == "/api/config" -> {
                    writeResponse(output, 200, "application/json; charset=utf-8", buildConfigJson())
                }
                method == "POST" && path == "/api/config" -> {
                    val result = applyConfigJson(body)
                    writeResponse(output, 200, "application/json; charset=utf-8", result)
                }
                method == "POST" && path == "/api/profile" -> {
                    val result = applyProfileJson(body)
                    writeResponse(output, 200, "application/json; charset=utf-8", result)
                }
                method == "POST" && path == "/api/display" -> {
                    val result = applyDisplayJson(body)
                    writeResponse(output, 200, "application/json; charset=utf-8", result)
                }
                method == "POST" && path == "/api/soft-power" -> {
                    val result = applySoftPowerJson(body)
                    writeResponse(output, 200, "application/json; charset=utf-8", result)
                }
                method == "POST" && path == "/api/play-audio" -> {
                    val result = playAudioBytes(rawBodyBytes)
                    writeResponse(output, 200, "application/json; charset=utf-8", result)
                }
                method == "POST" && path == "/api/play-audio-url" -> {
                    val result = playAudioUrlJson(body)
                    writeResponse(output, 200, "application/json; charset=utf-8", result)
                }
                method == "GET" && path == "/api/ha-entities" -> {
                    val entitiesJson = fetchHaEntitiesJson()
                    writeResponse(output, 200, "application/json; charset=utf-8", entitiesJson)
                }
                method == "GET" && path == "/api/screenshot" -> {
                    writeScreenshotResponse(output)
                }
                method == "GET" && path == "/api/update" -> {
                    writeResponse(output, 200, "application/json; charset=utf-8", buildUpdateStateJson())
                }
                method == "POST" && path == "/api/update/check" -> {
                    mainHandler.post { listener.onCheckForAppUpdate() }
                    writeResponse(output, 200, "application/json; charset=utf-8", JSONObject().put("ok", true).toString())
                }
                method == "POST" && path == "/api/update/install" -> {
                    mainHandler.post { listener.onInstallAppUpdate() }
                    writeResponse(output, 200, "application/json; charset=utf-8", JSONObject().put("ok", true).toString())
                }
                else -> {
                    writeResponse(output, 404, "text/plain; charset=utf-8", "Not Found")
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun buildUpdateStateJson(): String {
        val st = listener.getAppUpdateState()
        return JSONObject()
            .put("currentVersion", st.currentVersion)
            .put("latestVersion", st.latestVersion)
            .put("hasUpdate", st.hasUpdate)
            .put("inProgress", st.inProgress)
            .put("hasProgress", st.hasProgress)
            .put("progress", st.progress.toDouble())
            .put("installMode", st.installMode.label)
            .put("releaseUrl", st.releaseUrl)
            .put("statusMessage", st.statusMessage)
            .toString()
    }

    private fun buildConfigJson(): String {
        val widgetsArr = JSONArray()
        for (w in prefs.getWidgets()) {
            val optsObj = JSONObject()
            for ((k, v) in w.options) {
                if (k.isNotBlank() && v.isNotEmpty()) optsObj.put(k, v)
            }
            widgetsArr.put(
                JSONObject()
                    .put("entityId", w.entityId)
                    .put("label", w.label)
                    .put("iconOverride", w.iconOverride)
                    .put("zone", w.zone.name)
                    .put("displayMode", w.displayMode.name)
                    .put("options", optsObj)
            )
        }
        val profilesArr = JSONArray()
        for (p in prefs.getProfiles()) profilesArr.put(p)
        return JSONObject()
            .put("deviceName", prefs.deviceName)
            .put("encryptionKey", prefs.getOrCreateEncryptionKey())
            .put("haUrl", prefs.haUrl)
            .put("haToken", prefs.haToken)
            .put("displayEnabled", prefs.displayEnabled)
            .put("screenPowerEnabled", prefs.screenPowerEnabled)
            .put("brightness", prefs.brightness.toDouble())
            .put("clockVisible", prefs.clockVisible)
            .put("clockZone", prefs.clockZone.name)
            .put("pixelShiftEnabled", prefs.pixelShiftEnabled)
            .put("touchModeEnabled", prefs.touchModeEnabled)
            .put("monochromeModeEnabled", prefs.monochromeModeEnabled)
            .put("widgetTheme", prefs.widgetTheme.name)
            .put("fontScale", prefs.fontScale.toDouble())
            .put("messageTimeoutSeconds", prefs.messageTimeoutSeconds)
            .put("messagePosition", prefs.messagePosition)
            .put("activeProfile", prefs.activeProfile)
            .put("profiles", profilesArr)
            .put("haStatus", listener.getHaConnectionStatus())
            .put("widgets", widgetsArr)
            .toString()
    }

    private fun applyProfileJson(rawBody: String): String {
        return try {
            val obj = JSONObject(rawBody)
            val profile = MirrorPreferences.normalizeProfileName(obj.optString("profile", prefs.activeProfile))
            val copyFrom = obj.optString("copyFrom", "").trim()
            if (copyFrom.isNotEmpty()) {
                val srcWidgets = prefs.getWidgetsForProfile(copyFrom)
                prefs.setWidgetsForProfile(profile, srcWidgets)
            }
            prefs.activeProfile = profile
            mainHandler.post {
                listener.onConfigUpdated()
            }
            JSONObject().put("ok", true).put("activeProfile", profile).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Invalid JSON").toString()
        }
    }

    private fun applyConfigJson(rawBody: String): String {
        return try {
            val obj = JSONObject(rawBody)
            if (obj.has("activeProfile")) {
                prefs.activeProfile = obj.optString("activeProfile", prefs.activeProfile)
            }
            if (obj.has("deviceName")) {
                prefs.deviceName = obj.optString("deviceName", MirrorPreferences.DEFAULT_DEVICE_NAME)
            }
            if (obj.has("encryptionKey")) {
                prefs.setEncryptionKey(obj.optString("encryptionKey", ""))
            }
            if (obj.has("haUrl")) {
                prefs.haUrl = obj.optString("haUrl", "")
            }
            if (obj.has("haToken")) {
                prefs.haToken = obj.optString("haToken", "")
            }
            if (obj.has("widgets")) {
                val arr = obj.optJSONArray("widgets") ?: JSONArray()
                val list = ArrayList<MirrorWidgetConfig>(arr.length())
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val entityId = item.optString("entityId", "").trim()
                    if (entityId.isEmpty()) continue
                    val optsObj = item.optJSONObject("options")
                    val optsMap = LinkedHashMap<String, String>()
                    if (optsObj != null) {
                        val keys = optsObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            if (!optsObj.isNull(k)) {
                                val v = optsObj.optString(k, "").trim()
                                if (v.isNotEmpty()) optsMap[k] = v
                            }
                        }
                    }
                    list.add(
                        MirrorWidgetConfig(
                            entityId = entityId,
                            label = item.optString("label", "").trim(),
                            iconOverride = item.optString("iconOverride", "").trim(),
                            zone = MirrorZone.fromString(item.optString("zone", "TOP_RIGHT")),
                            displayMode = WidgetDisplayMode.fromString(item.optString("displayMode", "AUTO")),
                            options = optsMap
                        )
                    )
                }
                prefs.setWidgets(list)
            }

            val displayEnabled = obj.optBoolean("displayEnabled", prefs.displayEnabled)
            val screenPowerEnabled = obj.optBoolean("screenPowerEnabled", prefs.screenPowerEnabled)
            val brightness = obj.optDouble("brightness", prefs.brightness.toDouble()).toFloat().coerceIn(0.01f, 1f)
            val clockVisible = obj.optBoolean("clockVisible", prefs.clockVisible)
            val clockZone = if (obj.has("clockZone")) {
                MirrorZone.fromString(obj.optString("clockZone"))
            } else {
                prefs.clockZone
            }
            prefs.displayEnabled = displayEnabled
            prefs.screenPowerEnabled = screenPowerEnabled
            prefs.brightness = brightness
            prefs.clockVisible = clockVisible
            prefs.clockZone = clockZone
            if (obj.has("pixelShiftEnabled")) {
                prefs.pixelShiftEnabled = obj.optBoolean("pixelShiftEnabled", prefs.pixelShiftEnabled)
            }
            if (obj.has("touchModeEnabled")) {
                prefs.touchModeEnabled = obj.optBoolean("touchModeEnabled", prefs.touchModeEnabled)
            }
            if (obj.has("monochromeModeEnabled")) {
                prefs.monochromeModeEnabled = obj.optBoolean("monochromeModeEnabled", prefs.monochromeModeEnabled)
            }
            if (obj.has("widgetTheme")) {
                prefs.widgetTheme = WidgetTheme.fromString(obj.optString("widgetTheme"))
            }
            if (obj.has("fontScale")) {
                prefs.fontScale = obj.optDouble("fontScale", prefs.fontScale.toDouble()).toFloat()
            }
            if (obj.has("messageTimeoutSeconds")) {
                prefs.messageTimeoutSeconds = obj.optInt("messageTimeoutSeconds", prefs.messageTimeoutSeconds)
            }
            if (obj.has("messagePosition")) {
                prefs.messagePosition = obj.optString("messagePosition", prefs.messagePosition)
            }

            mainHandler.post {
                listener.onDisplayControlUpdated(displayEnabled, brightness, clockVisible, clockZone)
                listener.onConfigUpdated()
            }

            JSONObject().put("ok", true).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Invalid JSON").toString()
        }
    }

    private fun applySoftPowerJson(rawBody: String): String {
        return try {
            val action = JSONObject(rawBody).optString("action", "").trim().lowercase()
            when (action) {
                "on" -> {
                    mainHandler.post { listener.onSoftPowerOn() }
                    JSONObject().put("ok", true).put("action", "on").toString()
                }
                "off" -> {
                    mainHandler.post { listener.onSoftPowerOff() }
                    JSONObject().put("ok", true).put("action", "off").toString()
                }
                else -> JSONObject().put("ok", false).put("error", "Invalid action").toString()
            }
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Invalid JSON").toString()
        }
    }

    private fun playAudioUrlJson(rawBody: String): String {
        return try {
            val obj = JSONObject(rawBody)
            val url = obj.optString("url", "").trim()
            if (url.isEmpty()) {
                return JSONObject().put("ok", false).put("error", "URL fehlt").toString()
            }
            val volume = obj.optString("volume", "").trim()
            val text = obj.optString("text", "").trim()
            val duration = if (obj.has("duration") && !obj.isNull("duration")) obj.optInt("duration") else null
            mainHandler.post {
                listener.onPlayAudioUrl(url, volume, text, duration)
            }
            JSONObject().put("ok", true).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Invalid JSON").toString()
        }
    }

    private fun playAudioBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Empty audio").toString()
        }
        mainHandler.post {
            listener.onPlayAudio(bytes)
        }
        return JSONObject().put("ok", true).put("bytes", bytes.size).toString()
    }

    private fun applyDisplayJson(rawBody: String): String {
        return try {
            val obj = JSONObject(rawBody)
            val displayEnabled = obj.optBoolean("displayEnabled", prefs.displayEnabled)
            val screenPowerEnabled = obj.optBoolean("screenPowerEnabled", prefs.screenPowerEnabled)
            val brightness = obj.optDouble("brightness", prefs.brightness.toDouble()).toFloat().coerceIn(0.01f, 1f)
            val clockVisible = obj.optBoolean("clockVisible", prefs.clockVisible)
            val clockZone = if (obj.has("clockZone")) {
                MirrorZone.fromString(obj.optString("clockZone"))
            } else {
                prefs.clockZone
            }
            prefs.displayEnabled = displayEnabled
            prefs.screenPowerEnabled = screenPowerEnabled
            prefs.brightness = brightness
            prefs.clockVisible = clockVisible
            prefs.clockZone = clockZone
            if (obj.has("pixelShiftEnabled")) {
                prefs.pixelShiftEnabled = obj.optBoolean("pixelShiftEnabled", prefs.pixelShiftEnabled)
            }
            if (obj.has("touchModeEnabled")) {
                prefs.touchModeEnabled = obj.optBoolean("touchModeEnabled", prefs.touchModeEnabled)
            }
            if (obj.has("monochromeModeEnabled")) {
                prefs.monochromeModeEnabled = obj.optBoolean("monochromeModeEnabled", prefs.monochromeModeEnabled)
            }
            if (obj.has("widgetTheme")) {
                prefs.widgetTheme = WidgetTheme.fromString(obj.optString("widgetTheme"))
            }
            if (obj.has("fontScale")) {
                prefs.fontScale = obj.optDouble("fontScale", prefs.fontScale.toDouble()).toFloat()
            }
            if (obj.has("messageTimeoutSeconds")) {
                prefs.messageTimeoutSeconds = obj.optInt("messageTimeoutSeconds", prefs.messageTimeoutSeconds)
            }
            if (obj.has("messagePosition")) {
                prefs.messagePosition = obj.optString("messagePosition", prefs.messagePosition)
            }

            mainHandler.post {
                listener.onDisplayControlUpdated(displayEnabled, brightness, clockVisible, clockZone)
            }
            JSONObject().put("ok", true).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Invalid JSON").toString()
        }
    }

    private fun fetchHaEntitiesJson(): String {
        val rawUrl = prefs.haUrl
        val token = prefs.haToken
        if (rawUrl.isBlank() || token.isBlank()) {
            return JSONObject().put("ok", false).put("error", "HA URL oder Token fehlt").toString()
        }
        val wsUrl = HaMessageParser.normalizeWebSocketUrl(rawUrl)
        val httpBase = wsUrl
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)
            .removeSuffix("/api/websocket")

        return try {
            val req = Request.Builder()
                .url("$httpBase/api/states")
                .header("Authorization", "Bearer $token")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return JSONObject()
                        .put("ok", false)
                        .put("error", "HTTP ${resp.code}")
                        .toString()
                }
                val body = resp.body?.string().orEmpty()
                val arr = JSONArray(body)
                val outArr = JSONArray()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val id = item.optString("entity_id", "")
                    if (id.isEmpty()) continue
                    val attrs = item.optJSONObject("attributes")
                    outArr.put(
                        JSONObject()
                            .put("entityId", id)
                            .put("name", attrs?.optString("friendly_name", "").orEmpty())
                            .put("state", item.optString("state", ""))
                            .put("icon", attrs?.optString("icon", "").orEmpty())
                    )
                }
                JSONObject().put("ok", true).put("entities", outArr).toString()
            }
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Verbindungsfehler").toString()
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("UTF-8")
    }

    private fun writeScreenshotResponse(output: BufferedOutputStream) {
        try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "screencap -p"))
            val pngBytes = process.inputStream.readBytes()
            val exitCode = process.waitFor()
            if (exitCode != 0 || pngBytes.isEmpty()) {
                writeResponse(output, 500, "text/plain; charset=utf-8", "Screenshot failed")
                return
            }
            val headers = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: image/png\r\n" +
                "Cache-Control: no-store\r\n" +
                "Content-Length: ${pngBytes.size}\r\n" +
                "Connection: close\r\n\r\n"
            output.write(headers.toByteArray(Charsets.US_ASCII))
            output.write(pngBytes)
            output.flush()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to capture screenshot", e)
            writeResponse(output, 500, "text/plain; charset=utf-8", e.message ?: "Screenshot error")
        }
    }

    private fun writeResponse(
        output: BufferedOutputStream,
        status: Int,
        contentType: String,
        body: String
    ) {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val statusText = if (status == 200) "OK" else "Not Found"
        val headers = "HTTP/1.1 $status $statusText\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bodyBytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.US_ASCII))
        output.write(bodyBytes)
        output.flush()
    }

    companion object {
        private const val TAG = "MirrorWebServer"
        const val DEFAULT_PORT = 8080
        private const val MAX_BODY_BYTES = 2_097_152

        fun getLocalIpAddress(): String? {
            return try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    for (addr in intf.inetAddresses) {
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            return addr.hostAddress
                        }
                    }
                }
                null
            } catch (_: Exception) {
                null
            }
        }

        private val HTML_PAGE = """
<!DOCTYPE html>
<html lang="de">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>HA Magic Mirror</title>
<style>
  body { background:#0b0b0b; color:#f2f2f2; font-family:system-ui,-apple-system,sans-serif; margin:0; padding:24px; }
  .wrap { max-width:760px; margin:0 auto; }
  h1 { font-weight:300; margin:0 0 6px; }
  .sub { color:#888; font-size:14px; margin-bottom:24px; }
  .card { background:#151515; border:1px solid #262626; border-radius:10px; padding:18px; margin-bottom:18px; }
  h2 { font-size:16px; margin:0 0 12px; color:#fff; }
  label { display:block; font-size:13px; color:#aaa; margin:10px 0 4px; }
  input, select { width:100%; box-sizing:border-box; background:#0b0b0b; color:#fff; border:1px solid #333; border-radius:6px; padding:9px 10px; font-size:14px; }
  .row { display:flex; gap:10px; align-items:center; flex-wrap:wrap; }
  .row > * { flex:1; min-width:120px; }
  button { background:#2a6df4; color:#fff; border:none; border-radius:6px; padding:10px 16px; font-size:14px; cursor:pointer; }
  button.sec { background:#2a2a2a; }
  button.del { background:#6e2222; flex:0 0 auto; min-width:auto; padding:8px 12px; }
  button.ord { background:#2a2a2a; flex:0 0 auto; min-width:auto; padding:8px 10px; }
  .widget-actions { display:flex; gap:4px; }
  .widget-item { display:grid; grid-template-columns:2fr 1.1fr 1.1fr 1.1fr 1.1fr auto; gap:8px; margin-bottom:8px; align-items:center; }
  .zone-board { display:grid; grid-template-columns:1fr 1fr; gap:8px; margin:12px 0 14px; }
  .zone-box { background:#0d0d0d; border:1px dashed #333; border-radius:8px; padding:8px; min-height:66px; transition:border-color .15s,background .15s; }
  .zone-box.zone-center { grid-column:1 / -1; }
  .zone-box.drag-over { border-color:#4b8bff; background:#141e33; }
  .zone-title { font-size:11px; color:#888; text-transform:uppercase; letter-spacing:.04em; margin-bottom:6px; }
  .zone-chip { background:#1d1d1d; border:1px solid #333; border-radius:6px; padding:6px 9px; margin-bottom:5px; font-size:12px; cursor:pointer; user-select:none; display:flex; justify-content:space-between; align-items:center; gap:6px; transition:border-color .15s,background .15s; }
  .zone-chip:hover { border-color:#555; background:#242424; }
  .zone-chip:active { cursor:grabbing; }
  .zone-chip.spacer { border-style:dashed; color:#9ec0ff; background:#111827; }
  .zone-chip.spacer:hover { border-color:#4b8bff; background:#172238; }
  .zone-chip-mode { color:#777; font-size:11px; white-space:nowrap; }
  .zone-add-btn { width:100%; background:transparent; color:#777; border:1px dashed #2d2d2d; border-radius:6px; padding:5px 8px; font-size:14px; line-height:1; cursor:pointer; transition:border-color .15s,color .15s,background .15s; margin-top:2px; }
  .zone-add-btn:hover { border-color:#4b8bff; color:#fff; background:#141e33; }
  .modal-backdrop { position:fixed; inset:0; background:rgba(0,0,0,.72); display:none; align-items:center; justify-content:center; padding:16px; z-index:1000; }
  .modal-backdrop.open { display:flex; }
  .modal-card { width:100%; max-width:520px; background:#161616; border:1px solid #303030; border-radius:12px; padding:18px; box-shadow:0 20px 60px rgba(0,0,0,.6); max-height:90vh; overflow-y:auto; }
  .modal-card.wide { max-width:780px; }
  .modal-form-grid { display:grid; grid-template-columns:1fr 1fr; gap:18px; align-items:start; }
  .modal-form-grid.single { grid-template-columns:1fr; }
  .modal-form-right { border-left:1px solid #262626; padding-left:18px; }
  .modal-form-right > div { border-top:none !important; margin-top:0 !important; padding-top:0 !important; }
  @media(max-width:680px){
    .modal-form-grid { grid-template-columns:1fr; gap:8px; }
    .modal-form-right { border-left:none; padding-left:0; border-top:1px solid #262626; padding-top:10px; }
  }
  .modal-card h3 { margin:0; font-size:16px; font-weight:500; color:#fff; }
  .modal-head { display:flex; align-items:center; justify-content:space-between; gap:10px; margin-bottom:10px; }
  .mode-grid { display:grid; grid-template-columns:repeat(3, 1fr); gap:8px; margin-top:8px; }
  @media(max-width:480px){ .mode-grid{ grid-template-columns:repeat(2, 1fr); } }
  .mode-card { background:#101010; border:1px solid #2d2d2d; border-radius:8px; padding:12px 8px; text-align:center; cursor:pointer; display:flex; flex-direction:column; align-items:center; gap:6px; color:#ddd; font-size:12px; transition:border-color .15s,background .15s,transform .1s; }
  .mode-card:hover { border-color:#4b8bff; background:#141e33; color:#fff; transform:translateY(-1px); }
  .mode-card.active { border-color:#4b8bff; background:#141e33; }
  .mode-icon { font-size:22px; line-height:1; }
  .filter-hint { font-size:11px; color:#777; margin-top:4px; }
  .modal-actions { display:flex; gap:8px; justify-content:space-between; margin-top:16px; }
  .modal-actions-right { display:flex; gap:8px; }
  .profile-bar { display:flex; gap:8px; align-items:center; flex-wrap:wrap; margin-bottom:10px; }
  @media(max-width:640px){ .zone-board{ grid-template-columns:1fr; } }
  .status { font-size:13px; color:#8fd18f; margin-left:10px; }
  .pill { display:inline-block; background:#222; border:1px solid #333; padding:3px 8px; border-radius:999px; font-size:12px; color:#ccc; }
</style>
</head>
<body>
<div class="wrap">
  <h1>HA Magic Mirror</h1>
  <div class="sub">Status: <span id="haStatus" class="pill">Lade…</span></div>

  <div class="card">
    <div class="row" style="margin-bottom:10px">
      <h2 style="margin:0">Live-Vorschau (Screenshot)</h2>
      <button type="button" class="sec" style="flex:0 0 auto" onclick="refreshScreenshot()">Aktualisieren</button>
      <label style="margin:0;flex:0 0 auto;white-space:nowrap"><input type="checkbox" id="autoPreview" style="width:auto" onchange="toggleAutoPreview(this.checked)"> Alle 3 s</label>
    </div>
    <img id="mirrorPreview" alt="Spiegel-Vorschau" style="width:100%;max-height:420px;object-fit:contain;background:#000;border:1px solid #262626;border-radius:8px;display:block" src="/api/screenshot">
  </div>

  <div class="card">
    <h2>Display-Steuerung (Live)</h2>
    <div class="row" style="margin-bottom:10px">
      <button type="button" onclick="sendSoftPower('on')">Sanft einschalten</button>
      <button type="button" class="sec" onclick="sendSoftPower('off')">Sanft ausschalten</button>
    </div>
    <div class="row">
      <label><input type="checkbox" id="screenPowerEnabled" style="width:auto" onchange="sendDisplayUpdate()"> Bildschirm an (Hardware)</label>
      <label><input type="checkbox" id="displayEnabled" style="width:auto" onchange="sendDisplayUpdate()"> Bedienelemente anzeigen (UI)</label>
      <label><input type="checkbox" id="clockVisible" style="width:auto" onchange="sendDisplayUpdate()"> Uhrzeit &amp; Datum</label>
      <div>
        <label>Uhr-Position</label>
        <select id="clockZone" onchange="sendDisplayUpdate()">
          <option value="TOP_LEFT">Oben Links (TOP_LEFT)</option>
          <option value="TOP_RIGHT">Oben Rechts (TOP_RIGHT)</option>
          <option value="BOTTOM_LEFT">Unten Links (BOTTOM_LEFT)</option>
          <option value="BOTTOM_RIGHT">Unten Rechts (BOTTOM_RIGHT)</option>
          <option value="CENTER">Mitte (CENTER)</option>
        </select>
      </div>
      <div>
        <label>Helligkeit: <span id="brightVal">100%</span></label>
        <input type="range" id="brightness" min="1" max="100" value="100" oninput="onBrightnessInput(this.value)">
      </div>
    </div>
    <div class="row" style="margin-top:10px">
      <label><input type="checkbox" id="pixelShiftEnabled" style="width:auto" onchange="sendDisplayUpdate()"> Burn-In-Schutz (Pixel-Shift)</label>
      <label><input type="checkbox" id="touchModeEnabled" style="width:auto" onchange="sendDisplayUpdate()"> Touch-Modus</label>
      <label><input type="checkbox" id="monochromeModeEnabled" style="width:auto" onchange="sendDisplayUpdate()"> Schwarz-Weiß-Modus</label>
      <div>
        <label>Widget-Theme</label>
        <select id="widgetTheme" onchange="sendDisplayUpdate()">
          <option value="CLASSIC">Classic</option>
          <option value="MATERIAL_EXPRESSIVE">Material Expressive</option>
        </select>
      </div>
      <div>
        <label>Schriftgröße</label>
        <select id="fontScale" onchange="sendDisplayUpdate()">
          <option value="0.82">Klein (0.82×)</option>
          <option value="1">Normal (1.0×)</option>
          <option value="1.22">Groß (1.22×)</option>
        </select>
      </div>
      <div>
        <label>Nachrichten-Position</label>
        <select id="messagePosition" onchange="sendDisplayUpdate()">
          <option value="TOP">Oben (Slide von oben)</option>
          <option value="BOTTOM">Unten (Slide von unten)</option>
        </select>
      </div>
    </div>
  </div>

  <div class="card">
    <h2>App-Update (OTA via GitHub Releases)</h2>
    <div id="updateStatus" class="muted" style="margin-bottom:8px">Lade Update-Status…</div>
    <div class="row" style="gap:8px;align-items:center">
      <button type="button" onclick="checkAppUpdate()">Auf Update prüfen</button>
      <button type="button" id="installUpdateBtn" onclick="installAppUpdate()" disabled>Update installieren</button>
    </div>
  </div>

  <div class="card">
    <h2>ESPHome Verbindung</h2>
    <label>Gerätename (mDNS / Port 6053)</label>
    <input id="deviceName" placeholder="ha-magic-mirror">
    <label>Encryption Key (32-Byte Base64)</label>
    <div class="row">
      <input id="encryptionKey">
      <button type="button" class="sec" style="flex:0 0 auto" onclick="copyKey()">Kopieren</button>
    </div>
  </div>

  <div class="card">
    <h2>Home Assistant Verbindung</h2>
    <label>Home Assistant URL (z. B. http://192.168.1.136:8123)</label>
    <input id="haUrl" placeholder="http://192.168.1.136:8123">
    <label>Long-Lived Access Token</label>
    <input id="haToken" type="password" placeholder="eyJhbGciOi...">
  </div>

  <div class="card">
    <div class="row" style="margin-bottom:10px">
      <h2 style="margin:0">Angezeigte Entities (Widgets)</h2>
      <button type="button" class="sec" style="flex:0 0 auto" onclick="loadHaEntities()">Entities aus HA laden</button>
    </div>
    <div class="profile-bar">
      <span style="font-size:13px;color:#aaa">Layout-Profil:</span>
      <select id="layoutProfile" style="width:auto;min-width:140px" onchange="switchProfile(this.value)">
        <option value="Alltag">Alltag</option>
        <option value="Morgen">Morgen</option>
        <option value="Nacht">Nacht</option>
      </select>
      <button type="button" class="sec" style="flex:0 0 auto" onclick="copyCurrentProfilePrompt()">In anderes Profil kopieren…</button>
    </div>
    <div id="zoneBoard" class="zone-board"></div>
    <datalist id="haEntitiesList"></datalist>
  </div>

  <div id="widgetModal" class="modal-backdrop" onclick="if(event.target===this) closeWidgetModal()">
    <div class="modal-card">
      <div class="modal-head">
        <h3 id="widgetModalTitle">Widget bearbeiten</h3>
        <button type="button" class="sec" id="btnBackToMode" style="padding:6px 10px;font-size:12px;display:none" onclick="showModeStep()">← Modus ändern</button>
      </div>
      <div id="widgetStepMode" style="display:none">
        <div style="font-size:13px;color:#aaa">Wähle zuerst den Widget-Typ:</div>
        <div id="modeGrid" class="mode-grid"></div>
        <div class="modal-actions" style="justify-content:flex-end">
          <button type="button" class="sec" onclick="closeWidgetModal()">Abbrechen</button>
        </div>
      </div>
      <div id="widgetStepForm">
        <div id="modalFormGrid" class="modal-form-grid">
          <div class="modal-form-left">
            <label id="editEntityLabel">Entity-ID</label>
            <input id="editEntityId" list="haEntitiesList" placeholder="entity_id">
            <div id="entityFilterHint" class="filter-hint"></div>
            <label id="editLabelCaption">Label (optional)</label>
            <input id="editLabel" placeholder="Label (optional)">
            <div id="iconOverrideGroup">
              <label>Icon-Override (optional, z. B. mdi:thermometer)</label>
              <input id="editIconOverride" placeholder="mdi:icon (optional)">
            </div>
            <label>Zone</label>
            <select id="editZone">
              <option value="TOP_LEFT">Oben Links (TOP_LEFT)</option>
              <option value="TOP_RIGHT">Oben Rechts (TOP_RIGHT)</option>
              <option value="CENTER">Mitte (CENTER)</option>
              <option value="BOTTOM_LEFT">Unten Links (BOTTOM_LEFT)</option>
              <option value="BOTTOM_RIGHT">Unten Rechts (BOTTOM_RIGHT)</option>
            </select>
            <label>Display-Modus</label>
            <select id="editDisplayMode" onchange="onModalModeChanged(this.value)"></select>
          </div>
          <div id="modeSpecificOptions" class="modal-form-right"></div>
        </div>
        <div class="modal-actions">
          <button type="button" class="del" id="btnDeleteWidget" onclick="deleteWidgetFromModal()">Löschen</button>
          <div class="modal-actions-right">
            <button type="button" class="sec" onclick="closeWidgetModal()">Abbrechen</button>
            <button type="button" onclick="saveWidgetFromModal()">Übernehmen</button>
          </div>
        </div>
      </div>
    </div>
  </div>

  <div class="row">
    <button type="button" onclick="saveConfig()">Speichern &amp; Anwenden</button>
    <span id="saveMsg" class="status"></span>
  </div>

  <div class="card" style="margin-top:18px">
    <h2>Konfigurations-Backup</h2>
    <div class="row">
      <button type="button" class="sec" onclick="exportBackup()">Backup exportieren (.json)</button>
      <label style="margin:0">
        <input type="file" id="importFile" accept=".json,application/json" style="display:none" onchange="importBackup(this)">
        <button type="button" class="sec" style="width:100%" onclick="document.getElementById('importFile').click()">Backup importieren</button>
      </label>
    </div>
  </div>
</div>

<script>
const ZONES = ['TOP_LEFT', 'TOP_RIGHT', 'BOTTOM_LEFT', 'BOTTOM_RIGHT', 'CENTER'];
const MODES = [
  ['AUTO', 'Auto', '✨'],
  ['VALUE', 'Wert', '🔢'],
  ['GRAPH', 'Graph (24h)', '📈'],
  ['WEATHER', 'Wetter', '🌤️'],
  ['CALENDAR_LIST', 'Kalender', '📅'],
  ['COUNTDOWN', 'Countdown', '⏳'],
  ['TODO_LIST', 'To-Do-Liste', '✅'],
  ['MEDIA_PLAYER', 'Mediaplayer', '🎵'],
  ['CLIMATE', 'Klima / Heizung', '🌡️'],
  ['ACTION_TILE', 'Schalter / Szene', '⚡'],
  ['CAMERA_POPUP', 'Kamera', '📷'],
  ['LIGHT_TOGGLE', 'Licht (Touch)', '💡'],
  ['TIMER', 'Timer', '⏱️'],
  ['TIMER_LIST', 'Timer-Liste', '⏲️'],
  ['SPACER', 'Abstand', '↕️']
];
const MODE_DOMAINS = {
  VALUE: ['sensor.', 'binary_sensor.', 'number.', 'input_number.'],
  GRAPH: ['sensor.', 'number.', 'input_number.'],
  WEATHER: ['weather.'],
  CALENDAR_LIST: ['calendar.'],
  COUNTDOWN: ['calendar.', 'sensor.', 'input_datetime.'],
  TODO_LIST: ['todo.'],
  MEDIA_PLAYER: ['media_player.'],
  CLIMATE: ['climate.'],
  ACTION_TILE: ['switch.', 'scene.', 'script.', 'button.', 'input_boolean.'],
  CAMERA_POPUP: ['camera.'],
  LIGHT_TOGGLE: ['light.'],
  TIMER: ['timer.'],
  TIMER_LIST: ['timer_list.', 'timer.']
};
let cachedHaEntities = [];
let brightTimer = null;
let isDraggingBright = false;

const brightEl = document.getElementById('brightness');
brightEl.addEventListener('pointerdown', () => { isDraggingBright = true; });
window.addEventListener('pointerup', () => { isDraggingBright = false; });

function onBrightnessInput(val) {
  document.getElementById('brightVal').textContent = val + '%';
  clearTimeout(brightTimer);
  brightTimer = setTimeout(sendDisplayUpdate, 60);
}

let autoPreviewTimer = null;
function refreshScreenshot() {
  const img = document.getElementById('mirrorPreview');
  if (img) img.src = '/api/screenshot?t=' + Date.now();
}
function toggleAutoPreview(enabled) {
  if (autoPreviewTimer) { clearInterval(autoPreviewTimer); autoPreviewTimer = null; }
  if (enabled) {
    refreshScreenshot();
    autoPreviewTimer = setInterval(refreshScreenshot, 3000);
  }
}

async function sendSoftPower(action) {
  await fetch('/api/soft-power', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({action})
  });
  setTimeout(syncDisplayState, 450);
}

async function sendDisplayUpdate() {
  const payload = {
    screenPowerEnabled: document.getElementById('screenPowerEnabled').checked,
    displayEnabled: document.getElementById('displayEnabled').checked,
    clockVisible: document.getElementById('clockVisible').checked,
    clockZone: document.getElementById('clockZone').value,
    pixelShiftEnabled: document.getElementById('pixelShiftEnabled').checked,
    touchModeEnabled: document.getElementById('touchModeEnabled').checked,
    monochromeModeEnabled: document.getElementById('monochromeModeEnabled').checked,
    widgetTheme: document.getElementById('widgetTheme').value,
    fontScale: Number(document.getElementById('fontScale').value) || 1,
    messagePosition: document.getElementById('messagePosition').value,
    brightness: Number(document.getElementById('brightness').value) / 100
  };
  await fetch('/api/display', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify(payload)
  });
}

async function syncDisplayState() {
  if (isDraggingBright) return;
  try {
    const res = await fetch('/api/config');
    const cfg = await res.json();
    document.getElementById('screenPowerEnabled').checked = cfg.screenPowerEnabled !== false;
    document.getElementById('displayEnabled').checked = !!cfg.displayEnabled;
    document.getElementById('clockVisible').checked = !!cfg.clockVisible;
    if (cfg.clockZone) document.getElementById('clockZone').value = cfg.clockZone;
    document.getElementById('pixelShiftEnabled').checked = cfg.pixelShiftEnabled !== false;
    document.getElementById('touchModeEnabled').checked = cfg.touchModeEnabled !== false;
    document.getElementById('monochromeModeEnabled').checked = cfg.monochromeModeEnabled !== false;
  if (cfg.widgetTheme) document.getElementById('widgetTheme').value = cfg.widgetTheme;
    if (cfg.fontScale) document.getElementById('fontScale').value = String(cfg.fontScale);
    if (cfg.messagePosition) document.getElementById('messagePosition').value = cfg.messagePosition;
    const b = Math.round((cfg.brightness || 1) * 100);
    document.getElementById('brightness').value = b;
    document.getElementById('brightVal').textContent = b + '%';
    document.getElementById('haStatus').textContent = cfg.haStatus || 'Nicht verbunden';
  } catch (_) {}
  syncUpdateState();
}

async function syncUpdateState() {
  try {
    const res = await fetch('/api/update');
    const st = await res.json();
    const el = document.getElementById('updateStatus');
    const btn = document.getElementById('installUpdateBtn');
    if (el) {
      const pct = st.inProgress && st.hasProgress ? ' (' + Math.round(st.progress) + '%)' : '';
      const mode = st.installMode ? ' • Modus: ' + st.installMode : '';
      const msg = st.statusMessage ? ' — ' + st.statusMessage : '';
      el.textContent = 'Installiert: ' + st.currentVersion + ' • Neueste: ' + st.latestVersion + pct + mode + msg;
    }
    if (btn) {
      btn.disabled = !st.hasUpdate || st.inProgress;
    }
  } catch (_) {}
}

async function checkAppUpdate() {
  await fetch('/api/update/check', { method: 'POST' });
  setTimeout(syncUpdateState, 800);
}

async function installAppUpdate() {
  await fetch('/api/update/install', { method: 'POST' });
  setTimeout(syncUpdateState, 500);
}

const ZONE_LABELS = {
  TOP_LEFT: 'Oben Links',
  TOP_RIGHT: 'Oben Rechts',
  CENTER: 'Mitte',
  BOTTOM_LEFT: 'Unten Links',
  BOTTOM_RIGHT: 'Unten Rechts'
};
let widgetsState = [];
let draggedIdx = null;
let editingIdx = -1;

(function initModalModes() {
  const sel = document.getElementById('editDisplayMode');
  if (sel) {
    sel.innerHTML = MODES.map(m => '<option value="'+m[0]+'">'+m[2]+' '+m[1]+'</option>').join('');
  }
  const grid = document.getElementById('modeGrid');
  if (grid) {
    grid.innerHTML = MODES.map(m =>
      '<button type="button" class="mode-card" data-mode="'+m[0]+'" onclick="selectModeFromGrid(\''+m[0]+'\')">' +
      '<span class="mode-icon">'+m[2]+'</span><span>'+m[1]+'</span></button>'
    ).join('');
  }
  window.addEventListener('keydown', e => {
    if (e.key === 'Escape') closeWidgetModal();
  });
})();

function renderFilteredEntityDatalist(mode) {
  const dl = document.getElementById('haEntitiesList');
  const hint = document.getElementById('entityFilterHint');
  const domains = MODE_DOMAINS[mode];
  let extras = '';
  if (mode === 'SPACER') {
    extras = '<option value="spacer:24">Abstand 24 dp</option><option value="spacer:32">Abstand 32 dp</option><option value="spacer:48">Abstand 48 dp</option>';
    dl.innerHTML = extras;
    if (hint) hint.textContent = 'Tipp: "spacer:32" oder Höhe in dp ins Label-Feld eintragen.';
    return;
  }
  if (mode === 'TIMER_LIST') {
    extras =
      '<option value="timer.*">Alle aktiven Timer (timer.*)</option>' +
      '<option value="timer_list.*">Alle Timer-Listen (timer_list.*)</option>' +
      '<option value="timer.*, timer_list.*">Alle Timer &amp; Timer-Listen kombiniert</option>';
  } else if (mode === 'AUTO') {
    extras =
      '<option value="spacer:32">Abstand (Spacer)</option>' +
      '<option value="timer.*">Alle aktiven Timer (timer.*)</option>' +
      '<option value="timer_list.*">Alle Timer-Listen (timer_list.*)</option>';
  }
  const filtered = domains
    ? cachedHaEntities.filter(e => domains.some(d => e.entityId.startsWith(d)))
    : cachedHaEntities;
  dl.innerHTML = extras + filtered.map(e =>
    '<option value="'+esc(e.entityId)+'">'+esc(e.name || e.entityId)+' ('+esc(e.state)+')</option>'
  ).join('');
  if (hint) {
    if (cachedHaEntities.length === 0) {
      hint.textContent = 'Noch keine Entities geladen — werden beim Öffnen automatisch geladen.';
    } else if (domains) {
      hint.textContent = filtered.length + ' passende Entities vorgefiltert (' + domains.join(', ') + ').';
    } else {
      hint.textContent = filtered.length + ' Entities verfügbar.';
    }
  }
}

function renderModeSpecificOptions(mode, opts) {
  const container = document.getElementById('modeSpecificOptions');
  if (!container) return;
  const o = opts || {};
  if (mode === 'VALUE') {
    const fmt = o.valueFormat || 'INLINE';
    const dec = o.decimals || '';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Anzeige-Format</label>' +
        '<select id="optValueFormat">' +
          '<option value="INLINE"'+(fmt==='INLINE'?' selected':'')+'>Label + Wert nebeneinander</option>' +
          '<option value="VALUE_ONLY"'+(fmt==='VALUE_ONLY'?' selected':'')+'>Nur Wert (Label ausblenden)</option>' +
          '<option value="STACKED"'+(fmt==='STACKED'?' selected':'')+'>Label klein über Wert</option>' +
        '</select>' +
        '<label>Nachkommastellen</label>' +
        '<select id="optDecimals">' +
          '<option value=""'+(dec===''?' selected':'')+'>Auto (wie aus HA)</option>' +
          '<option value="0"'+(dec==='0'?' selected':'')+'>0 (ganzzahlig)</option>' +
          '<option value="1"'+(dec==='1'?' selected':'')+'>1 Nachkommastelle</option>' +
          '<option value="2"'+(dec==='2'?' selected':'')+'>2 Nachkommastellen</option>' +
        '</select>' +
        '<label>Einheit überschreiben (leer = HA, "-" = ausblenden)</label>' +
        '<input id="optUnitOverride" placeholder="z. B. °C, Schritte oder -" value="'+esc(o.unitOverride || '')+'">' +
        '<label>Wert-Übersetzung (Mapping, kommagetrennt)</label>' +
        '<input id="optValueMap" placeholder="z. B. on=An, off=Aus, home=Zuhause" value="'+esc(o.valueMap || '')+'">' +
      '</div>';
    return;
  }
  if (mode === 'GRAPH') {
    const hrs = o.graphHours || '24';
    const showCur = o.showCurrent !== 'false';
    const showMM = o.showMinMax !== 'false';
    const sz = o.graphSize || 'NORMAL';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Zeitraum</label>' +
        '<select id="optGraphHours">' +
          '<option value="6"'+(hrs==='6'?' selected':'')+'>6 Stunden</option>' +
          '<option value="12"'+(hrs==='12'?' selected':'')+'>12 Stunden</option>' +
          '<option value="24"'+(hrs==='24'?' selected':'')+'>24 Stunden</option>' +
          '<option value="48"'+(hrs==='48'?' selected':'')+'>48 Stunden</option>' +
          '<option value="168"'+(hrs==='168'?' selected':'')+'>7 Tage</option>' +
        '</select>' +
        '<label>Größe</label>' +
        '<select id="optGraphSize">' +
          '<option value="COMPACT"'+(sz==='COMPACT'?' selected':'')+'>Kompakt (220×70 dp)</option>' +
          '<option value="NORMAL"'+(sz==='NORMAL'?' selected':'')+'>Normal (280×96 dp)</option>' +
          '<option value="LARGE"'+(sz==='LARGE'?' selected':'')+'>Groß (360×135 dp)</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optShowCurrent" style="width:auto"'+(showCur?' checked':'')+'> Aktuellen Wert anzeigen</label>' +
        '<label><input type="checkbox" id="optShowMinMax" style="width:auto"'+(showMM?' checked':'')+'> Min-/Max-Werte anzeigen</label>' +
      '</div>';
    return;
  }
  if (mode === 'WEATHER') {
    const days = o.weatherDays || '5';
    const layout = o.forecastLayout || 'VERTICAL';
    const showCond = o.showCondition === 'true';
    const showDet = o.showDetails === 'true';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Vorhersage-Tage</label>' +
        '<select id="optWeatherDays">' +
          '<option value="0"'+(days==='0'?' selected':'')+'>0 (nur aktuell)</option>' +
          '<option value="3"'+(days==='3'?' selected':'')+'>3 Tage</option>' +
          '<option value="5"'+(days==='5'?' selected':'')+'>5 Tage</option>' +
          '<option value="7"'+(days==='7'?' selected':'')+'>7 Tage</option>' +
        '</select>' +
        '<label>Vorhersage-Layout</label>' +
        '<select id="optForecastLayout">' +
          '<option value="VERTICAL"'+(layout==='VERTICAL'?' selected':'')+'>Vertikal (untereinander)</option>' +
          '<option value="HORIZONTAL"'+(layout==='HORIZONTAL'?' selected':'')+'>Horizontal (nebeneinander)</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optShowCondition" style="width:auto"'+(showCond?' checked':'')+'> Aktuellen Zustand anzeigen (z. B. Klar)</label>' +
        '<label><input type="checkbox" id="optShowDetails" style="width:auto"'+(showDet?' checked':'')+'> Wind &amp; Luftfeuchtigkeit anzeigen</label>' +
      '</div>';
    return;
  }
  if (mode === 'CALENDAR_LIST') {
    const maxEv = o.maxEvents || '6';
    const days = o.daysAhead || '14';
    const showEnd = o.showEndTime === 'true';
    const showLoc = o.showLocation !== 'false';
    const hideEmp = o.hideEmpty === 'true';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Max. Anzahl Termine</label>' +
        '<select id="optMaxEvents">' +
          '<option value="3"'+(maxEv==='3'?' selected':'')+'>3</option>' +
          '<option value="5"'+(maxEv==='5'?' selected':'')+'>5</option>' +
          '<option value="6"'+(maxEv==='6'?' selected':'')+'>6</option>' +
          '<option value="8"'+(maxEv==='8'?' selected':'')+'>8</option>' +
          '<option value="10"'+(maxEv==='10'?' selected':'')+'>10</option>' +
        '</select>' +
        '<label>Zeitraum (Tage voraus)</label>' +
        '<select id="optDaysAhead">' +
          '<option value="1"'+(days==='1'?' selected':'')+'>Nur heute (1 Tag)</option>' +
          '<option value="3"'+(days==='3'?' selected':'')+'>3 Tage</option>' +
          '<option value="7"'+(days==='7'?' selected':'')+'>7 Tage</option>' +
          '<option value="14"'+(days==='14'?' selected':'')+'>14 Tage</option>' +
          '<option value="30"'+(days==='30'?' selected':'')+'>30 Tage</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optShowEndTime" style="width:auto"'+(showEnd?' checked':'')+'> Endzeit anzeigen (z. B. 14:00–15:30)</label>' +
        '<label><input type="checkbox" id="optShowLocation" style="width:auto"'+(showLoc?' checked':'')+'> Ort anzeigen</label>' +
        '<label><input type="checkbox" id="optHideEmpty" style="width:auto"'+(hideEmp?' checked':'')+'> Bei keinen Terminen komplett ausblenden</label>' +
      '</div>';
    return;
  }
  if (mode === 'COUNTDOWN') {
    const maxEv = o.maxEvents || '6';
    const showDate = o.showDate === 'true';
    const hideEmp = o.hideEmpty === 'true';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Max. Anzahl Einträge</label>' +
        '<select id="optMaxEvents">' +
          '<option value="1"'+(maxEv==='1'?' selected':'')+'>1 (nur nächster)</option>' +
          '<option value="3"'+(maxEv==='3'?' selected':'')+'>3</option>' +
          '<option value="5"'+(maxEv==='5'?' selected':'')+'>5</option>' +
          '<option value="6"'+(maxEv==='6'?' selected':'')+'>6</option>' +
          '<option value="8"'+(maxEv==='8'?' selected':'')+'>8</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optShowDate" style="width:auto"'+(showDate?' checked':'')+'> Datum zusätzlich anzeigen (z. B. 23.12.)</label>' +
        '<label><input type="checkbox" id="optHideEmpty" style="width:auto"'+(hideEmp?' checked':'')+'> Bei keinen Terminen komplett ausblenden</label>' +
      '</div>';
    return;
  }
  if (mode === 'TODO_LIST') {
    const maxIt = o.maxItems || '10';
    const showDone = o.showCompleted !== 'false';
    const showDue = o.showDueDate !== 'false';
    const dueFlt = o.dueFilter || 'ALL';
    const hideEmp = o.hideEmpty === 'true';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Max. Anzahl Einträge</label>' +
        '<select id="optMaxItems">' +
          '<option value="5"'+(maxIt==='5'?' selected':'')+'>5</option>' +
          '<option value="8"'+(maxIt==='8'?' selected':'')+'>8</option>' +
          '<option value="10"'+(maxIt==='10'?' selected':'')+'>10</option>' +
          '<option value="15"'+(maxIt==='15'?' selected':'')+'>15</option>' +
          '<option value="99"'+(maxIt==='99'?' selected':'')+'>Alle</option>' +
        '</select>' +
        '<label>Fälligkeits-Filter</label>' +
        '<select id="optDueFilter">' +
          '<option value="ALL"'+(dueFlt==='ALL'?' selected':'')+'>Alle Aufgaben</option>' +
          '<option value="TODAY"'+(dueFlt==='TODAY'?' selected':'')+'>Nur fällig bis heute</option>' +
          '<option value="TOMORROW"'+(dueFlt==='TOMORROW'?' selected':'')+'>Nur fällig bis morgen</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optShowCompleted" style="width:auto"'+(showDone?' checked':'')+'> Erledigte Aufgaben anzeigen</label>' +
        '<label><input type="checkbox" id="optShowDueDate" style="width:auto"'+(showDue?' checked':'')+'> Fälligkeitsdatum anzeigen</label>' +
        '<label><input type="checkbox" id="optHideEmpty" style="width:auto"'+(hideEmp?' checked':'')+'> Bei keinen Aufgaben komplett ausblenden</label>' +
      '</div>';
    return;
  }
  if (mode === 'MEDIA_PLAYER') {
    const showCov = o.showCover !== 'false';
    const covSz = o.coverSize || '72';
    const showCtrl = o.showControls !== 'false';
    const hideIdle = o.hideWhenIdle === 'true';
    const showArt = o.showArtist !== 'false';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Cover-Größe</label>' +
        '<select id="optCoverSize">' +
          '<option value="48"'+(covSz==='48'?' selected':'')+'>Klein (48 dp)</option>' +
          '<option value="72"'+(covSz==='72'?' selected':'')+'>Normal (72 dp)</option>' +
          '<option value="96"'+(covSz==='96'?' selected':'')+'>Groß (96 dp)</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optShowCover" style="width:auto"'+(showCov?' checked':'')+'> Cover-Bild anzeigen</label>' +
        '<label><input type="checkbox" id="optShowArtist" style="width:auto"'+(showArt?' checked':'')+'> Künstler / Status anzeigen</label>' +
        '<label><input type="checkbox" id="optShowControls" style="width:auto"'+(showCtrl?' checked':'')+'> Steuerungsbuttons (Prev/Play/Next)</label>' +
        '<label><input type="checkbox" id="optHideWhenIdle" style="width:auto"'+(hideIdle?' checked':'')+'> Bei Aus / Idle komplett ausblenden</label>' +
      '</div>';
    return;
  }
  if (mode === 'CLIMATE') {
    const step = o.tempStep || '0.5';
    const ro = o.readOnly === 'true';
    const showCur = o.showCurrentTemp !== 'false';
    const showHvac = o.showHvacStatus === 'true';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Schrittweite für +/− Buttons</label>' +
        '<select id="optTempStep">' +
          '<option value="0.5"'+(step==='0.5'?' selected':'')+'>0,5 °C</option>' +
          '<option value="1.0"'+(step==='1.0'?' selected':'')+'>1,0 °C</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optReadOnly" style="width:auto"'+(ro?' checked':'')+'> Nur Anzeige (ohne +/− Buttons)</label>' +
        '<label><input type="checkbox" id="optShowCurrentTemp" style="width:auto"'+(showCur?' checked':'')+'> Aktuelle Raumtemperatur anzeigen</label>' +
        '<label><input type="checkbox" id="optShowHvacStatus" style="width:auto"'+(showHvac?' checked':'')+'> HVAC-Status anzeigen (Heizt/Kühlt/Inaktiv)</label>' +
      '</div>';
    return;
  }
  if (mode === 'ACTION_TILE') {
    const showSt = o.showStateText !== 'false';
    const icOnly = o.iconOnly === 'true';
    const fb = o.tapFeedback || 'DIM';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label style="margin-top:8px"><input type="checkbox" id="optShowStateText" style="width:auto"'+(showSt?' checked':'')+'> Status-Text (: An / : Aus) anzeigen</label>' +
        '<label><input type="checkbox" id="optIconOnly" style="width:auto"'+(icOnly?' checked':'')+'> Nur Icon anzeigen</label>' +
        '<label>Eigener „An“-Text (optional)</label>' +
        '<input id="optOnText" placeholder="z. B. An, Offen, Aktiv" value="'+esc(o.onText || '')+'">' +
        '<label>Eigener „Aus“-Text (optional)</label>' +
        '<input id="optOffText" placeholder="z. B. Aus, Zu, Inaktiv" value="'+esc(o.offText || '')+'">' +
        '<label>Tipp-Feedback</label>' +
        '<select id="optTapFeedback">' +
          '<option value="DIM"'+(fb==='DIM'?' selected':'')+'>Ruhige Abdunklung</option>' +
          '<option value="PULSE"'+(fb==='PULSE'?' selected':'')+'>Kurzes Blinken / Puls</option>' +
        '</select>' +
      '</div>';
    return;
  }
  if (mode === 'CAMERA_POPUP') {
    const dur = o.popupDuration || '20';
    const icOnly = o.iconOnly === 'true';
    const autoOpen = o.autoOpenOnChange !== 'false';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Popup-Dauer (Auto-Schließen)</label>' +
        '<select id="optPopupDuration">' +
          '<option value="0"'+(dur==='0'?' selected':'')+'>Manuell (nur per Klick schließen)</option>' +
          '<option value="10"'+(dur==='10'?' selected':'')+'>10 Sekunden</option>' +
          '<option value="20"'+(dur==='20'?' selected':'')+'>20 Sekunden</option>' +
          '<option value="30"'+(dur==='30'?' selected':'')+'>30 Sekunden</option>' +
          '<option value="60"'+(dur==='60'?' selected':'')+'>60 Sekunden</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optIconOnly" style="width:auto"'+(icOnly?' checked':'')+'> Nur Icon anzeigen</label>' +
        '<label><input type="checkbox" id="optAutoOpenOnChange" style="width:auto"'+(autoOpen?' checked':'')+'> Automatisch bei Statusänderung öffnen</label>' +
      '</div>';
    return;
  }
  if (mode === 'LIGHT_TOGGLE') {
    const showSt = o.showStateText !== 'false';
    const icOnly = o.iconOnly === 'true';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label style="margin-top:8px"><input type="checkbox" id="optShowStateText" style="width:auto"'+(showSt?' checked':'')+'> Status-Text (: An / : Aus) anzeigen</label>' +
        '<label><input type="checkbox" id="optIconOnly" style="width:auto"'+(icOnly?' checked':'')+'> Nur Icon anzeigen</label>' +
        '<label>Eigener „An“-Text (optional)</label>' +
        '<input id="optOnText" placeholder="z. B. An, Hell" value="'+esc(o.onText || '')+'">' +
        '<label>Eigener „Aus“-Text (optional)</label>' +
        '<input id="optOffText" placeholder="z. B. Aus, Dunkel" value="'+esc(o.offText || '')+'">' +
      '</div>';
    return;
  }
  if (mode === 'TIMER') {
    const hideIdle = o.hideWhenIdle === 'true';
    const hideLbl = o.hideLabel === 'true';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label style="margin-top:8px"><input type="checkbox" id="optHideWhenIdle" style="width:auto"'+(hideIdle?' checked':'')+'> Im Ruhezustand (Aus / idle) ausblenden</label>' +
        '<label><input type="checkbox" id="optHideLabel" style="width:auto"'+(hideLbl?' checked':'')+'> Label ausblenden (nur Icon + Zeit)</label>' +
      '</div>';
    return;
  }
  if (mode === 'TIMER_LIST') {
    const hideEmp = o.hideEmpty === 'true';
    const maxIt = o.maxItems || '99';
    const showP = o.showPaused !== 'false';
    const sortB = o.sortBy || 'REMAINING';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Max. Anzahl Timer</label>' +
        '<select id="optMaxItems">' +
          '<option value="3"'+(maxIt==='3'?' selected':'')+'>3</option>' +
          '<option value="5"'+(maxIt==='5'?' selected':'')+'>5</option>' +
          '<option value="8"'+(maxIt==='8'?' selected':'')+'>8</option>' +
          '<option value="99"'+(maxIt==='99'?' selected':'')+'>Alle</option>' +
        '</select>' +
        '<label>Sortierung</label>' +
        '<select id="optSortBy">' +
          '<option value="REMAINING"'+(sortB==='REMAINING'?' selected':'')+'>Kürzeste Restzeit zuerst</option>' +
          '<option value="NAME"'+(sortB==='NAME'?' selected':'')+'>Alphabetisch nach Name</option>' +
        '</select>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optShowPaused" style="width:auto"'+(showP?' checked':'')+'> Pausierte Timer anzeigen</label>' +
        '<label><input type="checkbox" id="optHideEmpty" style="width:auto"'+(hideEmp?' checked':'')+'> Bei keinen aktiven Timern ausblenden</label>' +
      '</div>';
    return;
  }
  if (mode === 'SPACER') {
    const entityH = (document.getElementById('editEntityId')?.value || '').split(':')[1];
    const h = o.spacerHeight || entityH || '32';
    const showDiv = o.showDivider === 'true';
    container.innerHTML =
      '<div style="border-top:1px solid #262626;margin-top:12px;padding-top:6px">' +
        '<label>Höhe: <span id="optSpacerHeightVal">'+esc(h)+' dp</span></label>' +
        '<input type="range" id="optSpacerHeight" min="4" max="200" step="4" value="'+esc(h)+'" oninput="document.getElementById(\'optSpacerHeightVal\').textContent=this.value+\' dp\'; document.getElementById(\'editEntityId\').value=\'spacer:\'+this.value;">' +
        '<div style="display:flex;gap:6px;flex-wrap:wrap;margin-top:6px">' +
          [8,16,24,32,48,64,96].map(v =>
            '<button type="button" class="sec" style="padding:4px 8px;font-size:11px" onclick="document.getElementById(\'optSpacerHeight\').value='+v+';document.getElementById(\'optSpacerHeightVal\').textContent=\''+v+' dp\';document.getElementById(\'editEntityId\').value=\'spacer:'+v+'\'">'+v+'</button>'
          ).join('') +
        '</div>' +
        '<label style="margin-top:12px"><input type="checkbox" id="optShowDivider" style="width:auto"'+(showDiv?' checked':'')+'> Dezente Trennlinie anzeigen</label>' +
      '</div>';
    return;
  }
  container.innerHTML = '';
}

function collectModeSpecificOptions(mode) {
  const opts = {};
  if (mode === 'VALUE') {
    const fmt = document.getElementById('optValueFormat')?.value || '';
    const dec = document.getElementById('optDecimals')?.value || '';
    const unit = document.getElementById('optUnitOverride')?.value.trim() || '';
    const map = document.getElementById('optValueMap')?.value.trim() || '';
    if (fmt && fmt !== 'INLINE') opts.valueFormat = fmt;
    if (dec !== '') opts.decimals = dec;
    if (unit) opts.unitOverride = unit;
    if (map) opts.valueMap = map;
  } else if (mode === 'GRAPH') {
    const hrs = document.getElementById('optGraphHours')?.value || '24';
    const sz = document.getElementById('optGraphSize')?.value || 'NORMAL';
    const showCur = document.getElementById('optShowCurrent')?.checked;
    const showMM = document.getElementById('optShowMinMax')?.checked;
    if (hrs !== '24') opts.graphHours = hrs;
    if (sz !== 'NORMAL') opts.graphSize = sz;
    if (showCur === false) opts.showCurrent = 'false';
    if (showMM === false) opts.showMinMax = 'false';
  } else if (mode === 'WEATHER') {
    const days = document.getElementById('optWeatherDays')?.value || '5';
    const layout = document.getElementById('optForecastLayout')?.value || 'VERTICAL';
    const showCond = document.getElementById('optShowCondition')?.checked;
    const showDet = document.getElementById('optShowDetails')?.checked;
    if (days !== '5') opts.weatherDays = days;
    if (layout !== 'VERTICAL') opts.forecastLayout = layout;
    if (showCond === true) opts.showCondition = 'true';
    if (showDet === true) opts.showDetails = 'true';
  } else if (mode === 'CALENDAR_LIST') {
    const maxEv = document.getElementById('optMaxEvents')?.value || '6';
    const days = document.getElementById('optDaysAhead')?.value || '14';
    const showEnd = document.getElementById('optShowEndTime')?.checked;
    const showLoc = document.getElementById('optShowLocation')?.checked;
    const hideEmp = document.getElementById('optHideEmpty')?.checked;
    if (maxEv !== '6') opts.maxEvents = maxEv;
    if (days !== '14') opts.daysAhead = days;
    if (showEnd === true) opts.showEndTime = 'true';
    if (showLoc === false) opts.showLocation = 'false';
    if (hideEmp === true) opts.hideEmpty = 'true';
  } else if (mode === 'COUNTDOWN') {
    const maxEv = document.getElementById('optMaxEvents')?.value || '6';
    const showDate = document.getElementById('optShowDate')?.checked;
    const hideEmp = document.getElementById('optHideEmpty')?.checked;
    if (maxEv !== '6') opts.maxEvents = maxEv;
    if (showDate === true) opts.showDate = 'true';
    if (hideEmp === true) opts.hideEmpty = 'true';
  } else if (mode === 'TODO_LIST') {
    const maxIt = document.getElementById('optMaxItems')?.value || '10';
    const dueFlt = document.getElementById('optDueFilter')?.value || 'ALL';
    const showDone = document.getElementById('optShowCompleted')?.checked;
    const showDue = document.getElementById('optShowDueDate')?.checked;
    const hideEmp = document.getElementById('optHideEmpty')?.checked;
    if (maxIt !== '10') opts.maxItems = maxIt;
    if (dueFlt !== 'ALL') opts.dueFilter = dueFlt;
    if (showDone === false) opts.showCompleted = 'false';
    if (showDue === false) opts.showDueDate = 'false';
    if (hideEmp === true) opts.hideEmpty = 'true';
  } else if (mode === 'MEDIA_PLAYER') {
    const showCov = document.getElementById('optShowCover')?.checked;
    const covSz = document.getElementById('optCoverSize')?.value || '72';
    const showCtrl = document.getElementById('optShowControls')?.checked;
    const hideIdle = document.getElementById('optHideWhenIdle')?.checked;
    const showArt = document.getElementById('optShowArtist')?.checked;
    if (showCov === false) opts.showCover = 'false';
    if (covSz !== '72') opts.coverSize = covSz;
    if (showCtrl === false) opts.showControls = 'false';
    if (hideIdle === true) opts.hideWhenIdle = 'true';
    if (showArt === false) opts.showArtist = 'false';
  } else if (mode === 'CLIMATE') {
    const step = document.getElementById('optTempStep')?.value || '0.5';
    const ro = document.getElementById('optReadOnly')?.checked;
    const showCur = document.getElementById('optShowCurrentTemp')?.checked;
    const showHvac = document.getElementById('optShowHvacStatus')?.checked;
    if (step !== '0.5') opts.tempStep = step;
    if (ro === true) opts.readOnly = 'true';
    if (showCur === false) opts.showCurrentTemp = 'false';
    if (showHvac === true) opts.showHvacStatus = 'true';
  } else if (mode === 'ACTION_TILE') {
    const showSt = document.getElementById('optShowStateText')?.checked;
    const icOnly = document.getElementById('optIconOnly')?.checked;
    const onT = document.getElementById('optOnText')?.value.trim() || '';
    const offT = document.getElementById('optOffText')?.value.trim() || '';
    const fb = document.getElementById('optTapFeedback')?.value || 'DIM';
    if (showSt === false) opts.showStateText = 'false';
    if (icOnly === true) opts.iconOnly = 'true';
    if (onT) opts.onText = onT;
    if (offT) opts.offText = offT;
    if (fb !== 'DIM') opts.tapFeedback = fb;
  } else if (mode === 'CAMERA_POPUP') {
    const dur = document.getElementById('optPopupDuration')?.value || '20';
    const icOnly = document.getElementById('optIconOnly')?.checked;
    const autoOpen = document.getElementById('optAutoOpenOnChange')?.checked;
    if (dur !== '20') opts.popupDuration = dur;
    if (icOnly === true) opts.iconOnly = 'true';
    if (autoOpen === false) opts.autoOpenOnChange = 'false';
  } else if (mode === 'LIGHT_TOGGLE') {
    const showSt = document.getElementById('optShowStateText')?.checked;
    const icOnly = document.getElementById('optIconOnly')?.checked;
    const onT = document.getElementById('optOnText')?.value.trim() || '';
    const offT = document.getElementById('optOffText')?.value.trim() || '';
    if (showSt === false) opts.showStateText = 'false';
    if (icOnly === true) opts.iconOnly = 'true';
    if (onT) opts.onText = onT;
    if (offT) opts.offText = offT;
  } else if (mode === 'TIMER') {
    const hideIdle = document.getElementById('optHideWhenIdle')?.checked;
    const hideLbl = document.getElementById('optHideLabel')?.checked;
    if (hideIdle === true) opts.hideWhenIdle = 'true';
    if (hideLbl === true) opts.hideLabel = 'true';
  } else if (mode === 'TIMER_LIST') {
    const hideEmp = document.getElementById('optHideEmpty')?.checked;
    const maxIt = document.getElementById('optMaxItems')?.value || '99';
    const showP = document.getElementById('optShowPaused')?.checked;
    const sortB = document.getElementById('optSortBy')?.value || 'REMAINING';
    if (hideEmp === true) opts.hideEmpty = 'true';
    if (maxIt !== '99') opts.maxItems = maxIt;
    if (showP === false) opts.showPaused = 'false';
    if (sortB !== 'REMAINING') opts.sortBy = sortB;
  } else if (mode === 'SPACER') {
    const h = document.getElementById('optSpacerHeight')?.value || '';
    const div = document.getElementById('optShowDivider')?.checked;
    if (h) opts.spacerHeight = h;
    if (div === true) opts.showDivider = 'true';
  }
  return opts;
}

function applyModalModeUi(mode, existingOpts) {
  const isSpacer = mode === 'SPACER';
  document.getElementById('editEntityLabel').textContent = isSpacer ? 'Spacer-ID (z. B. spacer:32)' : 'Entity-ID';
  document.getElementById('editLabelCaption').textContent = isSpacer ? 'Höhe in dp (optional, z. B. 32)' : 'Label (optional)';
  document.getElementById('editLabel').placeholder = isSpacer ? 'z. B. 32' : 'Label (optional)';
  document.getElementById('iconOverrideGroup').style.display = isSpacer ? 'none' : 'block';
  document.querySelectorAll('#modeGrid .mode-card').forEach(btn => {
    btn.classList.toggle('active', btn.dataset.mode === mode);
  });
  renderFilteredEntityDatalist(mode);
  renderModeSpecificOptions(mode, existingOpts);
  const hasOpts = (document.getElementById('modeSpecificOptions')?.innerHTML || '').trim().length > 0;
  const grid = document.getElementById('modalFormGrid');
  const card = document.querySelector('#widgetModal .modal-card');
  const rightCol = document.getElementById('modeSpecificOptions');
  if (grid) grid.classList.toggle('single', !hasOpts);
  if (card) card.classList.toggle('wide', hasOpts);
  if (rightCol) rightCol.style.display = hasOpts ? 'block' : 'none';
}

function showModeStep() {
  document.getElementById('widgetModalTitle').textContent = editingIdx < 0 ? 'Neues Widget — Schritt 1/2' : 'Widget-Typ wählen';
  document.getElementById('widgetStepMode').style.display = 'block';
  document.getElementById('widgetStepForm').style.display = 'none';
  document.getElementById('btnBackToMode').style.display = 'none';
  const card = document.querySelector('#widgetModal .modal-card');
  if (card) card.classList.remove('wide');
}

function showFormStep(mode, existingOpts) {
  document.getElementById('widgetModalTitle').textContent = editingIdx < 0 ? 'Neues Widget — Schritt 2/2' : 'Widget bearbeiten';
  document.getElementById('widgetStepMode').style.display = 'none';
  document.getElementById('widgetStepForm').style.display = 'block';
  document.getElementById('btnBackToMode').style.display = 'inline-block';
  document.getElementById('editDisplayMode').value = mode;
  applyModalModeUi(mode, existingOpts);
  if (mode !== 'SPACER' && cachedHaEntities.length === 0) {
    loadHaEntities(true).then(() => renderFilteredEntityDatalist(document.getElementById('editDisplayMode').value));
  }
  setTimeout(() => document.getElementById('editEntityId').focus(), 20);
}

function selectModeFromGrid(mode) {
  if (mode === 'SPACER' && !document.getElementById('editEntityId').value.trim()) {
    document.getElementById('editEntityId').value = 'spacer:32';
  }
  showFormStep(mode);
}

function onModalModeChanged(mode) {
  applyModalModeUi(mode);
}

function openWidgetModal(idx, defaultZone = 'TOP_RIGHT') {
  editingIdx = idx;
  const isNew = idx < 0 || idx >= widgetsState.length;
  const w = isNew
    ? {entityId:'', label:'', iconOverride:'', zone:defaultZone, displayMode:'AUTO', options:{}}
    : widgetsState[idx];
  document.getElementById('editEntityId').value = w.entityId || '';
  document.getElementById('editLabel').value = w.label || '';
  document.getElementById('editIconOverride').value = w.iconOverride || '';
  document.getElementById('editZone').value = w.zone || defaultZone;
  document.getElementById('editDisplayMode').value = w.displayMode || 'AUTO';
  document.getElementById('btnDeleteWidget').style.visibility = isNew ? 'hidden' : 'visible';
  document.getElementById('widgetModal').classList.add('open');
  if (isNew) {
    showModeStep();
    if (cachedHaEntities.length === 0) {
      loadHaEntities(true);
    }
  } else {
    showFormStep(w.displayMode || 'AUTO', w.options || {});
  }
}

function closeWidgetModal() {
  document.getElementById('widgetModal').classList.remove('open');
  editingIdx = -1;
}

function saveWidgetFromModal() {
  const entityId = document.getElementById('editEntityId').value.trim();
  if (!entityId) {
    document.getElementById('editEntityId').focus();
    return;
  }
  const mode = document.getElementById('editDisplayMode').value;
  const updated = {
    entityId,
    label: document.getElementById('editLabel').value.trim(),
    iconOverride: document.getElementById('editIconOverride').value.trim(),
    zone: document.getElementById('editZone').value,
    displayMode: mode,
    options: collectModeSpecificOptions(mode)
  };
  if (editingIdx < 0 || editingIdx >= widgetsState.length) {
    widgetsState.push(updated);
  } else {
    widgetsState[editingIdx] = updated;
  }
  closeWidgetModal();
  renderZoneBoard();
}

function deleteWidgetFromModal() {
  if (editingIdx >= 0 && editingIdx < widgetsState.length) {
    widgetsState.splice(editingIdx, 1);
  }
  closeWidgetModal();
  renderZoneBoard();
}

function renderZoneBoard() {
  const board = document.getElementById('zoneBoard');
  if (!board) return;
  const order = ['TOP_LEFT', 'TOP_RIGHT', 'CENTER', 'BOTTOM_LEFT', 'BOTTOM_RIGHT'];
  board.innerHTML = '';
  order.forEach(zone => {
    const box = document.createElement('div');
    box.className = 'zone-box' + (zone === 'CENTER' ? ' zone-center' : '');
    box.dataset.zone = zone;
    box.addEventListener('dragover', e => { e.preventDefault(); box.classList.add('drag-over'); });
    box.addEventListener('dragleave', () => box.classList.remove('drag-over'));
    box.addEventListener('drop', e => {
      e.preventDefault();
      box.classList.remove('drag-over');
      if (draggedIdx === null) return;
      const [moved] = widgetsState.splice(draggedIdx, 1);
      draggedIdx = null;
      if (!moved) return;
      moved.zone = zone;
      widgetsState.push(moved);
      renderZoneBoard();
    });
    const title = document.createElement('div');
    title.className = 'zone-title';
    title.textContent = ZONE_LABELS[zone];
    box.appendChild(title);

    widgetsState.forEach((w, idx) => {
      if (w.zone !== zone) return;
      const entityId = (w.entityId || '').trim();
      const label = (w.label || '').trim();
      const mode = w.displayMode || 'AUTO';
      const isSpacer = mode === 'SPACER' || entityId.toLowerCase() === 'spacer' || entityId.toLowerCase().startsWith('spacer:');
      const chip = document.createElement('div');
      chip.className = 'zone-chip' + (isSpacer ? ' spacer' : '');
      chip.draggable = true;
      chip.title = 'Klicken zum Bearbeiten · Ziehen zum Verschieben';
      chip.addEventListener('click', () => openWidgetModal(idx, zone));
      chip.addEventListener('dragstart', e => {
        draggedIdx = idx;
        e.dataTransfer.effectAllowed = 'move';
        e.dataTransfer.setData('text/plain', String(idx));
      });
      chip.addEventListener('dragover', e => e.preventDefault());
      chip.addEventListener('drop', e => {
        e.preventDefault();
        e.stopPropagation();
        box.classList.remove('drag-over');
        if (draggedIdx === null || draggedIdx === idx) return;
        const [moved] = widgetsState.splice(draggedIdx, 1);
        const adjustedTarget = draggedIdx < idx ? idx - 1 : idx;
        draggedIdx = null;
        if (!moved) return;
        moved.zone = zone;
        widgetsState.splice(adjustedTarget, 0, moved);
        renderZoneBoard();
      });
      const nameSpan = document.createElement('span');
      nameSpan.textContent = isSpacer
        ? ('↕ Abstand ' + (label || entityId.split(':')[1] || '24') + ' dp')
        : (label || entityId || '(leer)');
      const modeSpan = document.createElement('span');
      modeSpan.className = 'zone-chip-mode';
      modeSpan.textContent = mode;
      chip.appendChild(nameSpan);
      chip.appendChild(modeSpan);
      box.appendChild(chip);
    });

    const addBtn = document.createElement('button');
    addBtn.type = 'button';
    addBtn.className = 'zone-add-btn';
    addBtn.title = 'Neues Widget in ' + ZONE_LABELS[zone] + ' hinzufügen';
    addBtn.textContent = '+';
    addBtn.addEventListener('click', () => openWidgetModal(-1, zone));
    box.appendChild(addBtn);

    board.appendChild(box);
  });
}

async function switchProfile(profile) {
  const msg = document.getElementById('saveMsg');
  msg.textContent = 'Wechsle Profil zu ' + profile + '…';
  await fetch('/api/profile', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({profile})
  });
  setTimeout(() => { loadConfig(); refreshScreenshot(); }, 400);
}

async function copyCurrentProfilePrompt() {
  const cur = document.getElementById('layoutProfile').value;
  const target = prompt('Aktuelles Profil "' + cur + '" kopieren nach (Alltag, Morgen oder Nacht):', cur === 'Alltag' ? 'Morgen' : 'Alltag');
  if (!target) return;
  const msg = document.getElementById('saveMsg');
  msg.textContent = 'Kopiere nach ' + target + '…';
  await fetch('/api/profile', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({profile: target, copyFrom: cur})
  });
  setTimeout(() => { loadConfig(); refreshScreenshot(); }, 400);
}

function moveWidget(btn, dir) {
  const row = btn.closest('.widget-item');
  const container = row.parentElement;
  const rows = Array.from(container.children);
  const idx = rows.indexOf(row);
  const zone = row.querySelectorAll('select')[0].value;
  let targetIdx = -1;
  for (let i = idx + dir; i >= 0 && i < rows.length; i += dir) {
    if (rows[i].querySelectorAll('select')[0].value === zone) {
      targetIdx = i;
      break;
    }
  }
  if (targetIdx === -1) {
    targetIdx = idx + dir;
  }
  if (targetIdx < 0 || targetIdx >= rows.length) return;
  const targetRow = rows[targetIdx];
  if (dir < 0) {
    container.insertBefore(row, targetRow);
  } else {
    container.insertBefore(row, targetRow.nextSibling);
  }
  renderZoneBoard();
}

function sortByZone() {
  const container = document.getElementById('widgetsContainer');
  const rows = Array.from(container.children);
  rows.sort((a, b) => {
    const za = ZONES.indexOf(a.querySelectorAll('select')[0].value);
    const zb = ZONES.indexOf(b.querySelectorAll('select')[0].value);
    return za - zb;
  });
  rows.forEach(r => container.appendChild(r));
  renderZoneBoard();
}

function esc(s) { return (s||'').replace(/&/g,'&amp;').replace(/"/g,'&quot;').replace(/</g,'&lt;'); }

async function loadConfig() {
  const res = await fetch('/api/config');
  const cfg = await res.json();
  document.getElementById('deviceName').value = cfg.deviceName || '';
  document.getElementById('encryptionKey').value = cfg.encryptionKey || '';
  document.getElementById('haUrl').value = cfg.haUrl || '';
  document.getElementById('haToken').value = cfg.haToken || '';
  document.getElementById('screenPowerEnabled').checked = cfg.screenPowerEnabled !== false;
  document.getElementById('displayEnabled').checked = !!cfg.displayEnabled;
  document.getElementById('clockVisible').checked = !!cfg.clockVisible;
  document.getElementById('clockZone').value = cfg.clockZone || 'TOP_LEFT';
  document.getElementById('pixelShiftEnabled').checked = cfg.pixelShiftEnabled !== false;
  document.getElementById('touchModeEnabled').checked = cfg.touchModeEnabled !== false;
  document.getElementById('monochromeModeEnabled').checked = cfg.monochromeModeEnabled !== false;
  if (cfg.widgetTheme) document.getElementById('widgetTheme').value = cfg.widgetTheme;
  document.getElementById('fontScale').value = String(cfg.fontScale || 1);
  document.getElementById('messagePosition').value = cfg.messagePosition || 'TOP';
  if (cfg.activeProfile) document.getElementById('layoutProfile').value = cfg.activeProfile;
  const b = Math.round((cfg.brightness || 1) * 100);
  document.getElementById('brightness').value = b;
  document.getElementById('brightVal').textContent = b + '%';
  document.getElementById('haStatus').textContent = cfg.haStatus || 'Nicht verbunden';
  const c = document.getElementById('widgetsContainer');
  if (c) c.innerHTML = '';
  widgetsState = Array.isArray(cfg.widgets) ? cfg.widgets.map(w => ({
    entityId: w.entityId || '',
    label: w.label || '',
    iconOverride: w.iconOverride || '',
    zone: w.zone || 'TOP_RIGHT',
    displayMode: w.displayMode || 'AUTO',
    options: (w.options && typeof w.options === 'object') ? w.options : {}
  })) : [];
  renderZoneBoard();
}

async function saveConfig() {
  const widgets = widgetsState.filter(w => (w.entityId || '').trim().length > 0);

  const payload = {
    deviceName: document.getElementById('deviceName').value.trim(),
    encryptionKey: document.getElementById('encryptionKey').value.trim(),
    haUrl: document.getElementById('haUrl').value.trim(),
    haToken: document.getElementById('haToken').value.trim(),
    screenPowerEnabled: document.getElementById('screenPowerEnabled').checked,
    displayEnabled: document.getElementById('displayEnabled').checked,
    clockVisible: document.getElementById('clockVisible').checked,
    clockZone: document.getElementById('clockZone').value,
    pixelShiftEnabled: document.getElementById('pixelShiftEnabled').checked,
    touchModeEnabled: document.getElementById('touchModeEnabled').checked,
    monochromeModeEnabled: document.getElementById('monochromeModeEnabled').checked,
    widgetTheme: document.getElementById('widgetTheme').value,
    fontScale: Number(document.getElementById('fontScale').value) || 1,
    messagePosition: document.getElementById('messagePosition').value,
    activeProfile: document.getElementById('layoutProfile').value,
    brightness: Number(document.getElementById('brightness').value) / 100,
    widgets
  };

  const msg = document.getElementById('saveMsg');
  msg.textContent = 'Speichere…';
  const res = await fetch('/api/config', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify(payload)
  });
  const data = await res.json();
  msg.textContent = data.ok ? 'Gespeichert! Mirror aktualisiert.' : ('Fehler: ' + data.error);
  setTimeout(() => { loadConfig(); refreshScreenshot(); }, 1200);
}

async function loadHaEntities(silent = false) {
  const msg = document.getElementById('saveMsg');
  if (!silent) msg.textContent = 'Lade Entities von Home Assistant…';
  try {
    const res = await fetch('/api/ha-entities');
    const data = await res.json();
    if (!data.ok) { if (!silent) msg.textContent = 'Fehler: ' + data.error; return; }
    cachedHaEntities = data.entities || [];
    const curMode = document.getElementById('editDisplayMode')?.value || 'AUTO';
    renderFilteredEntityDatalist(curMode);
    if (!silent) msg.textContent = cachedHaEntities.length + ' Entities geladen (Autovervollständigung aktiv).';
  } catch (e) {
    if (!silent) msg.textContent = 'Fehler beim Laden der Entities.';
  }
}

function copyKey() {
  const el = document.getElementById('encryptionKey');
  navigator.clipboard?.writeText(el.value);
  document.getElementById('saveMsg').textContent = 'Key kopiert.';
}

async function exportBackup() {
  const res = await fetch('/api/config');
  const cfg = await res.json();
  delete cfg.haStatus;
  const blob = new Blob([JSON.stringify(cfg, null, 2)], {type: 'application/json'});
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = 'ha-magic-mirror-backup.json';
  a.click();
  URL.revokeObjectURL(a.href);
  document.getElementById('saveMsg').textContent = 'Backup exportiert.';
}

async function importBackup(input) {
  const file = input.files && input.files[0];
  if (!file) return;
  const msg = document.getElementById('saveMsg');
  try {
    const text = await file.text();
    const parsed = JSON.parse(text);
    const res = await fetch('/api/config', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify(parsed)
    });
    const data = await res.json();
    if (data.ok) {
      msg.textContent = 'Backup importiert & angewendet!';
      await loadConfig();
    } else {
      msg.textContent = 'Import-Fehler: ' + data.error;
    }
  } catch (e) {
    msg.textContent = 'Ungültige JSON-Datei.';
  }
  input.value = '';
}

loadConfig();
setInterval(syncDisplayState, 2000);
</script>
</body>
</html>
        """.trimIndent()
    }
}
