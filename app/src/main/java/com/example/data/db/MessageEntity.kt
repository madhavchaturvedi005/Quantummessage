package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationPeerId: String,
    val senderId: String,
    val senderName: String,
    val recipientId: String,
    val recipientName: String,
    val content: String,
    val timestamp: Long,
    val status: String, // "SENDING", "DELIVERED", "READ"
    val hopCount: Int,
    val isRelayed: Boolean,
    val relayedVia: String = "",
    val encryptedPayloadHex: String = "",
    val kyberKeyFingerprint: String = "",
    val qrngEntropyUsed: Boolean = true,
    val isFromSelf: Boolean = false
)
