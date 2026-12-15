package com.mtk.keyu

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.RequiresApi
import org.conscrypt.Conscrypt
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.security.Key
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.RSAPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * 纯 Kotlin 本机无线调试协议栈（RSA-2048 密钥、X.509 自签证书、TLS 1.3 Pairing/Connect 与 mDNS 发现）。
 * 依赖 Conscrypt 公开 API `Conscrypt.exportKeyingMaterial`，无任何 hidden API 与 BouncyCastle 依赖。
 */
@RequiresApi(Build.VERSION_CODES.R)
class LocalAdbKey(private val prefs: SharedPreferences, keyName: String = "multica@android") {
    private val privateKey: RSAPrivateKey
    val publicKey: RSAPublicKey
    val certificate: X509Certificate

    init {
        ensureConscryptProvider()
        privateKey = getOrCreatePrivateKey()
        publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(RSAPublicKeySpec(privateKey.modulus, RSAKeyGenParameterSpec.F4)) as RSAPublicKey
        certificate = buildSelfSignedX509Cert(privateKey, publicKey)
    }

    val adbPublicKey: ByteArray by lazy { adbEncoded(publicKey, keyName) }

    val sslContext: SSLContext by lazy {
        val ctx = SSLContext.getInstance("TLSv1.3", Conscrypt.newProvider())
        ctx.init(arrayOf(keyManager), arrayOf(loopbackTrustManager), SecureRandom())
        ctx
    }

    fun signAuthToken(token: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, privateKey)
        cipher.update(AUTH_TOKEN_PADDING)
        return cipher.doFinal(token)
    }

    private fun getOrCreatePrivateKey(): RSAPrivateKey {
        val rawSaved = prefs.getString(PREF_ADB_KEY, null)
        if (!rawSaved.isNullOrEmpty()) {
            runCatching {
                val enc = Base64.decode(rawSaved, Base64.NO_WRAP)
                val pkcs8 = decryptWithKeyStore(enc)
                if (pkcs8 != null) {
                    return KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(pkcs8)) as RSAPrivateKey
                }
            }
        }
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA)
        kpg.initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
        val kp = kpg.generateKeyPair()
        val priv = kp.private as RSAPrivateKey
        runCatching {
            val wrapped = encryptWithKeyStore(priv.encoded)
            if (wrapped != null) {
                prefs.edit().putString(PREF_ADB_KEY, Base64.encodeToString(wrapped, Base64.NO_WRAP)).apply()
            }
        }
        return priv
    }

    private fun getOrCreateAesWrapKey(): Key? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        ks.getKey(KEYSTORE_ALIAS, null) ?: run {
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            kg.init(spec)
            kg.generateKey()
        }
    }.getOrNull()

    private fun encryptWithKeyStore(plain: ByteArray): ByteArray? {
        val key = getOrCreateAesWrapKey() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(KEY_AAD)
        val body = cipher.doFinal(plain)
        return cipher.iv + body
    }

    private fun decryptWithKeyStore(blob: ByteArray): ByteArray? {
        if (blob.size <= 28) return null
        val key = getOrCreateAesWrapKey() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
        cipher.updateAAD(KEY_AAD)
        return cipher.doFinal(blob, 12, blob.size - 12)
    }

    private val keyManager = object : X509ExtendedKeyManager() {
        private val alias = "multica-adb"
        override fun chooseClientAlias(keyTypes: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? =
            if (keyTypes?.any { it == "RSA" } == true) alias else null

        override fun chooseEngineClientAlias(keyTypes: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?): String? =
            if (keyTypes?.any { it == "RSA" } == true) alias else null

        override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
            if (alias == this.alias) arrayOf(certificate) else null

        override fun getPrivateKey(alias: String?): PrivateKey? =
            if (alias == this.alias) privateKey else null

        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    }

    private val loopbackTrustManager = object : X509ExtendedTrustManager() {
        @SuppressLint("TrustAllX509TrustManager")
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {}
        @SuppressLint("TrustAllX509TrustManager")
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {}
        @SuppressLint("TrustAllX509TrustManager")
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        @SuppressLint("TrustAllX509TrustManager")
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {}
        @SuppressLint("TrustAllX509TrustManager")
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {}
        @SuppressLint("TrustAllX509TrustManager")
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private const val KEYSTORE_ALIAS = "_multica_local_adb_wrap_key_"
        private const val PREF_ADB_KEY = "local_adb_priv_key_v1"
        private val KEY_AAD = "multica-adbkey-1".toByteArray(Charsets.UTF_8)
        @Volatile private var conscryptRegistered = false

        fun ensureConscryptProvider() {
            if (conscryptRegistered) return
            synchronized(this) {
                if (!conscryptRegistered) {
                    runCatching {
                        val prov = Conscrypt.newProvider()
                        java.security.Security.insertProviderAt(prov, 1)
                    }
                    conscryptRegistered = true
                }
            }
        }

        private const val MODULUS_BYTES = 2048 / 8
        private const val MODULUS_WORDS = MODULUS_BYTES / 4
        private const val ADB_RSA_KEY_SIZE = 524

        private val AUTH_TOKEN_PADDING = byteArrayOf(
            0x00, 0x01, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1,
            -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 0x00,
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00,
            0x04, 0x14
        )

        fun adbEncoded(pub: RSAPublicKey, name: String): ByteArray {
            val r32 = BigInteger.ZERO.setBit(32)
            val n0inv = pub.modulus.remainder(r32).modInverse(r32).negate()
            val r = BigInteger.ZERO.setBit(MODULUS_BYTES * 8)
            val rr = r.modPow(BigInteger.valueOf(2), pub.modulus)

            fun writeWords(buf: ByteBuffer, value: BigInteger) {
                var tmp = value
                repeat(MODULUS_WORDS) {
                    val qr = tmp.divideAndRemainder(r32)
                    tmp = qr[0]
                    buf.putInt(qr[1].toInt())
                }
            }

            val buf = ByteBuffer.allocate(ADB_RSA_KEY_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(MODULUS_WORDS)
            buf.putInt(n0inv.toInt())
            writeWords(buf, pub.modulus)
            writeWords(buf, rr)
            buf.putInt(pub.publicExponent.toInt())

            val b64 = Base64.encode(buf.array(), Base64.NO_WRAP)
            val suffix = " $name\u0000".toByteArray(Charsets.UTF_8)
            return b64 + suffix
        }

        /** 极简纯 Kotlin ASN.1 DER X.509 v3 自签证书生成器（零 BouncyCastle 依赖）。 */
        fun buildSelfSignedX509Cert(priv: RSAPrivateKey, pub: RSAPublicKey): X509Certificate {
            fun derLen(len: Int): ByteArray = when {
                len < 128 -> byteArrayOf(len.toByte())
                len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
                else -> byteArrayOf(0x82.toByte(), (len ushr 8).toByte(), len.toByte())
            }
            fun derTag(tag: Int, body: ByteArray): ByteArray = byteArrayOf(tag.toByte()) + derLen(body.size) + body
            fun derSeq(vararg parts: ByteArray): ByteArray {
                val out = ByteArrayOutputStream()
                parts.forEach { out.write(it) }
                return derTag(0x30, out.toByteArray())
            }
            fun derInt(v: BigInteger): ByteArray = derTag(0x02, v.toByteArray())
            // sha256WithRSAEncryption: 1.2.840.113549.1.1.11 + NULL
            val sigAlg = byteArrayOf(
                0x30, 0x0D,
                0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B,
                0x05, 0x00
            )
            // Name: SEQUENCE { SET { SEQUENCE { OID(CN=2.5.4.3), UTF8String("Multica") } } }
            val cnBytes = "Multica".toByteArray(Charsets.UTF_8)
            val attrTypeAndVal = derSeq(byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03), derTag(0x0C, cnBytes))
            val name = derSeq(derTag(0x31, attrTypeAndVal))
            val validity = derSeq(
                derTag(0x17, "200101000000Z".toByteArray(Charsets.US_ASCII)),
                derTag(0x17, "491231235959Z".toByteArray(Charsets.US_ASCII))
            )
            val version = derTag(0xA0, derInt(BigInteger.valueOf(2)))
            val tbs = derSeq(
                version,
                derInt(BigInteger.ONE),
                sigAlg,
                name,
                validity,
                name,
                pub.encoded // already valid SubjectPublicKeyInfo DER
            )
            val sigBytes = Signature.getInstance("SHA256withRSA").run {
                initSign(priv)
                update(tbs)
                sign()
            }
            val bitString = derTag(0x03, byteArrayOf(0x00) + sigBytes)
            val certDer = derSeq(tbs, sigAlg, bitString)
            return CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        }
    }
}

/** Android 11+ 本机无线调试 SPAKE2 6 位配对客户端（127.0.0.1 直连）。 */
@RequiresApi(Build.VERSION_CODES.R)
class LocalAdbPairingClient(
    private val host: String,
    private val port: Int,
    private val pairCode: String,
    private val key: LocalAdbKey,
) : Closeable {
    private var rawSocket: Socket? = null
    private var sslSocket: SSLSocket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    fun start(): Boolean {
        val raw = Socket()
        rawSocket = raw
        raw.tcpNoDelay = true
        raw.soTimeout = 10_000
        raw.connect(InetSocketAddress(host, port), 10_000)

        val ssl = key.sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket
        sslSocket = ssl
        ssl.soTimeout = 10_000
        ssl.startHandshake()
        android.util.Log.i("MFLOAT", "LocalAdbPairingClient TLS handshake OK port=$port")

        input = DataInputStream(ssl.inputStream)
        output = DataOutputStream(ssl.outputStream)

        val keyMaterial = Conscrypt.exportKeyingMaterial(ssl, EXPORTED_KEY_LABEL, null, EXPORTED_KEY_SIZE)
            ?: error("无法导出 TLS 密钥材料")
        val password = pairCode.toByteArray(Charsets.UTF_8) + keyMaterial

        val session = Spake2Ed25519.Session(isClient = true)
        val ourMsg = session.generateMessage(password)
        writePacket(TYPE_SPAKE2_MSG, ourMsg)

        val (theirType, theirMsg) = readPacket()
        if (theirType != TYPE_SPAKE2_MSG) error("配对响应类型异常($theirType)")
        val shared = session.processMessage(theirMsg)
        android.util.Log.i("MFLOAT", "LocalAdbPairingClient SPAKE2 OK")
        val cipher = Spake2Ed25519.PairingCipher(shared)

        val peerInfo = ByteArray(PEER_INFO_SIZE)
        peerInfo[0] = 0 // ADB_RSA_PUB_KEY
        val pub = key.adbPublicKey
        pub.copyInto(peerInfo, 1, 0, minOf(pub.size, PEER_INFO_SIZE - 1))
        val encrypted = cipher.encrypt(peerInfo)
        writePacket(TYPE_PEER_INFO, encrypted)

        val (replyType, replyBody) = readPacket()
        if (replyType != TYPE_PEER_INFO) error("配对公钥确认异常($replyType)")
        val plain = runCatching { cipher.decrypt(replyBody) }
            .getOrElse { throw IllegalStateException("配对码有误或已过期，请核对 6 位数字后重试") }
        if (plain.size != PEER_INFO_SIZE) error("配对确认数据长度异常")
        android.util.Log.i("MFLOAT", "LocalAdbPairingClient PEER_INFO exchange OK")
        return true
    }

    private fun writePacket(type: Byte, payload: ByteArray) {
        val hdr = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN)
            .put(1.toByte())
            .put(type)
            .putInt(payload.size)
            .array()
        output!!.write(hdr)
        output!!.write(payload)
        output!!.flush()
    }

    private fun readPacket(): Pair<Byte, ByteArray> {
        val hdr = ByteArray(6)
        input!!.readFully(hdr)
        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.BIG_ENDIAN)
        val ver = bb.get()
        if (ver != 1.toByte()) error("不支持的配对协议版本: $ver")
        val type = bb.get()
        val len = bb.int
        if (len <= 0 || len > PEER_INFO_SIZE * 2) error("配对数据包大小异常: $len")
        val data = ByteArray(len)
        input!!.readFully(data)
        return type to data
    }

    override fun close() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { sslSocket?.close() }
        runCatching { rawSocket?.close() }
    }

    companion object {
        private const val EXPORTED_KEY_LABEL = "adb-label\u0000"
        private const val EXPORTED_KEY_SIZE = 64
        private const val TYPE_SPAKE2_MSG: Byte = 0
        private const val TYPE_PEER_INFO: Byte = 1
        private const val PEER_INFO_SIZE = 8192
    }
}

/** 轻量本机 ADB 客户端（支持 TLSv1.3 `A_STLS` 与 Shell 命令执行）。 */
@RequiresApi(Build.VERSION_CODES.R)
class LocalAdbClient(
    private val host: String,
    private val port: Int,
    private val key: LocalAdbKey,
) : Closeable {
    private var rawSocket: Socket? = null
    private var plainIn: DataInputStream? = null
    private var plainOut: DataOutputStream? = null
    private var tlsSocket: SSLSocket? = null
    private var tlsIn: DataInputStream? = null
    private var tlsOut: DataOutputStream? = null
    private var useTls = false

    private val input: DataInputStream get() = if (useTls) tlsIn!! else plainIn!!
    private val output: DataOutputStream get() = if (useTls) tlsOut!! else plainOut!!

    fun connect() {
        val raw = Socket()
        rawSocket = raw
        raw.tcpNoDelay = true
        raw.soTimeout = 12_000
        raw.connect(InetSocketAddress(host, port), 8_000)
        plainIn = DataInputStream(raw.getInputStream())
        plainOut = DataOutputStream(raw.getOutputStream())

        writeMsg(A_CNXN, A_VERSION, A_MAXDATA, "host::\u0000".toByteArray(Charsets.UTF_8))
        var msg = readMsg()
        if (msg.cmd == A_STLS) {
            writeMsg(A_STLS, A_STLS_VERSION, 0, null)
            val ssl = key.sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket
            tlsSocket = ssl
            ssl.soTimeout = 12_000
            ssl.startHandshake()
            android.util.Log.i("MFLOAT", "LocalAdbClient TLS A_STLS handshake OK port=$port")
            tlsIn = DataInputStream(ssl.inputStream)
            tlsOut = DataOutputStream(ssl.outputStream)
            useTls = true
            msg = readMsg()
        } else if (msg.cmd == A_AUTH) {
            val token = msg.data ?: error("缺少认证令牌")
            writeMsg(A_AUTH, ADB_AUTH_SIGNATURE, 0, key.signAuthToken(token))
            msg = readMsg()
            if (msg.cmd != A_CNXN) {
                writeMsg(A_AUTH, ADB_AUTH_RSAPUBLICKEY, 0, key.adbPublicKey)
                msg = readMsg()
            }
        }
        if (msg.cmd != A_CNXN) error("本机无线调试认证未通过（需先完成一次配对）")
    }

    fun shellCommand(command: String): String {
        val localId = 1
        writeMsg(A_OPEN, localId, 0, "shell:$command\u0000".toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        var msg = readMsg()
        when (msg.cmd) {
            A_OKAY -> {
                while (true) {
                    msg = readMsg()
                    val remoteId = msg.arg0
                    when (msg.cmd) {
                        A_WRTE -> {
                            msg.data?.let { sb.append(String(it, Charsets.UTF_8)) }
                            writeMsg(A_OKAY, localId, remoteId, null)
                        }
                        A_CLSE -> {
                            writeMsg(A_CLSE, localId, remoteId, null)
                            break
                        }
                        else -> error("ADB Shell 响应异常: ${msg.cmd}")
                    }
                }
            }
            A_CLSE -> writeMsg(A_CLSE, localId, msg.arg0, null)
            else -> error("打开 ADB Shell 通道失败: ${msg.cmd}")
        }
        return sb.toString()
    }

    private class Msg(val cmd: Int, val arg0: Int, val arg1: Int, val data: ByteArray?)

    private fun crc32UnsignedSum(data: ByteArray?): Int {
        if (data == null) return 0
        var sum = 0
        for (b in data) sum += (b.toInt() and 0xFF)
        return sum
    }

    private fun writeMsg(cmd: Int, arg0: Int, arg1: Int, data: ByteArray?) {
        val len = data?.size ?: 0
        val bb = ByteBuffer.allocate(24 + len).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(cmd)
        bb.putInt(arg0)
        bb.putInt(arg1)
        bb.putInt(len)
        bb.putInt(crc32UnsignedSum(data))
        bb.putInt((cmd.toLong() xor 0xFFFFFFFFL).toInt())
        if (data != null) bb.put(data)
        output.write(bb.array())
        output.flush()
    }

    private fun readMsg(): Msg {
        val hdr = ByteArray(24)
        input.readFully(hdr)
        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = bb.int
        val arg0 = bb.int
        val arg1 = bb.int
        val len = bb.int
        val crc = bb.int
        val magic = bb.int
        if (cmd != (magic xor -1) || len < 0 || len > 4 * 1024 * 1024) {
            error("ADB 报文头校验失败")
        }
        val data = if (len > 0) ByteArray(len).also { input.readFully(it) } else null
        if (len > 0 && crc32UnsignedSum(data) != crc) error("ADB 报文校验和失败")
        return Msg(cmd, arg0, arg1, data)
    }

    override fun close() {
        runCatching { tlsIn?.close() }
        runCatching { tlsOut?.close() }
        runCatching { tlsSocket?.close() }
        runCatching { plainIn?.close() }
        runCatching { plainOut?.close() }
        runCatching { rawSocket?.close() }
    }

    companion object {
        private const val A_CNXN = 0x4e584e43
        private const val A_AUTH = 0x48545541
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257
        private const val A_STLS = 0x534C5453

        private const val A_VERSION = 0x01000000
        private const val A_MAXDATA = 256 * 1024
        private const val A_STLS_VERSION = 0x01000000
        private const val ADB_AUTH_SIGNATURE = 2
        private const val ADB_AUTH_RSAPUBLICKEY = 3
    }
}

/** Android NsdManager 无线调试 mDNS 端口探测器（API 34+ 并发回调，低版本串行队列防多机冲突）。 */
@RequiresApi(Build.VERSION_CODES.R)
class LocalAdbMdns(
    context: Context,
    private val serviceType: String,
    private val onPort: (Int) -> Unit,
) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    @Volatile private var running = false
    @Volatile private var registered = false
    @Volatile private var activeName: String? = null
    private val resolveLock = Any()
    private val pendingResolve = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private val infoCallbacks = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()

    private val discoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) { registered = true }
        override fun onStartDiscoveryFailed(type: String, errorCode: Int) { registered = false }
        override fun onDiscoveryStopped(type: String) { registered = false }
        override fun onStopDiscoveryFailed(type: String, errorCode: Int) {}
        override fun onServiceFound(info: NsdServiceInfo) {
            if (!running) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                registerInfoCallbackApi34(info)
            } else {
                enqueueResolveLegacy(info)
            }
        }
        override fun onServiceLost(info: NsdServiceInfo) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                infoCallbacks.remove(info.serviceName)?.let { cb ->
                    runCatching { nsd.unregisterServiceInfoCallback(cb) }
                }
            }
            if (info.serviceName == activeName) {
                activeName = null
                onPort(-1)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun registerInfoCallbackApi34(info: NsdServiceInfo) {
        val name = info.serviceName
        infoCallbacks.remove(name)?.let { old ->
            runCatching { nsd.unregisterServiceInfoCallback(old) }
        }
        val cb = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                android.util.Log.w("MFLOAT", "mDNS infoCallback failed name=$name err=$errorCode")
                infoCallbacks.remove(name, this)
            }

            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                if (!running) return
                handleResolved(serviceInfo)
            }

            override fun onServiceLost() {
                if (!running) return
                if (name == activeName) {
                    activeName = null
                    onPort(-1)
                }
            }

            override fun onServiceInfoCallbackUnregistered() {
                infoCallbacks.remove(name, this)
            }
        }
        infoCallbacks[name] = cb
        runCatching {
            nsd.registerServiceInfoCallback(info, sharedCallbackExecutor, cb)
        }.onFailure {
            infoCallbacks.remove(name, cb)
        }
    }

    private fun enqueueResolveLegacy(info: NsdServiceInfo) {
        synchronized(resolveLock) {
            if (!running) return
            pendingResolve.addLast(info)
            if (!resolving) drainResolveQueueLocked()
        }
    }

    @Suppress("DEPRECATION")
    private fun drainResolveQueueLocked() {
        if (!running) {
            pendingResolve.clear()
            resolving = false
            return
        }
        val next = pendingResolve.pollFirst()
        if (next == null) {
            resolving = false
            return
        }
        resolving = true
        val ok = runCatching {
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    android.util.Log.w("MFLOAT", "mDNS resolveService failed name=${serviceInfo.serviceName} err=$errorCode")
                    synchronized(resolveLock) { drainResolveQueueLocked() }
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    try {
                        handleResolved(resolved)
                    } finally {
                        synchronized(resolveLock) { drainResolveQueueLocked() }
                    }
                }
            })
            true
        }.getOrDefault(false)
        if (!ok) drainResolveQueueLocked()
    }

    fun start() {
        if (running) return
        running = true
        if (!registered) {
            runCatching { nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener) }
        }
    }

    fun stop() {
        if (!running) return
        running = false
        synchronized(resolveLock) {
            pendingResolve.clear()
            resolving = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val cbs = infoCallbacks.values.toList()
            infoCallbacks.clear()
            cbs.forEach { cb -> runCatching { nsd.unregisterServiceInfoCallback(cb) } }
        }
        if (registered) {
            runCatching { nsd.stopServiceDiscovery(discoveryListener) }
        }
        activeName = null
    }

    @Suppress("DEPRECATION")
    private fun handleResolved(resolved: NsdServiceInfo) {
        if (!running) return
        val addrs: List<InetAddress> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            resolved.hostAddresses.ifEmpty { listOfNotNull(resolved.host) }
        } else {
            listOfNotNull(resolved.host)
        }
        if (addrs.isEmpty()) return
        val localAddrs = runCatching {
            NetworkInterface.getNetworkInterfaces()?.asSequence()
                ?.flatMap { it.inetAddresses.asSequence() }
                ?.mapNotNull { it.hostAddress }
                ?.toSet()
                .orEmpty()
        }.getOrDefault(emptySet())
        val isLocal = addrs.any { addr -> addr.hostAddress?.let { it in localAddrs } == true }
        val bound = isLocalPortBound(resolved.port)
        android.util.Log.i("MFLOAT", "mDNS resolved $serviceType name=${resolved.serviceName} addrs=${addrs.mapNotNull { it.hostAddress }} port=${resolved.port} isLocal=$isLocal bound=$bound")
        if (isLocal && resolved.port > 0 && bound) {
            activeName = resolved.serviceName
            onPort(resolved.port)
        }
    }

    private fun isLocalPortBound(port: Int): Boolean = try {
        ServerSocket().use {
            it.bind(InetSocketAddress("127.0.0.1", port), 1)
            false
        }
    } catch (_: Throwable) {
        true
    }

    companion object {
        const val TLS_CONNECT = "_adb-tls-connect._tcp"
        const val TLS_PAIRING = "_adb-tls-pairing._tcp"
        private val sharedCallbackExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "multica-mdns").apply { isDaemon = true }
        }
    }
}
