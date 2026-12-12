package com.example.data

import android.content.Context
import androidx.core.content.edit
import com.example.crypto.EncryptedMessageEnvelope
import com.example.crypto.KyberEngine
import com.example.data.cloud.ChatRepository
import com.example.data.cloud.CloudConversation
import com.example.data.cloud.CloudMessage
import com.example.data.cloud.ConversationIds
import com.example.data.cloud.GroupMember
import com.example.data.db.AppDatabase
import com.example.data.db.LocalConversationEntity
import com.example.data.db.LocalMessageCacheEntity
import com.example.data.db.MeshOutboxEntity
import com.example.data.db.MeshSeenEntity
import com.example.mesh.MeshNetworkManager
import com.example.mesh.MeshRelayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * Encrypts with ML-KEM+AES+QRNG.
 * - Mesh OFF (default): Firebase-only. Offline reads local cache; offline sends queue for cloud sync.
 * - Mesh ON (experimental): BLE hop outbox when offline; FGS + radio only while needed.
 */
class HybridMessagingController(
    private val context: Context,
    private val db: AppDatabase,
    private val chatRepository: ChatRepository,
    private val messengerRepository: MessengerRepository,
    private val meshManager: MeshNetworkManager,
    private val scope: CoroutineScope
) {
    private val dao = db.messengerDao()
    private val receiptInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun start() {
        // One-time: previous builds auto-enabled mesh after BLE grant. Reset to OFF
        // so Firebase-only stays the default until the user opts into experimental mesh.
        val prefs = context.getSharedPreferences("quantum_mesh_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("mesh_experimental_opt_in_v1", false)) {
            prefs.edit {
                putBoolean("mesh_relay_enabled", false)
                putBoolean("mesh_experimental_opt_in_v1", true)
            }
        }

        // Always pause mesh on launch unless the experimental toggle is on.
        if (!isMeshEnabled()) {
            pauseMeshCompletely()
        }

        scope.launch {
            runCatching {
                NetworkConnectivity.observe(context).collect { online ->
                    if (online) {
                        flushOutboxToFirebase()
                        // Never keep BLE hot once we're back online (mesh experimental).
                        if (!isMeshEnabled() || meshManager.getLocalPendingForCloudSync().isEmpty()) {
                            pauseMeshCompletely()
                        }
                    } else if (isMeshEnabled()) {
                        maybeStartMeshRadio()
                    } else {
                        pauseMeshCompletely()
                    }
                }
            }
        }
        scope.launch {
            meshManager.deliveredLocally.collect { (envelope, plaintext) ->
                if (!isMeshEnabled()) return@collect
                val conversationId = ConversationIds.forUsers(envelope.senderUid, envelope.recipientUid)
                dao.insertLocalMessageCache(
                    LocalMessageCacheEntity(
                        messageId = envelope.messageId,
                        conversationId = conversationId,
                        plaintext = plaintext,
                        createdAt = envelope.createdAt,
                        transport = "BLE",
                        deliveryStatus = "DELIVERED_BLE",
                        senderId = envelope.senderUid,
                        isEncrypted = true,
                        qrngUsed = envelope.qrngUsed,
                        hopCount = envelope.hopCount
                    )
                )
                upsertConversationPreview(
                    conversationId = conversationId,
                    preview = plaintext,
                    at = envelope.createdAt,
                    otherUid = envelope.senderUid
                )
            }
        }
        scope.launch {
            maybeStartMeshRadio()
        }
    }

    fun setMeshEnabled(enabled: Boolean) {
        val prefs = context.getSharedPreferences("quantum_mesh_prefs", Context.MODE_PRIVATE)
        prefs.edit {
            putBoolean("mesh_relay_enabled", enabled)
            putBoolean("mesh_experimental_opt_in_v1", true)
        }
        if (enabled) {
            scope.launch { maybeStartMeshRadio(force = true) }
        } else {
            pauseMeshCompletely()
        }
    }

    private fun pauseMeshCompletely() {
        runCatching { MeshRelayService.stop(context) }
        runCatching { meshManager.stopMesh() }
    }

    private suspend fun maybeStartMeshRadio(force: Boolean = false) {
        if (!isMeshEnabled() || !MeshRelayService.hasRequiredRuntimePermissions(context)) {
            pauseMeshCompletely()
            return
        }
        val hasPending = meshManager.getLocalPendingForCloudSync().isNotEmpty()
        val offline = !NetworkConnectivity.isOnline(context)
        if (force || offline || hasPending) {
            MeshRelayService.start(context)
            meshManager.startMesh()
        }
    }

    fun isMeshEnabled(): Boolean {
        return context.getSharedPreferences("quantum_mesh_prefs", Context.MODE_PRIVATE)
            .getBoolean("mesh_relay_enabled", false)
    }

    suspend fun cacheConversation(conversation: CloudConversation) {
        val row = conversation.toLocalEntity()
        val existing = dao.getLocalConversation(conversation.id)
        if (existing == row) return
        // Keep a newer local preview (e.g. a just-sent message) over an older cloud one.
        val merged = if (existing != null && existing.lastMessageAt > row.lastMessageAt) {
            row.copy(lastMessageText = existing.lastMessageText, lastMessageAt = existing.lastMessageAt)
        } else row
        if (existing == merged) return
        dao.insertOrUpdateLocalConversation(merged)
    }

    suspend fun forgetConversation(conversationId: String) {
        dao.deleteLocalConversation(conversationId)
    }

    fun observeMergedConversations(cloudFlow: Flow<List<CloudConversation>>): Flow<List<CloudConversation>> {
        return combine(
            cloudFlow.onStart { emit(emptyList()) }.catch { emit(emptyList()) },
            dao.getLocalConversationsFlow(),
            dao.getLatestMessagePerConversationFlow()
        ) { cloud, local, latest ->
            val latestById = latest.filter { it.plaintext.isNotBlank() }.associateBy { it.conversationId }
            val byId = linkedMapOf<String, CloudConversation>()
            // Local first so offline home still lists chats even if Firestore emits [].
            local.forEach { row -> byId[row.id] = row.toCloudConversation() }
            if (cloud.isNotEmpty()) {
                scope.launch {
                    cloud.forEach { c -> runCatching { cacheConversation(c) } }
                }
            }
            cloud.forEach { c ->
                val localRow = byId[c.id]
                // Local preview has the decrypted text of the latest message; cloud only says "Encrypted message".
                byId[c.id] = if (localRow != null && localRow.lastMessageAt >= c.lastMessageAt &&
                    localRow.lastMessageText.isNotBlank()
                ) {
                    c.copy(lastMessageText = localRow.lastMessageText, lastMessageAt = localRow.lastMessageAt)
                } else c
            }
            byId.values.map { c ->
                // Cloud only knows "Encrypted message"; show our decrypted copy when it is the newest message.
                val newest = latestById[c.id]
                if (newest != null && newest.createdAt >= c.lastMessageAt - PREVIEW_CLOCK_SKEW_MS) {
                    c.copy(
                        lastMessageText = com.example.crypto.AttachmentCrypto.preview(newest.plaintext).take(120),
                        lastMessageAt = maxOf(c.lastMessageAt, newest.createdAt),
                        lastSenderId = newest.senderId.ifBlank { c.lastSenderId }
                    )
                } else c
            }.map { c ->
                // Photo messages carry an encoded reference (incl. its key); never show that raw.
                c.copy(lastMessageText = com.example.crypto.AttachmentCrypto.preview(c.lastMessageText))
            }.sortedByDescending { it.lastMessageAt }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeConversationMessages(
        conversationId: String,
        myUid: String,
        myPrivateKey: String
    ): Flow<List<CloudMessage>> {
        val localFlow = dao.getLocalMessageCacheFlow(conversationId)
            .onStart { emit(emptyList()) }
            .catch { emit(emptyList()) }

        // Offline → local cache only (instant open, no Firestore wait).
        // Online + mesh off → Firestore + local (lean, no outbox churn).
        // Online + mesh on → Firestore + outbox + local.
        return NetworkConnectivity.observe(context)
            .onStart { emit(NetworkConnectivity.isOnline(context)) }
            .distinctUntilChanged()
            .flatMapLatest { online ->
                if (!online) {
                    localFlow.map { localCacheList ->
                        localCacheList
                            .filter { it.plaintext.isNotBlank() }
                            .map { cache -> cache.toCloudMessage(conversationId) }
                            .sortedBy { it.createdAt }
                    }
                } else if (!isMeshEnabled()) {
                    val envelopesFlow = chatRepository.observeEncryptedEnvelopes(conversationId)
                        .onStart { emit(emptyList()) }
                        .catch { emit(emptyList()) }
                    combine(envelopesFlow, localFlow) { envelopes, localCacheList ->
                        mergeMessages(
                            conversationId = conversationId,
                            myUid = myUid,
                            myPrivateKey = myPrivateKey,
                            envelopes = envelopes,
                            outbox = emptyList(),
                            localCacheList = localCacheList
                        )
                    }
                } else {
                    val envelopesFlow = chatRepository.observeEncryptedEnvelopes(conversationId)
                        .onStart { emit(emptyList()) }
                        .catch { emit(emptyList()) }
                    val outboxFlow = dao.getOutboxForConversationFlow(conversationId)
                        .onStart { emit(emptyList()) }
                        .catch { emit(emptyList()) }
                    combine(envelopesFlow, outboxFlow, localFlow) { envelopes, outbox, localCacheList ->
                        mergeMessages(
                            conversationId = conversationId,
                            myUid = myUid,
                            myPrivateKey = myPrivateKey,
                            envelopes = envelopes,
                            outbox = outbox,
                            localCacheList = localCacheList
                        )
                    }
                }
            }.catch { emit(emptyList()) }
    }

    private suspend fun mergeMessages(
        conversationId: String,
        myUid: String,
        myPrivateKey: String,
        envelopes: List<EncryptedMessageEnvelope>,
        outbox: List<MeshOutboxEntity>,
        localCacheList: List<LocalMessageCacheEntity>
    ): List<CloudMessage> {
        val localCache = localCacheList.associateBy { it.messageId }
        val byId = linkedMapOf<String, CloudMessage>()
        val toCache = ArrayList<LocalMessageCacheEntity>()

        for (cache in localCacheList) {
            if (cache.plaintext.isBlank()) continue
            byId[cache.messageId] = cache.toCloudMessage(conversationId)
        }

        for (envelope in envelopes) {
            val msg = decryptEnvelope(conversationId, envelope, myUid, myPrivateKey, localCache)
            val existing = localCache[msg.id]
            val remoteStatus = if (envelope.isGroup) {
                when {
                    envelope.senderUid == myUid -> "SENT"
                    myUid in envelope.readBy -> "SEEN"
                    else -> "DELIVERED"
                }
            } else {
                envelope.deliveryStatus.ifBlank { msg.deliveryStatus }
            }
            val mergedStatus = preferStatus(local = existing?.deliveryStatus, remote = remoteStatus)
            val merged = msg.copy(
                deliveryStatus = mergedStatus,
                readCount = if (envelope.isGroup) envelope.readBy.count { it != envelope.senderUid } else 0
            )
            byId[msg.id] = merged

            // Recipient: notify sender that message was decrypted on this device.
            if (!merged.decryptFailed &&
                envelope.recipientUid == myUid &&
                statusRank(mergedStatus) < statusRank("DELIVERED") &&
                envelope.alg != "LEGACY_PLAINTEXT" &&
                receiptInFlight.add("d:${envelope.messageId}")
            ) {
                scope.launch {
                    val ok = runCatching {
                        chatRepository.updateMessageReceipt(conversationId, envelope.messageId, "DELIVERED")
                        dao.updateLocalMessageStatus(envelope.messageId, "DELIVERED")
                    }.isSuccess
                    if (!ok) receiptInFlight.remove("d:${envelope.messageId}")
                }
            }

            if (!merged.decryptFailed &&
                merged.text.isNotBlank() &&
                merged.algNotLegacyPlaceholder() &&
                (existing == null || existing.plaintext != merged.text ||
                    existing.deliveryStatus != merged.deliveryStatus)
            ) {
                toCache += LocalMessageCacheEntity(
                    messageId = merged.id,
                    conversationId = conversationId,
                    plaintext = merged.text,
                    createdAt = merged.createdAt,
                    transport = merged.transport,
                    deliveryStatus = merged.deliveryStatus,
                    senderId = merged.senderId,
                    isEncrypted = merged.isEncrypted,
                    qrngUsed = merged.qrngUsed,
                    hopCount = merged.hopCount
                )
            }
        }

        for (item in outbox) {
            if (byId.containsKey(item.messageId)) {
                byId[item.messageId] = byId.getValue(item.messageId).copy(
                    deliveryStatus = item.status,
                    hopCount = item.hopCount,
                    transport = when (item.status) {
                        "SYNCED_CLOUD", "PENDING_CLOUD" -> "CLOUD"
                        else -> "BLE"
                    }
                )
            } else if (item.originatedLocally && item.plaintextCache.isNotBlank()) {
                byId[item.messageId] = CloudMessage(
                    id = item.messageId,
                    conversationId = conversationId,
                    senderId = item.senderUid,
                    text = item.plaintextCache,
                    createdAt = item.createdAt,
                    isEncrypted = true,
                    qrngUsed = item.qrngUsed,
                    transport = if (item.status == "PENDING_CLOUD") "CLOUD" else "BLE",
                    deliveryStatus = item.status,
                    hopCount = item.hopCount
                )
            }
        }

        if (toCache.isNotEmpty()) {
            scope.launch {
                toCache.forEach { row -> runCatching { dao.insertLocalMessageCache(row) } }
            }
        }

        return byId.values.sortedBy { it.createdAt }
    }

    private fun LocalMessageCacheEntity.toCloudMessage(conversationId: String) = CloudMessage(
        id = messageId,
        conversationId = conversationId,
        senderId = senderId,
        text = plaintext,
        createdAt = createdAt,
        isEncrypted = isEncrypted,
        qrngUsed = qrngUsed,
        transport = transport,
        deliveryStatus = deliveryStatus,
        hopCount = hopCount
    )

    private fun CloudMessage.algNotLegacyPlaceholder(): Boolean =
        text != "[Encrypted message]" && text != "[Unable to decrypt]" && text != "[Sent before you joined]"

    private fun statusRank(status: String?): Int = when (status) {
        "FAILED" -> -1
        "SENDING" -> 0
        "PENDING_CLOUD", "QUEUED_BLE" -> 1
        "HOPPING" -> 2
        "SENT", "SYNCED_CLOUD" -> 3
        "DELIVERED", "DELIVERED_BLE" -> 4
        "SEEN" -> 5
        else -> 0
    }

    private fun preferStatus(local: String?, remote: String?): String {
        val l = local.orEmpty()
        val r = remote.orEmpty().ifBlank { "SENT" }
        return if (statusRank(r) >= statusRank(l)) r else l
    }

    /** Recipient opened the chat — mark inbound messages as SEEN. */
    fun markMessagesSeen(conversationId: String, myUid: String, messages: List<CloudMessage>) {
        if (!NetworkConnectivity.isOnline(context)) return
        scope.launch {
            messages.forEach { msg ->
                if (msg.senderId == myUid) return@forEach
                if (msg.decryptFailed) return@forEach
                if (statusRank(msg.deliveryStatus) >= statusRank("SEEN")) return@forEach
                if (!receiptInFlight.add("s:${msg.id}")) return@forEach
                val ok = runCatching {
                    if (ConversationIds.isGroupId(conversationId)) {
                        chatRepository.markGroupMessageRead(conversationId, msg.id).getOrThrow()
                    } else {
                        chatRepository.updateMessageReceipt(conversationId, msg.id, "SEEN").getOrThrow()
                    }
                    dao.updateLocalMessageStatus(msg.id, "SEEN")
                }.isSuccess
                if (!ok) receiptInFlight.remove("s:${msg.id}")
            }
        }
    }

    private suspend fun decryptEnvelope(
        conversationId: String,
        envelope: EncryptedMessageEnvelope,
        myUid: String,
        myPrivateKey: String,
        localCache: Map<String, LocalMessageCacheEntity>
    ): CloudMessage {
        if (envelope.alg == "LEGACY_PLAINTEXT") {
            return CloudMessage(
                id = envelope.messageId,
                conversationId = conversationId,
                senderId = envelope.senderUid,
                text = envelope.ciphertextHex,
                createdAt = envelope.createdAt,
                isEncrypted = false,
                transport = "CLOUD",
                deliveryStatus = "DELIVERED"
            )
        }
        localCache[envelope.messageId]?.let { cache ->
            return CloudMessage(
                id = envelope.messageId,
                conversationId = conversationId,
                senderId = envelope.senderUid.ifBlank { cache.senderId },
                text = cache.plaintext,
                createdAt = envelope.createdAt.takeIf { it > 0 } ?: cache.createdAt,
                isEncrypted = true,
                qrngUsed = envelope.qrngUsed,
                transport = envelope.transport,
                deliveryStatus = preferStatus(cache.deliveryStatus, envelope.deliveryStatus),
                hopCount = envelope.hopCount
            )
        }
        if (envelope.isGroup) {
            val text = withContext(Dispatchers.Default) {
                runCatching { KyberEngine.decryptGroupMessage(envelope, myUid, myPrivateKey) }.getOrNull()
            }
            return CloudMessage(
                id = envelope.messageId,
                conversationId = conversationId,
                senderId = envelope.senderUid,
                text = text ?: if (myUid in envelope.wrappedKeys) "[Unable to decrypt]" else "[Sent before you joined]",
                createdAt = envelope.createdAt,
                isEncrypted = true,
                qrngUsed = envelope.qrngUsed,
                transport = envelope.transport,
                deliveryStatus = if (text != null) "DELIVERED" else "FAILED",
                decryptFailed = text == null
            )
        }
        if (envelope.recipientUid == myUid || envelope.recipientUid.isBlank()) {
            val text = withContext(Dispatchers.Default) {
                runCatching { KyberEngine.decryptMessage(envelope, myPrivateKey) }.getOrNull()
            }
            return CloudMessage(
                id = envelope.messageId,
                conversationId = conversationId,
                senderId = envelope.senderUid,
                text = text ?: "[Unable to decrypt]",
                createdAt = envelope.createdAt,
                isEncrypted = true,
                qrngUsed = envelope.qrngUsed,
                transport = envelope.transport,
                deliveryStatus = preferStatus(
                    null,
                    envelope.deliveryStatus.ifBlank {
                        if (text != null) "DELIVERED" else "FAILED"
                    }
                ),
                hopCount = envelope.hopCount,
                decryptFailed = text == null
            )
        }
        if (envelope.senderUid == myUid) {
            // Sender cannot re-decrypt: messages are encrypted with the recipient's public key, not ours.
            // Local cache (written in sendSecureMessage before the Firestore write) is the only plaintext source.
            // On a fresh install the cache is gone, so "[Encrypted message]" is expected for own sent messages.
            return CloudMessage(
                id = envelope.messageId,
                conversationId = conversationId,
                senderId = envelope.senderUid,
                text = "[Encrypted message]",
                createdAt = envelope.createdAt,
                isEncrypted = true,
                qrngUsed = envelope.qrngUsed,
                transport = envelope.transport,
                deliveryStatus = preferStatus(null, envelope.deliveryStatus.ifBlank { "SENT" }),
                hopCount = envelope.hopCount,
                decryptFailed = true
            )
        }
        return CloudMessage(
            id = envelope.messageId,
            conversationId = conversationId,
            senderId = envelope.senderUid,
            text = "[Encrypted message]",
            createdAt = envelope.createdAt,
            isEncrypted = true,
            qrngUsed = envelope.qrngUsed,
            transport = envelope.transport,
            deliveryStatus = preferStatus(null, envelope.deliveryStatus.ifBlank { "SENT" }),
            hopCount = envelope.hopCount,
            decryptFailed = true
        )
    }

    suspend fun sendSecureMessage(
        conversationId: String,
        recipientUid: String,
        recipientPublicKey: String,
        plaintext: String,
        senderUid: String,
        otherUsername: String = "",
        otherAvatarId: Int = 0,
        otherFingerprint: String = ""
    ): Result<EncryptedMessageEnvelope> {
        val online = NetworkConnectivity.isOnline(context)
        val meshOn = isMeshEnabled()
        val useBle = !online && meshOn
        val messageId = "msg_" + java.util.UUID.randomUUID().toString().replace("-", "")
        val createdAt = System.currentTimeMillis()
        val transport = if (useBle) "BLE" else "CLOUD"
        val initialStatus = when {
            online -> "SENDING"
            useBle -> "QUEUED_BLE"
            else -> "PENDING_CLOUD"
        }

        // Show the bubble immediately — before slow ML-KEM encrypt / network.
        dao.insertLocalMessageCache(
            LocalMessageCacheEntity(
                messageId = messageId,
                conversationId = conversationId,
                plaintext = plaintext,
                createdAt = createdAt,
                transport = transport,
                deliveryStatus = initialStatus,
                senderId = senderUid,
                isEncrypted = true,
                qrngUsed = false
            )
        )
        upsertConversationPreview(
            conversationId = conversationId,
            preview = plaintext,
            at = createdAt,
            otherUid = recipientUid,
            otherUsername = otherUsername,
            otherAvatarId = otherAvatarId,
            otherFingerprint = otherFingerprint
        )
        kotlinx.coroutines.yield()

        return runCatching {
            val (qrngBytes, fromQrng) = messengerRepository.qrngEngine.consumeEntropyForMessage(16)
            val envelope = withContext(Dispatchers.Default) {
                KyberEngine.encryptMessage(
                    plaintext = plaintext,
                    recipientPublicKeyHex = recipientPublicKey,
                    senderUid = senderUid,
                    recipientUid = recipientUid,
                    qrngBytes = qrngBytes,
                    messageId = messageId,
                    createdAt = createdAt,
                    transport = transport
                )
            }.copy(qrngUsed = fromQrng, deliveryStatus = "SENT")

            // Refresh cache metadata after encrypt (same id — UI already showing).
            dao.insertLocalMessageCache(
                LocalMessageCacheEntity(
                    messageId = messageId,
                    conversationId = conversationId,
                    plaintext = plaintext,
                    createdAt = createdAt,
                    transport = transport,
                    deliveryStatus = initialStatus,
                    senderId = senderUid,
                    isEncrypted = true,
                    qrngUsed = fromQrng
                )
            )

            when {
                online -> {
                    chatRepository.sendEncryptedEnvelope(conversationId, envelope.copy(transport = "CLOUD"))
                        .getOrThrow()
                    dao.updateLocalMessageStatus(messageId, "SENT")
                }
                useBle -> {
                    meshManager.enqueueOutgoing(conversationId, envelope.copy(transport = "BLE"), plaintext)
                    if (MeshRelayService.hasRequiredRuntimePermissions(context)) {
                        MeshRelayService.start(context)
                        meshManager.startMesh()
                    }
                }
                else -> {
                    enqueuePendingCloud(conversationId, envelope, plaintext)
                }
            }
            envelope
        }.onFailure {
            runCatching { dao.updateLocalMessageStatus(messageId, "FAILED") }
        }
    }

    /**
     * Group send: one ciphertext, CEK wrapped per member with ML-KEM. Online → Firestore.
     * Offline → queued for cloud sync (Bluetooth mesh is 1:1 only).
     */
    suspend fun sendGroupMessage(
        conversation: CloudConversation,
        memberPublicKeys: Map<String, String>,
        plaintext: String,
        senderUid: String
    ): Result<EncryptedMessageEnvelope> {
        val conversationId = conversation.id
        val online = NetworkConnectivity.isOnline(context)
        val messageId = "msg_" + java.util.UUID.randomUUID().toString().replace("-", "")
        val createdAt = System.currentTimeMillis()
        val initialStatus = if (online) "SENDING" else "PENDING_CLOUD"

        dao.insertLocalMessageCache(
            LocalMessageCacheEntity(
                messageId = messageId,
                conversationId = conversationId,
                plaintext = plaintext,
                createdAt = createdAt,
                transport = "CLOUD",
                deliveryStatus = initialStatus,
                senderId = senderUid,
                isEncrypted = true
            )
        )
        val existing = dao.getLocalConversation(conversationId)
        dao.insertOrUpdateLocalConversation(
            (existing ?: conversation.toLocalEntity()).copy(
                lastMessageText = com.example.crypto.AttachmentCrypto.preview(plaintext).take(120),
                lastMessageAt = createdAt
            )
        )
        kotlinx.coroutines.yield()

        return runCatching {
            val (qrngBytes, fromQrng) = messengerRepository.qrngEngine.consumeEntropyForMessage(16)
            val envelope = withContext(Dispatchers.Default) {
                KyberEngine.encryptGroupMessage(
                    plaintext = plaintext,
                    memberPublicKeys = memberPublicKeys,
                    senderUid = senderUid,
                    qrngBytes = qrngBytes,
                    messageId = messageId,
                    createdAt = createdAt
                )
            }.copy(qrngUsed = fromQrng)
            if (online) {
                chatRepository.sendEncryptedEnvelope(conversationId, envelope).getOrThrow()
                dao.updateLocalMessageStatus(messageId, "SENT")
            } else {
                enqueuePendingCloud(conversationId, envelope, plaintext)
            }
            envelope
        }.onFailure {
            runCatching { dao.updateLocalMessageStatus(messageId, "FAILED") }
        }
    }

    private suspend fun enqueuePendingCloud(
        conversationId: String,
        envelope: EncryptedMessageEnvelope,
        plaintext: String
    ) {
        dao.insertOutbox(
            MeshOutboxEntity(
                messageId = envelope.messageId,
                conversationId = conversationId,
                senderUid = envelope.senderUid,
                recipientUid = envelope.recipientUid,
                alg = envelope.alg,
                kemCiphertextHex = if (envelope.isGroup) {
                    org.json.JSONObject(envelope.wrappedKeys).toString()
                } else envelope.kemCiphertextHex,
                ivHex = envelope.ivHex,
                ciphertextHex = envelope.ciphertextHex,
                fingerprint = envelope.fingerprint,
                qrngSaltHex = envelope.qrngSaltHex,
                qrngUsed = envelope.qrngUsed,
                createdAt = envelope.createdAt,
                ttl = envelope.ttl,
                hopCount = envelope.hopCount,
                status = "PENDING_CLOUD",
                plaintextCache = plaintext,
                originatedLocally = true
            )
        )
        dao.insertSeen(MeshSeenEntity(envelope.messageId))
    }

    private suspend fun upsertConversationPreview(
        conversationId: String,
        preview: String,
        at: Long,
        otherUid: String = "",
        otherUsername: String = "",
        otherAvatarId: Int = 0,
        otherFingerprint: String = ""
    ) {
        val existing = dao.getLocalConversation(conversationId)
        dao.insertOrUpdateLocalConversation(
            LocalConversationEntity(
                id = conversationId,
                otherUid = otherUid.ifBlank { existing?.otherUid.orEmpty() },
                otherUsername = otherUsername.ifBlank { existing?.otherUsername.orEmpty() },
                otherAvatarId = if (otherAvatarId != 0) otherAvatarId else existing?.otherAvatarId ?: 0,
                lastMessageText = com.example.crypto.AttachmentCrypto.preview(preview).take(120),
                lastMessageAt = at,
                otherKyberFingerprint = otherFingerprint.ifBlank {
                    existing?.otherKyberFingerprint.orEmpty()
                }
            )
        )
    }

    suspend fun flushOutboxToFirebase() {
        val pending = meshManager.getLocalPendingForCloudSync()
        for (item in pending) {
            // Only originated rows — includes PENDING_CLOUD and BLE leftovers.
            val isGroup = item.alg == KyberEngine.GROUP_ALG
            val wrapped = if (isGroup) {
                runCatching {
                    val json = org.json.JSONObject(item.kemCiphertextHex)
                    json.keys().asSequence().associateWith { json.getString(it) }
                }.getOrDefault(emptyMap())
            } else emptyMap()
            val envelope = EncryptedMessageEnvelope(
                messageId = item.messageId,
                alg = item.alg,
                senderUid = item.senderUid,
                recipientUid = item.recipientUid,
                wrappedKeys = wrapped,
                kemCiphertextHex = if (isGroup) "" else item.kemCiphertextHex,
                ivHex = item.ivHex,
                ciphertextHex = item.ciphertextHex,
                fingerprint = item.fingerprint,
                createdAt = item.createdAt,
                qrngSaltHex = item.qrngSaltHex,
                qrngUsed = item.qrngUsed,
                ttl = item.ttl,
                hopCount = item.hopCount,
                transport = "CLOUD"
            )
            val result = chatRepository.sendEncryptedEnvelope(item.conversationId, envelope)
            if (result.isSuccess) {
                meshManager.markSyncedToCloud(item.messageId)
                runCatching { dao.updateLocalMessageStatus(item.messageId, "SENT") }
            }
        }
    }

    private fun CloudConversation.toLocalEntity() = LocalConversationEntity(
        id = id,
        otherUid = otherUid,
        otherUsername = otherUsername,
        otherAvatarId = otherAvatarId,
        lastMessageText = lastMessageText,
        lastMessageAt = lastMessageAt,
        otherKyberFingerprint = otherKyberFingerprint,
        isGroup = isGroup,
        groupName = groupName,
        membersJson = if (isGroup) encodeMembers(members.values) else "",
        adminUids = admins.joinToString(",")
    )

    private fun LocalConversationEntity.toCloudConversation() = CloudConversation(
        id = id,
        otherUid = otherUid,
        otherUsername = otherUsername,
        otherAvatarId = otherAvatarId,
        lastMessageText = lastMessageText,
        lastMessageAt = lastMessageAt,
        otherKyberFingerprint = otherKyberFingerprint,
        isGroup = isGroup,
        groupName = groupName,
        members = decodeMembers(membersJson).associateBy { it.uid },
        admins = adminUids.split(",").filter { it.isNotBlank() }
    )

    companion object {
        /** Device clock vs. Firestore server time tolerance for preview matching. */
        private const val PREVIEW_CLOCK_SKEW_MS = 2 * 60 * 1000L

        fun encodeMembers(members: Collection<GroupMember>): String {
            val arr = org.json.JSONArray()
            members.forEach { m ->
                arr.put(
                    org.json.JSONObject()
                        .put("uid", m.uid)
                        .put("username", m.username)
                        .put("avatarId", m.avatarId)
                )
            }
            return arr.toString()
        }

        fun decodeMembers(json: String): List<GroupMember> {
            if (json.isBlank()) return emptyList()
            return runCatching {
                val arr = org.json.JSONArray(json)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    GroupMember(o.getString("uid"), o.optString("username"), o.optInt("avatarId"))
                }
            }.getOrDefault(emptyList())
        }
    }
}
