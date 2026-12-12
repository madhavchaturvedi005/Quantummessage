package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "peer_keys")
data class PeerKeyEntity(
    @PrimaryKey val uid: String,
    val username: String = "",
    val kyberPublicKey: String,
    val kyberFingerprint: String,
    val kemAlg: String = "ML-KEM-512",
    val firstSeenAt: Long = System.currentTimeMillis(),
    val lastVerifiedAt: Long = System.currentTimeMillis(),
    val keyChangedWarning: Boolean = false
)
