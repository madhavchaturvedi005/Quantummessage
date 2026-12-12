package com.example.data

import com.example.crypto.KyberEngine
import com.example.crypto.QrngEngine
import com.example.crypto.QrngSecurityState
import com.example.data.cloud.UserDirectoryRepository
import com.example.data.db.AppDatabase
import com.example.data.db.PeerKeyEntity
import com.example.data.db.UserProfileEntity
import com.example.mesh.MeshNetworkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class MessengerRepository(
    private val database: AppDatabase,
    private val scope: CoroutineScope,
    private val userDirectory: UserDirectoryRepository = UserDirectoryRepository(),
    meshManagerOverride: MeshNetworkManager? = null
) {
    private val dao = database.messengerDao()
    val qrngEngine = QrngEngine(dao)
    val meshManager: MeshNetworkManager =
        meshManagerOverride ?: MeshNetworkManager(dao, scope)

    val userProfileFlow: Flow<UserProfileEntity?> = dao.getUserProfileFlow()

    suspend fun initializeApp() = withContext(Dispatchers.IO) {
        val profile = dao.getUserProfile()
        if (profile == null) {
            val keyPair = KyberEngine.generateKyberKeyPair()
            dao.insertOrUpdateUserProfile(
                UserProfileEntity(
                    id = 1,
                    username = "",
                    displayName = "",
                    avatarId = 0,
                    kyberPublicKey = keyPair.publicKeyHex,
                    kyberPrivateKey = keyPair.privateKeyHex,
                    qrngEntropyBalance = 0,
                    isSetupComplete = false
                )
            )
        } else if (!KyberEngine.isRealMlKemPublicKey(profile.kyberPublicKey)) {
            val keyPair = KyberEngine.generateKyberKeyPair()
            dao.insertOrUpdateUserProfile(
                profile.copy(
                    kyberPublicKey = keyPair.publicKeyHex,
                    kyberPrivateKey = keyPair.privateKeyHex
                )
            )
        }
    }

    suspend fun ensureMlKemKeys(): UserProfileEntity? = withContext(Dispatchers.IO) {
        val profile = dao.getUserProfile() ?: return@withContext null
        if (KyberEngine.isRealMlKemPublicKey(profile.kyberPublicKey)) return@withContext profile
        val keyPair = KyberEngine.generateKyberKeyPair()
        val updated = profile.copy(
            kyberPublicKey = keyPair.publicKeyHex,
            kyberPrivateKey = keyPair.privateKeyHex
        )
        dao.insertOrUpdateUserProfile(updated)
        updated
    }

    suspend fun publishLocalPublicKey(): Result<Unit> = withContext(Dispatchers.IO) {
        val profile = ensureMlKemKeys() ?: return@withContext Result.failure(IllegalStateException("No profile"))
        userDirectory.publishPublicKey(
            kyberPublicKey = profile.kyberPublicKey,
            kyberFingerprint = KyberEngine.computeFingerprint(profile.kyberPublicKey),
            kemAlg = "ML-KEM-512"
        )
    }

    suspend fun completeProfileSetup(
        username: String,
        displayName: String,
        avatarId: Int
    ) = withContext(Dispatchers.IO) {
        val current = ensureMlKemKeys() ?: return@withContext
        dao.insertOrUpdateUserProfile(
            current.copy(
                username = username,
                displayName = displayName.ifBlank { username },
                avatarId = avatarId,
                isSetupComplete = true
            )
        )
        runCatching {
            userDirectory.publishPublicKey(
                kyberPublicKey = current.kyberPublicKey,
                kyberFingerprint = KyberEngine.computeFingerprint(current.kyberPublicKey)
            )
        }
    }

    suspend fun cachePeerKey(
        uid: String,
        username: String,
        publicKey: String,
        fingerprint: String,
        kemAlg: String = "ML-KEM-512"
    ): PeerKeyEntity = withContext(Dispatchers.IO) {
        val existing = dao.getPeerKey(uid)
        val changed = existing != null &&
            existing.kyberPublicKey.isNotBlank() &&
            existing.kyberPublicKey != publicKey
        val entity = PeerKeyEntity(
            uid = uid,
            username = username,
            kyberPublicKey = publicKey,
            kyberFingerprint = fingerprint.ifBlank { KyberEngine.computeFingerprint(publicKey) },
            kemAlg = kemAlg,
            firstSeenAt = existing?.firstSeenAt ?: System.currentTimeMillis(),
            lastVerifiedAt = System.currentTimeMillis(),
            keyChangedWarning = changed || (existing?.keyChangedWarning == true && existing.kyberPublicKey != publicKey)
        )
        dao.insertOrUpdatePeerKey(entity)
        entity
    }

    suspend fun getCachedPeerKey(uid: String): PeerKeyEntity? = withContext(Dispatchers.IO) {
        dao.getPeerKey(uid)
    }

    suspend fun clearPeerKeyWarning(uid: String) = withContext(Dispatchers.IO) {
        val existing = dao.getPeerKey(uid) ?: return@withContext
        dao.insertOrUpdatePeerKey(existing.copy(keyChangedWarning = false))
    }

    suspend fun fetchQrngEntropyOnline(): Boolean {
        return qrngEngine.fetchQrngEntropyOnline()
    }

    fun evaluateSecurityState(balance: Int): QrngSecurityState {
        return qrngEngine.evaluateSecurityState(balance)
    }
}
