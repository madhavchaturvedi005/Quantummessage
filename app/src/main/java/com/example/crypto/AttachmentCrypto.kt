package com.example.crypto

import com.example.crypto.KyberEngine.hexToByteArray
import com.example.crypto.KyberEngine.toHexString
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted image attachments.
 *
 * Each image is sealed with its own fresh random AES-256-GCM key. The ciphertext is stored in
 * Firestore (conversations/{cid}/attachments/{attachmentId}); the key itself never leaves the
 * end-to-end encrypted message: it travels inside the message plaintext as an [ImageRef], so it is
 * protected by the same ML-KEM-512 encapsulation (1:1) or per-member key wrapping (groups) as text.
 * The server only ever sees opaque bytes.
 */
object AttachmentCrypto {

    /** Control character prefix: cannot be typed by accident in a normal text message. */
    private const val MARKER = "\u0001QMIMG1"
    private const val SEP = "|"
    private const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    const val MAX_CAPTION = 1000

    private val random = SecureRandom()

    data class ImageRef(
        val attachmentId: String,
        val keyHex: String,
        val width: Int,
        val height: Int,
        val sizeBytes: Int,
        val caption: String = ""
    )

    data class Sealed(val keyHex: String, val blob: ByteArray)

    fun newAttachmentId(): String = "att_" + java.util.UUID.randomUUID().toString().replace("-", "")

    fun isValidAttachmentId(id: String): Boolean = Regex("^att_[a-f0-9]{32}$").matches(id)

    /** Encrypts [plain] with a fresh key. Blob layout: iv(12) || ciphertext || tag(16). */
    fun seal(plain: ByteArray, attachmentId: String, conversationId: String): Sealed {
        val key = ByteArray(KEY_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad(attachmentId, conversationId))
        val ct = cipher.doFinal(plain)
        val keyHex = key.toHexString()
        key.fill(0)
        return Sealed(keyHex, iv + ct)
    }

    /** Throws if the blob was tampered with, the key is wrong, or it belongs to another chat/attachment. */
    fun open(blob: ByteArray, keyHex: String, attachmentId: String, conversationId: String): ByteArray {
        require(blob.size > IV_BYTES + 16) { "Attachment too short" }
        val key = keyHex.hexToByteArray()
        require(key.size == KEY_BYTES) { "Bad attachment key" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, blob.copyOfRange(0, IV_BYTES))
        )
        cipher.updateAAD(aad(attachmentId, conversationId))
        return cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES).also { key.fill(0) }
    }

    private fun aad(attachmentId: String, conversationId: String) =
        "qm-img-v1|$conversationId|$attachmentId".toByteArray(Charsets.UTF_8)

    fun encodeRef(ref: ImageRef): String = listOf(
        MARKER,
        ref.attachmentId,
        ref.keyHex,
        ref.width.toString(),
        ref.height.toString(),
        ref.sizeBytes.toString(),
        ref.caption.take(MAX_CAPTION)
    ).joinToString(SEP)

    /** Returns null for ordinary text messages or anything malformed. */
    fun decodeRef(text: String): ImageRef? {
        if (!text.startsWith(MARKER + SEP)) return null
        val parts = text.split(SEP, limit = 7)
        if (parts.size != 7) return null
        val id = parts[1]
        val keyHex = parts[2]
        if (!isValidAttachmentId(id)) return null
        if (keyHex.length != KEY_BYTES * 2 || !keyHex.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return ImageRef(
            attachmentId = id,
            keyHex = keyHex,
            width = parts[3].toIntOrNull()?.coerceAtLeast(1) ?: return null,
            height = parts[4].toIntOrNull()?.coerceAtLeast(1) ?: return null,
            sizeBytes = parts[5].toIntOrNull() ?: 0,
            caption = parts[6]
        )
    }

    /** Human-readable chat-list preview: never exposes the key. */
    fun preview(text: String): String {
        if (!text.startsWith(MARKER)) return text
        val ref = decodeRef(text) ?: return "📷 Photo"
        return if (ref.caption.isBlank()) "📷 Photo" else "📷 ${ref.caption}"
    }
}
