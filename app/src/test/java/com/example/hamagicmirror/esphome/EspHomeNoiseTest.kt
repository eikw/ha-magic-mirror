package com.example.hamagicmirror.esphome

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class EspHomeNoiseTest {

    @Test
    fun rfc7748X25519TestVector() {
        val alicePriv = hexToBytes(
            "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"
        )
        val bobPub = hexToBytes(
            "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f"
        )
        val expectedShared = hexToBytes(
            "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742"
        )

        val shared = CryptoPrimitives.x25519(alicePriv, bobPub)
        assertArrayEquals(expectedShared, shared)
    }

    @Test
    fun rfc8439ChaCha20Poly1305TestVector() {
        val key = hexToBytes(
            "808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f"
        )
        val nonce = hexToBytes("070000004041424344454647")
        val aad = hexToBytes("50515253c0c1c2c3c4c5c6c7")
        val plaintext = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it."
            .toByteArray(Charsets.US_ASCII)

        val expectedCiphertext = hexToBytes(
            "d31a8d34648e60db7b86afbc53ef7ec2a4aded51296e08fea9e2b5a736ee62d6" +
                "3dbea45e8ca9671282fafb69da92728b1a71de0a9e060b2905d6a5b67ecd3b36" +
                "92ddbd7f2d778b8c9803aee328091b58fab324e4fad675945585808b4831d7bc" +
                "3ff4def08e4b7a9de576d26586cec64b6116"
        )
        val expectedTag = hexToBytes("1ae10b594f09e26a7e902ecbd0600691")

        val encrypted = CryptoPrimitives.chacha20Poly1305Encrypt(key, nonce, aad, plaintext)
        assertArrayEquals(expectedCiphertext + expectedTag, encrypted)

        val decrypted = CryptoPrimitives.chacha20Poly1305Decrypt(key, nonce, aad, encrypted)
        assertArrayEquals(plaintext, decrypted)
    }

    @Test
    fun noiseNnpsk0HandshakeAndTransportRoundTrip() {
        val psk = ByteArray(32) { (it + 1).toByte() }
        val server = EspHomeNoiseSession(psk)

        // Simulate client side of Noise_NNpsk0_25519_ChaChaPoly_SHA256
        var h = EspHomeNoiseSession.initialHash()
        var ck = h.copyOf()
        h = CryptoPrimitives.sha256(h + "NoiseAPIInit\u0000\u0000".toByteArray(Charsets.US_ASCII))

        val pskOut = CryptoPrimitives.hkdf(ck, psk, 3)
        ck = pskOut[0]
        h = CryptoPrimitives.sha256(h + pskOut[1])
        var k = pskOut[2]

        val cePriv = ByteArray(32) { (0x40 + it).toByte() }
        val cePub = CryptoPrimitives.x25519(cePriv, CryptoPrimitives.X25519_BASEPOINT)
        h = CryptoPrimitives.sha256(h + cePub)
        val ceOut = CryptoPrimitives.hkdf(ck, cePub, 2)
        ck = ceOut[0]
        k = ceOut[1]

        val mac1 = CryptoPrimitives.chacha20Poly1305Encrypt(
            k, EspHomeNoiseSession.noiseNonce(0), h, ByteArray(0)
        )
        h = CryptoPrimitives.sha256(h + mac1)

        // Server processes msg1 -> returns msg2
        val msg2 = server.serverProcessAndReply(cePub + mac1)
        assertEquals(48, msg2.size)

        // Client processes msg2
        val sePub = msg2.copyOfRange(0, 32)
        val mac2 = msg2.copyOfRange(32, 48)
        h = CryptoPrimitives.sha256(h + sePub)
        val seOut = CryptoPrimitives.hkdf(ck, sePub, 2)
        ck = seOut[0]

        val ee = CryptoPrimitives.x25519(cePriv, sePub)
        val eeOut = CryptoPrimitives.hkdf(ck, ee, 2)
        ck = eeOut[0]
        k = eeOut[1]
        CryptoPrimitives.chacha20Poly1305Decrypt(k, EspHomeNoiseSession.noiseNonce(0), h, mac2)

        val split = CryptoPrimitives.hkdf(ck, ByteArray(0), 2)
        val clientTxKey = split[0]
        val clientRxKey = split[1]

        // Client sends encrypted PingRequest (type 7) -> Server reads it
        val clientFrameBytes = ByteArrayOutputStream()
        val plaintextReq = byteArrayOf(0x00, 0x07, 0x00, 0x00)
        val encryptedReq = CryptoPrimitives.chacha20Poly1305Encrypt(
            clientTxKey, EspHomeNoiseSession.noiseNonce(0), ByteArray(0), plaintextReq
        )
        EspHomeNoiseSession.writeNoisePacket(clientFrameBytes, encryptedReq)

        val decoded = server.readEncryptedFrame(ByteArrayInputStream(clientFrameBytes.toByteArray()))
        assertNotNull(decoded)
        assertEquals(EspHomeMessages.MSG_PING_REQUEST, decoded!!.messageType)
        assertEquals(0, decoded.payload.size)

        // Server sends encrypted HelloResponse -> Client decrypts it
        val serverOut = ByteArrayOutputStream()
        val helloPayload = EspHomeMessages.encodeHelloResponse("ha-magic-mirror")
        server.writeEncryptedFrame(serverOut, EspHomeMessages.MSG_HELLO_RESPONSE, helloPayload)

        val rawServerIn = ByteArrayInputStream(serverOut.toByteArray())
        assertEquals(0x01, rawServerIn.read())
        val serverEncrypted = EspHomeNoiseSession.readNoisePacketPayload(rawServerIn)
        val serverDecrypted = CryptoPrimitives.chacha20Poly1305Decrypt(
            clientRxKey, EspHomeNoiseSession.noiseNonce(0), ByteArray(0), serverEncrypted
        )
        val respType = ((serverDecrypted[0].toInt() and 0xFF) shl 8) or (serverDecrypted[1].toInt() and 0xFF)
        assertEquals(EspHomeMessages.MSG_HELLO_RESPONSE, respType)
    }

    @Test
    fun performServerHandshakeReadsClientHelloAndMsg1Indicators() {
        val psk = ByteArray(32) { (it + 1).toByte() }
        val server = EspHomeNoiseSession(psk)

        // Build Noise msg1
        var h = EspHomeNoiseSession.initialHash()
        var ck = h.copyOf()
        h = CryptoPrimitives.sha256(h + "NoiseAPIInit\u0000\u0000".toByteArray(Charsets.US_ASCII))
        val pskOut = CryptoPrimitives.hkdf(ck, psk, 3)
        ck = pskOut[0]
        h = CryptoPrimitives.sha256(h + pskOut[1])
        val k = pskOut[2]
        val cePriv = ByteArray(32) { (0x20 + it).toByte() }
        val cePub = CryptoPrimitives.x25519(cePriv, CryptoPrimitives.X25519_BASEPOINT)
        h = CryptoPrimitives.sha256(h + cePub)
        val ceOut = CryptoPrimitives.hkdf(ck, cePub, 2)
        val mac1 = CryptoPrimitives.chacha20Poly1305Encrypt(
            ceOut[1], EspHomeNoiseSession.noiseNonce(0), h, ByteArray(0)
        )

        // Wire stream after initial 0x01 was consumed by EspHomeServer:
        // [0x00, 0x00] (ClientHello len=0) + [0x01, 0x00, 0x31, 0x00] + cePub + mac1
        val clientWire = ByteArrayOutputStream()
        clientWire.write(0x00)
        clientWire.write(0x00)
        EspHomeNoiseSession.writeNoisePacket(clientWire, byteArrayOf(0x00) + cePub + mac1)

        val serverOut = ByteArrayOutputStream()
        server.performServerHandshake(
            ByteArrayInputStream(clientWire.toByteArray()),
            serverOut,
            "ha-magic-mirror",
            "AABBCCDDEEFF"
        )

        val outBytes = serverOut.toByteArray()
        assertEquals(0x01.toByte(), outBytes[0])
    }

    private fun hexToBytes(hex: String): ByteArray {
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
