package com.example.notifications

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class QuantumMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tokenRepository = FcmTokenRepository()

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        val uid = Firebase.auth.currentUser?.uid ?: return
        scope.launch {
            tokenRepository.saveToken(uid, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val conversationId = message.data["conversationId"].orEmpty()
        if (conversationId.isNotBlank() && ActiveChatTracker.isViewing(conversationId)) {
            return
        }

        val title = message.notification?.title
            ?: message.data["title"]
            ?: "New message"
        val body = message.notification?.body
            ?: message.data["body"]
            ?: "You received a new message"

        NotificationHelper.showMessageNotification(
            context = applicationContext,
            conversationId = conversationId.ifBlank { "messages" },
            title = title,
            body = body
        )
    }
}
