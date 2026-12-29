package com.example.hamagicmirror.update

import com.example.hamagicmirror.esphome.EspHomeMessages
import com.example.hamagicmirror.esphome.ProtoWire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun compareVersions_handlesPrefixesAndMultiDigit() {
        assertTrue(AppUpdater.compareVersions("v0.3.1", "0.3.0") > 0)
        assertTrue(AppUpdater.compareVersions("0.10.0", "0.3.9") > 0)
        assertEquals(0, AppUpdater.compareVersions("v0.3.0", "0.3.0"))
        assertTrue(AppUpdater.compareVersions("0.2.9", "0.3.0") < 0)
    }

    @Test
    fun parseLatestRelease_extractsApkAndSha256() {
        val json = """
            {
              "tag_name": "v0.4.0",
              "name": "v0.4.0",
              "body": "Neue Features",
              "html_url": "https://github.com/eikw/ha-magic-mirror/releases/tag/v0.4.0",
              "assets": [
                {
                  "name": "app-release.apk",
                  "browser_download_url": "https://example.com/app-release.apk"
                },
                {
                  "name": "app-release.apk.sha256",
                  "browser_download_url": "https://example.com/app-release.apk.sha256"
                }
              ]
            }
        """.trimIndent()
        val info = AppUpdater.parseLatestRelease(json)
        assertNotNull(info)
        assertEquals("0.4.0", info!!.version)
        assertEquals("https://example.com/app-release.apk", info.apkUrl)
        assertEquals("https://example.com/app-release.apk.sha256", info.sha256Url)
    }

    @Test
    fun parseLatestRelease_returnsNullWithoutApkAsset() {
        val json = """{"tag_name":"v0.4.0","assets":[]}"""
        assertNull(AppUpdater.parseLatestRelease(json))
    }

    @Test
    fun parseSha256_extractsValidHexHash() {
        val hash = "a".repeat(64)
        assertEquals(hash, AppUpdater.parseSha256("$hash  app-release.apk\n"))
        assertNull(AppUpdater.parseSha256("invalid-hash"))
    }

    @Test
    fun decodeUpdateCommand_roundTripsKeyAndCommand() {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, EspHomeMessages.KEY_APP_UPDATE)
        w.writeVarintField(2, EspHomeMessages.UPDATE_COMMAND_UPDATE)
        val cmd = EspHomeMessages.decodeUpdateCommand(w.toByteArray())
        assertEquals(EspHomeMessages.KEY_APP_UPDATE, cmd.key)
        assertEquals(EspHomeMessages.UPDATE_COMMAND_UPDATE, cmd.command)
    }
}
