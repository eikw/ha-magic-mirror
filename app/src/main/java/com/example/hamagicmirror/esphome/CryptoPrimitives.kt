package com.example.hamagicmirror.esphome

import java.math.BigInteger
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin cryptographic primitives for ESPHome Noise_NNpsk0_25519_ChaChaPoly_SHA256
 * compatible with Android 8.1 (API 27) without external crypto dependencies.
 */
object CryptoPrimitives {

    private val P_25519 = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24 = BigInteger.valueOf(121665)
    private val P_1305 = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5))

    val X25519_BASEPOINT = ByteArray(32).apply { this[0] = 9 }

    fun sha256(data: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(data)
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /**
     * Noise HKDF(chainingKey, inputKeyMaterial, numOutputs).
     */
    fun hkdf(chainingKey: ByteArray, inputKeyMaterial: ByteArray, numOutputs: Int): List<ByteArray> {
        val tempKey = hmacSha256(chainingKey, inputKeyMaterial)
        val out1 = hmacSha256(tempKey, byteArrayOf(0x01))
        if (numOutputs == 1) return listOf(out1)
        val out2 = hmacSha256(tempKey, out1 + byteArrayOf(0x02))
        if (numOutputs == 2) return listOf(out1, out2)
        val out3 = hmacSha256(tempKey, out2 + byteArrayOf(0x03))
        return listOf(out1, out2, out3)
    }

    /**
     * RFC 7748 X25519 scalar multiplication: k * u.
     */
    fun x25519(kBytes: ByteArray, uBytes: ByteArray): ByteArray {
        require(kBytes.size == 32 && uBytes.size == 32)
        val k = clampScalar(kBytes)
        val u = decodeLittleEndian25519(uBytes)

        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = u
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = if (k.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap != 0) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt

            val a = x2.add(z2).mod(P_25519)
            val aa = a.multiply(a).mod(P_25519)
            val b = x2.subtract(z2).mod(P_25519)
            val bb = b.multiply(b).mod(P_25519)
            val e = aa.subtract(bb).mod(P_25519)
            val c = x3.add(z3).mod(P_25519)
            val d = x3.subtract(z3).mod(P_25519)
            val da = d.multiply(a).mod(P_25519)
            val cb = c.multiply(b).mod(P_25519)

            val daPlusCb = da.add(cb).mod(P_25519)
            x3 = daPlusCb.multiply(daPlusCb).mod(P_25519)
            val daMinusCb = da.subtract(cb).mod(P_25519)
            z3 = u.multiply(daMinusCb.multiply(daMinusCb).mod(P_25519)).mod(P_25519)
            x2 = aa.multiply(bb).mod(P_25519)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P_25519)).mod(P_25519)
        }

        if (swap != 0) {
            x2 = x3
            z2 = z3
        }

        val res = x2.multiply(z2.modInverse(P_25519)).mod(P_25519)
        return encodeLittleEndian32(res)
    }

    private fun clampScalar(scalar: ByteArray): BigInteger {
        val copy = scalar.copyOf()
        copy[0] = (copy[0].toInt() and 248).toByte()
        copy[31] = (copy[31].toInt() and 127).toByte()
        copy[31] = (copy[31].toInt() or 64).toByte()
        return BigInteger(1, copy.reversedArray())
    }

    private fun decodeLittleEndian25519(u: ByteArray): BigInteger {
        val copy = u.copyOf()
        copy[31] = (copy[31].toInt() and 0x7F).toByte()
        return BigInteger(1, copy.reversedArray()).mod(P_25519)
    }

    private fun encodeLittleEndian32(value: BigInteger): ByteArray {
        val be = value.toByteArray()
        val out = ByteArray(32)
        val start = if (be.size > 32 && be[0] == 0.toByte()) 1 else 0
        val len = (be.size - start).coerceAtMost(32)
        for (i in 0 until len) {
            out[i] = be[be.size - 1 - i]
        }
        return out
    }

    /**
     * RFC 8439 ChaCha20-Poly1305 AEAD encryption. Returns ciphertext || 16-byte tag.
     */
    fun chacha20Poly1305Encrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        plaintext: ByteArray
    ): ByteArray {
        val otk = chacha20Block(key, 0, nonce).copyOf(32)
        val ciphertext = chacha20Xor(key, 1, nonce, plaintext)
        val macData = buildPoly1305MacData(aad, ciphertext)
        val tag = poly1305(macData, otk)
        return ciphertext + tag
    }

    /**
     * RFC 8439 ChaCha20-Poly1305 AEAD decryption. Throws if authentication tag fails.
     */
    fun chacha20Poly1305Decrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        ciphertextWithTag: ByteArray
    ): ByteArray {
        require(ciphertextWithTag.size >= 16) { "Ciphertext too short" }
        val ctLen = ciphertextWithTag.size - 16
        val ciphertext = ciphertextWithTag.copyOfRange(0, ctLen)
        val expectedTag = ciphertextWithTag.copyOfRange(ctLen, ciphertextWithTag.size)

        val otk = chacha20Block(key, 0, nonce).copyOf(32)
        val macData = buildPoly1305MacData(aad, ciphertext)
        val actualTag = poly1305(macData, otk)

        if (!MessageDigest.isEqual(expectedTag, actualTag)) {
            throw SecurityException("ChaCha20-Poly1305 authentication failed")
        }
        return chacha20Xor(key, 1, nonce, ciphertext)
    }

    private fun chacha20Xor(key: ByteArray, counter: Int, nonce: ByteArray, input: ByteArray): ByteArray {
        val out = ByteArray(input.size)
        var blockCounter = counter
        var offset = 0
        while (offset < input.size) {
            val keyStream = chacha20Block(key, blockCounter++, nonce)
            val blockLen = (input.size - offset).coerceAtMost(64)
            for (i in 0 until blockLen) {
                out[offset + i] = (input[offset + i].toInt() xor keyStream[i].toInt()).toByte()
            }
            offset += blockLen
        }
        return out
    }

    private fun chacha20Block(key: ByteArray, counter: Int, nonce: ByteArray): ByteArray {
        val state = IntArray(16)
        state[0] = 0x61707865
        state[1] = 0x3320646e
        state[2] = 0x79622d32
        state[3] = 0x6b206574
        for (i in 0 until 8) state[4 + i] = leInt(key, i * 4)
        state[12] = counter
        for (i in 0 until 3) state[13 + i] = leInt(nonce, i * 4)

        val working = state.copyOf()
        repeat(10) {
            quarterRound(working, 0, 4, 8, 12)
            quarterRound(working, 1, 5, 9, 13)
            quarterRound(working, 2, 6, 10, 14)
            quarterRound(working, 3, 7, 11, 15)
            quarterRound(working, 0, 5, 10, 15)
            quarterRound(working, 1, 6, 11, 12)
            quarterRound(working, 2, 7, 8, 13)
            quarterRound(working, 3, 4, 9, 14)
        }

        val out = ByteArray(64)
        for (i in 0 until 16) {
            val v = working[i] + state[i]
            out[i * 4] = (v and 0xFF).toByte()
            out[i * 4 + 1] = ((v ushr 8) and 0xFF).toByte()
            out[i * 4 + 2] = ((v ushr 16) and 0xFF).toByte()
            out[i * 4 + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        return out
    }

    private fun quarterRound(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 16)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 12)
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 8)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 7)
    }

    private fun leInt(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun buildPoly1305MacData(aad: ByteArray, ciphertext: ByteArray): ByteArray {
        val aadPad = (16 - (aad.size % 16)) % 16
        val ctPad = (16 - (ciphertext.size % 16)) % 16
        val out = ByteArray(aad.size + aadPad + ciphertext.size + ctPad + 16)
        var pos = 0
        System.arraycopy(aad, 0, out, pos, aad.size); pos += aad.size + aadPad
        System.arraycopy(ciphertext, 0, out, pos, ciphertext.size); pos += ciphertext.size + ctPad
        putLe64(out, pos, aad.size.toLong()); pos += 8
        putLe64(out, pos, ciphertext.size.toLong())
        return out
    }

    private fun putLe64(out: ByteArray, offset: Int, v: Long) {
        for (i in 0 until 8) {
            out[offset + i] = ((v ushr (i * 8)) and 0xFFL).toByte()
        }
    }

    private fun poly1305(msg: ByteArray, key: ByteArray): ByteArray {
        val rBytes = key.copyOfRange(0, 16)
        rBytes[3] = (rBytes[3].toInt() and 15).toByte()
        rBytes[7] = (rBytes[7].toInt() and 15).toByte()
        rBytes[11] = (rBytes[11].toInt() and 15).toByte()
        rBytes[15] = (rBytes[15].toInt() and 15).toByte()
        rBytes[4] = (rBytes[4].toInt() and 252).toByte()
        rBytes[8] = (rBytes[8].toInt() and 252).toByte()
        rBytes[12] = (rBytes[12].toInt() and 252).toByte()

        val r = BigInteger(1, rBytes.reversedArray())
        val s = BigInteger(1, key.copyOfRange(16, 32).reversedArray())

        var acc = BigInteger.ZERO
        var offset = 0
        while (offset < msg.size) {
            val len = (msg.size - offset).coerceAtMost(16)
            val block = ByteArray(len + 1)
            for (i in 0 until len) {
                block[len - i] = msg[offset + i]
            }
            block[0] = 1
            val n = BigInteger(1, block)
            acc = acc.add(n).multiply(r).mod(P_1305)
            offset += len
        }

        val tagInt = acc.add(s)
        val tag = ByteArray(16)
        val be = tagInt.toByteArray()
        for (i in 0 until 16) {
            val idx = be.size - 1 - i
            tag[i] = if (idx >= 0) be[idx] else 0
        }
        return tag
    }
}
