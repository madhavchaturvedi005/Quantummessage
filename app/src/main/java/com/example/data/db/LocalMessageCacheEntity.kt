package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Local plaintext cache so chats stay readable offline / over BLE. */
@Entity(tableName = "local_message_cache")
data class LocalMessageCacheEntity(
    @PrimaryKey val messageId: String,
    val conversationId: String,
    val plaintext: String,
    val createdAt: Long,
    val transport: String = "CLOUD",
    val deliveryStatus: String = "SENDING",
    val senderId: String = "",
    val isEncrypted: Boolean = true,
    val qrngUsed: Boolean = false,
    val hopCount: Int = 0
)
