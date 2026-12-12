package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "mesh_seen_ids")
data class MeshSeenEntity(
    @PrimaryKey val messageId: String,
    val seenAt: Long = System.currentTimeMillis()
)
