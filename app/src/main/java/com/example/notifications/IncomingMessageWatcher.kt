package com.example.notifications

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore

/**
 * Shows local notifications for newly arrived messages while the app process is alive
 * (foreground or background). Push delivery when the app is killed is handled by FCM
 * via Cloud Functions.
 */
class IncomingMessageWatcher(private val appContext: Context) {
    private val firestore = Firebase.firestore
    private val auth = Firebase.auth

    private var conversationsRegistration: ListenerRegistration? = null
    private val knownLastMessageAt = mutableMapOf<String, Long>()
    private var ready = false

    fun start() {
        stop()
        val uid = auth.currentUser?.uid ?: return
        conversationsRegistration = firestore.collection("conversations")
            .whereArrayContains("participants", uid)
            .orderBy("lastMessageAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    android.util.Log.w("IncomingMessageWatcher", "Listener failed: ${error.code}", error)
                    // Listener is dead after an error; retry shortly.
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ start() }, 5_000)
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener

                // Skip the first snapshot so we don't notify for existing history.
                if (!ready) {
                    snapshot.documents.forEach { doc ->
                        val ts = doc.getTimestamp("lastMessageAt")?.toDate()?.time ?: 0L
                        knownLastMessageAt[doc.id] = ts
                    }
                    ready = true
                    return@addSnapshotListener
                }

                snapshot.documentChanges.forEach { change ->
                    val doc = change.document
                    val conversationId = doc.id
                    val lastSenderId = doc.getString("lastSenderId").orEmpty()
                    val lastText = doc.getString("lastMessageText").orEmpty()
                    val lastAt = doc.getTimestamp("lastMessageAt")?.toDate()?.time ?: 0L
                    val previous = knownLastMessageAt[conversationId] ?: 0L
                    knownLastMessageAt[conversationId] = lastAt

                    if (lastAt <= previous) return@forEach
                    if (lastSenderId.isBlank() || lastSenderId == uid) return@forEach
                    if (lastText.isBlank()) return@forEach
                    if (ActiveChatTracker.isViewing(conversationId)) return@forEach

                    val usernames = doc.get("participantUsernames") as? Map<*, *>
                    val sender = (usernames?.get(lastSenderId) as? String)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "@$it" }
                    val groupName = doc.getString("name")?.takeIf { doc.getString("type") == "group" }
                    val senderName = when {
                        groupName != null && sender != null -> "$groupName · $sender"
                        groupName != null -> groupName
                        else -> sender ?: "New message"
                    }

                    NotificationHelper.showMessageNotification(
                        context = appContext,
                        conversationId = conversationId,
                        title = senderName,
                        body = lastText
                    )
                }
            }
    }

    fun stop() {
        conversationsRegistration?.remove()
        conversationsRegistration = null
        knownLastMessageAt.clear()
        ready = false
    }
}
