package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "mesh_outbox")
data class MeshOutboxEntity(
    @PrimaryKey val messageId: String,
    val conversationId: String,
    val senderUid: String,
    val recipientUid: String,
    val alg: String,
    val kemCiphertextHex: String,
    val ivHex: String,
    val ciphertextHex: String,
    val fingerprint: String,
    val qrngSaltHex: String? = null,
    val qrngUsed: Boolean = false,
    val createdAt: Long,
    val ttl: Int = 5,
    val hopCount: Int = 0,
    val status: String = "QUEUED_BLE", // QUEUED_BLE, HOPPING, DELIVERED_BLE, SYNCED_CLOUD
    val plaintextCache: String = "", // local-only preview for sender
    val lastForwardAt: Long = 0L,
    val originatedLocally: Boolean = true
)
