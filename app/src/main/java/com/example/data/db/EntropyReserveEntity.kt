package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "entropy_reserve")
data class EntropyReserveEntity(
    @PrimaryKey val id: String,
    val hexBits: String,
    val source: String, // "ANU_QUANTUM_CLOUD" (PRNG fallback does not write a row)
    val fetchedTimestamp: Long,
    val byteLength: Int
)
