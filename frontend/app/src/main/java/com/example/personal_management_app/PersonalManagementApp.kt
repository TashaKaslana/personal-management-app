package com.example.personal_management_app

import android.app.Application
import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.example.personal_management_app.core.di.MediaModule
import com.example.personal_management_app.core.notifications.FcmTokenSyncManager
import com.example.personal_management_app.core.notifications.NotificationChannels
import com.example.personal_management_app.data.media.MediaUriFetcher
import com.example.personal_management_app.data.repositories.MediaRepository
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Named

@HiltAndroidApp
class PersonalManagementApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var mediaRepository: MediaRepository

    @Inject
    @Named(MediaModule.R2_OKHTTP_QUALIFIER)
    lateinit var r2OkHttpClient: OkHttpClient

    @Inject
    lateinit var fcmTokenSyncManager: FcmTokenSyncManager

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.ensureCreated(this)
        fcmTokenSyncManager.start()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(MediaUriFetcher.Factory(mediaRepository))
                add(OkHttpNetworkFetcherFactory(callFactory = { r2OkHttpClient }))
            }
            .build()
    }
}
