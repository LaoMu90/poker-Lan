package com.example.poker.ui.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import com.example.poker.model.VoiceNote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.ArrayDeque

data class RecordedVoiceClip(
    val mimeType: String,
    val audioBase64: String,
    val durationMs: Int
)

/**
 * Handles push-to-talk audio recording (AAC/MP4, 16kHz, 24kbps mono) and sequential FIFO
 * playback of incoming [VoiceNote] clips with reactive [speakingPlayerId] tracking.
 */
class VoiceNoteAudioManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    // --- Recording state ---
    private var recorder: MediaRecorder? = null
    private var activeRecordFile: File? = null
    private var recordStartMs: Long = 0L

    // --- Playback queue state ---
    private val playbackQueue = ArrayDeque<VoiceNote>()
    private var mediaPlayer: MediaPlayer? = null
    private var activePlayFile: File? = null
    private var playbackWatchdog: Runnable? = null

    private val _speakingPlayerId = MutableStateFlow<String?>(null)
    val speakingPlayerId: StateFlow<String?> = _speakingPlayerId.asStateFlow()

    private val _speakingPlayerName = MutableStateFlow<String?>(null)
    val speakingPlayerName: StateFlow<String?> = _speakingPlayerName.asStateFlow()

    fun startRecording(): Boolean {
        synchronized(lock) {
            releaseRecorderLocked(deleteFile = true)
            val file = File(appContext.cacheDir, "voice_rec_${System.currentTimeMillis()}.m4a")
            return try {
                val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(appContext)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                mr.setAudioSource(MediaRecorder.AudioSource.MIC)
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mr.setAudioChannels(1)
                mr.setAudioSamplingRate(16_000)
                mr.setAudioEncodingBitRate(24_000)
                mr.setMaxDuration(MAX_DURATION_MS)
                mr.setOutputFile(file.absolutePath)
                mr.prepare()
                mr.start()

                recorder = mr
                activeRecordFile = file
                recordStartMs = System.currentTimeMillis()
                true
            } catch (e: Exception) {
                Log.w(TAG, "Failed to start voice recording", e)
                releaseRecorderLocked(deleteFile = true)
                file.delete()
                false
            }
        }
    }

    /**
     * Stops the current recording and returns the encoded clip, or null if shorter than
     * [MIN_DURATION_MS] or if recording failed.
     */
    fun stopRecording(): RecordedVoiceClip? {
        synchronized(lock) {
            val mr = recorder ?: return null
            val file = activeRecordFile
            val elapsedMs = (System.currentTimeMillis() - recordStartMs).coerceAtLeast(0L)
            recorder = null
            activeRecordFile = null
            recordStartMs = 0L

            var stoppedCleanly = false
            try {
                mr.stop()
                stoppedCleanly = true
            } catch (e: Exception) {
                Log.w(TAG, "MediaRecorder stop failed (likely too short)", e)
            } finally {
                runCatching { mr.reset() }
                runCatching { mr.release() }
            }

            if (file == null || !file.exists()) return null

            return try {
                if (!stoppedCleanly || elapsedMs < MIN_DURATION_MS) {
                    null
                } else {
                    val bytes = file.readBytes()
                    if (bytes.size < 64) {
                        null
                    } else {
                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        if (b64.length > MAX_BASE64_LENGTH) {
                            Log.w(TAG, "Voice clip exceeded max size: ${b64.length}")
                            null
                        } else {
                            RecordedVoiceClip(
                                mimeType = "audio/mp4",
                                audioBase64 = b64,
                                durationMs = elapsedMs.toInt().coerceIn(250, MAX_DURATION_MS + 1000)
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to encode recorded voice clip", e)
                null
            } finally {
                runCatching { file.delete() }
            }
        }
    }

    fun cancelRecording() {
        synchronized(lock) {
            releaseRecorderLocked(deleteFile = true)
        }
    }

    fun enqueuePlayback(note: VoiceNote) {
        if (note.audioBase64.isBlank()) return
        synchronized(lock) {
            // Keep queue bounded so stale clips don't pile up
            while (playbackQueue.size >= 8) {
                playbackQueue.pollFirst()
            }
            playbackQueue.addLast(note)
            if (mediaPlayer == null) {
                playNextLocked()
            }
        }
    }

    fun stopAllPlayback() {
        synchronized(lock) {
            playbackQueue.clear()
            stopCurrentPlayerLocked()
            _speakingPlayerId.value = null
            _speakingPlayerName.value = null
        }
    }

    fun release() {
        synchronized(lock) {
            releaseRecorderLocked(deleteFile = true)
            playbackQueue.clear()
            stopCurrentPlayerLocked()
            _speakingPlayerId.value = null
            _speakingPlayerName.value = null
        }
    }

    private fun playNextLocked() {
        stopCurrentPlayerLocked()
        val next = playbackQueue.pollFirst()
        if (next == null) {
            _speakingPlayerId.value = null
            _speakingPlayerName.value = null
            return
        }

        val ext = when {
            next.mimeType.contains("webm", ignoreCase = true) -> "webm"
            next.mimeType.contains("ogg", ignoreCase = true) -> "ogg"
            next.mimeType.contains("3gpp", ignoreCase = true) -> "3gp"
            next.mimeType.contains("aac", ignoreCase = true) -> "aac"
            else -> "m4a"
        }

        val tempFile = File(appContext.cacheDir, "voice_play_${System.currentTimeMillis()}_${next.id.take(8)}.$ext")
        try {
            val decoded = Base64.decode(next.audioBase64, Base64.DEFAULT)
            tempFile.writeBytes(decoded)

            val player = MediaPlayer()
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            player.setDataSource(tempFile.absolutePath)
            player.setOnCompletionListener {
                synchronized(lock) {
                    if (mediaPlayer === player) {
                        playNextLocked()
                    }
                }
            }
            player.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                synchronized(lock) {
                    if (mediaPlayer === player) {
                        playNextLocked()
                    }
                }
                true
            }
            player.prepare()
            player.start()

            mediaPlayer = player
            activePlayFile = tempFile
            _speakingPlayerId.value = next.senderId
            _speakingPlayerName.value = next.senderName

            val timeoutMs = (next.durationMs.toLong() + 4_500L).coerceIn(5_000L, 24_000L)
            val watchdog = Runnable {
                synchronized(lock) {
                    if (mediaPlayer === player) {
                        Log.w(TAG, "Voice playback watchdog triggered for ${next.id}")
                        playNextLocked()
                    }
                }
            }
            playbackWatchdog = watchdog
            mainHandler.postDelayed(watchdog, timeoutMs)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to play voice note ${next.id} (${next.mimeType})", e)
            runCatching { tempFile.delete() }
            playNextLocked()
        }
    }

    private fun stopCurrentPlayerLocked() {
        playbackWatchdog?.let { mainHandler.removeCallbacks(it) }
        playbackWatchdog = null
        mediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
            }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
        activePlayFile?.let { f -> runCatching { f.delete() } }
        activePlayFile = null
    }

    private fun releaseRecorderLocked(deleteFile: Boolean) {
        recorder?.let { mr ->
            runCatching { mr.stop() }
            runCatching { mr.reset() }
            runCatching { mr.release() }
        }
        recorder = null
        if (deleteFile) {
            activeRecordFile?.let { f -> runCatching { f.delete() } }
        }
        activeRecordFile = null
        recordStartMs = 0L
    }

    companion object {
        private const val TAG = "VoiceNoteAudioManager"
        const val MIN_DURATION_MS = 350L
        const val MAX_DURATION_MS = 15_000
        const val MAX_BASE64_LENGTH = 310_000
    }
}
