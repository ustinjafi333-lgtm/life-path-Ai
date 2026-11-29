package com.example.utils

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File

private const val TAG = "AudioRecorderHelper"

/**
 * Lightweight microphone recorder outputting AAC M4A bytes ("audio/mp4")
 * suitable for inline transcription with Gemini via Firebase AI Logic.
 */
class AudioRecorderHelper(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    fun startRecording(): Result<Unit> {
        return try {
            stopAndCleanup()
            val file = File(context.cacheDir, "lifepath_voice_${System.currentTimeMillis()}.m4a")
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(64_000)
            mr.setAudioSamplingRate(16_000)
            mr.setOutputFile(file.absolutePath)
            mr.prepare()
            mr.start()

            recorder = mr
            outputFile = file
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start audio recording", e)
            stopAndCleanup()
            Result.failure(e)
        }
    }

    fun stopAndReadBytes(): Result<ByteArray> {
        val file = outputFile
        return try {
            recorder?.apply {
                stop()
                release()
            }
            recorder = null
            if (file == null || !file.exists() || file.length() == 0L) {
                Result.failure(IllegalStateException("No audio was recorded. Please speak for at least one second."))
            } else {
                val bytes = file.readBytes()
                file.delete()
                outputFile = null
                if (bytes.size > 18 * 1024 * 1024) {
                    Result.failure(IllegalStateException("Recording exceeds the 18 MB inline audio limit."))
                } else {
                    Result.success(bytes)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop audio recording", e)
            stopAndCleanup()
            Result.failure(e)
        }
    }

    fun stopAndCleanup() {
        try {
            recorder?.release()
        } catch (_: Exception) {
        }
        recorder = null
        try {
            outputFile?.delete()
        } catch (_: Exception) {
        }
        outputFile = null
    }
}
