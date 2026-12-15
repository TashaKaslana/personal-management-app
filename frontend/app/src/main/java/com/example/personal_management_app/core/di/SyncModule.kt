package com.example.personal_management_app.core.di

import com.example.personal_management_app.core.network.AndroidConnectivityObserver
import com.example.personal_management_app.core.network.ConnectivityObserver
import com.example.personal_management_app.data.sync.BackendMaintenanceStatusChecker
import com.example.personal_management_app.data.sync.DomainSyncHandler
import com.example.personal_management_app.data.sync.FeedbackSyncHandler
import com.example.personal_management_app.data.sync.MaintenanceStatusChecker
import com.example.personal_management_app.data.sync.MediaSyncHandler
import com.example.personal_management_app.data.sync.NoteSyncHandler
import com.example.personal_management_app.data.sync.NotificationSyncHandler
import com.example.personal_management_app.data.sync.SettingSyncHandler
import com.example.personal_management_app.data.sync.SyncScheduler
import com.example.personal_management_app.data.sync.TagSyncHandler
import com.example.personal_management_app.data.sync.UserSyncHandler
import com.example.personal_management_app.data.sync.WorkManagerSyncScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SyncModule {

    @Binds
    @Singleton
    abstract fun bindConnectivityObserver(
        impl: AndroidConnectivityObserver
    ): ConnectivityObserver

    @Binds
    @Singleton
    abstract fun bindSyncScheduler(
        impl: WorkManagerSyncScheduler
    ): SyncScheduler

    @Binds
    @Singleton
    abstract fun bindMaintenanceStatusChecker(
        impl: BackendMaintenanceStatusChecker
    ): MaintenanceStatusChecker

    @Binds
    @IntoSet
    abstract fun bindTagSyncHandler(
        handler: TagSyncHandler
    ): DomainSyncHandler

    @Binds
    @IntoSet
    abstract fun bindNoteSyncHandler(
        handler: NoteSyncHandler
    ): DomainSyncHandler

    @Binds
    @IntoSet
    abstract fun bindMediaSyncHandler(
        handler: MediaSyncHandler
    ): DomainSyncHandler

    @Binds
    @IntoSet
    abstract fun bindSettingSyncHandler(
        handler: SettingSyncHandler
    ): DomainSyncHandler

    @Binds
    @IntoSet
    abstract fun bindUserSyncHandler(
        handler: UserSyncHandler
    ): DomainSyncHandler

    @Binds
    @IntoSet
    abstract fun bindFeedbackSyncHandler(
        handler: FeedbackSyncHandler
    ): DomainSyncHandler

    @Binds
    @IntoSet
    abstract fun bindNotificationSyncHandler(
        handler: NotificationSyncHandler
    ): DomainSyncHandler
}
