package com.example.mesh

import android.content.Context
import com.example.crypto.EncryptedMessageEnvelope
import com.example.crypto.KyberEngine
import com.example.data.cloud.ConversationIds
import com.example.data.db.LocalMessageCacheEntity
import com.example.data.db.MeshOutboxEntity
import com.example.data.db.MeshSeenEntity
import com.example.data.db.MessengerDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MeshNetworkManager(
    private val dao: MessengerDao,
    private val scope: CoroutineScope
) {
    private var transport: BleMeshTransport? = null
    private var appContext: Context? = null
    private var myUidProvider: () -> String? = { null }
    private var myPrivateKeyProvider: () -> String? = { null }
    private var myFingerprintProvider: () -> String? = { null }

    private val _deliveredLocally = MutableSharedFlow<Pair<EncryptedMessageEnvelope, String>>(extraBufferCapacity = 32)
    /** Envelope + decrypted plaintext for messages addressed to this device. */
    val deliveredLocally: SharedFlow<Pair<EncryptedMessageEnvelope, String>> = _deliveredLocally

    private val _statusEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val statusEvents: SharedFlow<String> = _statusEvents

    val nearbyPeers: StateFlow<Map<String, BleMeshTransport.NearbyPeer>>?
        get() = transport?.nearbyPeers

    fun bind(
        context: Context,
        myUid: () -> String?,
        myPrivateKey: () -> String?,
        myFingerprint: () -> String?
    ) {
        appContext = context.applicationContext
        myUidProvider = myUid
        myPrivateKeyProvider = myPrivateKey
        myFingerprintProvider = myFingerprint
        if (transport == null) {
            transport = BleMeshTransport(
                context = context.applicationContext,
                scope = scope,
                localUid = myUidProvider,
                localFingerprint = myFingerprintProvider
            )
            scope.launch {
                transport?.incomingPackets?.collectLatest { packet ->
                    handleIncomingPacket(packet)
                }
            }
        }
    }

    fun startMesh() {
        transport?.start()
        scope.launch { flushOutboxToNeighbors() }
    }

    fun stopMesh() {
        transport?.stop()
    }

    suspend fun enqueueOutgoing(
        conversationId: String,
        envelope: EncryptedMessageEnvelope,
        plaintext: String
    ) {
        val item = MeshOutboxEntity(
            messageId = envelope.messageId,
            conversationId = conversationId,
            senderUid = envelope.senderUid,
            recipientUid = envelope.recipientUid,
            alg = envelope.alg,
            kemCiphertextHex = envelope.kemCiphertextHex,
            ivHex = envelope.ivHex,
            ciphertextHex = envelope.ciphertextHex,
            fingerprint = envelope.fingerprint,
            qrngSaltHex = envelope.qrngSaltHex,
            qrngUsed = envelope.qrngUsed,
            createdAt = envelope.createdAt,
            ttl = envelope.ttl,
            hopCount = envelope.hopCount,
            status = "QUEUED_BLE",
            plaintextCache = plaintext,
            originatedLocally = true
        )
        dao.insertOutbox(item)
        dao.insertSeen(MeshSeenEntity(envelope.messageId))
            dao.insertLocalMessageCache(
                LocalMessageCacheEntity(
                    messageId = envelope.messageId,
                    conversationId = conversationId,
                    plaintext = plaintext,
                    createdAt = envelope.createdAt,
                    transport = "BLE",
                    deliveryStatus = "QUEUED_BLE",
                    senderId = envelope.senderUid,
                    isEncrypted = true,
                    qrngUsed = envelope.qrngUsed,
                    hopCount = envelope.hopCount
                )
            )
        val packet = MeshPacket.fromEnvelope(envelope.copy(transport = "BLE"), conversationId)
        transport?.broadcastPacket(packet)
        dao.updateOutboxStatus(envelope.messageId, "HOPPING")
        dao.updateLocalMessageStatus(envelope.messageId, "HOPPING")
        _statusEvents.emit("Queued encrypted packet for BLE hop")
    }

    suspend fun flushOutboxToNeighbors() {
        val pending = dao.getPendingOutbox()
        for (item in pending) {
            if (item.ttl <= 0) continue
            val packet = MeshPacket(
                messageId = item.messageId,
                senderUid = item.senderUid,
                recipientUid = item.recipientUid,
                ttl = item.ttl,
                hopCount = item.hopCount,
                createdAt = item.createdAt,
                alg = item.alg,
                kemCiphertextHex = item.kemCiphertextHex,
                ivHex = item.ivHex,
                ciphertextHex = item.ciphertextHex,
                fingerprint = item.fingerprint,
                qrngSaltHex = item.qrngSaltHex,
                qrngUsed = item.qrngUsed,
                conversationId = item.conversationId
            )
            transport?.broadcastPacket(packet)
            dao.updateOutboxHop(
                messageId = item.messageId,
                ttl = item.ttl,
                hopCount = item.hopCount,
                now = System.currentTimeMillis(),
                status = "HOPPING"
            )
        }
    }

    suspend fun getLocalPendingForCloudSync(): List<MeshOutboxEntity> {
        return dao.getLocalPendingOutbox()
    }

    suspend fun markSyncedToCloud(messageId: String) {
        dao.updateOutboxStatus(messageId, "SYNCED_CLOUD")
        dao.updateLocalMessageStatus(messageId, "SENT")
    }

    private suspend fun handleIncomingPacket(packet: MeshPacket) {
        if (dao.countSeen(packet.messageId) > 0) return
        dao.insertSeen(MeshSeenEntity(packet.messageId))

        val me = myUidProvider() ?: return
        if (packet.recipientUid == me) {
            val priv = myPrivateKeyProvider() ?: return
            val envelope = packet.toEnvelope("BLE")
            val plaintext = runCatching {
                KyberEngine.decryptMessage(envelope, priv)
            }.getOrElse {
                _statusEvents.emit("Received BLE packet but decrypt failed")
                return
            }
            val conversationId = packet.conversationId.ifBlank {
                ConversationIds.forUsers(packet.senderUid, me)
            }
            dao.insertLocalMessageCache(
                LocalMessageCacheEntity(
                    messageId = packet.messageId,
                    conversationId = conversationId,
                    plaintext = plaintext,
                    createdAt = packet.createdAt,
                    transport = "BLE",
                    deliveryStatus = "DELIVERED_BLE",
                    senderId = packet.senderUid,
                    isEncrypted = true,
                    qrngUsed = packet.qrngUsed,
                    hopCount = packet.hopCount
                )
            )
            _deliveredLocally.emit(envelope to plaintext)
            _statusEvents.emit("Message delivered via Bluetooth")
            // STOP — do not forward when we are the recipient
            return
        }

        if (packet.ttl <= 1) return

        val relayed = packet.copy(
            ttl = packet.ttl - 1,
            hopCount = packet.hopCount + 1
        )
        val conversationId = relayed.conversationId.ifBlank {
            ConversationIds.forUsers(relayed.senderUid, relayed.recipientUid)
        }
        dao.insertOutbox(
            MeshOutboxEntity(
                messageId = relayed.messageId,
                conversationId = conversationId,
                senderUid = relayed.senderUid,
                recipientUid = relayed.recipientUid,
                alg = relayed.alg,
                kemCiphertextHex = relayed.kemCiphertextHex,
                ivHex = relayed.ivHex,
                ciphertextHex = relayed.ciphertextHex,
                fingerprint = relayed.fingerprint,
                qrngSaltHex = relayed.qrngSaltHex,
                qrngUsed = relayed.qrngUsed,
                createdAt = relayed.createdAt,
                ttl = relayed.ttl,
                hopCount = relayed.hopCount,
                status = "HOPPING",
                plaintextCache = "",
                originatedLocally = false
            )
        )
        // Forward to neighbors except the sender identity when known
        transport?.broadcastPacket(relayed, excludeUid = packet.senderUid)
        _statusEvents.emit("Relaying encrypted hop ${relayed.hopCount} (ttl=${relayed.ttl})")
    }
}
