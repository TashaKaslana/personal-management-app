package com.example.personal_management_app.core.di

import com.example.personal_management_app.core.service.EncryptedSessionStorage
import com.example.personal_management_app.core.service.SessionStorage
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {

    @Binds
    @Singleton
    abstract fun bindSessionStorage(impl: EncryptedSessionStorage): SessionStorage
}
