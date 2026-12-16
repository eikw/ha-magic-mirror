package com.example.hamagicmirror.esphome

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom

/**
 * Implements ESPHome's `Noise_NNpsk0_25519_ChaChaPoly_SHA256` handshake and
 * encrypted transport framing (`0x01` + uint16_be length + payload).
 */
class EspHomeNoiseSession(
    private val psk: ByteArray,
    private val random: SecureRandom = SecureRandom()
) {
    init {
        require(psk.size == 32) { "ESPHome encryption key must be 32 bytes" }
    }

    private var rxKey: ByteArray? = null
    private var txKey: ByteArray? = null
    private var rxNonce = 0L
    private var txNonce = 0L

    /**
     * Performs the server-side Noise_NNpsk0 handshake over the given streams.
     */
    fun performServerHandshake(
        input: InputStream,
        output: OutputStream,
        deviceName: String,
        macAddress: String
    ) {
        // 1. Read Client Hello (already consumed indicator 0x01 or read full packet)
        readNoisePacketPayload(input)

        // 2. Send Server Hello: [0x01] + deviceName + \0 + mac + \0
        val serverHello = buildServerHello(deviceName, macAddress)
        writeNoisePacket(output, serverHello)

        // 3. Read Handshake Msg 1: [0x01] + [uint16_be len] + [0x00] + 48 bytes (32B re + 16B MAC)
        val msg1Indicator = input.read()
        if (msg1Indicator != 0x01) {
            throw IllegalStateException("Expected 0x01 for Noise msg1, got $msg1Indicator")
        }
        val msg1Packet = readNoisePacketPayload(input)
        require(msg1Packet.size >= 49 && msg1Packet[0] == 0x00.toByte()) {
            "Invalid Noise handshake msg1"
        }
        val msg1 = msg1Packet.copyOfRange(1, msg1Packet.size)

        // 4. Process Msg 1 and generate Msg 2
        val msg2 = serverProcessAndReply(msg1)
        val msg2Packet = ByteArray(1 + msg2.size)
        msg2Packet[0] = 0x00
        System.arraycopy(msg2, 0, msg2Packet, 1, msg2.size)
        writeNoisePacket(output, msg2Packet)
    }

    /**
     * Pure cryptographic step for server responder: processes msg1 and returns msg2,
     * initializing rxKey/txKey for transport encryption.
     */
    fun serverProcessAndReply(msg1: ByteArray): ByteArray {
        require(msg1.size == 48) { "Expected 48-byte NNpsk0 msg1, got ${msg1.size}" }

        var h = initialHash()
        var ck = h.copyOf()
        h = CryptoPrimitives.sha256(h + PROLOGUE)

        // -> psk
        val pskOut = CryptoPrimitives.hkdf(ck, psk, 3)
        ck = pskOut[0]
        h = CryptoPrimitives.sha256(h + pskOut[1])
        var k = pskOut[2]
        var n = 0L

        // -> e
        val re = msg1.copyOfRange(0, 32)
        h = CryptoPrimitives.sha256(h + re)
        val reOut = CryptoPrimitives.hkdf(ck, re, 2)
        ck = reOut[0]
        k = reOut[1]
        n = 0L

        val mac1 = msg1.copyOfRange(32, 48)
        CryptoPrimitives.chacha20Poly1305Decrypt(k, noiseNonce(n++), h, mac1)
        h = CryptoPrimitives.sha256(h + mac1)

        // <- e
        val sePriv = ByteArray(32).also { random.nextBytes(it) }
        val sePub = CryptoPrimitives.x25519(sePriv, CryptoPrimitives.X25519_BASEPOINT)
        h = CryptoPrimitives.sha256(h + sePub)
        val seOut = CryptoPrimitives.hkdf(ck, sePub, 2)
        ck = seOut[0]
        k = seOut[1]
        n = 0L

        // <- ee
        val ee = CryptoPrimitives.x25519(sePriv, re)
        val eeOut = CryptoPrimitives.hkdf(ck, ee, 2)
        ck = eeOut[0]
        k = eeOut[1]
        n = 0L

        val mac2 = CryptoPrimitives.chacha20Poly1305Encrypt(k, noiseNonce(n++), h, ByteArray(0))
        h = CryptoPrimitives.sha256(h + mac2)

        // Split: c1 (client -> server), c2 (server -> client)
        val split = CryptoPrimitives.hkdf(ck, ByteArray(0), 2)
        rxKey = split[0]
        txKey = split[1]
        rxNonce = 0L
        txNonce = 0L

        return sePub + mac2
    }

    fun readEncryptedFrame(input: InputStream): ProtoWire.Frame? {
        val indicator = input.read()
        if (indicator == -1) return null
        if (indicator != 0x01) {
            throw IllegalStateException("Expected Noise frame indicator 0x01, got 0x${indicator.toString(16)}")
        }
        val encrypted = readNoisePacketPayload(input)
        val key = rxKey ?: throw IllegalStateException("Handshake not completed")
        val plaintext = CryptoPrimitives.chacha20Poly1305Decrypt(
            key = key,
            nonce = noiseNonce(rxNonce++),
            aad = ByteArray(0),
            ciphertextWithTag = encrypted
        )
        require(plaintext.size >= 4) { "Decrypted Noise frame too short" }
        val msgType = ((plaintext[0].toInt() and 0xFF) shl 8) or (plaintext[1].toInt() and 0xFF)
        val msgSize = ((plaintext[2].toInt() and 0xFF) shl 8) or (plaintext[3].toInt() and 0xFF)
        val payload = plaintext.copyOfRange(4, (4 + msgSize).coerceAtMost(plaintext.size))
        return ProtoWire.Frame(msgType, payload)
    }

    fun writeEncryptedFrame(output: OutputStream, messageType: Int, payload: ByteArray) {
        val key = txKey ?: throw IllegalStateException("Handshake not completed")
        val plaintext = ByteArray(4 + payload.size)
        plaintext[0] = ((messageType ushr 8) and 0xFF).toByte()
        plaintext[1] = (messageType and 0xFF).toByte()
        plaintext[2] = ((payload.size ushr 8) and 0xFF).toByte()
        plaintext[3] = (payload.size and 0xFF).toByte()
        System.arraycopy(payload, 0, plaintext, 4, payload.size)

        val encrypted = CryptoPrimitives.chacha20Poly1305Encrypt(
            key = key,
            nonce = noiseNonce(txNonce++),
            aad = ByteArray(0),
            plaintext = plaintext
        )
        writeNoisePacket(output, encrypted)
    }

    companion object {
        private val PROTOCOL_NAME =
            "Noise_NNpsk0_25519_ChaChaPoly_SHA256".toByteArray(Charsets.US_ASCII)
        private val PROLOGUE =
            "NoiseAPIInit\u0000\u0000".toByteArray(Charsets.US_ASCII)

        fun initialHash(): ByteArray = CryptoPrimitives.sha256(PROTOCOL_NAME)

        fun noiseNonce(counter: Long): ByteArray {
            val nonce = ByteArray(12)
            for (i in 0 until 8) {
                nonce[4 + i] = ((counter ushr (i * 8)) and 0xFFL).toByte()
            }
            return nonce
        }

        fun buildServerHello(deviceName: String, macAddress: String): ByteArray {
            val nameBytes = deviceName.toByteArray(Charsets.UTF_8)
            val macBytes = macAddress.replace(":", "").lowercase().toByteArray(Charsets.UTF_8)
            val out = ByteArray(1 + nameBytes.size + 1 + macBytes.size + 1)
            out[0] = 0x01 // chosen protocol: Noise
            System.arraycopy(nameBytes, 0, out, 1, nameBytes.size)
            out[1 + nameBytes.size] = 0x00
            System.arraycopy(macBytes, 0, out, 2 + nameBytes.size, macBytes.size)
            out[out.size - 1] = 0x00
            return out
        }

        fun readNoisePacketPayload(input: InputStream): ByteArray {
            val hi = input.read()
            val lo = input.read()
            if (hi == -1 || lo == -1) throw EOFException("Unexpected EOF reading Noise packet length")
            val len = (hi shl 8) or lo
            val data = ByteArray(len)
            var offset = 0
            while (offset < len) {
                val r = input.read(data, offset, len - offset)
                if (r == -1) throw EOFException("Unexpected EOF reading Noise packet body")
                offset += r
            }
            return data
        }

        fun writeNoisePacket(output: OutputStream, payload: ByteArray) {
            output.write(0x01)
            output.write((payload.size ushr 8) and 0xFF)
            output.write(payload.size and 0xFF)
            if (payload.isNotEmpty()) {
                output.write(payload)
            }
            output.flush()
        }
    }
}
