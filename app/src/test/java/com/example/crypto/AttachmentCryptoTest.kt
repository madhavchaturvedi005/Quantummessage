package com.example.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AttachmentCryptoTest {

    private val conv = "grp_0123456789abcdef0123456789abcdef"

    @Test
    fun sealOpenRoundTrip() {
        val plain = Random.nextBytes(300_000)
        val id = AttachmentCrypto.newAttachmentId()
        val sealed = AttachmentCrypto.seal(plain, id, conv)
        assertEquals(plain.size + 12 + 16, sealed.blob.size)
        assertFalse("ciphertext must not contain plaintext", sealed.blob.copyOfRange(12, 44).contentEquals(plain.copyOfRange(0, 32)))
        assertArrayEquals(plain, AttachmentCrypto.open(sealed.blob, sealed.keyHex, id, conv))
    }

    @Test
    fun everyPhotoGetsAFreshKey() {
        val plain = ByteArray(1000)
        val a = AttachmentCrypto.seal(plain, AttachmentCrypto.newAttachmentId(), conv)
        val b = AttachmentCrypto.seal(plain, AttachmentCrypto.newAttachmentId(), conv)
        assertNotEquals(a.keyHex, b.keyHex)
        assertFalse(a.blob.contentEquals(b.blob))
    }

    @Test
    fun rejectsTamperWrongKeyAndWrongContext() {
        val plain = Random.nextBytes(5000)
        val id = AttachmentCrypto.newAttachmentId()
        val sealed = AttachmentCrypto.seal(plain, id, conv)

        val tampered = sealed.blob.copyOf().also { it[100] = (it[100].toInt() xor 1).toByte() }
        assertFails { AttachmentCrypto.open(tampered, sealed.keyHex, id, conv) }

        val otherKey = AttachmentCrypto.seal(plain, id, conv).keyHex
        assertFails { AttachmentCrypto.open(sealed.blob, otherKey, id, conv) }

        // A blob copied into another chat or swapped for another attachment id must not open.
        assertFails { AttachmentCrypto.open(sealed.blob, sealed.keyHex, id, "someone_else") }
        assertFails { AttachmentCrypto.open(sealed.blob, sealed.keyHex, AttachmentCrypto.newAttachmentId(), conv) }
    }

    @Test
    fun refEncodeDecodeKeepsCaptionWithSeparators() {
        val ref = AttachmentCrypto.ImageRef(
            attachmentId = AttachmentCrypto.newAttachmentId(),
            keyHex = "ab".repeat(32),
            width = 1600,
            height = 1200,
            sizeBytes = 345_678,
            caption = "sunset | beach 🌅"
        )
        assertEquals(ref, AttachmentCrypto.decodeRef(AttachmentCrypto.encodeRef(ref)))
    }

    @Test
    fun ordinaryTextIsNeverTreatedAsAPhoto() {
        assertNull(AttachmentCrypto.decodeRef("hello"))
        assertNull(AttachmentCrypto.decodeRef("QMIMG1|att_x|key|1|1|1|"))
        assertNull(AttachmentCrypto.decodeRef("\u0001QMIMG1|att_bad|" + "ab".repeat(32) + "|1|1|1|"))
        assertEquals("hello", AttachmentCrypto.preview("hello"))
    }

    @Test
    fun previewNeverLeaksTheKey() {
        val key = "cd".repeat(32)
        val text = AttachmentCrypto.encodeRef(
            AttachmentCrypto.ImageRef(AttachmentCrypto.newAttachmentId(), key, 10, 10, 10, "")
        )
        assertEquals("📷 Photo", AttachmentCrypto.preview(text))
        val withCaption = AttachmentCrypto.encodeRef(
            AttachmentCrypto.ImageRef(AttachmentCrypto.newAttachmentId(), key, 10, 10, 10, "Hi")
        )
        assertEquals("📷 Hi", AttachmentCrypto.preview(withCaption))
        assertTrue(AttachmentCrypto.preview(withCaption).none { it == '\u0001' })
    }

    private fun assertFails(block: () -> Unit) {
        val failed = runCatching(block).isFailure
        assertTrue("expected failure", failed)
    }
}
