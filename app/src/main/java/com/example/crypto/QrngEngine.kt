package com.example.crypto

import com.example.data.db.EntropyReserveEntity
import com.example.data.db.MessengerDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class QrngSecurityState(val label: String, val disclosure: String) {
    QUANTUM_FULL_RESERVE(
        "Quantum-Secured (QRNG)",
        "Keys combine ANU quantum random entropy with ML-KEM-512 lattice encryption."
    ),
    QUANTUM_CACHE_LOW(
        "Quantum Reserve Low",
        "Reserve running low. Connect online soon to refresh quantum entropy."
    ),
    CLASSICAL_PRNG_DEGRADED(
        "Classical PRNG Fallback",
        "Quantum entropy reserve empty. Using local hardware CSPRNG + ML-KEM-512 encryption."
    )
}

class QrngEngine(
    private val dao: MessengerDao
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    suspend fun fetchQrngEntropyOnline(): Boolean = withContext(Dispatchers.IO) {
        try {
            val url = "https://qrng.anu.edu.au/API/jsonI.php?length=32&type=hex16"
            val request = Request.Builder().url(url).build()
            val response = client.newCall(request).execute()

            if (response.isSuccessful) {
                val responseBody = response.body?.string() ?: return@withContext false
                val json = JSONObject(responseBody)
                val success = json.optBoolean("success", false)

                if (success) {
                    val dataArray = json.optJSONArray("data")
                    if (dataArray != null && dataArray.length() > 0) {
                        val hexSb = StringBuilder()
                        for (i in 0 until dataArray.length()) {
                            hexSb.append(dataArray.getString(i))
                        }
                        val hexBits = hexSb.toString()
                        val block = EntropyReserveEntity(
                            id = UUID.randomUUID().toString(),
                            hexBits = hexBits,
                            source = "ANU_QUANTUM_CLOUD",
                            fetchedTimestamp = System.currentTimeMillis(),
                            byteLength = hexBits.length / 2
                        )
                        dao.insertEntropyBlock(block)

                        val profile = dao.getUserProfile()
                        if (profile != null) {
                            val newBalance = profile.qrngEntropyBalance + (hexBits.length / 2)
                            dao.insertOrUpdateUserProfile(profile.copy(qrngEntropyBalance = newBalance))
                        }
                        return@withContext true
                    }
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Consumes [bytesNeeded] from the oldest ANU entropy block.
     * Returns (bytes, fromQrng). Falls back to SecureRandom when reserve is empty.
     */
    suspend fun consumeEntropyForMessage(bytesNeeded: Int = 16): Pair<ByteArray, Boolean> =
        withContext(Dispatchers.IO) {
            val blocks = dao.getEntropyBlocksOldestFirst()
            var remaining = bytesNeeded
            val collected = ArrayList<Byte>(bytesNeeded)

            for (block in blocks) {
                if (remaining <= 0) break
                val available = block.hexBits.hexToByteArraySafe()
                if (available.isEmpty()) {
                    dao.deleteEntropyBlock(block.id)
                    continue
                }
                val take = minOf(remaining, available.size)
                collected.addAll(available.take(take).toList())
                remaining -= take

                if (take >= available.size) {
                    dao.deleteEntropyBlock(block.id)
                } else {
                    val leftover = available.copyOfRange(take, available.size)
                    dao.insertEntropyBlock(
                        block.copy(
                            hexBits = leftover.toHex(),
                            byteLength = leftover.size
                        )
                    )
                }
            }

            val profile = dao.getUserProfile()
            if (collected.size >= bytesNeeded) {
                val used = collected.take(bytesNeeded).toByteArray()
                if (profile != null) {
                    dao.insertOrUpdateUserProfile(
                        profile.copy(
                            qrngEntropyBalance = (profile.qrngEntropyBalance - bytesNeeded).coerceAtLeast(0)
                        )
                    )
                }
                Pair(used, true)
            } else {
                val fallback = ByteArray(bytesNeeded)
                SecureRandom().nextBytes(fallback)
                Pair(fallback, false)
            }
        }

    fun evaluateSecurityState(entropyBalanceBytes: Int): QrngSecurityState {
        return when {
            entropyBalanceBytes >= 32 -> QrngSecurityState.QUANTUM_FULL_RESERVE
            entropyBalanceBytes in 1..31 -> QrngSecurityState.QUANTUM_CACHE_LOW
            else -> QrngSecurityState.CLASSICAL_PRNG_DEGRADED
        }
    }

    private fun String.hexToByteArraySafe(): ByteArray {
        return try {
            val clean = trim()
            if (clean.length < 2 || clean.length % 2 != 0) return ByteArray(0)
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
