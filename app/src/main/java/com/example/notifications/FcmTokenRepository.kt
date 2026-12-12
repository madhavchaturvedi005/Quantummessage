package com.example.notifications

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.firestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

class FcmTokenRepository {
    private val auth = Firebase.auth
    private val firestore = Firebase.firestore

    suspend fun syncCurrentToken() {
        val uid = auth.currentUser?.uid ?: return
        @Suppress("DEPRECATION")
        val token = FirebaseMessaging.getInstance().getToken().await()
        saveToken(uid, token)
    }

    suspend fun saveToken(uid: String, token: String) {
        if (token.isBlank()) return
        val docId = sha256(token).take(40)
        firestore.collection("users")
            .document(uid)
            .collection("fcmTokens")
            .document(docId)
            .set(
                mapOf(
                    "token" to token,
                    "platform" to "android",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            .await()
    }

    suspend fun clearCurrentToken() {
        val uid = auth.currentUser?.uid ?: return
        runCatching {
            @Suppress("DEPRECATION")
            val token = FirebaseMessaging.getInstance().getToken().await()
            val docId = sha256(token).take(40)
            firestore.collection("users")
                .document(uid)
                .collection("fcmTokens")
                .document(docId)
                .delete()
                .await()
        }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
