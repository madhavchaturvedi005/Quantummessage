package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val displayName: String = "",
    val avatarId: Int = 0, // Monochrome geometric pattern ID (0 to 5)
    val kyberPublicKey: String = "",
    val kyberPrivateKey: String = "",
    val qrngEntropyBalance: Int = 128, // Bytes remaining
    val isSetupComplete: Boolean = false,
    val createdTimestamp: Long = System.currentTimeMillis()
)
