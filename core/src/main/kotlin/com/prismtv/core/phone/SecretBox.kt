package com.prismtv.core.phone

/**
 * NaCl's secretbox (XSalsa20 + Poly1305), byte for byte the same as TweetNaCl's `nacl.secretbox`, which
 * the phone page uses. The phone page is plain http on the home network, where browsers don't offer
 * WebCrypto, so the two ends share this construction instead: a 32-byte key from the QR code (it never
 * crosses the network), a fresh random 24-byte nonce per message, and a 16-byte tag in front of the
 * ciphertext. A box that was changed, or made with another key, doesn't open.
 *
 * (The launcher's Phone Companion's, as it is there: the phone app's page seals its messages the same way.)
 */
object SecretBox {
    const val KeyBytes = 32
    const val NonceBytes = 24
    const val TagBytes = 16

    /** Encrypts and authenticates [message]: tag (16 bytes) then ciphertext. */
    fun seal(message: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray {
        require(nonce.size == NonceBytes && key.size == KeyBytes)
        val sub = hsalsa20(key, nonce)
        val polyKey = ByteArray(32)
        val out = ByteArray(TagBytes + message.size)
        // Keystream block 0: its first 32 bytes are the Poly1305 key, the rest encrypts the message.
        stream(sub, nonce, message, 0, message.size, out, TagBytes, polyKey)
        poly1305(out, TagBytes, message.size, polyKey, out, 0)
        polyKey.fill(0)
        return out
    }

    /** The message in [box], or null when the tag doesn't match (tampered, or the wrong key). */
    fun open(box: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray? {
        if (nonce.size != NonceBytes || key.size != KeyBytes || box.size < TagBytes) return null
        val sub = hsalsa20(key, nonce)
        val polyKey = ByteArray(32)
        // Only the first keystream block, for the Poly1305 key: nothing is decrypted before the tag checks.
        stream(sub, nonce, ByteArray(0), 0, 0, ByteArray(0), 0, polyKey)
        val tag = ByteArray(TagBytes)
        poly1305(box, TagBytes, box.size - TagBytes, polyKey, tag, 0)
        polyKey.fill(0)
        var diff = 0
        for (i in 0 until TagBytes) diff = diff or (tag[i].toInt() xor box[i].toInt())
        if (diff != 0) return null
        val out = ByteArray(box.size - TagBytes)
        stream(sub, nonce, box, TagBytes, out.size, out, 0, null)
        return out
    }

    // ------------------------------------------------------------------------------------ Salsa20

    private const val S0 = 0x61707865
    private const val S1 = 0x3320646e
    private const val S2 = 0x79622d32
    private const val S3 = 0x6b206574

    private fun le32(b: ByteArray, i: Int): Int =
        (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8) or
            ((b[i + 2].toInt() and 0xff) shl 16) or ((b[i + 3].toInt() and 0xff) shl 24)

    /** The 20 rounds on [x] in place. */
    private fun rounds(x: IntArray) {
        var x0 = x[0]; var x1 = x[1]; var x2 = x[2]; var x3 = x[3]
        var x4 = x[4]; var x5 = x[5]; var x6 = x[6]; var x7 = x[7]
        var x8 = x[8]; var x9 = x[9]; var x10 = x[10]; var x11 = x[11]
        var x12 = x[12]; var x13 = x[13]; var x14 = x[14]; var x15 = x[15]
        repeat(10) {
            // Columns.
            x4 = x4 xor (x0 + x12).rotateLeft(7); x8 = x8 xor (x4 + x0).rotateLeft(9)
            x12 = x12 xor (x8 + x4).rotateLeft(13); x0 = x0 xor (x12 + x8).rotateLeft(18)
            x9 = x9 xor (x5 + x1).rotateLeft(7); x13 = x13 xor (x9 + x5).rotateLeft(9)
            x1 = x1 xor (x13 + x9).rotateLeft(13); x5 = x5 xor (x1 + x13).rotateLeft(18)
            x14 = x14 xor (x10 + x6).rotateLeft(7); x2 = x2 xor (x14 + x10).rotateLeft(9)
            x6 = x6 xor (x2 + x14).rotateLeft(13); x10 = x10 xor (x6 + x2).rotateLeft(18)
            x3 = x3 xor (x15 + x11).rotateLeft(7); x7 = x7 xor (x3 + x15).rotateLeft(9)
            x11 = x11 xor (x7 + x3).rotateLeft(13); x15 = x15 xor (x11 + x7).rotateLeft(18)
            // Rows.
            x1 = x1 xor (x0 + x3).rotateLeft(7); x2 = x2 xor (x1 + x0).rotateLeft(9)
            x3 = x3 xor (x2 + x1).rotateLeft(13); x0 = x0 xor (x3 + x2).rotateLeft(18)
            x6 = x6 xor (x5 + x4).rotateLeft(7); x7 = x7 xor (x6 + x5).rotateLeft(9)
            x4 = x4 xor (x7 + x6).rotateLeft(13); x5 = x5 xor (x4 + x7).rotateLeft(18)
            x11 = x11 xor (x10 + x9).rotateLeft(7); x8 = x8 xor (x11 + x10).rotateLeft(9)
            x9 = x9 xor (x8 + x11).rotateLeft(13); x10 = x10 xor (x9 + x8).rotateLeft(18)
            x12 = x12 xor (x15 + x14).rotateLeft(7); x13 = x13 xor (x12 + x15).rotateLeft(9)
            x14 = x14 xor (x13 + x12).rotateLeft(13); x15 = x15 xor (x14 + x13).rotateLeft(18)
        }
        x[0] = x0; x[1] = x1; x[2] = x2; x[3] = x3; x[4] = x4; x[5] = x5; x[6] = x6; x[7] = x7
        x[8] = x8; x[9] = x9; x[10] = x10; x[11] = x11; x[12] = x12; x[13] = x13; x[14] = x14; x[15] = x15
    }

    /** HSalsa20 of the key and the nonce's first 16 bytes: XSalsa20's subkey, as 8 words. */
    private fun hsalsa20(key: ByteArray, nonce: ByteArray): IntArray {
        val x = intArrayOf(
            S0, le32(key, 0), le32(key, 4), le32(key, 8), le32(key, 12),
            S1, le32(nonce, 0), le32(nonce, 4), le32(nonce, 8), le32(nonce, 12),
            S2, le32(key, 16), le32(key, 20), le32(key, 24), le32(key, 28), S3,
        )
        rounds(x)
        return intArrayOf(x[0], x[5], x[10], x[15], x[6], x[7], x[8], x[9])
    }

    /**
     * XSalsa20 with subkey [k] and the nonce's last 8 bytes. Keystream block 0 gives [polyKey] (its first
     * 32 bytes, when asked for) and then XORs the input from its byte 32 on; later blocks XOR the rest.
     */
    private fun stream(
        k: IntArray, nonce: ByteArray,
        input: ByteArray, inOff: Int, len: Int,
        out: ByteArray, outOff: Int,
        polyKey: ByteArray?,
    ) {
        val n0 = le32(nonce, 16)
        val n1 = le32(nonce, 20)
        val state = IntArray(16)
        val x = IntArray(16)
        val block = ByteArray(64)
        var counter = 0L
        var done = 0
        var first = true
        while (first || done < len) {
            state[0] = S0; state[1] = k[0]; state[2] = k[1]; state[3] = k[2]; state[4] = k[3]
            state[5] = S1; state[6] = n0; state[7] = n1; state[8] = counter.toInt(); state[9] = (counter ushr 32).toInt()
            state[10] = S2; state[11] = k[4]; state[12] = k[5]; state[13] = k[6]; state[14] = k[7]; state[15] = S3
            state.copyInto(x)
            rounds(x)
            for (i in 0 until 16) {
                val w = x[i] + state[i]
                block[i * 4] = w.toByte()
                block[i * 4 + 1] = (w ushr 8).toByte()
                block[i * 4 + 2] = (w ushr 16).toByte()
                block[i * 4 + 3] = (w ushr 24).toByte()
            }
            val start = if (first) 32 else 0
            if (first) polyKey?.let { block.copyInto(it, 0, 0, 32) }
            val n = minOf(64 - start, len - done)
            for (i in 0 until n) out[outOff + done + i] = (input[inOff + done + i].toInt() xor block[start + i].toInt()).toByte()
            done += n
            counter++
            first = false
        }
        block.fill(0)
        x.fill(0)
    }

    // ------------------------------------------------------------------------------------ Poly1305

    private fun u32(b: ByteArray, i: Int): Long = le32(b, i).toLong() and 0xffffffffL

    /** Poly1305 of m[off until off+len] with [key] (32 bytes), written to tagOut[tagOff..+16]. 26-bit limbs. */
    private fun poly1305(m: ByteArray, off: Int, len: Int, key: ByteArray, tagOut: ByteArray, tagOff: Int) {
        val r0 = u32(key, 0) and 0x3ffffff
        val r1 = (u32(key, 3) ushr 2) and 0x3ffff03
        val r2 = (u32(key, 6) ushr 4) and 0x3ffc0ff
        val r3 = (u32(key, 9) ushr 6) and 0x3f03fff
        val r4 = (u32(key, 12) ushr 8) and 0x00fffff
        val s1 = r1 * 5; val s2 = r2 * 5; val s3 = r3 * 5; val s4 = r4 * 5
        var h0 = 0L; var h1 = 0L; var h2 = 0L; var h3 = 0L; var h4 = 0L
        val tail = ByteArray(16)
        var pos = off
        val end = off + len
        while (pos < end) {
            val src: ByteArray
            val at: Int
            val hibit: Long
            if (end - pos >= 16) {
                src = m; at = pos; hibit = 1L shl 24
                pos += 16
            } else {
                // The last, short block: a 1 after its bytes, then zeros.
                tail.fill(0)
                val n = end - pos
                m.copyInto(tail, 0, pos, end)
                tail[n] = 1
                src = tail; at = 0; hibit = 0L
                pos = end
            }
            h0 += u32(src, at) and 0x3ffffff
            h1 += (u32(src, at + 3) ushr 2) and 0x3ffffff
            h2 += (u32(src, at + 6) ushr 4) and 0x3ffffff
            h3 += (u32(src, at + 9) ushr 6) and 0x3ffffff
            h4 += (u32(src, at + 12) ushr 8) or hibit

            val d0 = h0 * r0 + h1 * s4 + h2 * s3 + h3 * s2 + h4 * s1
            var d1 = h0 * r1 + h1 * r0 + h2 * s4 + h3 * s3 + h4 * s2
            var d2 = h0 * r2 + h1 * r1 + h2 * r0 + h3 * s4 + h4 * s3
            var d3 = h0 * r3 + h1 * r2 + h2 * r1 + h3 * r0 + h4 * s4
            var d4 = h0 * r4 + h1 * r3 + h2 * r2 + h3 * r1 + h4 * r0
            var c = d0 ushr 26; h0 = d0 and 0x3ffffff
            d1 += c; c = d1 ushr 26; h1 = d1 and 0x3ffffff
            d2 += c; c = d2 ushr 26; h2 = d2 and 0x3ffffff
            d3 += c; c = d3 ushr 26; h3 = d3 and 0x3ffffff
            d4 += c; c = d4 ushr 26; h4 = d4 and 0x3ffffff
            h0 += c * 5; c = h0 ushr 26; h0 = h0 and 0x3ffffff
            h1 += c
        }
        var c = h1 ushr 26; h1 = h1 and 0x3ffffff
        h2 += c; c = h2 ushr 26; h2 = h2 and 0x3ffffff
        h3 += c; c = h3 ushr 26; h3 = h3 and 0x3ffffff
        h4 += c; c = h4 ushr 26; h4 = h4 and 0x3ffffff
        h0 += c * 5; c = h0 ushr 26; h0 = h0 and 0x3ffffff
        h1 += c

        // h - p, kept when h >= p (2^130 - 5).
        var g0 = h0 + 5; c = g0 ushr 26; g0 = g0 and 0x3ffffff
        var g1 = h1 + c; c = g1 ushr 26; g1 = g1 and 0x3ffffff
        var g2 = h2 + c; c = g2 ushr 26; g2 = g2 and 0x3ffffff
        var g3 = h3 + c; c = g3 ushr 26; g3 = g3 and 0x3ffffff
        var g4 = h4 + c - (1L shl 26)
        var mask = (g4 ushr 63) - 1 // all ones when g4 >= 0
        g0 = g0 and mask; g1 = g1 and mask; g2 = g2 and mask; g3 = g3 and mask; g4 = g4 and mask
        mask = mask.inv()
        h0 = (h0 and mask) or g0; h1 = (h1 and mask) or g1; h2 = (h2 and mask) or g2
        h3 = (h3 and mask) or g3; h4 = (h4 and mask) or g4

        // To 128 bits, plus the second half of the key.
        val w0 = (h0 or (h1 shl 26)) and 0xffffffffL
        val w1 = ((h1 ushr 6) or (h2 shl 20)) and 0xffffffffL
        val w2 = ((h2 ushr 12) or (h3 shl 14)) and 0xffffffffL
        val w3 = ((h3 ushr 18) or (h4 shl 8)) and 0xffffffffL
        var f = w0 + u32(key, 16)
        val o0 = f; f = w1 + u32(key, 20) + (f ushr 32)
        val o1 = f; f = w2 + u32(key, 24) + (f ushr 32)
        val o2 = f; f = w3 + u32(key, 28) + (f ushr 32)
        val o3 = f
        longArrayOf(o0, o1, o2, o3).forEachIndexed { i, v ->
            tagOut[tagOff + i * 4] = v.toByte()
            tagOut[tagOff + i * 4 + 1] = (v ushr 8).toByte()
            tagOut[tagOff + i * 4 + 2] = (v ushr 16).toByte()
            tagOut[tagOff + i * 4 + 3] = (v ushr 24).toByte()
        }
    }
}
