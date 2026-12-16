package com.example.hamagicmirror.web

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.hamagicmirror.config.MirrorPreferences
import com.example.hamagicmirror.ha.HaMessageParser
import com.example.hamagicmirror.model.MirrorWidgetConfig
import com.example.hamagicmirror.model.MirrorZone
import com.example.hamagicmirror.model.WidgetDisplayMode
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
        fun onPlayAudio(audioBytes: ByteArray) {}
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
                method == "POST" && path == "/api/display" -> {
                    val result = applyDisplayJson(body)
                    writeResponse(output, 200, "application/json; charset=utf-8", result)
                }
                method == "POST" && path == "/api/play-audio" -> {
                    val result = playAudioBytes(rawBodyBytes)
                    writeResponse(output, 200, "application/json; charset=utf-8", result)
                }
                method == "GET" && path == "/api/ha-entities" -> {
                    val entitiesJson = fetchHaEntitiesJson()
                    writeResponse(output, 200, "application/json; charset=utf-8", entitiesJson)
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

    private fun buildConfigJson(): String {
        val widgetsArr = JSONArray()
        for (w in prefs.getWidgets()) {
            widgetsArr.put(
                JSONObject()
                    .put("entityId", w.entityId)
                    .put("label", w.label)
                    .put("iconOverride", w.iconOverride)
                    .put("zone", w.zone.name)
                    .put("displayMode", w.displayMode.name)
            )
        }
        return JSONObject()
            .put("deviceName", prefs.deviceName)
            .put("encryptionKey", prefs.getOrCreateEncryptionKey())
            .put("haUrl", prefs.haUrl)
            .put("haToken", prefs.haToken)
            .put("displayEnabled", prefs.displayEnabled)
            .put("brightness", prefs.brightness.toDouble())
            .put("clockVisible", prefs.clockVisible)
            .put("clockZone", prefs.clockZone.name)
            .put("pixelShiftEnabled", prefs.pixelShiftEnabled)
            .put("fontScale", prefs.fontScale.toDouble())
            .put("messageTimeoutSeconds", prefs.messageTimeoutSeconds)
            .put("messagePosition", prefs.messagePosition)
            .put("haStatus", listener.getHaConnectionStatus())
            .put("widgets", widgetsArr)
            .toString()
    }

    private fun applyConfigJson(rawBody: String): String {
        return try {
            val obj = JSONObject(rawBody)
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
                    list.add(
                        MirrorWidgetConfig(
                            entityId = entityId,
                            label = item.optString("label", "").trim(),
                            iconOverride = item.optString("iconOverride", "").trim(),
                            zone = MirrorZone.fromString(item.optString("zone", "TOP_RIGHT")),
                            displayMode = WidgetDisplayMode.fromString(item.optString("displayMode", "AUTO"))
                        )
                    )
                }
                prefs.setWidgets(list)
            }

            val displayEnabled = obj.optBoolean("displayEnabled", prefs.displayEnabled)
            val brightness = obj.optDouble("brightness", prefs.brightness.toDouble()).toFloat().coerceIn(0.01f, 1f)
            val clockVisible = obj.optBoolean("clockVisible", prefs.clockVisible)
            val clockZone = if (obj.has("clockZone")) {
                MirrorZone.fromString(obj.optString("clockZone"))
            } else {
                prefs.clockZone
            }
            prefs.displayEnabled = displayEnabled
            prefs.brightness = brightness
            prefs.clockVisible = clockVisible
            prefs.clockZone = clockZone
            if (obj.has("pixelShiftEnabled")) {
                prefs.pixelShiftEnabled = obj.optBoolean("pixelShiftEnabled", prefs.pixelShiftEnabled)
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
            val brightness = obj.optDouble("brightness", prefs.brightness.toDouble()).toFloat().coerceIn(0.01f, 1f)
            val clockVisible = obj.optBoolean("clockVisible", prefs.clockVisible)
            val clockZone = if (obj.has("clockZone")) {
                MirrorZone.fromString(obj.optString("clockZone"))
            } else {
                prefs.clockZone
            }
            prefs.displayEnabled = displayEnabled
            prefs.brightness = brightness
            prefs.clockVisible = clockVisible
            prefs.clockZone = clockZone
            if (obj.has("pixelShiftEnabled")) {
                prefs.pixelShiftEnabled = obj.optBoolean("pixelShiftEnabled", prefs.pixelShiftEnabled)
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
  @media(max-width:640px){ .widget-item{ grid-template-columns:1fr; } }
  .status { font-size:13px; color:#8fd18f; margin-left:10px; }
  .pill { display:inline-block; background:#222; border:1px solid #333; padding:3px 8px; border-radius:999px; font-size:12px; color:#ccc; }
</style>
</head>
<body>
<div class="wrap">
  <h1>HA Magic Mirror</h1>
  <div class="sub">Status: <span id="haStatus" class="pill">Lade…</span></div>

  <div class="card">
    <h2>Display-Steuerung (Live)</h2>
    <div class="row">
      <label><input type="checkbox" id="displayEnabled" style="width:auto" onchange="sendDisplayUpdate()"> Display aktiv</label>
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
    <datalist id="haEntitiesList"></datalist>
    <div id="widgetsContainer"></div>
    <div class="row" style="margin-top:8px">
      <button type="button" class="sec" onclick="addWidgetRow()">+ Widget hinzufügen</button>
      <button type="button" class="sec" onclick="sortByZone()">Nach Zonen gruppieren</button>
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
  ['AUTO', 'Auto'],
  ['VALUE', 'Wert'],
  ['GRAPH', 'Graph (24h)'],
  ['WEATHER', 'Wetter-Vorhersage'],
  ['CALENDAR_LIST', 'Kalender'],
  ['COUNTDOWN', 'Countdown (Tage)'],
  ['TODO_LIST', 'To-Do-Liste'],
  ['MEDIA_PLAYER', 'Mediaplayer'],
  ['CLIMATE', 'Klima / Heizung'],
  ['ACTION_TILE', 'Schalter / Szene / Skript'],
  ['CAMERA_POPUP', 'Kamera / Türklingel'],
  ['LIGHT_TOGGLE', 'Licht (Touch)']
];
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

async function sendDisplayUpdate() {
  const payload = {
    displayEnabled: document.getElementById('displayEnabled').checked,
    clockVisible: document.getElementById('clockVisible').checked,
    clockZone: document.getElementById('clockZone').value,
    pixelShiftEnabled: document.getElementById('pixelShiftEnabled').checked,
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
    document.getElementById('displayEnabled').checked = !!cfg.displayEnabled;
    document.getElementById('clockVisible').checked = !!cfg.clockVisible;
    if (cfg.clockZone) document.getElementById('clockZone').value = cfg.clockZone;
    document.getElementById('pixelShiftEnabled').checked = cfg.pixelShiftEnabled !== false;
    if (cfg.fontScale) document.getElementById('fontScale').value = String(cfg.fontScale);
    if (cfg.messagePosition) document.getElementById('messagePosition').value = cfg.messagePosition;
    const b = Math.round((cfg.brightness || 1) * 100);
    document.getElementById('brightness').value = b;
    document.getElementById('brightVal').textContent = b + '%';
    document.getElementById('haStatus').textContent = cfg.haStatus || 'Nicht verbunden';
  } catch (_) {}
}

function addWidgetRow(w = {entityId:'', label:'', iconOverride:'', zone:'TOP_RIGHT', displayMode:'AUTO'}) {
  const c = document.getElementById('widgetsContainer');
  const div = document.createElement('div');
  div.className = 'widget-item';
  const modeVal = w.displayMode || 'AUTO';
  div.innerHTML =
    '<input list="haEntitiesList" placeholder="entity_id (z.B. sensor.temp)" value="'+esc(w.entityId)+'">' +
    '<input placeholder="Label (optional)" value="'+esc(w.label)+'">' +
    '<input placeholder="mdi:icon (optional)" value="'+esc(w.iconOverride)+'">' +
    '<select>' + ZONES.map(z => '<option value="'+z+'"'+(w.zone===z?' selected':'')+'>'+z+'</option>').join('') + '</select>' +
    '<select>' + MODES.map(m => '<option value="'+m[0]+'"'+(modeVal===m[0]?' selected':'')+'>'+m[1]+'</option>').join('') + '</select>' +
    '<div class="widget-actions">' +
      '<button type="button" class="ord" title="Nach oben" onclick="moveWidget(this,-1)">↑</button>' +
      '<button type="button" class="ord" title="Nach unten" onclick="moveWidget(this,1)">↓</button>' +
      '<button type="button" class="del" title="Entfernen" onclick="this.closest(\'.widget-item\').remove()">✕</button>' +
    '</div>';
  c.appendChild(div);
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
}

function esc(s) { return (s||'').replace(/&/g,'&amp;').replace(/"/g,'&quot;').replace(/</g,'&lt;'); }

async function loadConfig() {
  const res = await fetch('/api/config');
  const cfg = await res.json();
  document.getElementById('deviceName').value = cfg.deviceName || '';
  document.getElementById('encryptionKey').value = cfg.encryptionKey || '';
  document.getElementById('haUrl').value = cfg.haUrl || '';
  document.getElementById('haToken').value = cfg.haToken || '';
  document.getElementById('displayEnabled').checked = !!cfg.displayEnabled;
  document.getElementById('clockVisible').checked = !!cfg.clockVisible;
  document.getElementById('clockZone').value = cfg.clockZone || 'TOP_LEFT';
  document.getElementById('pixelShiftEnabled').checked = cfg.pixelShiftEnabled !== false;
  document.getElementById('fontScale').value = String(cfg.fontScale || 1);
  document.getElementById('messagePosition').value = cfg.messagePosition || 'TOP';
  const b = Math.round((cfg.brightness || 1) * 100);
  document.getElementById('brightness').value = b;
  document.getElementById('brightVal').textContent = b + '%';
  document.getElementById('haStatus').textContent = cfg.haStatus || 'Nicht verbunden';
  const c = document.getElementById('widgetsContainer');
  c.innerHTML = '';
  (cfg.widgets || []).forEach(w => addWidgetRow(w));
  if (!cfg.widgets || cfg.widgets.length === 0) addWidgetRow();
}

async function saveConfig() {
  const rows = Array.from(document.querySelectorAll('#widgetsContainer .widget-item'));
  const widgets = rows.map(r => {
    const inputs = r.querySelectorAll('input, select');
    return {
      entityId: inputs[0].value.trim(),
      label: inputs[1].value.trim(),
      iconOverride: inputs[2].value.trim(),
      zone: inputs[3].value,
      displayMode: inputs[4].value
    };
  }).filter(w => w.entityId.length > 0);

  const payload = {
    deviceName: document.getElementById('deviceName').value.trim(),
    encryptionKey: document.getElementById('encryptionKey').value.trim(),
    haUrl: document.getElementById('haUrl').value.trim(),
    haToken: document.getElementById('haToken').value.trim(),
    displayEnabled: document.getElementById('displayEnabled').checked,
    clockVisible: document.getElementById('clockVisible').checked,
    clockZone: document.getElementById('clockZone').value,
    pixelShiftEnabled: document.getElementById('pixelShiftEnabled').checked,
    fontScale: Number(document.getElementById('fontScale').value) || 1,
    messagePosition: document.getElementById('messagePosition').value,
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
  setTimeout(() => loadConfig(), 1200);
}

async function loadHaEntities() {
  const msg = document.getElementById('saveMsg');
  msg.textContent = 'Lade Entities von Home Assistant…';
  const res = await fetch('/api/ha-entities');
  const data = await res.json();
  if (!data.ok) { msg.textContent = 'Fehler: ' + data.error; return; }
  const dl = document.getElementById('haEntitiesList');
  dl.innerHTML = (data.entities || []).map(e =>
    '<option value="'+esc(e.entityId)+'">'+esc(e.name || e.entityId)+' ('+esc(e.state)+')</option>'
  ).join('');
  msg.textContent = (data.entities || []).length + ' Entities geladen (Autovervollständigung aktiv).';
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
