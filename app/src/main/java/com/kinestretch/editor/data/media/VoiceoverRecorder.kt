package com.kinestretch.editor.data.media

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class VoiceoverRecordingState(
    val isRecording: Boolean = false,
    val elapsedMs: Long = 0L,
    val normalizedLevel: Float = 0f,
    val startTimelineMs: Long = 0L
)

data class RecordedVoiceover(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val startTimelineMs: Long
)

class VoiceoverRecorder(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(VoiceoverRecordingState())
    val state: StateFlow<VoiceoverRecordingState> = _state.asStateFlow()

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var recordStartedWallMs: Long = 0L
    private var startTimelineMs: Long = 0L
    private var meterJob: Job? = null

    fun startRecording(atTimelineMs: Long): Boolean {
        if (_state.value.isRecording) return false

        val dir = File(context.filesDir, "voiceovers").apply { mkdirs() }
        val file = File(dir, "voiceover_${System.currentTimeMillis()}.m4a")

        val mr = createMediaRecorder()
        return try {
            mr.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44_100)
                setAudioEncodingBitRate(128_000)
                setAudioChannels(1)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mr
            outputFile = file
            startTimelineMs = atTimelineMs
            recordStartedWallMs = System.currentTimeMillis()
            _state.value = VoiceoverRecordingState(
                isRecording = true,
                elapsedMs = 0L,
                normalizedLevel = 0f,
                startTimelineMs = atTimelineMs
            )
            startMeterLoop()
            true
        } catch (_: Throwable) {
            runCatching { mr.release() }
            file.delete()
            false
        }
    }

    fun stopRecording(): RecordedVoiceover? {
        if (!_state.value.isRecording) return null
        meterJob?.cancel()
        meterJob = null

        val file = outputFile
        val elapsedMs = (System.currentTimeMillis() - recordStartedWallMs).coerceAtLeast(100L)
        val anchorMs = startTimelineMs

        val stoppedCleanly = runCatching { recorder?.stop() }.isSuccess

        runCatching { recorder?.release() }
        recorder = null
        outputFile = null
        _state.value = VoiceoverRecordingState()

        if (!stoppedCleanly || file == null || !file.exists() || file.length() == 0L) {
            file?.delete()
            return null
        }

        return RecordedVoiceover(
            uri = Uri.fromFile(file),
            displayName = file.nameWithoutExtension,
            durationMs = elapsedMs,
            startTimelineMs = anchorMs
        )
    }

    fun cancelRecording() {
        meterJob?.cancel()
        meterJob = null
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        outputFile?.delete()
        outputFile = null
        _state.value = VoiceoverRecordingState()
    }

    fun release() {
        cancelRecording()
    }

    private fun startMeterLoop() {
        meterJob?.cancel()
        meterJob = scope.launch {
            while (isActive) {
                val amp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                val normalized = (amp / 32767f).coerceIn(0f, 1f)
                val elapsed = (System.currentTimeMillis() - recordStartedWallMs).coerceAtLeast(0L)
                _state.value = _state.value.copy(
                    elapsedMs = elapsed,
                    normalizedLevel = normalized
                )
                delay(50L)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }
}
