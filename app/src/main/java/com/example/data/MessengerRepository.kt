package com.example.data

import com.example.crypto.KyberEngine
import com.example.crypto.QrngEngine
import com.example.crypto.QrngSecurityState
import com.example.data.db.AppDatabase
import com.example.data.db.MeshPeerEntity
import com.example.data.db.MessageEntity
import com.example.data.db.UserProfileEntity
import com.example.mesh.MeshNetworkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class MessengerRepository(
    private val database: AppDatabase,
    private val scope: CoroutineScope
) {
    private val dao = database.messengerDao()
    val qrngEngine = QrngEngine(dao)
    val meshManager = MeshNetworkManager(dao, scope)

    val userProfileFlow: Flow<UserProfileEntity?> = dao.getUserProfileFlow()
    val allPeersFlow: Flow<List<MeshPeerEntity>> = dao.getAllPeersFlow()

    fun getMessagesForPeerFlow(peerId: String): Flow<List<MessageEntity>> {
        return dao.getMessagesForPeerFlow(peerId)
    }

    suspend fun initializeApp() = withContext(Dispatchers.IO) {
        val profile = dao.getUserProfile()
        if (profile == null) {
            val keyPair = KyberEngine.generateKyberKeyPair()
            val newProfile = UserProfileEntity(
                id = 1,
                displayName = "",
                avatarId = 0,
                kyberPublicKey = keyPair.publicKeyHex,
                kyberPrivateKey = keyPair.privateKeyHex,
                qrngEntropyBalance = 64, // Initial starting reserve (64 bytes = 4 messages worth)
                isSetupComplete = false
            )
            dao.insertOrUpdateUserProfile(newProfile)
        }
        meshManager.seedDefaultMeshPeersIfEmpty()
    }

    suspend fun completeProfileSetup(displayName: String, avatarId: Int) = withContext(Dispatchers.IO) {
        val current = dao.getUserProfile()
        if (current != null) {
            dao.insertOrUpdateUserProfile(
                current.copy(
                    displayName = displayName.ifBlank { "Anon-Node" },
                    avatarId = avatarId,
                    isSetupComplete = true
                )
            )
        }
    }

    suspend fun sendMessage(peerId: String, content: String) = withContext(Dispatchers.IO) {
        val peer = dao.getPeerById(peerId) ?: return@withContext
        val profile = dao.getUserProfile() ?: return@withContext

        // Consume entropy
        val (entropyHex, isQrng) = qrngEngine.consumeEntropyForMessage(16)

        meshManager.dispatchMeshMessage(
            peer = peer,
            content = content,
            qrngEntropyHex = if (isQrng) entropyHex else null,
            senderName = profile.displayName.ifBlank { "Me" }
        )
    }

    suspend fun fetchQrngEntropyOnline(): Boolean {
        return qrngEngine.fetchQrngEntropyOnline()
    }

    suspend fun discoverNewMeshNode(name: String) = withContext(Dispatchers.IO) {
        meshManager.discoverMeshNode(name)
    }

    suspend fun clearUnreadCount(peerId: String) = withContext(Dispatchers.IO) {
        dao.clearUnreadCount(peerId)
    }

    fun evaluateSecurityState(balance: Int): QrngSecurityState {
        return qrngEngine.evaluateSecurityState(balance)
    }
}
