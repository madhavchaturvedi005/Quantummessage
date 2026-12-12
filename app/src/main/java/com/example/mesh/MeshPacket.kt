package com.example.mesh

import com.example.crypto.EncryptedMessageEnvelope
import org.json.JSONObject

/**
 * BLE wire format: routing header + opaque E2EE envelope fields.
 * Relays only inspect routing fields.
 */
data class MeshPacket(
    val messageId: String,
    val senderUid: String,
    val recipientUid: String,
    val ttl: Int,
    val hopCount: Int,
    val createdAt: Long,
    val alg: String,
    val kemCiphertextHex: String,
    val ivHex: String,
    val ciphertextHex: String,
    val fingerprint: String,
    val qrngSaltHex: String? = null,
    val qrngUsed: Boolean = false,
    val conversationId: String = ""
) {
    fun toEnvelope(transport: String = "BLE"): EncryptedMessageEnvelope {
        return EncryptedMessageEnvelope(
            messageId = messageId,
            alg = alg,
            senderUid = senderUid,
            recipientUid = recipientUid,
            kemCiphertextHex = kemCiphertextHex,
            ivHex = ivHex,
            ciphertextHex = ciphertextHex,
            fingerprint = fingerprint,
            createdAt = createdAt,
            qrngSaltHex = qrngSaltHex,
            qrngUsed = qrngUsed,
            ttl = ttl,
            hopCount = hopCount,
            transport = transport
        )
    }

    fun toJsonBytes(): ByteArray = toJson().toString().toByteArray(Charsets.UTF_8)

    fun toJson(): JSONObject = JSONObject().apply {
        put("messageId", messageId)
        put("senderUid", senderUid)
        put("recipientUid", recipientUid)
        put("ttl", ttl)
        put("hopCount", hopCount)
        put("createdAt", createdAt)
        put("alg", alg)
        put("kemCiphertext", kemCiphertextHex)
        put("iv", ivHex)
        put("ciphertext", ciphertextHex)
        put("fingerprint", fingerprint)
        put("qrngSalt", qrngSaltHex ?: JSONObject.NULL)
        put("qrngUsed", qrngUsed)
        put("conversationId", conversationId)
    }

    companion object {
        fun fromEnvelope(
            envelope: EncryptedMessageEnvelope,
            conversationId: String
        ): MeshPacket = MeshPacket(
            messageId = envelope.messageId,
            senderUid = envelope.senderUid,
            recipientUid = envelope.recipientUid,
            ttl = envelope.ttl,
            hopCount = envelope.hopCount,
            createdAt = envelope.createdAt,
            alg = envelope.alg,
            kemCiphertextHex = envelope.kemCiphertextHex,
            ivHex = envelope.ivHex,
            ciphertextHex = envelope.ciphertextHex,
            fingerprint = envelope.fingerprint,
            qrngSaltHex = envelope.qrngSaltHex,
            qrngUsed = envelope.qrngUsed,
            conversationId = conversationId
        )

        fun fromJsonBytes(bytes: ByteArray): MeshPacket? {
            return try {
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                MeshPacket(
                    messageId = json.getString("messageId"),
                    senderUid = json.getString("senderUid"),
                    recipientUid = json.getString("recipientUid"),
                    ttl = json.optInt("ttl", 5),
                    hopCount = json.optInt("hopCount", 0),
                    createdAt = json.optLong("createdAt", 0L),
                    alg = json.optString("alg"),
                    kemCiphertextHex = json.optString("kemCiphertext"),
                    ivHex = json.optString("iv"),
                    ciphertextHex = json.optString("ciphertext"),
                    fingerprint = json.optString("fingerprint"),
                    qrngSaltHex = if (json.isNull("qrngSalt")) null else json.optString("qrngSalt"),
                    qrngUsed = json.optBoolean("qrngUsed", false),
                    conversationId = json.optString("conversationId")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
