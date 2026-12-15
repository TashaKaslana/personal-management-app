package com.example.personal_management_app.data.media

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.personal_management_app.core.di.MediaModule
import com.example.personal_management_app.data.repositories.MediaRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

data class AudioPlaybackState(
    val activeUri: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: String? = null
)

/**
 * Streaming audio player powered by Media3 [ExoPlayer].
 * Uses [DefaultDataSource.Factory] backed by [OkHttpDataSource.Factory] (plain R2 OkHttpClient)
 * so cached local audio plays immediately and remote R2 `media://<id>` audio streams directly
 * over HTTP Range requests without downloading the full file first.
 */
@Singleton
class NoteAudioPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaRepository: MediaRepository,
    @Named(MediaModule.R2_OKHTTP_QUALIFIER) private val r2OkHttpClient: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private var player: ExoPlayer? = null
    private var progressJob: Job? = null
    private var loadJob: Job? = null

    fun togglePlay(uri: String) {
        val current = _state.value
        if (current.activeUri == uri && player != null) {
            val exo = player!!
            if (exo.isPlaying) {
                exo.pause()
            } else {
                if (exo.playbackState == Player.STATE_ENDED) {
                    exo.seekTo(0L)
                }
                exo.play()
            }
            return
        }

        loadJob?.cancel()
        _state.value = AudioPlaybackState(
            activeUri = uri,
            isPlaying = false,
            isBuffering = true,
            positionMs = 0L,
            durationMs = 0L,
            error = null
        )

        loadJob = scope.launch {
            val resolvedUri = withContext(Dispatchers.IO) {
                mediaRepository.resolvePlaybackUri(uri)
            }
            if (resolvedUri == null) {
                _state.value = AudioPlaybackState(
                    activeUri = uri,
                    error = "Không thể tải luồng âm thanh"
                )
                return@launch
            }

            val exo = ensurePlayer()
            exo.stop()
            exo.clearMediaItems()
            exo.setMediaItem(MediaItem.fromUri(resolvedUri))
            exo.prepare()
            exo.playWhenReady = true
        }
    }

    fun seekTo(uri: String, positionMs: Long) {
        if (_state.value.activeUri != uri) return
        val exo = player ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        exo.seekTo(clamped)
        _state.value = _state.value.copy(positionMs = clamped)
    }

    fun stop() {
        loadJob?.cancel()
        progressJob?.cancel()
        player?.stop()
        player?.clearMediaItems()
        _state.value = AudioPlaybackState()
    }

    @OptIn(UnstableApi::class)
    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val httpFactory = OkHttpDataSource.Factory(r2OkHttpClient)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val exo = ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val activeUri = _state.value.activeUri ?: return
                val duration = exo.duration.takeIf { it > 0L } ?: _state.value.durationMs
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        _state.value = _state.value.copy(isBuffering = true, durationMs = duration)
                    }
                    Player.STATE_READY -> {
                        _state.value = _state.value.copy(
                            isBuffering = false,
                            isPlaying = exo.isPlaying,
                            durationMs = duration,
                            positionMs = exo.currentPosition.coerceAtLeast(0L)
                        )
                    }
                    Player.STATE_ENDED -> {
                        stopProgressTicker()
                        _state.value = AudioPlaybackState(
                            activeUri = activeUri,
                            isPlaying = false,
                            isBuffering = false,
                            positionMs = duration,
                            durationMs = duration
                        )
                    }
                    Player.STATE_IDLE -> {
                        stopProgressTicker()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (_state.value.activeUri == null) return
                _state.value = _state.value.copy(
                    isPlaying = isPlaying,
                    isBuffering = if (isPlaying) false else _state.value.isBuffering
                )
                if (isPlaying) {
                    startProgressTicker()
                } else {
                    stopProgressTicker()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                stopProgressTicker()
                _state.value = _state.value.copy(
                    isPlaying = false,
                    isBuffering = false,
                    error = error.message ?: "Lỗi phát âm thanh"
                )
            }
        })

        player = exo
        return exo
    }

    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val exo = player ?: break
                val duration = exo.duration.takeIf { it > 0L } ?: _state.value.durationMs
                _state.value = _state.value.copy(
                    positionMs = exo.currentPosition.coerceAtLeast(0L),
                    durationMs = duration
                )
                delay(250L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }
}
