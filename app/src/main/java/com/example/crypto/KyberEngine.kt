package com.example.crypto

import org.bouncycastle.crypto.AsymmetricCipherKeyPair
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMExtractor
import org.bouncycastle.pqc.crypto.mlkem.MLKEMGenerator
import org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyGenerationParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyPairGenerator
import org.bouncycastle.pqc.crypto.mlkem.MLKEMParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMPrivateKeyParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMPublicKeyParameters
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class KyberKeyPair(
    val publicKeyHex: String,
    val privateKeyHex: String,
    val fingerprint: String
)

data class EncryptedMessageEnvelope(
    val messageId: String,
    val alg: String = KyberEngine.ALG,
    val senderUid: String,
    val recipientUid: String,
    val kemCiphertextHex: String,
    val ivHex: String,
    val ciphertextHex: String,
    val fingerprint: String,
    val createdAt: Long,
    val qrngSaltHex: String? = null,
    val qrngUsed: Boolean = false,
    val ttl: Int = 5,
    val hopCount: Int = 0,
    val transport: String = "CLOUD",
    val deliveryStatus: String = "SENT",
    /** Group messages only: member uid -> "kemCtHex.wrapIvHex.wrappedKeyHex". */
    val wrappedKeys: Map<String, String> = emptyMap(),
    /** Group messages only: uids that have read this message. */
    val readBy: List<String> = emptyList()
) {
    val isGroup: Boolean get() = alg == KyberEngine.GROUP_ALG
}

object KyberEngine {

    const val ALG = "ML-KEM-512+AES-256-GCM"
    const val GROUP_ALG = "ML-KEM-512+AES-256-GCM/GROUP-v1"
    const val GROUP_RECIPIENT = "group"
    private const val HKDF_INFO = "quantummesh-msg-v1"
    private const val HKDF_GROUP_CEK = "quantummesh-group-cek-v1"
    private const val HKDF_GROUP_KEK = "quantummesh-group-kek-v1"
    private val params = MLKEMParameters.ml_kem_512
    private val random = SecureRandom()

    fun generateKyberKeyPair(): KyberKeyPair {
        val kpGen = MLKEMKeyPairGenerator()
        kpGen.init(MLKEMKeyGenerationParameters(random, params))
        val kp: AsymmetricCipherKeyPair = kpGen.generateKeyPair()
        val pub = kp.public as MLKEMPublicKeyParameters
        val priv = kp.private as MLKEMPrivateKeyParameters
        val publicKeyHex = pub.encoded.toHexString()
        val privateKeyHex = priv.encoded.toHexString()
        return KyberKeyPair(
            publicKeyHex = publicKeyHex,
            privateKeyHex = privateKeyHex,
            fingerprint = computeFingerprint(publicKeyHex)
        )
    }

    fun computeFingerprint(publicKeyHex: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(publicKeyHex.hexToByteArrayOrUtf8())
        val hex = hash.toHexString().uppercase()
        return "MLKEM512:${hex.substring(0, 4)}:${hex.substring(4, 8)}:${hex.substring(8, 12)}"
    }

    fun isRealMlKemPublicKey(publicKeyHex: String): Boolean {
        if (publicKeyHex.isBlank() || publicKeyHex.startsWith("kyber512_pub_")) return false
        return runCatching { decodePublicKey(publicKeyHex) }.isSuccess
    }

    fun encryptMessage(
        plaintext: String,
        recipientPublicKeyHex: String,
        senderUid: String,
        recipientUid: String,
        qrngBytes: ByteArray? = null,
        messageId: String = "msg_" + java.util.UUID.randomUUID().toString().replace("-", ""),
        createdAt: Long = System.currentTimeMillis(),
        ttl: Int = 5,
        transport: String = "CLOUD"
    ): EncryptedMessageEnvelope {
        val recipientPub = decodePublicKey(recipientPublicKeyHex)
        val encapsulator = MLKEMGenerator(random)
        val encapsulated = encapsulator.generateEncapsulated(recipientPub)
        val kemShared = encapsulated.secret
        val kemCiphertext = encapsulated.encapsulation
        val salt = qrngBytes?.takeIf { it.isNotEmpty() }
        val aesKey = deriveAesKey(kemShared, salt)
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return EncryptedMessageEnvelope(
            messageId = messageId,
            senderUid = senderUid,
            recipientUid = recipientUid,
            kemCiphertextHex = kemCiphertext.toHexString(),
            ivHex = iv.toHexString(),
            ciphertextHex = ciphertext.toHexString(),
            fingerprint = computeFingerprint(recipientPublicKeyHex),
            createdAt = createdAt,
            qrngSaltHex = salt?.toHexString(),
            qrngUsed = salt != null,
            ttl = ttl,
            hopCount = 0,
            transport = transport
        )
    }

    fun decryptMessage(
        envelope: EncryptedMessageEnvelope,
        recipientPrivateKeyHex: String
    ): String {
        val priv = decodePrivateKey(recipientPrivateKeyHex)
        val extractor = MLKEMExtractor(priv)
        val kemShared = extractor.extractSecret(envelope.kemCiphertextHex.hexToByteArray())
        val salt = envelope.qrngSaltHex?.takeIf { it.isNotBlank() }?.hexToByteArray()
        val aesKey = deriveAesKey(kemShared, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = envelope.ivHex.hexToByteArray()
        cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(envelope.ciphertextHex.hexToByteArray())
        return String(plain, Charsets.UTF_8)
    }

    /**
     * Group encryption: the message is sealed once with a fresh random content key (CEK),
     * and the CEK is wrapped separately for every member (sender included) using an
     * ML-KEM-512 encapsulation to that member's public key. Only listed members can decrypt.
     */
    fun encryptGroupMessage(
        plaintext: String,
        memberPublicKeys: Map<String, String>,
        senderUid: String,
        qrngBytes: ByteArray? = null,
        messageId: String = "msg_" + java.util.UUID.randomUUID().toString().replace("-", ""),
        createdAt: Long = System.currentTimeMillis(),
        transport: String = "CLOUD"
    ): EncryptedMessageEnvelope {
        require(memberPublicKeys.isNotEmpty()) { "Group has no members" }
        require(senderUid in memberPublicKeys) { "Sender must be a group member" }
        val salt = qrngBytes?.takeIf { it.isNotEmpty() }
        val seed = ByteArray(32).also { random.nextBytes(it) }
        val cek = hkdf(if (salt == null) seed else seed + salt, HKDF_GROUP_CEK)

        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(messageId.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val wrapped = memberPublicKeys.mapValues { (uid, pubHex) ->
            val encapsulated = MLKEMGenerator(random).generateEncapsulated(decodePublicKey(pubHex))
            val kek = hkdf(encapsulated.secret, HKDF_GROUP_KEK)
            val wrapIv = ByteArray(12).also { random.nextBytes(it) }
            val wrapCipher = Cipher.getInstance("AES/GCM/NoPadding")
            wrapCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, wrapIv))
            wrapCipher.updateAAD("$messageId|$uid".toByteArray(Charsets.UTF_8))
            val wrappedKey = wrapCipher.doFinal(cek)
            listOf(
                encapsulated.encapsulation.toHexString(),
                wrapIv.toHexString(),
                wrappedKey.toHexString()
            ).joinToString(".")
        }
        cek.fill(0)

        return EncryptedMessageEnvelope(
            messageId = messageId,
            alg = GROUP_ALG,
            senderUid = senderUid,
            recipientUid = GROUP_RECIPIENT,
            kemCiphertextHex = "",
            ivHex = iv.toHexString(),
            ciphertextHex = ciphertext.toHexString(),
            fingerprint = "",
            createdAt = createdAt,
            qrngSaltHex = salt?.toHexString(),
            qrngUsed = salt != null,
            transport = transport,
            wrappedKeys = wrapped
        )
    }

    fun decryptGroupMessage(
        envelope: EncryptedMessageEnvelope,
        myUid: String,
        myPrivateKeyHex: String
    ): String {
        val entry = envelope.wrappedKeys[myUid] ?: error("Not a recipient of this message")
        val parts = entry.split(".")
        require(parts.size == 3) { "Malformed wrapped key" }
        val shared = MLKEMExtractor(decodePrivateKey(myPrivateKeyHex))
            .extractSecret(parts[0].hexToByteArray())
        val kek = hkdf(shared, HKDF_GROUP_KEK)
        val unwrap = Cipher.getInstance("AES/GCM/NoPadding")
        unwrap.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, parts[1].hexToByteArray()))
        unwrap.updateAAD("${envelope.messageId}|$myUid".toByteArray(Charsets.UTF_8))
        val cek = unwrap.doFinal(parts[2].hexToByteArray())

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, envelope.ivHex.hexToByteArray()))
        cipher.updateAAD(envelope.messageId.toByteArray(Charsets.UTF_8))
        val plain = cipher.doFinal(envelope.ciphertextHex.hexToByteArray())
        cek.fill(0)
        return String(plain, Charsets.UTF_8)
    }

    private fun hkdf(ikm: ByteArray, info: String): ByteArray {
        val gen = HKDFBytesGenerator(SHA256Digest())
        gen.init(HKDFParameters(ikm, null, info.toByteArray(Charsets.UTF_8)))
        return ByteArray(32).also { gen.generateBytes(it, 0, 32) }
    }

    private fun deriveAesKey(kemShared: ByteArray, qrngBytes: ByteArray?): SecretKey {
        val ikm = if (qrngBytes == null || qrngBytes.isEmpty()) {
            kemShared
        } else {
            kemShared + qrngBytes
        }
        val hkdf = HKDFBytesGenerator(SHA256Digest())
        hkdf.init(HKDFParameters(ikm, null, HKDF_INFO.toByteArray(Charsets.UTF_8)))
        val out = ByteArray(32)
        hkdf.generateBytes(out, 0, 32)
        return SecretKeySpec(out, "AES")
    }

    private fun decodePublicKey(hex: String): MLKEMPublicKeyParameters {
        return MLKEMPublicKeyParameters(params, hex.hexToByteArray())
    }

    private fun decodePrivateKey(hex: String): MLKEMPrivateKeyParameters {
        return MLKEMPrivateKeyParameters(params, hex.hexToByteArray())
    }

    fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }

    fun String.hexToByteArray(): ByteArray {
        val clean = trim()
        require(clean.length % 2 == 0) { "Invalid hex length" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun String.hexToByteArrayOrUtf8(): ByteArray {
        return try {
            if (length % 2 == 0 && all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                hexToByteArray()
            } else {
                toByteArray(Charsets.UTF_8)
            }
        } catch (_: Exception) {
            toByteArray(Charsets.UTF_8)
        }
    }
}
