package com.example.personal_management_app.core.di

import com.example.personal_management_app.core.network.AndroidConnectivityObserver
import com.example.personal_management_app.core.network.ConnectivityObserver
import com.example.personal_management_app.data.sync.DomainSyncHandler
import com.example.personal_management_app.data.sync.NoteSyncHandler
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
    @IntoSet
    abstract fun bindNoteSyncHandler(
        handler: NoteSyncHandler
    ): DomainSyncHandler
}
