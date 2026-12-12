package com.example.data.cloud

import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.tasks.await

class UserDirectoryRepository(
    private val auth: FirebaseAuth = Firebase.auth,
    private val firestore: FirebaseFirestore = Firebase.firestore
) {
    companion object {
        private val USERNAME_REGEX = Regex("^[a-zA-Z0-9_]{3,20}$")
    }

    fun normalizeUsername(raw: String): String = raw.trim().lowercase()

    fun validateUsername(raw: String): String? {
        val username = raw.trim()
        if (!USERNAME_REGEX.matches(username)) {
            return "Use 3–20 characters: letters, numbers, or underscore."
        }
        return null
    }

    private fun mapUser(uid: String, snap: Map<String, Any?>): CloudUser? {
        val username = snap["username"] as? String ?: return null
        if (username.isBlank()) return null
        return CloudUser(
            uid = uid,
            username = username,
            displayName = (snap["displayName"] as? String).orEmpty().ifBlank { username },
            avatarId = ((snap["avatarId"] as? Number)?.toInt()) ?: 0,
            email = (snap["email"] as? String).orEmpty(),
            kyberPublicKey = (snap["kyberPublicKey"] as? String).orEmpty(),
            kyberFingerprint = (snap["kyberFingerprint"] as? String).orEmpty(),
            kemAlg = (snap["kemAlg"] as? String).orEmpty().ifBlank { "ML-KEM-512" }
        )
    }

    suspend fun getCurrentUserProfile(): CloudUser? {
        val uid = auth.currentUser?.uid ?: return null
        val snap = firestore.collection("users").document(uid).get().await()
        if (!snap.exists()) return null
        return mapUser(uid, snap.data ?: emptyMap())
    }

    suspend fun claimUsername(
        rawUsername: String,
        displayName: String,
        avatarId: Int,
        kyberPublicKey: String = "",
        kyberFingerprint: String = "",
        kemAlg: String = "ML-KEM-512"
    ): Result<CloudUser> {
        return runCatching {
            val user = auth.currentUser ?: error("Not signed in")
            validateUsername(rawUsername)?.let { error(it) }

            val username = rawUsername.trim()
            val usernameLower = normalizeUsername(username)
            val usersRef = firestore.collection("users").document(user.uid)
            val usernameRef = firestore.collection("usernames").document(usernameLower)

            firestore.runTransaction { tx ->
                val usernameSnap = tx.get(usernameRef)
                if (usernameSnap.exists()) {
                    val owner = usernameSnap.getString("uid")
                    if (owner != null && owner != user.uid) {
                        throw IllegalStateException("That username is already taken.")
                    }
                }

                val existingUser = tx.get(usersRef)
                val previousUsernameLower = existingUser.getString("usernameLower")
                if (!previousUsernameLower.isNullOrBlank() && previousUsernameLower != usernameLower) {
                    tx.delete(firestore.collection("usernames").document(previousUsernameLower))
                }

                val now = FieldValue.serverTimestamp()
                val userPayload = hashMapOf<String, Any>(
                    "email" to (user.email ?: ""),
                    "username" to username,
                    "usernameLower" to usernameLower,
                    "displayName" to displayName.ifBlank { username },
                    "avatarId" to avatarId,
                    "updatedAt" to now
                )
                if (kyberPublicKey.isNotBlank()) {
                    userPayload["kyberPublicKey"] = kyberPublicKey
                    userPayload["kyberFingerprint"] = kyberFingerprint
                    userPayload["kemAlg"] = kemAlg
                } else if (existingUser.exists()) {
                    existingUser.getString("kyberPublicKey")?.let { userPayload["kyberPublicKey"] = it }
                    existingUser.getString("kyberFingerprint")?.let { userPayload["kyberFingerprint"] = it }
                    existingUser.getString("kemAlg")?.let { userPayload["kemAlg"] = it }
                }
                if (!existingUser.exists()) {
                    userPayload["createdAt"] = now
                    tx.set(usersRef, userPayload)
                } else {
                    if (existingUser.getTimestamp("createdAt") == null) {
                        userPayload["createdAt"] = now
                    }
                    tx.update(usersRef, userPayload)
                }

                tx.set(
                    usernameRef,
                    hashMapOf(
                        "uid" to user.uid,
                        "username" to username,
                        "createdAt" to now
                    )
                )
            }.await()

            CloudUser(
                uid = user.uid,
                username = username,
                displayName = displayName.ifBlank { username },
                avatarId = avatarId,
                email = user.email.orEmpty(),
                kyberPublicKey = kyberPublicKey,
                kyberFingerprint = kyberFingerprint,
                kemAlg = kemAlg
            )
        }
    }

    suspend fun publishPublicKey(
        kyberPublicKey: String,
        kyberFingerprint: String,
        kemAlg: String = "ML-KEM-512"
    ): Result<Unit> {
        return runCatching {
            val uid = auth.currentUser?.uid ?: error("Not signed in")
            firestore.collection("users").document(uid).update(
                mapOf(
                    "kyberPublicKey" to kyberPublicKey,
                    "kyberFingerprint" to kyberFingerprint,
                    "kemAlg" to kemAlg,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun searchUsers(query: String, limit: Long = 20): Result<List<CloudUser>> {
        return runCatching {
            val currentUid = auth.currentUser?.uid ?: error("Not signed in")
            val normalized = normalizeUsername(query)
            if (normalized.length < 2) return@runCatching emptyList()

            val end = normalized + "\uf8ff"
            val snaps = firestore.collection("users")
                .whereGreaterThanOrEqualTo("usernameLower", normalized)
                .whereLessThanOrEqualTo("usernameLower", end)
                .limit(limit)
                .get()
                .await()

            snaps.documents.mapNotNull { doc ->
                if (doc.id == currentUid) return@mapNotNull null
                mapUser(doc.id, doc.data ?: emptyMap())
            }
        }
    }

    suspend fun getUser(uid: String): CloudUser? {
        val snap = firestore.collection("users").document(uid).get().await()
        if (!snap.exists()) return null
        return mapUser(uid, snap.data ?: emptyMap())
    }
}
