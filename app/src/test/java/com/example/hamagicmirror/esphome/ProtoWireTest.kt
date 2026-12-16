package com.example.hamagicmirror.esphome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ProtoWireTest {

    @Test
    fun frameRoundTripPreservesTypeAndPayload() {
        val out = ByteArrayOutputStream()
        val payload = EspHomeMessages.encodeHelloResponse("ha-magic-mirror")
        ProtoWire.writeFrame(out, EspHomeMessages.MSG_HELLO_RESPONSE, payload)

        val frame = ProtoWire.readFrame(ByteArrayInputStream(out.toByteArray()))
        assertNotNull(frame)
        assertEquals(EspHomeMessages.MSG_HELLO_RESPONSE, frame!!.messageType)
        assertEquals(payload.size, frame.payload.size)
    }

    @Test
    fun decodeHelloRequestReadsFields() {
        val w = ProtoWire.Writer()
        w.writeStringField(1, "Home Assistant")
        w.writeVarintField(2, 1)
        w.writeVarintField(3, 10)

        val decoded = EspHomeMessages.decodeHelloRequest(w.toByteArray())
        assertEquals("Home Assistant", decoded.clientInfo)
        assertEquals(1, decoded.apiVersionMajor)
        assertEquals(10, decoded.apiVersionMinor)
    }

    @Test
    fun decodeLightCommandReadsStateAndBrightness() {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, EspHomeMessages.KEY_DISPLAY_LIGHT)
        w.writeBoolField(2, true)
        w.writeBoolField(3, true)
        w.writeBoolField(4, true)
        w.writeFloatField(5, 0.45f)

        val cmd = EspHomeMessages.decodeLightCommand(w.toByteArray())
        assertEquals(EspHomeMessages.KEY_DISPLAY_LIGHT, cmd.key)
        assertTrue(cmd.hasState)
        assertTrue(cmd.state)
        assertTrue(cmd.hasBrightness)
        assertEquals(0.45f, cmd.brightness, 0.001f)
    }

    @Test
    fun decodeExecuteServiceRequestExtractsStringArgs() {
        val w = ProtoWire.Writer()
        w.writeFixed32Field(1, EspHomeMessages.KEY_SERVICE_SHOW_MESSAGE)
        for (value in listOf("Hallo Spiegel", "mdi:bell", "CENTER")) {
            val arg = ProtoWire.Writer()
            arg.writeStringField(4, value)
            w.writeMessageField(2, arg)
        }

        val cmd = EspHomeMessages.decodeExecuteServiceRequest(w.toByteArray())
        assertEquals(EspHomeMessages.KEY_SERVICE_SHOW_MESSAGE, cmd.key)
        assertEquals(listOf("Hallo Spiegel", "mdi:bell", "CENTER"), cmd.stringArgs)
    }

    @Test
    fun encodeSensorEntityAndStateProduceValidProtobuf() {
        val defBytes = EspHomeMessages.encodeListEntitiesSensor(
            objectId = "app_ram_mb",
            key = EspHomeMessages.KEY_SENSOR_APP_RAM,
            name = "App RAM",
            uniqueId = "ha_mirror_app_ram",
            icon = "mdi:memory",
            unit = "MB",
            accuracyDecimals = 1,
            deviceClass = "data_size"
        )
        assertTrue(defBytes.isNotEmpty())

        val stateBytes = EspHomeMessages.encodeSensorState(EspHomeMessages.KEY_SENSOR_APP_RAM, 29.5f)
        val reader = ProtoWire.Reader(stateBytes)
        var parsedKey = 0
        var parsedVal = 0f
        while (reader.hasRemaining()) {
            val tag = reader.readTag()
            when (tag ushr 3) {
                1 -> parsedKey = reader.readFixed32()
                2 -> parsedVal = reader.readFloat()
                else -> reader.skipField(tag and 0x07)
            }
        }
        assertEquals(EspHomeMessages.KEY_SENSOR_APP_RAM, parsedKey)
        assertEquals(29.5f, parsedVal, 0.001f)
    }

    @Test
    fun selectCommandRoundTrip() {
        val defBytes = EspHomeMessages.encodeListEntitiesSelect(
            objectId = "font_size",
            key = EspHomeMessages.KEY_FONT_SIZE_SELECT,
            name = "Font Size",
            uniqueId = "ha_mirror_font_size",
            icon = "mdi:format-size",
            options = listOf("Klein", "Normal", "Groß")
        )
        assertTrue(defBytes.isNotEmpty())

        val stateBytes = EspHomeMessages.encodeSelectState(EspHomeMessages.KEY_FONT_SIZE_SELECT, "Groß")
        val cmd = EspHomeMessages.decodeSelectCommand(stateBytes)
        assertEquals(EspHomeMessages.KEY_FONT_SIZE_SELECT, cmd.key)
        assertEquals("Groß", cmd.state)
    }
}
