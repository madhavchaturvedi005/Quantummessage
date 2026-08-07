package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "mesh_peers")
data class MeshPeerEntity(
    @PrimaryKey val peerId: String,
    val displayName: String,
    val avatarId: Int = 0,
    val kyberPublicKey: String,
    val distanceMeters: Int,
    val hopCount: Int, // 1 = Direct, >1 = Relayed via N phones
    val lastSeenTimestamp: Long,
    val isDirect: Boolean,
    val relayedViaNodes: String = "", // Comma-separated peer names
    val statusText: String = "Online in Mesh",
    val unreadCount: Int = 0,
    val lastMessageText: String = "",
    val lastMessageTimestamp: Long = 0L
)
