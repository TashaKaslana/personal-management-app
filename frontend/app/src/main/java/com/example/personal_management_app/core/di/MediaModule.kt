package com.example.personal_management_app.core.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object MediaModule {

    const val R2_OKHTTP_QUALIFIER = "r2OkHttp"

    /**
     * Plain OkHttpClient with NO Authorization header interceptor, used for direct
     * Cloudflare R2 presigned PUT/GET transfers and Coil 3 network image loads.
     */
    @Provides
    @Singleton
    @Named(R2_OKHTTP_QUALIFIER)
    fun provideR2OkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
}
