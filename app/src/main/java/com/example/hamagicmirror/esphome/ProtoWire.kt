package com.example.hamagicmirror.esphome

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal, zero-dependency Protobuf wire-format encoder/decoder and ESPHome
 * plaintext frame codec (`0x00` + varint length + varint msgType + payload).
 */
object ProtoWire {
    const val WIRE_VARINT = 0
    const val WIRE_FIXED64 = 1
    const val WIRE_LENGTH_DELIMITED = 2
    const val WIRE_FIXED32 = 5

    data class Frame(val messageType: Int, val payload: ByteArray)

    fun readFrame(input: InputStream): Frame? {
        val indicator = input.read()
        if (indicator == -1) return null
        if (indicator != 0x00) {
            throw IllegalStateException("Unsupported ESPHome frame indicator: 0x${indicator.toString(16)}")
        }
        val length = readVarint(input)
        if (length < 0) throw EOFException("Unexpected EOF reading frame length")
        val msgType = readVarint(input)
        if (msgType < 0) throw EOFException("Unexpected EOF reading message type")

        val payload = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(payload, offset, length - offset)
            if (read == -1) throw EOFException("Unexpected EOF reading frame payload")
            offset += read
        }
        return Frame(msgType, payload)
    }

    fun writeFrame(output: OutputStream, messageType: Int, payload: ByteArray) {
        val header = ByteArrayOutputStream(16)
        header.write(0x00)
        writeVarint(header, payload.size)
        writeVarint(header, messageType)
        output.write(header.toByteArray())
        if (payload.isNotEmpty()) {
            output.write(payload)
        }
        output.flush()
    }

    fun readVarint(input: InputStream): Int {
        var result = 0
        var shift = 0
        while (shift < 32) {
            val b = input.read()
            if (b == -1) {
                return if (shift == 0) -1 else throw EOFException("Truncated varint")
            }
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        throw IllegalStateException("Malformed varint")
    }

    fun writeVarint(out: OutputStream, value: Int) {
        var v = value
        while (true) {
            if ((v and 0x7F.inv()) == 0) {
                out.write(v)
                return
            }
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
    }

    class Writer {
        private val out = ByteArrayOutputStream(64)

        fun writeVarintField(fieldNumber: Int, value: Int) {
            if (value == 0) return
            writeTag(fieldNumber, WIRE_VARINT)
            writeVarint(out, value)
        }

        fun writeBoolField(fieldNumber: Int, value: Boolean) {
            if (!value) return
            writeTag(fieldNumber, WIRE_VARINT)
            out.write(1)
        }

        fun writeBoolFieldAlways(fieldNumber: Int, value: Boolean) {
            writeTag(fieldNumber, WIRE_VARINT)
            out.write(if (value) 1 else 0)
        }

        fun writeFixed32Field(fieldNumber: Int, value: Int) {
            if (value == 0) return
            writeTag(fieldNumber, WIRE_FIXED32)
            out.write(value and 0xFF)
            out.write((value ushr 8) and 0xFF)
            out.write((value ushr 16) and 0xFF)
            out.write((value ushr 24) and 0xFF)
        }

        fun writeFloatField(fieldNumber: Int, value: Float) {
            if (value == 0f) return
            val bits = java.lang.Float.floatToRawIntBits(value)
            writeTag(fieldNumber, WIRE_FIXED32)
            out.write(bits and 0xFF)
            out.write((bits ushr 8) and 0xFF)
            out.write((bits ushr 16) and 0xFF)
            out.write((bits ushr 24) and 0xFF)
        }

        fun writeStringField(fieldNumber: Int, value: String) {
            if (value.isEmpty()) return
            writeBytesField(fieldNumber, value.toByteArray(Charsets.UTF_8))
        }

        fun writeBytesField(fieldNumber: Int, bytes: ByteArray) {
            if (bytes.isEmpty()) return
            writeTag(fieldNumber, WIRE_LENGTH_DELIMITED)
            writeVarint(out, bytes.size)
            out.write(bytes)
        }

        fun writeMessageField(fieldNumber: Int, nested: Writer) {
            val bytes = nested.toByteArray()
            writeTag(fieldNumber, WIRE_LENGTH_DELIMITED)
            writeVarint(out, bytes.size)
            out.write(bytes)
        }

        private fun writeTag(fieldNumber: Int, wireType: Int) {
            writeVarint(out, (fieldNumber shl 3) or wireType)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    class Reader(private val data: ByteArray) {
        private var pos = 0

        fun hasRemaining(): Boolean = pos < data.size

        fun readTag(): Int {
            if (!hasRemaining()) return 0
            return readVarintRaw()
        }

        fun readVarint(): Int = readVarintRaw()

        fun readBool(): Boolean = readVarintRaw() != 0

        fun readFixed32(): Int {
            if (pos + 4 > data.size) throw EOFException("Truncated fixed32")
            val v = (data[pos].toInt() and 0xFF) or
                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                ((data[pos + 2].toInt() and 0xFF) shl 16) or
                ((data[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return v
        }

        fun readFloat(): Float {
            if (pos + 4 > data.size) throw EOFException("Truncated float")
            val floatVal = ByteBuffer.wrap(data, pos, 4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .float
            pos += 4
            return floatVal
        }

        fun readBytes(): ByteArray {
            val len = readVarintRaw()
            if (len < 0 || pos + len > data.size) throw EOFException("Truncated bytes")
            val slice = data.copyOfRange(pos, pos + len)
            pos += len
            return slice
        }

        fun readString(): String = String(readBytes(), Charsets.UTF_8)

        fun skipField(wireType: Int) {
            when (wireType) {
                WIRE_VARINT -> readVarintRaw()
                WIRE_FIXED64 -> pos = (pos + 8).coerceAtMost(data.size)
                WIRE_LENGTH_DELIMITED -> {
                    val len = readVarintRaw()
                    pos = (pos + len).coerceAtMost(data.size)
                }
                WIRE_FIXED32 -> pos = (pos + 4).coerceAtMost(data.size)
            }
        }

        private fun readVarintRaw(): Int {
            var result = 0
            var shift = 0
            while (pos < data.size && shift < 32) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }
    }
}
