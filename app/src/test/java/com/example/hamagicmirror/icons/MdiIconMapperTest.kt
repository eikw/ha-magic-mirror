package com.example.hamagicmirror.icons

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

class MdiIconMapperTest {

    @Test
    fun normalizeNameStripsPrefixAndLowercases() {
        assertEquals("weather-sunny", MdiIconMapper.normalizeName("mdi:weather-sunny"))
        assertEquals("thermometer", MdiIconMapper.normalizeName("  MDI:Thermometer  "))
        assertEquals("home", MdiIconMapper.normalizeName("home"))
    }

    @Test
    fun codepointToGlyphHandlesSupplementaryPlane() {
        val glyph = MdiIconMapper.codepointToGlyph(0xF0599)
        assertEquals(2, glyph.length)
        assertEquals(0xF0599, glyph.codePointAt(0))
    }

    @Test
    fun fromStreamResolvesIconsAndIgnoresUnknown() {
        val sample = "weather-sunny=F0599\nthermometer=F050F\n".byteInputStream()
        val mapper = MdiIconMapper.fromStream(sample)

        assertEquals(2, mapper.size)
        assertEquals(0xF0599, mapper.resolve("mdi:weather-sunny").codePointAt(0))
        assertEquals(0xF050F, mapper.resolve("thermometer").codePointAt(0))
        assertEquals("", mapper.resolve("mdi:does-not-exist"))
        assertEquals("", mapper.resolve(null))
    }
}
