package com.mtk.keyu

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * BoringSSL 兼容的纯 Kotlin SPAKE2-Ed25519 + HKDF-SHA256 + AES-128-GCM 实现。
 * 严格对齐 BoringSSL `crypto/curve25519/spake25519.cc` 与 Android `adb` 无线调试配对协议。
 */
object Spake2Ed25519 {
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val L: BigInteger = BigInteger.ONE.shiftLeft(252)
        .add(BigInteger("27742317777372353535851937790883648493"))
    private val TWO: BigInteger = BigInteger.valueOf(2)
    private val D: BigInteger = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P))
        .mod(P)
    private val TWO_D: BigInteger = TWO.multiply(D).mod(P)
    private val SQRT_M1: BigInteger = TWO.modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
    private val EXP_P5_8: BigInteger = P.subtract(BigInteger.valueOf(5)).shiftRight(3)

    private val CLIENT_NAME = "adb pair client\u0000".toByteArray(Charsets.UTF_8)
    private val SERVER_NAME = "adb pair server\u0000".toByteArray(Charsets.UTF_8)
    private val HKDF_INFO = "adb pairing_auth aes-128-gcm key".toByteArray(Charsets.UTF_8)

    internal data class ExtPoint(
        val x: BigInteger,
        val y: BigInteger,
        val z: BigInteger,
        val t: BigInteger,
    )

    private val IDENTITY = ExtPoint(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    // RFC 8032 Ed25519 基点 B
    internal val BASE_B: ExtPoint = run {
        val y = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
        decodeFromXY(null, y, wantEvenX = true)!!
    }

    // BoringSSL SPAKE2 预计算标准点 M（Alice 盲化基点）与 N（Bob 盲化基点）
    internal val POINT_M: ExtPoint = fromAffine(
        BigInteger("31406539342727633121250288103050113562375374900226415211311216773867585644232"),
        BigInteger("21177308356423958466833845032658859666296341766942662650232962324899758529114")
    )
    internal val POINT_N: ExtPoint = fromAffine(
        BigInteger("49918732221787544735331783592030787422991506689877079631459872391322455579424"),
        BigInteger("54629554431565467720832445949441049581317094546788069926228343916274969994000")
    )

    private fun fromAffine(x: BigInteger, y: BigInteger): ExtPoint {
        val xm = x.mod(P)
        val ym = y.mod(P)
        return ExtPoint(xm, ym, BigInteger.ONE, xm.multiply(ym).mod(P))
    }

    private fun isOnCurve(pt: ExtPoint): Boolean {
        val zInv = runCatching { pt.z.modInverse(P) }.getOrNull() ?: return false
        val x = pt.x.multiply(zInv).mod(P)
        val y = pt.y.multiply(zInv).mod(P)
        val x2 = x.multiply(x).mod(P)
        val y2 = y.multiply(y).mod(P)
        val lhs = y2.subtract(x2).mod(P)
        val rhs = BigInteger.ONE.add(D.multiply(x2).mod(P).multiply(y2)).mod(P)
        return lhs == rhs
    }

    private fun add(p1: ExtPoint, p2: ExtPoint): ExtPoint {
        val a = p1.y.subtract(p1.x).mod(P).multiply(p2.y.subtract(p2.x).mod(P)).mod(P)
        val b = p1.y.add(p1.x).mod(P).multiply(p2.y.add(p2.x).mod(P)).mod(P)
        val c = p1.t.multiply(TWO_D).mod(P).multiply(p2.t).mod(P)
        val d = p1.z.multiply(TWO).mod(P).multiply(p2.z).mod(P)
        val e = b.subtract(a).mod(P)
        val f = d.subtract(c).mod(P)
        val g = d.add(c).mod(P)
        val h = b.add(a).mod(P)
        return ExtPoint(
            x = e.multiply(f).mod(P),
            y = g.multiply(h).mod(P),
            z = f.multiply(g).mod(P),
            t = e.multiply(h).mod(P)
        )
    }

    private fun negate(p: ExtPoint): ExtPoint =
        ExtPoint(P.subtract(p.x).mod(P), p.y, p.z, P.subtract(p.t).mod(P))

    private fun sub(p1: ExtPoint, p2: ExtPoint): ExtPoint = add(p1, negate(p2))

    internal fun scalarMult(k: BigInteger, base: ExtPoint): ExtPoint {
        var r0 = IDENTITY
        var r1 = base
        for (i in k.bitLength() - 1 downTo 0) {
            if (k.testBit(i)) {
                r0 = add(r0, r1)
                r1 = add(r1, r1)
            } else {
                r1 = add(r0, r1)
                r0 = add(r0, r0)
            }
        }
        return r0
    }

    internal fun encodePoint(pt: ExtPoint): ByteArray {
        val zInv = pt.z.modInverse(P)
        val x = pt.x.multiply(zInv).mod(P)
        val y = pt.y.multiply(zInv).mod(P)
        val out = ByteArray(32)
        val yb = y.toByteArray()
        for (i in 0 until minOf(32, yb.size)) {
            val src = yb[yb.size - 1 - i]
            out[i] = src
        }
        if (x.testBit(0)) {
            out[31] = (out[31].toInt() or 0x80).toByte()
        }
        return out
    }

    private fun decodeFromXY(signBit: Int?, y: BigInteger, wantEvenX: Boolean = false): ExtPoint? {
        if (y < BigInteger.ZERO || y >= P) return null
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        val v3 = v.modPow(BigInteger.valueOf(3), P)
        val v7 = v.modPow(BigInteger.valueOf(7), P)
        val uv7 = u.multiply(v7).mod(P)
        var x = u.multiply(v3).mod(P).multiply(uv7.modPow(EXP_P5_8, P)).mod(P)
        val check = v.multiply(x.multiply(x).mod(P)).mod(P)
        if (check != u) {
            if (check == P.subtract(u).mod(P)) {
                x = x.multiply(SQRT_M1).mod(P)
            } else {
                return null
            }
        }
        if (x == BigInteger.ZERO) {
            if (signBit == 1) return null
            return fromAffine(BigInteger.ZERO, y)
        }
        if (signBit != null) {
            val xSign = if (x.testBit(0)) 1 else 0
            if (xSign != signBit) x = P.subtract(x)
        } else if (wantEvenX && x.testBit(0)) {
            x = P.subtract(x)
        }
        val pt = fromAffine(x, y)
        return if (isOnCurve(pt)) pt else null
    }

    internal fun decodePoint(encoded: ByteArray): ExtPoint? {
        if (encoded.size != 32) return null
        val signBit = (encoded[31].toInt() ushr 7) and 1
        val le = encoded.copyOf()
        le[31] = (le[31].toInt() and 0x7F).toByte()
        val be = ByteArray(32)
        for (i in 0 until 32) be[i] = le[31 - i]
        val y = BigInteger(1, be)
        return decodeFromXY(signBit, y)
    }

    private fun littleEndianToBigInt(bytes: ByteArray): BigInteger {
        val be = ByteArray(bytes.size)
        for (i in bytes.indices) be[i] = bytes[bytes.size - 1 - i]
        return BigInteger(1, be)
    }

    /** 单次 SPAKE2-Ed25519 会话上下文，复现 BoringSSL `SPAKE2_CTX` 完整数学与状态机。 */
    class Session(val isClient: Boolean = true) {
        private lateinit var privateKey: BigInteger
        private lateinit var passwordHash: ByteArray
        private lateinit var passwordScalar: BigInteger
        private lateinit var myMsg: ByteArray
        private var generated = false
        private var processed = false

        fun generateMessage(passwordBytes: ByteArray): ByteArray {
            check(!generated) { "SPAKE2 message already generated" }
            val rand = ByteArray(64)
            SecureRandom().nextBytes(rand)
            val privReduced = littleEndianToBigInt(rand).mod(L)
            privateKey = privReduced.shiftLeft(3) // clear cofactor: x % 8 == 0

            val sha512 = MessageDigest.getInstance("SHA-512")
            passwordHash = sha512.digest(passwordBytes)
            var pw = littleEndianToBigInt(passwordHash).mod(L)

            // BoringSSL password_scalar hack: add L / 2L / 4L (do NOT reduce mod L afterward) so pw % 8 == 0
            if (pw.testBit(0)) pw = pw.add(L)
            if (pw.testBit(1)) pw = pw.add(L.shiftLeft(1))
            if (pw.testBit(2)) pw = pw.add(L.shiftLeft(2))
            passwordScalar = pw

            val p = scalarMult(privateKey, BASE_B)
            val maskPoint = scalarMult(passwordScalar, if (isClient) POINT_M else POINT_N)
            val pStar = add(p, maskPoint)
            myMsg = encodePoint(pStar)
            generated = true
            return myMsg.copyOf()
        }

        fun processMessage(theirMsg: ByteArray): ByteArray {
            check(generated && !processed) { "Invalid SPAKE2 state" }
            val qStar = decodePoint(theirMsg) ?: throw IllegalArgumentException("Invalid peer SPAKE2 point")
            val peerMask = scalarMult(passwordScalar, if (isClient) POINT_N else POINT_M)
            val q = sub(qStar, peerMask)
            val dhShared = encodePoint(scalarMult(privateKey, q))

            val myName = if (isClient) CLIENT_NAME else SERVER_NAME
            val theirName = if (isClient) SERVER_NAME else CLIENT_NAME

            val md = MessageDigest.getInstance("SHA-512")
            fun updateWithLen(data: ByteArray) {
                val lenLe = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(data.size.toLong()).array()
                md.update(lenLe)
                md.update(data)
            }
            if (isClient) {
                updateWithLen(myName)
                updateWithLen(theirName)
                updateWithLen(myMsg)
                updateWithLen(theirMsg)
            } else {
                updateWithLen(theirName)
                updateWithLen(myName)
                updateWithLen(theirMsg)
                updateWithLen(myMsg)
            }
            updateWithLen(dhShared)
            updateWithLen(passwordHash)
            processed = true
            return md.digest()
        }
    }

    /** RFC 5869 HKDF-SHA256，派生 AES-128-GCM 16 字节会话密钥（完全匹配 `adb pairing_auth`）。 */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray = ByteArray(0), info: ByteArray = HKDF_INFO, len: Int = 16): ByteArray {
        val realSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val extractMac = Mac.getInstance("HmacSHA256")
        extractMac.init(SecretKeySpec(realSalt, "HmacSHA256"))
        val prk = extractMac.doFinal(ikm)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArray(len)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < len) {
            expandMac.reset()
            expandMac.update(t)
            expandMac.update(info)
            expandMac.update(counter.toByte())
            t = expandMac.doFinal()
            val copy = minOf(t.size, len - offset)
            t.copyInto(out, offset, 0, copy)
            offset += copy
            counter++
        }
        return out
    }

    /** BoringSSL `EVP_AEAD_CTX(aes_128_gcm)` 对应双向递增序列号加密器。 */
    class PairingCipher(keyMaterial64: ByteArray) {
        private val aesKey = SecretKeySpec(hkdfSha256(keyMaterial64), "AES")
        private var encSeq = 0L
        private var decSeq = 0L

        private fun nonce(seq: Long): ByteArray =
            ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(seq).array()

        fun encrypt(plain: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(128, nonce(encSeq++)))
            return cipher.doFinal(plain)
        }

        fun decrypt(ciphertext: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, nonce(decSeq++)))
            return cipher.doFinal(ciphertext)
        }
    }

    /** 加密自检：核对 B/M/N 编码、RFC8032 基点与 Alice↔Bob 全流程加解密一致。 */
    fun selfTest(): Boolean {
        val encB = encodePoint(BASE_B).joinToString("") { "%02x".format(it) }
        val encM = encodePoint(POINT_M).joinToString("") { "%02x".format(it) }
        val encN = encodePoint(POINT_N).joinToString("") { "%02x".format(it) }
        if (encB != "5866666666666666666666666666666666666666666666666666666666666666") return false
        if (encM != "5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e") return false
        if (encN != "10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778") return false
        val pw = "482916".toByteArray(Charsets.UTF_8) + ByteArray(64) { it.toByte() }
        val alice = Session(isClient = true)
        val bob = Session(isClient = false)
        val mAlice = alice.generateMessage(pw)
        val mBob = bob.generateMessage(pw)
        val kAlice = alice.processMessage(mBob)
        val kBob = bob.processMessage(mAlice)
        if (!kAlice.contentEquals(kBob)) return false
        val cAlice = PairingCipher(kAlice)
        val cBob = PairingCipher(kBob)
        val sample = "multica-peer-info-test".toByteArray(Charsets.UTF_8)
        val sealed = cAlice.encrypt(sample)
        val opened = cBob.decrypt(sealed)
        return sample.contentEquals(opened)
    }
}
