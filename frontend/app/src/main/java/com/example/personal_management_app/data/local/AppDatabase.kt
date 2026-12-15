package com.example.personal_management_app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.example.personal_management_app.data.local.converters.RoomConverters
import com.example.personal_management_app.data.local.dao.FeedbackDao
import com.example.personal_management_app.data.local.dao.LocalMediaDao
import com.example.personal_management_app.data.local.dao.NoteDao
import com.example.personal_management_app.data.local.dao.NotificationDao
import com.example.personal_management_app.data.local.dao.PanelUserMetaDao
import com.example.personal_management_app.data.local.dao.TagDao
import com.example.personal_management_app.data.local.dao.UserDao
import com.example.personal_management_app.data.local.entities.LocalMediaEntity
import com.example.personal_management_app.data.local.entities.UserEntity
import com.example.personal_management_app.data.local.sync.SyncQueueDao
import com.example.personal_management_app.data.local.sync.SyncQueueEntity
import com.example.personal_management_app.data.entities.FeedbackEntity
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.entities.NotificationEntity
import com.example.personal_management_app.data.entities.PanelUserMetaEntity
import com.example.personal_management_app.data.entities.TagEntity

@Database(
    entities = [
        NoteEntity::class,
        TagEntity::class,
        UserEntity::class,
        FeedbackEntity::class,
        SyncQueueEntity::class,
        LocalMediaEntity::class,
        NotificationEntity::class,
        PanelUserMetaEntity::class
    ],
    version = 11,
    exportSchema = false
)
@TypeConverters(RoomConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun tagDao(): TagDao
    abstract fun userDao(): UserDao
    abstract fun feedbackDao(): FeedbackDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun localMediaDao(): LocalMediaDao
    abstract fun notificationDao(): NotificationDao
    abstract fun panelUserMetaDao(): PanelUserMetaDao
}
