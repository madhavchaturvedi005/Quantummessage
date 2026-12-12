package com.example.data.cloud

import com.example.crypto.EncryptedMessageEnvelope
import com.example.crypto.KyberEngine
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.tasks.await

private const val TAG = "ChatRepository"

class ChatRepository(
    private val auth: FirebaseAuth = Firebase.auth,
    private val firestore: FirebaseFirestore = Firebase.firestore
) {
    /** Uploads an already-encrypted image blob. The server never sees the key. */
    suspend fun uploadAttachment(conversationId: String, attachmentId: String, blob: ByteArray) {
        val uid = auth.currentUser?.uid ?: error("Not signed in")
        firestore.collection("conversations").document(conversationId)
            .collection("attachments").document(attachmentId)
            .set(
                mapOf(
                    "senderId" to uid,
                    "data" to com.google.firebase.firestore.Blob.fromBytes(blob),
                    "size" to blob.size,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
    }

    /** Returns the encrypted blob, or null if it doesn't exist. */
    suspend fun fetchAttachment(conversationId: String, attachmentId: String): ByteArray? {
        val snap = firestore.collection("conversations").document(conversationId)
            .collection("attachments").document(attachmentId)
            .get().await()
        return snap.getBlob("data")?.toBytes()
    }

    fun observeConversations(): Flow<List<CloudConversation>> = callbackFlow {
        trySend(emptyList())
        val uid = auth.currentUser?.uid
        if (uid == null) {
            close()
            return@callbackFlow
        }

        val registration = firestore.collection("conversations")
            .whereArrayContains("participants", uid)
            .orderBy("lastMessageAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // A Firestore listener is dead after an error: surface it so the caller re-subscribes.
                    Log.w(TAG, "Conversation listener failed: ${error.code}", error)
                    close(error)
                    return@addSnapshotListener
                }
                val conversations = snapshot?.documents?.mapNotNull { doc ->
                    parseConversation(doc, uid)
                }.orEmpty()
                trySend(conversations)
            }

        awaitClose { registration.remove() }
    }.retryWhen { cause, attempt ->
        Log.w(TAG, "Re-subscribing to conversations (attempt ${attempt + 1})", cause)
        delay((1000L shl attempt.toInt().coerceAtMost(5)).coerceAtMost(30_000L))
        true
    }

    fun observeEncryptedEnvelopes(conversationId: String): Flow<List<EncryptedMessageEnvelope>> =
        callbackFlow {
            trySend(emptyList())
            val registration = firestore.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w(TAG, "Message listener failed for $conversationId: ${error.code}", error)
                        close(error)
                        return@addSnapshotListener
                    }
                    val envelopes = snapshot?.documents?.mapNotNull { doc ->
                        val ciphertext = doc.getString("ciphertext")
                        val text = doc.getString("text")
                        if (ciphertext.isNullOrBlank() && !text.isNullOrBlank()) {
                            // Legacy plaintext — wrap as fake envelope for UI layer
                            return@mapNotNull EncryptedMessageEnvelope(
                                messageId = doc.id,
                                alg = "LEGACY_PLAINTEXT",
                                senderUid = doc.getString("senderId").orEmpty(),
                                recipientUid = "",
                                kemCiphertextHex = "",
                                ivHex = "",
                                ciphertextHex = text,
                                fingerprint = "",
                                createdAt = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                                transport = "CLOUD"
                            )
                        }
                        if (ciphertext.isNullOrBlank()) return@mapNotNull null
                        val wrapped = (doc.get("wrappedKeys") as? Map<*, *>)
                            ?.mapNotNull { (k, v) ->
                                val key = k as? String ?: return@mapNotNull null
                                val value = v as? String ?: return@mapNotNull null
                                key to value
                            }?.toMap().orEmpty()
                        val readBy = (doc.get("readBy") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                        EncryptedMessageEnvelope(
                            messageId = doc.id,
                            alg = doc.getString("alg").orEmpty().ifBlank { KyberEngine.ALG },
                            senderUid = doc.getString("senderId").orEmpty(),
                            recipientUid = doc.getString("recipientId").orEmpty(),
                            kemCiphertextHex = doc.getString("kemCiphertext").orEmpty(),
                            ivHex = doc.getString("iv").orEmpty(),
                            ciphertextHex = ciphertext,
                            fingerprint = doc.getString("fingerprint").orEmpty(),
                            createdAt = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                            qrngSaltHex = doc.getString("qrngSalt"),
                            qrngUsed = doc.getBoolean("qrngUsed") ?: false,
                            ttl = (doc.getLong("ttl") ?: 5L).toInt(),
                            hopCount = (doc.getLong("hopCount") ?: 0L).toInt(),
                            transport = doc.getString("transport").orEmpty().ifBlank { "CLOUD" },
                            deliveryStatus = doc.getString("deliveryStatus")
                                .orEmpty()
                                .ifBlank { "SENT" },
                            wrappedKeys = wrapped,
                            readBy = readBy
                        )
                    }.orEmpty()
                    trySend(envelopes)
                }

            awaitClose { registration.remove() }
        }.retryWhen { cause, attempt ->
            // Permission denied = removed from the group: stop retrying.
            val denied = (cause as? FirebaseFirestoreException)?.code ==
                FirebaseFirestoreException.Code.PERMISSION_DENIED
            if (denied && attempt >= 2) return@retryWhen false
            delay((1000L shl attempt.toInt().coerceAtMost(5)).coerceAtMost(30_000L))
            true
        }.catch { emit(emptyList()) }

    suspend fun getOrCreateConversation(
        me: CloudUser,
        other: CloudUser
    ): Result<CloudConversation> {
        return runCatching {
            val conversationId = ConversationIds.forUsers(me.uid, other.uid)
            val ref = firestore.collection("conversations").document(conversationId)
            val payload = hashMapOf(
                "participants" to listOf(me.uid, other.uid).sorted(),
                "participantUsernames" to mapOf(
                    me.uid to me.username,
                    other.uid to other.username
                ),
                "participantAvatars" to mapOf(
                    me.uid to me.avatarId,
                    other.uid to other.avatarId
                ),
                "lastMessageText" to "",
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastSenderId" to "",
                "createdAt" to FieldValue.serverTimestamp()
            )

            val existing = firestore.runTransaction { tx ->
                val snap = tx.get(ref)
                if (!snap.exists()) {
                    tx.set(ref, payload)
                }
                snap
            }.await()

            val latest = if (existing.exists()) existing else ref.get().await()
            CloudConversation(
                id = conversationId,
                otherUid = other.uid,
                otherUsername = other.username,
                otherAvatarId = other.avatarId,
                lastMessageText = latest.getString("lastMessageText").orEmpty(),
                lastMessageAt = latest.getTimestamp("lastMessageAt")?.toDate()?.time ?: 0L,
                otherKyberFingerprint = other.kyberFingerprint
            )
        }
    }

    suspend fun sendEncryptedEnvelope(
        conversationId: String,
        envelope: EncryptedMessageEnvelope
    ): Result<Unit> {
        return runCatching {
            val uid = auth.currentUser?.uid ?: error("Not signed in")
            require(envelope.senderUid == uid) { "Sender mismatch" }

            val conversationRef = firestore.collection("conversations").document(conversationId)
            val messageRef = conversationRef.collection("messages").document(envelope.messageId)

            val messagePayload = if (envelope.isGroup) hashMapOf<String, Any?>(
                "senderId" to envelope.senderUid,
                "recipientId" to KyberEngine.GROUP_RECIPIENT,
                "createdAt" to FieldValue.serverTimestamp(),
                "alg" to envelope.alg,
                "iv" to envelope.ivHex,
                "ciphertext" to envelope.ciphertextHex,
                "wrappedKeys" to envelope.wrappedKeys,
                "qrngSalt" to envelope.qrngSaltHex,
                "qrngUsed" to envelope.qrngUsed,
                "transport" to envelope.transport,
                "readBy" to emptyList<String>()
            ) else hashMapOf<String, Any?>(
                "senderId" to envelope.senderUid,
                "recipientId" to envelope.recipientUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "alg" to envelope.alg,
                "kemCiphertext" to envelope.kemCiphertextHex,
                "iv" to envelope.ivHex,
                "ciphertext" to envelope.ciphertextHex,
                "fingerprint" to envelope.fingerprint,
                "qrngSalt" to envelope.qrngSaltHex,
                "qrngUsed" to envelope.qrngUsed,
                "transport" to envelope.transport,
                "hopCount" to envelope.hopCount,
                "ttl" to envelope.ttl,
                "deliveryStatus" to "SENT"
            )

            firestore.runBatch { batch ->
                batch.set(messageRef, messagePayload, SetOptions.merge())
                batch.update(
                    conversationRef,
                    mapOf(
                        "lastMessageText" to "Encrypted message",
                        "lastMessageAt" to FieldValue.serverTimestamp(),
                        "lastSenderId" to uid
                    )
                )
            }.await()
        }
    }

    private fun parseConversation(doc: DocumentSnapshot, uid: String): CloudConversation? {
        val participants = (doc.get("participants") as? List<*>)?.mapNotNull { it as? String }
            ?: return null
        val usernames = doc.get("participantUsernames") as? Map<*, *>
        val avatars = doc.get("participantAvatars") as? Map<*, *>
        val isGroup = doc.getString("type") == "group"
        val lastAt = doc.getTimestamp("lastMessageAt")?.toDate()?.time ?: 0L
        if (isGroup) {
            val members = participants.associateWith { memberUid ->
                GroupMember(
                    uid = memberUid,
                    username = (usernames?.get(memberUid) as? String).orEmpty().ifBlank { "user" },
                    avatarId = (avatars?.get(memberUid) as? Number)?.toInt() ?: 0
                )
            }
            return CloudConversation(
                id = doc.id,
                otherUid = "",
                otherUsername = "",
                otherAvatarId = 0,
                lastMessageText = doc.getString("lastMessageText").orEmpty(),
                lastMessageAt = lastAt,
                isGroup = true,
                groupName = doc.getString("name").orEmpty(),
                members = members,
                admins = (doc.get("admins") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
                lastSenderId = doc.getString("lastSenderId").orEmpty()
            )
        }
        val otherUid = participants.firstOrNull { it != uid } ?: return null
        return CloudConversation(
            id = doc.id,
            otherUid = otherUid,
            otherUsername = (usernames?.get(otherUid) as? String).orEmpty().ifBlank { "user" },
            otherAvatarId = ((avatars?.get(otherUid) as? Number)?.toInt()) ?: 0,
            lastMessageText = doc.getString("lastMessageText").orEmpty(),
            lastMessageAt = lastAt,
            unreadCount = 0,
            otherKyberFingerprint = (doc.get("participantFingerprints") as? Map<*, *>)
                ?.get(otherUid) as? String ?: "",
            lastSenderId = doc.getString("lastSenderId").orEmpty()
        )
    }

    suspend fun getConversation(conversationId: String): CloudConversation? {
        val uid = auth.currentUser?.uid ?: return null
        val snap = firestore.collection("conversations").document(conversationId).get().await()
        if (!snap.exists()) return null
        return parseConversation(snap, uid)
    }

    suspend fun createGroup(
        me: CloudUser,
        members: List<CloudUser>,
        name: String
    ): Result<CloudConversation> = runCatching {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Give the group a name." }
        require(cleanName.length <= 50) { "Group name must be 50 characters or fewer." }
        val all = (listOf(me) + members).distinctBy { it.uid }
        require(all.size >= 2) { "Pick at least one person to add." }
        require(all.size <= ConversationIds.MAX_GROUP_MEMBERS) {
            "Groups can have up to ${ConversationIds.MAX_GROUP_MEMBERS} members."
        }
        val id = ConversationIds.newGroupId()
        val payload = hashMapOf(
            "type" to "group",
            "name" to cleanName,
            "participants" to all.map { it.uid },
            "participantUsernames" to all.associate { it.uid to it.username },
            "participantAvatars" to all.associate { it.uid to it.avatarId },
            "admins" to listOf(me.uid),
            "createdBy" to me.uid,
            "lastMessageText" to "",
            "lastMessageAt" to FieldValue.serverTimestamp(),
            "lastSenderId" to "",
            "createdAt" to FieldValue.serverTimestamp()
        )
        firestore.collection("conversations").document(id).set(payload).await()
        CloudConversation(
            id = id,
            otherUid = "",
            otherUsername = "",
            otherAvatarId = 0,
            lastMessageText = "",
            lastMessageAt = System.currentTimeMillis(),
            isGroup = true,
            groupName = cleanName,
            members = all.associate { it.uid to GroupMember(it.uid, it.username, it.avatarId) },
            admins = listOf(me.uid)
        )
    }

    suspend fun addGroupMembers(conversationId: String, newMembers: List<CloudUser>): Result<Unit> = runCatching {
        require(newMembers.isNotEmpty()) { "Pick someone to add." }
        val ref = firestore.collection("conversations").document(conversationId)
        firestore.runTransaction { tx ->
            val snap = tx.get(ref)
            val participants = (snap.get("participants") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            val toAdd = newMembers.filter { it.uid !in participants }
            if (toAdd.isEmpty()) return@runTransaction
            if (participants.size + toAdd.size > ConversationIds.MAX_GROUP_MEMBERS) {
                throw IllegalStateException("Groups can have up to ${ConversationIds.MAX_GROUP_MEMBERS} members.")
            }
            val updates = hashMapOf<String, Any>(
                "participants" to participants + toAdd.map { it.uid }
            )
            toAdd.forEach { u ->
                updates["participantUsernames.${u.uid}"] = u.username
                updates["participantAvatars.${u.uid}"] = u.avatarId
            }
            tx.update(ref, updates)
        }.await()
    }

    suspend fun removeGroupMember(conversationId: String, memberUid: String): Result<Unit> = runCatching {
        val ref = firestore.collection("conversations").document(conversationId)
        firestore.runTransaction { tx ->
            val snap = tx.get(ref)
            val participants = (snap.get("participants") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            val admins = (snap.get("admins") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            if (memberUid !in participants) return@runTransaction
            val remaining = participants - memberUid
            var newAdmins = admins - memberUid
            // Never leave a group without an admin.
            if (newAdmins.isEmpty() && remaining.isNotEmpty()) newAdmins = listOf(remaining.first())
            tx.update(ref, mapOf("participants" to remaining, "admins" to newAdmins))
        }.await()
    }

    suspend fun leaveGroup(conversationId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        return removeGroupMember(conversationId, uid)
    }

    suspend fun renameGroup(conversationId: String, name: String): Result<Unit> = runCatching {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 50) { "Group name must be 1–50 characters." }
        firestore.collection("conversations").document(conversationId)
            .update("name", clean).await()
    }

    suspend fun markGroupMessageRead(conversationId: String, messageId: String): Result<Unit> = runCatching {
        val uid = auth.currentUser?.uid ?: error("Not signed in")
        firestore.collection("conversations").document(conversationId)
            .collection("messages").document(messageId)
            .update("readBy", FieldValue.arrayUnion(uid))
            .await()
    }

    suspend fun updateMessageReceipt(
        conversationId: String,
        messageId: String,
        status: String
    ): Result<Unit> {
        return runCatching {
            require(status == "DELIVERED" || status == "SEEN") { "Invalid receipt status" }
            val payload = hashMapOf<String, Any>(
                "deliveryStatus" to status
            )
            if (status == "SEEN") {
                payload["seenAt"] = FieldValue.serverTimestamp()
            }
            firestore.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .document(messageId)
                .update(payload)
                .await()
        }
    }
}
