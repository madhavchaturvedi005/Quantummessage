package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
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

    // Mesh Peers
    @Query("SELECT * FROM mesh_peers ORDER BY lastMessageTimestamp DESC, lastSeenTimestamp DESC")
    fun getAllPeersFlow(): Flow<List<MeshPeerEntity>>

    @Query("SELECT * FROM mesh_peers WHERE peerId = :peerId LIMIT 1")
    suspend fun getPeerById(peerId: String): MeshPeerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdatePeer(peer: MeshPeerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPeers(peers: List<MeshPeerEntity>)

    @Query("UPDATE mesh_peers SET unreadCount = 0 WHERE peerId = :peerId")
    suspend fun clearUnreadCount(peerId: String)

    // Messages
    @Query("SELECT * FROM messages WHERE conversationPeerId = :peerId ORDER BY timestamp ASC")
    fun getMessagesForPeerFlow(peerId: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("UPDATE messages SET status = :status WHERE id = :messageId")
    suspend fun updateMessageStatus(messageId: String, status: String)

    @Query("SELECT * FROM messages ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestMessage(): MessageEntity?

    // Entropy Reserve
    @Query("SELECT * FROM entropy_reserve ORDER BY fetchedTimestamp DESC")
    fun getAllEntropyBlocksFlow(): Flow<List<EntropyReserveEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntropyBlock(block: EntropyReserveEntity)

    @Query("DELETE FROM entropy_reserve WHERE id = :id")
    suspend fun deleteEntropyBlock(id: String)
}
