package com.example.personal_management_app.core.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.personal_management_app.data.local.AppDatabase
import com.example.personal_management_app.data.local.dao.FeedbackDao
import com.example.personal_management_app.data.local.dao.LocalMediaDao
import com.example.personal_management_app.data.local.dao.NoteDao
import com.example.personal_management_app.data.local.dao.NotificationDao
import com.example.personal_management_app.data.local.dao.PanelUserMetaDao
import com.example.personal_management_app.data.local.dao.TagDao
import com.example.personal_management_app.data.local.dao.UserDao
import com.example.personal_management_app.data.local.sync.SyncQueueDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notes ADD COLUMN crdtState BLOB")
        }
    }

    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE users ADD COLUMN hasPassword INTEGER NOT NULL DEFAULT 1")
        }
    }

    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS local_media (
                    mediaId TEXT NOT NULL PRIMARY KEY,
                    userId TEXT NOT NULL,
                    noteId TEXT,
                    scope TEXT NOT NULL,
                    mimeType TEXT NOT NULL,
                    sizeBytes INTEGER NOT NULL,
                    localPath TEXT NOT NULL,
                    uploadState TEXT NOT NULL,
                    createdAt INTEGER NOT NULL,
                    updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_local_media_userId ON local_media (userId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_local_media_noteId ON local_media (noteId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_local_media_uploadState ON local_media (uploadState)")
        }
    }

    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS notifications (
                    id TEXT NOT NULL PRIMARY KEY,
                    userId TEXT NOT NULL,
                    actorId TEXT,
                    type TEXT NOT NULL,
                    category TEXT NOT NULL,
                    title TEXT NOT NULL,
                    body TEXT NOT NULL,
                    referenceType TEXT,
                    referenceId TEXT,
                    payloadJson TEXT NOT NULL DEFAULT '{}',
                    actionStatus TEXT,
                    isRead INTEGER NOT NULL DEFAULT 0,
                    readAt INTEGER,
                    createdAt INTEGER NOT NULL,
                    syncState TEXT NOT NULL DEFAULT 'SYNCED'
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_notifications_userId_createdAt ON notifications (userId, createdAt)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_notifications_userId_isRead ON notifications (userId, isRead)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_notifications_referenceType_referenceId ON notifications (referenceType, referenceId)")
        }
    }

    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS panel_user_meta (
                    userId TEXT NOT NULL,
                    noteId TEXT NOT NULL,
                    panelId TEXT NOT NULL,
                    tags TEXT NOT NULL,
                    reminder TEXT,
                    updatedAt INTEGER NOT NULL,
                    PRIMARY KEY(userId, noteId, panelId)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_panel_user_meta_userId_noteId ON panel_user_meta (userId, noteId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_panel_user_meta_userId ON panel_user_meta (userId)")
        }
    }

    @Provides
    @Singleton
    fun provideAppDatabase(
        @ApplicationContext context: Context
    ): AppDatabase {
        val database = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "personal_management_app.db"
        )
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .allowMainThreadQueries()
            .addMigrations(MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .fallbackToDestructiveMigration()
            .addCallback(object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    super.onCreate(db)
                    val now = System.currentTimeMillis()
                    // Seed initial default test user
                    db.execSQL("""
                        INSERT OR IGNORE INTO users (id, email, password, name, username, avatar, hasPassword, role, createdAt, updatedAt, deletedAt, syncState)
                        VALUES ('user_01', 'abc@gmail.com', 'password123', 'Nguyễn Minh Đức', 'BiOwO', NULL, 1, 'Student / Developer', $now, $now, NULL, 'SYNCED')
                    """)
                    // Seed initial default tags for user_01
                    db.execSQL("""
                        INSERT OR IGNORE INTO tags (id, userId, name, color, syncState) VALUES ('tag-work', 'user_01', 'Công việc', '0xFF64B5F6', 'SYNCED')
                    """)
                    db.execSQL("""
                        INSERT OR IGNORE INTO tags (id, userId, name, color, syncState) VALUES ('tag-travel', 'user_01', 'Du lịch', '0xFF4DB6AC', 'SYNCED')
                    """)
                }
            })
            .build()

        // Pre-warm database to trigger onCreate and open the DB file immediately
        database.openHelper.writableDatabase

        return database
    }

    @Provides
    fun provideNoteDao(database: AppDatabase): NoteDao = database.noteDao()

    @Provides
    fun provideTagDao(database: AppDatabase): TagDao = database.tagDao()

    @Provides
    fun provideUserDao(database: AppDatabase): UserDao = database.userDao()

    @Provides
    fun provideFeedbackDao(database: AppDatabase): FeedbackDao = database.feedbackDao()

    @Provides
    fun provideSyncQueueDao(database: AppDatabase): SyncQueueDao = database.syncQueueDao()

    @Provides
    fun provideLocalMediaDao(database: AppDatabase): LocalMediaDao = database.localMediaDao()

    @Provides
    fun provideNotificationDao(database: AppDatabase): NotificationDao = database.notificationDao()

    @Provides
    fun providePanelUserMetaDao(database: AppDatabase): PanelUserMetaDao = database.panelUserMetaDao()
}
