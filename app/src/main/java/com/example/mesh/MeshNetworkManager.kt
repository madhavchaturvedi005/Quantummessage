package com.example.mesh

import com.example.crypto.EncryptedPayload
import com.example.crypto.KyberEngine
import com.example.data.db.MeshPeerEntity
import com.example.data.db.MessageEntity
import com.example.data.db.MessengerDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class MeshNodeStatus(
    val nodeName: String,
    val isScanning: Boolean,
    val totalActiveNodes: Int,
    val storeAndForwardQueueSize: Int
)

class MeshNetworkManager(
    private val dao: MessengerDao,
    private val scope: CoroutineScope
) {
    private val _meshEvents = MutableSharedFlow<String>()
    val meshEvents: SharedFlow<String> = _meshEvents

    /**
     * Seeds default mesh network peers if database is empty.
     */
    suspend fun seedDefaultMeshPeersIfEmpty() {
        val existingPeers = dao.getPeerById("peer_kaelen")
        if (existingPeers == null) {
            val defaultPeers = listOf(
                MeshPeerEntity(
                    peerId = "peer_kaelen",
                    displayName = "Kaelen Voss",
                    avatarId = 1,
                    kyberPublicKey = KyberEngine.generateKyberKeyPair().publicKeyHex,
                    distanceMeters = 4,
                    hopCount = 1, // Direct
                    lastSeenTimestamp = System.currentTimeMillis() - 120_000,
                    isDirect = true,
                    relayedViaNodes = "",
                    statusText = "Direct BLE Connection • Active",
                    unreadCount = 1,
                    lastMessageText = "Verified Kyber key handshake over mesh.",
                    lastMessageTimestamp = System.currentTimeMillis() - 120_000
                ),
                MeshPeerEntity(
                    peerId = "peer_elena",
                    displayName = "Elena Rostova",
                    avatarId = 2,
                    kyberPublicKey = KyberEngine.generateKyberKeyPair().publicKeyHex,
                    distanceMeters = 18,
                    hopCount = 2, // 2 Hops
                    lastSeenTimestamp = System.currentTimeMillis() - 450_000,
                    isDirect = false,
                    relayedViaNodes = "Kaelen Voss",
                    statusText = "Relayed via 1 phone (Kaelen)",
                    unreadCount = 0,
                    lastMessageText = "Received your relayed packet in Sector 4.",
                    lastMessageTimestamp = System.currentTimeMillis() - 450_000
                ),
                MeshPeerEntity(
                    peerId = "peer_maya",
                    displayName = "Maya Thorne",
                    avatarId = 3,
                    kyberPublicKey = KyberEngine.generateKyberKeyPair().publicKeyHex,
                    distanceMeters = 32,
                    hopCount = 3, // 3 Hops
                    lastSeenTimestamp = System.currentTimeMillis() - 900_000,
                    isDirect = false,
                    relayedViaNodes = "Elena Rostova, Kaelen Voss",
                    statusText = "Relayed via 2 phones (Elena, Kaelen)",
                    unreadCount = 0,
                    lastMessageText = "Grid power is out, keeping mesh active.",
                    lastMessageTimestamp = System.currentTimeMillis() - 900_000
                )
            )
            dao.insertPeers(defaultPeers)

            // Seed sample initial messages for conversation threads
            val sampleMessages = listOf(
                MessageEntity(
                    id = "msg_k1",
                    conversationPeerId = "peer_kaelen",
                    senderId = "peer_kaelen",
                    senderName = "Kaelen Voss",
                    recipientId = "self",
                    recipientName = "Me",
                    content = "Hey! Bluetooth mesh handshake complete. Are you on the local network?",
                    timestamp = System.currentTimeMillis() - 300_000,
                    status = "READ",
                    hopCount = 1,
                    isRelayed = false,
                    kyberKeyFingerprint = KyberEngine.computeFingerprint(defaultPeers[0].kyberPublicKey),
                    qrngEntropyUsed = true,
                    isFromSelf = false
                ),
                MessageEntity(
                    id = "msg_k2",
                    conversationPeerId = "peer_kaelen",
                    senderId = "self",
                    senderName = "Me",
                    recipientId = "peer_kaelen",
                    recipientName = "Kaelen Voss",
                    content = "Verified Kyber key handshake over mesh.",
                    timestamp = System.currentTimeMillis() - 120_000,
                    status = "DELIVERED",
                    hopCount = 1,
                    isRelayed = false,
                    kyberKeyFingerprint = KyberEngine.computeFingerprint(defaultPeers[0].kyberPublicKey),
                    qrngEntropyUsed = true,
                    isFromSelf = true
                ),
                MessageEntity(
                    id = "msg_e1",
                    conversationPeerId = "peer_elena",
                    senderId = "peer_elena",
                    senderName = "Elena Rostova",
                    recipientId = "self",
                    recipientName = "Me",
                    content = "Received your relayed packet in Sector 4.",
                    timestamp = System.currentTimeMillis() - 450_000,
                    status = "READ",
                    hopCount = 2,
                    isRelayed = true,
                    relayedVia = "Kaelen Voss",
                    kyberKeyFingerprint = KyberEngine.computeFingerprint(defaultPeers[1].kyberPublicKey),
                    qrngEntropyUsed = true,
                    isFromSelf = false
                ),
                MessageEntity(
                    id = "msg_m1",
                    conversationPeerId = "peer_maya",
                    senderId = "peer_maya",
                    senderName = "Maya Thorne",
                    recipientId = "self",
                    recipientName = "Me",
                    content = "Grid power is out, keeping mesh active.",
                    timestamp = System.currentTimeMillis() - 900_000,
                    status = "READ",
                    hopCount = 3,
                    isRelayed = true,
                    relayedVia = "Elena Rostova, Kaelen Voss",
                    kyberKeyFingerprint = KyberEngine.computeFingerprint(defaultPeers[2].kyberPublicKey),
                    qrngEntropyUsed = true,
                    isFromSelf = false
                )
            )
            sampleMessages.forEach { dao.insertMessage(it) }
        }
    }

    /**
     * Relays or dispatches a message through the store-and-forward BLE mesh buffer.
     */
    suspend fun dispatchMeshMessage(
        peer: MeshPeerEntity,
        content: String,
        qrngEntropyHex: String?,
        senderName: String
    ): MessageEntity {
        val encryptedPayload = KyberEngine.encryptMessage(
            plaintext = content,
            recipientKyberPubKey = peer.kyberPublicKey,
            qrngEntropyHex = qrngEntropyHex
        )

        val msgId = "msg_" + UUID.randomUUID().toString().take(8)
        val now = System.currentTimeMillis()

        val message = MessageEntity(
            id = msgId,
            conversationPeerId = peer.peerId,
            senderId = "self",
            senderName = senderName,
            recipientId = peer.peerId,
            recipientName = peer.displayName,
            content = content,
            timestamp = now,
            status = "SENDING",
            hopCount = peer.hopCount,
            isRelayed = !peer.isDirect,
            relayedVia = peer.relayedViaNodes,
            encryptedPayloadHex = encryptedPayload.ciphertextHex,
            kyberKeyFingerprint = encryptedPayload.fingerprint,
            qrngEntropyUsed = !qrngEntropyHex.isNullOrBlank(),
            isFromSelf = true
        )

        dao.insertMessage(message)

        // Update Peer's last message info
        dao.insertOrUpdatePeer(
            peer.copy(
                lastMessageText = content,
                lastMessageTimestamp = now
            )
        )

        // Simulate multi-hop mesh delivery sequence asynchronously
        scope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(1200L)
            dao.updateMessageStatus(msgId, "DELIVERED")

            // Simulate peer reading after 3 seconds
            kotlinx.coroutines.delay(2500L)
            dao.updateMessageStatus(msgId, "READ")
        }

        return message
    }

    /**
     * Discovers a new node or refreshes existing mesh topology.
     */
    suspend fun discoverMeshNode(name: String): MeshPeerEntity {
        val newPeerId = "peer_" + UUID.randomUUID().toString().take(6)
        val keyPair = KyberEngine.generateKyberKeyPair()
        val randomHops = (1..3).random()
        val isDirect = randomHops == 1

        val newPeer = MeshPeerEntity(
            peerId = newPeerId,
            displayName = name,
            avatarId = (0..5).random(),
            kyberPublicKey = keyPair.publicKeyHex,
            distanceMeters = (3..45).random(),
            hopCount = randomHops,
            lastSeenTimestamp = System.currentTimeMillis(),
            isDirect = isDirect,
            relayedViaNodes = if (isDirect) "" else "Relay Node #${(10..99).random()}",
            statusText = if (isDirect) "Direct BLE Connection" else "Relayed via ${randomHops - 1} node(s)",
            unreadCount = 0,
            lastMessageText = "Connected to mesh",
            lastMessageTimestamp = System.currentTimeMillis()
        )

        dao.insertOrUpdatePeer(newPeer)
        return newPeer
    }
}
