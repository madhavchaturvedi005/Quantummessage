package com.example.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class KyberEngineTest {

    private val alice = KyberEngine.generateKyberKeyPair()
    private val bob = KyberEngine.generateKyberKeyPair()
    private val carol = KyberEngine.generateKyberKeyPair()
    private val eve = KyberEngine.generateKyberKeyPair()

    @Test
    fun `keypair is real ML-KEM and fingerprint is stable`() {
        assertTrue(KyberEngine.isRealMlKemPublicKey(alice.publicKeyHex))
        assertFalse(KyberEngine.isRealMlKemPublicKey("kyber512_pub_legacy"))
        assertFalse(KyberEngine.isRealMlKemPublicKey(""))
        assertEquals(alice.fingerprint, KyberEngine.computeFingerprint(alice.publicKeyHex))
        assertTrue(alice.fingerprint.matches(Regex("MLKEM512:[0-9A-F]{4}:[0-9A-F]{4}:[0-9A-F]{4}")))
        assertNotEquals(alice.fingerprint, bob.fingerprint)
    }

    @Test
    fun `direct message round trip with and without QRNG salt`() {
        for (salt in listOf(null, ByteArray(16) { it.toByte() })) {
            val env = KyberEngine.encryptMessage("hi bob 👋", bob.publicKeyHex, "a", "b", qrngBytes = salt)
            assertEquals(salt != null, env.qrngUsed)
            assertEquals("hi bob 👋", KyberEngine.decryptMessage(env, bob.privateKeyHex))
        }
    }

    @Test
    fun `direct message cannot be read with wrong key`() {
        val env = KyberEngine.encryptMessage("secret", bob.publicKeyHex, "a", "b")
        try {
            KyberEngine.decryptMessage(env, eve.privateKeyHex)
            fail("Eve decrypted Bob's message")
        } catch (_: Exception) {
        }
    }

    @Test
    fun `group message decrypts for every member including sender`() {
        val members = mapOf(
            "alice" to alice.publicKeyHex,
            "bob" to bob.publicKeyHex,
            "carol" to carol.publicKeyHex
        )
        val env = KyberEngine.encryptGroupMessage(
            "team sync at 5 — ünïcode ok",
            members,
            senderUid = "alice",
            qrngBytes = ByteArray(16) { 7 }
        )
        assertTrue(env.isGroup)
        assertEquals(KyberEngine.GROUP_RECIPIENT, env.recipientUid)
        assertEquals(members.keys, env.wrappedKeys.keys)
        assertTrue(env.qrngUsed)
        assertEquals("team sync at 5 — ünïcode ok", KyberEngine.decryptGroupMessage(env, "alice", alice.privateKeyHex))
        assertEquals("team sync at 5 — ünïcode ok", KyberEngine.decryptGroupMessage(env, "bob", bob.privateKeyHex))
        assertEquals("team sync at 5 — ünïcode ok", KyberEngine.decryptGroupMessage(env, "carol", carol.privateKeyHex))
    }

    @Test
    fun `non member cannot decrypt group message`() {
        val env = KyberEngine.encryptGroupMessage(
            "members only",
            mapOf("alice" to alice.publicKeyHex, "bob" to bob.publicKeyHex),
            senderUid = "alice"
        )
        // Not listed at all.
        assertThrows { KyberEngine.decryptGroupMessage(env, "eve", eve.privateKeyHex) }
        // Eve steals Bob's wrapped key entry but has the wrong private key.
        assertThrows { KyberEngine.decryptGroupMessage(env, "bob", eve.privateKeyHex) }
        // Eve copies Bob's entry under her own uid: AAD binds uid, so unwrap fails.
        val forged = env.copy(wrappedKeys = env.wrappedKeys + ("eve" to env.wrappedKeys.getValue("bob")))
        assertThrows { KyberEngine.decryptGroupMessage(forged, "eve", bob.privateKeyHex) }
    }

    @Test
    fun `tampered group ciphertext or message id is rejected`() {
        val env = KyberEngine.encryptGroupMessage(
            "integrity",
            mapOf("alice" to alice.publicKeyHex, "bob" to bob.publicKeyHex),
            senderUid = "alice"
        )
        val flipped = env.ciphertextHex.let { hex ->
            val last = hex.last()
            hex.dropLast(1) + (if (last == '0') '1' else '0')
        }
        assertThrows { KyberEngine.decryptGroupMessage(env.copy(ciphertextHex = flipped), "bob", bob.privateKeyHex) }
        assertThrows { KyberEngine.decryptGroupMessage(env.copy(messageId = "msg_other"), "bob", bob.privateKeyHex) }
    }

    @Test
    fun `sender must be included in group keys`() {
        assertThrows {
            KyberEngine.encryptGroupMessage("x", mapOf("bob" to bob.publicKeyHex), senderUid = "alice")
        }
    }

    @Test
    fun `each group message uses fresh randomness`() {
        val members = mapOf("alice" to alice.publicKeyHex, "bob" to bob.publicKeyHex)
        val a = KyberEngine.encryptGroupMessage("same", members, "alice")
        val b = KyberEngine.encryptGroupMessage("same", members, "alice")
        assertNotEquals(a.ciphertextHex, b.ciphertextHex)
        assertNotEquals(a.wrappedKeys["bob"], b.wrappedKeys["bob"])
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            return
        }
        fail("Expected an exception")
    }
}
