package com.example.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "local_conversations")
data class LocalConversationEntity(
    @PrimaryKey val id: String,
    val otherUid: String,
    val otherUsername: String,
    val otherAvatarId: Int = 0,
    val lastMessageText: String = "",
    val lastMessageAt: Long = 0L,
    val otherKyberFingerprint: String = "",
    // v6: group chats
    @ColumnInfo(defaultValue = "0") val isGroup: Boolean = false,
    @ColumnInfo(defaultValue = "") val groupName: String = "",
    /** JSON array of {uid, username, avatarId}; empty for 1:1 chats. */
    @ColumnInfo(defaultValue = "") val membersJson: String = "",
    /** Comma-separated admin uids. */
    @ColumnInfo(defaultValue = "") val adminUids: String = ""
)
