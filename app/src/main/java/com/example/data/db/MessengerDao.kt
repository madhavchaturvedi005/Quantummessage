package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MessengerDao {

    // User Profile
    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    fun getUserProfileFlow(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    suspend fun getUserProfile(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateUserProfile(profile: UserProfileEntity)

    // Entropy Reserve
    @Query("SELECT * FROM entropy_reserve ORDER BY fetchedTimestamp DESC")
    fun getAllEntropyBlocksFlow(): Flow<List<EntropyReserveEntity>>

    @Query("SELECT * FROM entropy_reserve ORDER BY fetchedTimestamp ASC")
    suspend fun getEntropyBlocksOldestFirst(): List<EntropyReserveEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntropyBlock(block: EntropyReserveEntity)

    @Query("DELETE FROM entropy_reserve WHERE id = :id")
    suspend fun deleteEntropyBlock(id: String)

    // Peer keys (TOFU cache)
    @Query("SELECT * FROM peer_keys WHERE uid = :uid LIMIT 1")
    suspend fun getPeerKey(uid: String): PeerKeyEntity?

    @Query("SELECT * FROM peer_keys")
    fun getAllPeerKeysFlow(): Flow<List<PeerKeyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdatePeerKey(key: PeerKeyEntity)

    // Mesh outbox
    // BLE flush only — never broadcast PENDING_CLOUD (Firebase-only queue).
    @Query("SELECT * FROM mesh_outbox WHERE status IN ('QUEUED_BLE', 'HOPPING') ORDER BY createdAt ASC")
    suspend fun getPendingOutbox(): List<MeshOutboxEntity>

    // Cloud sync: BLE leftovers + Firebase-only offline queue.
    @Query("SELECT * FROM mesh_outbox WHERE status IN ('QUEUED_BLE', 'HOPPING', 'PENDING_CLOUD') AND originatedLocally = 1")
    suspend fun getLocalPendingOutbox(): List<MeshOutboxEntity>

    @Query("SELECT * FROM mesh_outbox WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun getOutboxForConversationFlow(conversationId: String): Flow<List<MeshOutboxEntity>>

    @Query("SELECT * FROM mesh_outbox WHERE messageId = :messageId LIMIT 1")
    suspend fun getOutboxById(messageId: String): MeshOutboxEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOutbox(item: MeshOutboxEntity)

    @Query("UPDATE mesh_outbox SET status = :status WHERE messageId = :messageId")
    suspend fun updateOutboxStatus(messageId: String, status: String)

    @Query("UPDATE mesh_outbox SET ttl = :ttl, hopCount = :hopCount, lastForwardAt = :now, status = :status WHERE messageId = :messageId")
    suspend fun updateOutboxHop(messageId: String, ttl: Int, hopCount: Int, now: Long, status: String)

    // Seen ids
    @Query("SELECT COUNT(*) FROM mesh_seen_ids WHERE messageId = :messageId")
    suspend fun countSeen(messageId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSeen(seen: MeshSeenEntity)

    // Local plaintext cache
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLocalMessageCache(cache: LocalMessageCacheEntity)

    @Query("SELECT * FROM local_message_cache WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    suspend fun getLocalMessageCache(conversationId: String): List<LocalMessageCacheEntity>

    @Query("SELECT * FROM local_message_cache WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun getLocalMessageCacheFlow(conversationId: String): Flow<List<LocalMessageCacheEntity>>

    @Query("SELECT * FROM local_message_cache WHERE messageId = :messageId LIMIT 1")
    suspend fun getLocalMessageById(messageId: String): LocalMessageCacheEntity?

    @Query("UPDATE local_message_cache SET deliveryStatus = :status WHERE messageId = :messageId")
    suspend fun updateLocalMessageStatus(messageId: String, status: String)

    // Local conversations (offline home/chat open)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateLocalConversation(conversation: LocalConversationEntity)

    @Query("SELECT * FROM local_conversations ORDER BY lastMessageAt DESC")
    fun getLocalConversationsFlow(): Flow<List<LocalConversationEntity>>

    @Query("SELECT * FROM local_conversations WHERE id = :id LIMIT 1")
    suspend fun getLocalConversation(id: String): LocalConversationEntity?

    @Query("DELETE FROM local_conversations WHERE id = :id")
    suspend fun deleteLocalConversation(id: String)

    /** Newest cached (decrypted) message in each conversation — used for chat-list previews. */
    @Query(
        "SELECT * FROM local_message_cache m WHERE m.createdAt = " +
            "(SELECT MAX(createdAt) FROM local_message_cache WHERE conversationId = m.conversationId)"
    )
    fun getLatestMessagePerConversationFlow(): Flow<List<LocalMessageCacheEntity>>
}
