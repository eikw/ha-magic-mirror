package com.example.hamagicmirror.icons

import android.content.Context
import android.graphics.Typeface
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Maps Home Assistant `mdi:*` icon names to UTF-16 glyphs for the bundled
 * Material Design Icons font (`materialdesignicons.ttf`).
 */
class MdiIconMapper private constructor(
    private val codepoints: Map<String, String>
) {

    fun resolve(iconName: String?): String {
        if (iconName.isNullOrBlank()) return ""
        val key = normalizeName(iconName)
        return codepoints[key].orEmpty()
    }

    val size: Int
        get() = codepoints.size

    companion object {
        private const val FONT_PATH = "fonts/materialdesignicons.ttf"
        private const val CODEPOINTS_PATH = "fonts/mdi_codepoints.txt"

        @Volatile
        private var cachedTypeface: Typeface? = null

        @Volatile
        private var cachedMapper: MdiIconMapper? = null

        fun getTypeface(context: Context): Typeface {
            cachedTypeface?.let { return it }
            return synchronized(this) {
                cachedTypeface ?: Typeface.createFromAsset(context.assets, FONT_PATH)
                    .also { cachedTypeface = it }
            }
        }

        fun getInstance(context: Context): MdiIconMapper {
            cachedMapper?.let { return it }
            return synchronized(this) {
                cachedMapper ?: context.assets.open(CODEPOINTS_PATH).use { stream ->
                    fromStream(stream)
                }.also { cachedMapper = it }
            }
        }

        fun fromStream(stream: InputStream): MdiIconMapper {
            val map = HashMap<String, String>(8000)
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    val eq = line.indexOf('=')
                    if (eq > 0 && eq < line.length - 1) {
                        val name = line.substring(0, eq).trim().lowercase()
                        val hex = line.substring(eq + 1).trim()
                        val cp = hex.toIntOrNull(16)
                        if (cp != null) {
                            map[name] = codepointToGlyph(cp)
                        }
                    }
                    line = reader.readLine()
                }
            }
            return MdiIconMapper(map)
        }

        fun normalizeName(raw: String): String {
            val trimmed = raw.trim().lowercase()
            return if (trimmed.startsWith("mdi:")) trimmed.substring(4) else trimmed
        }

        fun codepointToGlyph(codepoint: Int): String {
            return String(Character.toChars(codepoint))
        }
    }
}
