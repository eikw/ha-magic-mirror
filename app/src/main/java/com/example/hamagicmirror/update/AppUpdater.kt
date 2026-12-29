package com.example.hamagicmirror.update

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import com.example.hamagicmirror.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class InstallMode(val label: String) {
    DEVICE_OWNER("Device Owner (Silent)"),
    ROOT("Root (Silent)"),
    STANDARD("Standard-Dialog")
}

data class ReleaseInfo(
    val version: String,
    val title: String,
    val summary: String,
    val releaseUrl: String,
    val apkUrl: String,
    val sha256Url: String? = null
)

data class UpdateState(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val latestVersion: String = BuildConfig.VERSION_NAME,
    val title: String = "HA Magic Mirror",
    val releaseSummary: String = "",
    val releaseUrl: String = "",
    val inProgress: Boolean = false,
    val hasProgress: Boolean = false,
    val progress: Float = 0f,
    val installMode: InstallMode = InstallMode.STANDARD,
    val statusMessage: String = ""
) {
    val hasUpdate: Boolean
        get() = AppUpdater.compareVersions(latestVersion, currentVersion) > 0
}

class AppUpdater(
    private val context: Context,
    private val onStateChanged: (UpdateState) -> Unit
) {
    private val appContext = context.applicationContext
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val busy = AtomicBoolean(false)

    @Volatile
    var latestRelease: ReleaseInfo? = null
        private set

    @Volatile
    var state: UpdateState = UpdateState(
        currentVersion = BuildConfig.VERSION_NAME,
        latestVersion = BuildConfig.VERSION_NAME,
        installMode = detectInstallMode(appContext)
    )
        private set

    private fun emit(transform: (UpdateState) -> UpdateState) {
        val next = transform(state)
        state = next
        onStateChanged(next)
    }

    fun checkForUpdateAsync() {
        if (busy.get()) return
        Thread({
            checkForUpdateSync()
        }, "app-updater-check").apply {
            isDaemon = true
            start()
        }
    }

    fun checkForUpdateSync(): ReleaseInfo? {
        if (!busy.compareAndSet(false, true)) return latestRelease
        try {
            val mode = detectInstallMode(appContext)
            emit {
                it.copy(
                    installMode = mode,
                    statusMessage = "Prüfe auf Updates…"
                )
            }
            val request = Request.Builder()
                .url(RELEASES_LATEST_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ha-magic-mirror/${BuildConfig.VERSION_NAME}")
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    emit { it.copy(statusMessage = "Update-Prüfung fehlgeschlagen (HTTP ${resp.code})") }
                    return null
                }
                val body = resp.body?.string().orEmpty()
                val info = parseLatestRelease(body)
                if (info == null) {
                    emit { it.copy(statusMessage = "Kein passendes APK-Asset im Release gefunden") }
                    return null
                }
                latestRelease = info
                val hasUpdate = compareVersions(info.version, BuildConfig.VERSION_NAME) > 0
                emit {
                    it.copy(
                        currentVersion = BuildConfig.VERSION_NAME,
                        latestVersion = info.version,
                        title = info.title.ifBlank { "HA Magic Mirror" },
                        releaseSummary = info.summary.take(500),
                        releaseUrl = info.releaseUrl,
                        inProgress = false,
                        hasProgress = false,
                        progress = 0f,
                        installMode = mode,
                        statusMessage = if (hasUpdate) {
                            "Update ${info.version} verfügbar"
                        } else {
                            "Aktuell (${BuildConfig.VERSION_NAME})"
                        }
                    )
                }
                return info
            }
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed", e)
            emit { it.copy(statusMessage = "Fehler bei Update-Prüfung: ${e.message}") }
            return null
        } finally {
            busy.set(false)
        }
    }

    fun installLatestAsync() {
        Thread({
            val release = latestRelease ?: checkForUpdateSync()
            if (release == null) {
                return@Thread
            }
            if (compareVersions(release.version, BuildConfig.VERSION_NAME) <= 0) {
                emit { it.copy(statusMessage = "Bereits auf der neuesten Version (${BuildConfig.VERSION_NAME})") }
                return@Thread
            }
            if (!busy.compareAndSet(false, true)) return@Thread
            try {
                downloadAndInstall(release)
            } catch (e: Exception) {
                Log.e(TAG, "Update install failed", e)
                emit {
                    it.copy(
                        inProgress = false,
                        hasProgress = false,
                        progress = 0f,
                        statusMessage = "Update fehlgeschlagen: ${e.message}"
                    )
                }
            } finally {
                busy.set(false)
            }
        }, "app-updater-install").apply {
            isDaemon = true
            start()
        }
    }

    private fun downloadAndInstall(release: ReleaseInfo) {
        val mode = detectInstallMode(appContext)
        emit {
            it.copy(
                inProgress = true,
                hasProgress = true,
                progress = 0f,
                installMode = mode,
                statusMessage = "Lade ${release.version} herunter…"
            )
        }

        val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "ha-magic-mirror-${release.version}.apk")

        val request = Request.Builder()
            .url(release.apkUrl)
            .header("User-Agent", "ha-magic-mirror/${BuildConfig.VERSION_NAME}")
            .build()

        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("Download fehlgeschlagen (HTTP ${resp.code})")
            }
            val body = resp.body ?: error("Leere Download-Antwort")
            val totalBytes = body.contentLength()
            var downloaded = 0L
            var lastReportedPct = -1

            body.byteStream().use { input ->
                FileOutputStream(apkFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            val pct = ((downloaded * 90L) / totalBytes).toInt().coerceIn(0, 90)
                            if (pct != lastReportedPct && (pct - lastReportedPct >= 5 || pct >= 90)) {
                                lastReportedPct = pct
                                emit {
                                    it.copy(
                                        inProgress = true,
                                        hasProgress = true,
                                        progress = pct.toFloat()
                                    )
                                }
                            }
                        }
                    }
                    output.flush()
                }
            }
        }

        if (!release.sha256Url.isNullOrBlank()) {
            emit { it.copy(statusMessage = "Prüfe SHA-256…", progress = 92f) }
            val expectedHash = fetchExpectedSha256(release.sha256Url)
            if (expectedHash != null) {
                val actualHash = computeSha256(apkFile)
                if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                    apkFile.delete()
                    error("SHA-256-Prüfsumme stimmt nicht überein")
                }
            }
        }

        emit { it.copy(statusMessage = "Installiere (${mode.label})…", progress = 95f) }
        when (mode) {
            InstallMode.ROOT -> installViaRoot(apkFile)
            InstallMode.DEVICE_OWNER -> installViaPackageInstaller(apkFile, silentExpected = true)
            InstallMode.STANDARD -> installViaPackageInstaller(apkFile, silentExpected = false)
        }
    }

    private fun fetchExpectedSha256(url: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "ha-magic-mirror/${BuildConfig.VERSION_NAME}")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                parseSha256(resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            Log.w(TAG, "SHA-256 fetch failed", e)
            null
        }
    }

    private fun installViaRoot(apkFile: File) {
        val cmd = "pm install -r '${apkFile.absolutePath.replace("'", "'\\''")}'"
        val process = ProcessBuilder("su", "-c", cmd)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        if (exitCode != 0 || !output.contains("Success", ignoreCase = true)) {
            Log.w(TAG, "Root install failed (exit=$exitCode): $output — falling back to PackageInstaller")
            installViaPackageInstaller(apkFile, silentExpected = false)
            return
        }
        emit {
            it.copy(
                inProgress = false,
                hasProgress = false,
                progress = 100f,
                statusMessage = "Installation erfolgreich, App wird neu gestartet…"
            )
        }
    }

    private fun installViaPackageInstaller(apkFile: File, silentExpected: Boolean) {
        val packageInstaller = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appContext.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = packageInstaller.createSession(params)
        packageInstaller.openSession(sessionId).use { session ->
            FileInputStream(apkFile).use { input ->
                session.openWrite("base.apk", 0, apkFile.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(appContext, UpdateInstallReceiver::class.java).apply {
                action = ACTION_INSTALL_RESULT
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(appContext, sessionId, intent, flags)
            session.commit(pendingIntent.intentSender)
        }
        emit {
            it.copy(
                inProgress = !silentExpected,
                hasProgress = false,
                progress = if (silentExpected) 100f else 0f,
                statusMessage = if (silentExpected) {
                    "Installation gestartet (Device Owner)…"
                } else {
                    "Bitte Installation auf dem Gerät bestätigen"
                }
            )
        }
    }

    companion object {
        private const val TAG = "AppUpdater"
        const val ACTION_INSTALL_RESULT = "com.example.hamagicmirror.ACTION_INSTALL_RESULT"
        const val RELEASES_LATEST_URL = "https://api.github.com/repos/eikw/ha-magic-mirror/releases/latest"

        fun detectInstallMode(context: Context): InstallMode {
            try {
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                if (dpm?.isDeviceOwnerApp(context.packageName) == true) {
                    return InstallMode.DEVICE_OWNER
                }
            } catch (_: Exception) {
            }
            if (isRootAvailable()) {
                return InstallMode.ROOT
            }
            return InstallMode.STANDARD
        }

        private fun isRootAvailable(): Boolean {
            return try {
                val suPaths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su")
                if (suPaths.none { File(it).exists() }) return false
                val process = ProcessBuilder("su", "-c", "id")
                    .redirectErrorStream(true)
                    .start()
                val finished = process.waitFor(2, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    return false
                }
                val output = process.inputStream.bufferedReader().readText()
                process.exitValue() == 0 && output.contains("uid=0")
            } catch (_: Exception) {
                false
            }
        }

        fun parseLatestRelease(json: String): ReleaseInfo? {
            return try {
                val obj = JSONObject(json)
                val tag = obj.optString("tag_name", "").trim()
                val version = tag.removePrefix("v").removePrefix("V").trim()
                if (version.isEmpty()) return null
                val title = obj.optString("name", tag).trim()
                val summary = obj.optString("body", "").trim()
                val releaseUrl = obj.optString("html_url", "").trim()
                val assets = obj.optJSONArray("assets") ?: return null
                var apkUrl: String? = null
                var shaUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    val url = asset.optString("browser_download_url", "").trim()
                    if (url.isEmpty()) continue
                    when {
                        name.endsWith(".apk", ignoreCase = true) && apkUrl == null -> apkUrl = url
                        name.endsWith(".sha256", ignoreCase = true) && shaUrl == null -> shaUrl = url
                    }
                }
                if (apkUrl.isNullOrBlank()) return null
                ReleaseInfo(
                    version = version,
                    title = title,
                    summary = summary,
                    releaseUrl = releaseUrl,
                    apkUrl = apkUrl,
                    sha256Url = shaUrl
                )
            } catch (_: Exception) {
                null
            }
        }

        fun compareVersions(a: String, b: String): Int {
            val partsA = a.removePrefix("v").removePrefix("V")
                .substringBefore("-")
                .split(".")
                .map { it.trim().toIntOrNull() ?: 0 }
            val partsB = b.removePrefix("v").removePrefix("V")
                .substringBefore("-")
                .split(".")
                .map { it.trim().toIntOrNull() ?: 0 }
            val maxLen = maxOf(partsA.size, partsB.size)
            for (i in 0 until maxLen) {
                val va = partsA.getOrElse(i) { 0 }
                val vb = partsB.getOrElse(i) { 0 }
                if (va != vb) return va.compareTo(vb)
            }
            return 0
        }

        fun parseSha256(text: String): String? {
            val token = text.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
            return if (token.matches(Regex("[0-9a-fA-F]{64}"))) token.lowercase() else null
        }

        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = input.read(buf)
                    if (r == -1) break
                    digest.update(buf, 0, r)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
