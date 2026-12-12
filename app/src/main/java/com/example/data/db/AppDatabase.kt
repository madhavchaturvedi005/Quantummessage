package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        UserProfileEntity::class,
        EntropyReserveEntity::class,
        PeerKeyEntity::class,
        MeshOutboxEntity::class,
        MeshSeenEntity::class,
        LocalMessageCacheEntity::class,
        LocalConversationEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messengerDao(): MessengerDao

    companion object {
        /** v6 adds group-chat columns. Keeps keys and message cache intact. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `local_conversations` ADD COLUMN `isGroup` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `local_conversations` ADD COLUMN `groupName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `local_conversations` ADD COLUMN `membersJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `local_conversations` ADD COLUMN `adminUids` TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "quantum_mesh_db"
                // WARNING: destructive migration wipes all local state (private keys, message cache,
                // entropy reserve, peer TOFU). Bump version only with an explicit Migration object
                // to avoid data loss. Private keys are not recoverable after a wipe.
                )
                    .addMigrations(MIGRATION_5_6)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
