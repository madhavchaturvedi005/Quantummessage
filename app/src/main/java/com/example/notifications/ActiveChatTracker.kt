package com.example.notifications

import java.util.concurrent.atomic.AtomicReference

object ActiveChatTracker {
    private val activeConversationId = AtomicReference<String?>(null)

    fun setActiveConversation(conversationId: String?) {
        activeConversationId.set(conversationId)
    }

    fun getActiveConversation(): String? = activeConversationId.get()

    fun isViewing(conversationId: String): Boolean {
        return activeConversationId.get() == conversationId
    }
}
