package com.example.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.cloud.GroupMember
import com.example.data.db.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DatabaseMigrationTest {

    @Test
    fun `v5 database migrates to v6 without losing keys or messages`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "migration_test.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }

        // Build a v5 database exactly as the shipped app created it.
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `user_profile` (`id` INTEGER NOT NULL, `username` TEXT NOT NULL, `displayName` TEXT NOT NULL, `avatarId` INTEGER NOT NULL, `kyberPublicKey` TEXT NOT NULL, `kyberPrivateKey` TEXT NOT NULL, `qrngEntropyBalance` INTEGER NOT NULL, `isSetupComplete` INTEGER NOT NULL, `createdTimestamp` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `local_conversations` (`id` TEXT NOT NULL, `otherUid` TEXT NOT NULL, `otherUsername` TEXT NOT NULL, `otherAvatarId` INTEGER NOT NULL, `lastMessageText` TEXT NOT NULL, `lastMessageAt` INTEGER NOT NULL, `otherKyberFingerprint` TEXT NOT NULL, PRIMARY KEY(`id`))")
            V5_OTHER_TABLES.forEach(db::execSQL)
            db.execSQL("INSERT INTO user_profile VALUES (1, 'alice', 'alice', 2, 'PUBHEX', 'PRIVHEX', 64, 1, 0)")
            db.execSQL("INSERT INTO local_conversations VALUES ('a_b', 'b', 'bob', 1, 'hello', 1000, 'FP')")
            db.execSQL("INSERT INTO local_message_cache VALUES ('m1', 'a_b', 'hello', 1000, 'CLOUD', 'SEEN', 'b', 1, 0, 0)")
            db.version = 5
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        val dao = room.messengerDao()

        val profile = dao.getUserProfile()
        assertNotNull("Profile (private key) must survive migration", profile)
        assertEquals("PRIVHEX", profile!!.kyberPrivateKey)

        val convo = dao.getLocalConversation("a_b")!!
        assertEquals("bob", convo.otherUsername)
        assertFalse(convo.isGroup)
        assertEquals("", convo.membersJson)
        assertEquals("hello", dao.getLocalMessageCache("a_b").single().plaintext)

        // New group columns are usable.
        dao.insertOrUpdateLocalConversation(
            convo.copy(
                id = "grp_1",
                isGroup = true,
                groupName = "Team",
                membersJson = HybridMessagingController.encodeMembers(
                    listOf(GroupMember("a", "alice", 2), GroupMember("b", "bob", 1))
                ),
                adminUids = "a"
            )
        )
        val group = dao.getLocalConversation("grp_1")!!
        assertTrue(group.isGroup)
        val members = HybridMessagingController.decodeMembers(group.membersJson)
        assertEquals(listOf("alice", "bob"), members.map { it.username })
        room.close()
    }

    @Test
    fun `member json codec tolerates garbage`() {
        assertTrue(HybridMessagingController.decodeMembers("").isEmpty())
        assertTrue(HybridMessagingController.decodeMembers("{not json").isEmpty())
    }

    companion object {
        // Remaining v5 tables, copied from the generated AppDatabase_Impl for version 5.
        val V5_OTHER_TABLES = listOf(
            "CREATE TABLE IF NOT EXISTS `entropy_reserve` (`id` TEXT NOT NULL, `hexBits` TEXT NOT NULL, `source` TEXT NOT NULL, `fetchedTimestamp` INTEGER NOT NULL, `byteLength` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `peer_keys` (`uid` TEXT NOT NULL, `username` TEXT NOT NULL, `kyberPublicKey` TEXT NOT NULL, `kyberFingerprint` TEXT NOT NULL, `kemAlg` TEXT NOT NULL, `firstSeenAt` INTEGER NOT NULL, `lastVerifiedAt` INTEGER NOT NULL, `keyChangedWarning` INTEGER NOT NULL, PRIMARY KEY(`uid`))",
            "CREATE TABLE IF NOT EXISTS `mesh_outbox` (`messageId` TEXT NOT NULL, `conversationId` TEXT NOT NULL, `senderUid` TEXT NOT NULL, `recipientUid` TEXT NOT NULL, `alg` TEXT NOT NULL, `kemCiphertextHex` TEXT NOT NULL, `ivHex` TEXT NOT NULL, `ciphertextHex` TEXT NOT NULL, `fingerprint` TEXT NOT NULL, `qrngSaltHex` TEXT, `qrngUsed` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `ttl` INTEGER NOT NULL, `hopCount` INTEGER NOT NULL, `status` TEXT NOT NULL, `plaintextCache` TEXT NOT NULL, `lastForwardAt` INTEGER NOT NULL, `originatedLocally` INTEGER NOT NULL, PRIMARY KEY(`messageId`))",
            "CREATE TABLE IF NOT EXISTS `mesh_seen_ids` (`messageId` TEXT NOT NULL, `seenAt` INTEGER NOT NULL, PRIMARY KEY(`messageId`))",
            "CREATE TABLE IF NOT EXISTS `local_message_cache` (`messageId` TEXT NOT NULL, `conversationId` TEXT NOT NULL, `plaintext` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `transport` TEXT NOT NULL, `deliveryStatus` TEXT NOT NULL, `senderId` TEXT NOT NULL, `isEncrypted` INTEGER NOT NULL, `qrngUsed` INTEGER NOT NULL, `hopCount` INTEGER NOT NULL, PRIMARY KEY(`messageId`))"
        )
    }
}
