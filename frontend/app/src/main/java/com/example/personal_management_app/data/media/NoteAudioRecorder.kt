package com.example.personal_management_app.data.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.util.UUID

data class RecordedAudioResult(
    val file: File,
    val durationMs: Long
)

/**
 * Lightweight Android [MediaRecorder] wrapper that records AAC audio (`.m4a`, `audio/mp4`)
 * into app cache for staging into [com.example.personal_management_app.data.repositories.MediaRepository].
 */
class NoteAudioRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    val isRecording: Boolean
        get() = recorder != null

    fun start(): Boolean {
        if (recorder != null) return false
        val target = File(context.cacheDir, "rec_${UUID.randomUUID()}.m4a")
        val instance = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        return runCatching {
            instance.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64_000)
                setAudioSamplingRate(44_100)
                setOutputFile(target.absolutePath)
                prepare()
                start()
            }
            recorder = instance
            outputFile = target
            startedAtMs = System.currentTimeMillis()
            true
        }.onFailure {
            runCatching { instance.release() }
            target.delete()
        }.getOrDefault(false)
    }

    fun stop(): RecordedAudioResult? {
        val active = recorder ?: return null
        val file = outputFile
        val durationMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
        recorder = null
        outputFile = null
        startedAtMs = 0L

        return runCatching {
            active.stop()
            active.release()
            if (file != null && file.exists() && file.length() > 0L) {
                RecordedAudioResult(file = file, durationMs = durationMs)
            } else {
                file?.delete()
                null
            }
        }.onFailure {
            runCatching { active.release() }
            file?.delete()
        }.getOrNull()
    }

    fun cancel() {
        val active = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        startedAtMs = 0L
        if (active != null) {
            runCatching { active.stop() }
            runCatching { active.release() }
        }
        file?.delete()
    }
}
