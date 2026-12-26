package com.kinestretch.editor.domain.model

import android.net.Uri
import androidx.compose.runtime.Immutable
import java.util.UUID
import kotlin.math.roundToLong

object TimelineConstants {
    const val MIN_SPEED = 0.2f
    const val MAX_SPEED = 10.0f
    const val MIN_CLIP_DURATION_MS = 100L
    const val DEFAULT_PAUSE_THRESHOLD_DB = -32f
    const val MIN_PAUSE_THRESHOLD_DB = -45f
    const val MAX_PAUSE_THRESHOLD_DB = -18f
    const val DEFAULT_MIN_PAUSE_DURATION_MS = 120L
    const val MIN_WAVE_BOOST = 1.0f
    const val MAX_WAVE_BOOST = 4.0f
}

@Immutable
enum class AspectRatio(
    val label: String,
    val ratio: Float,
    val exportWidth: Int,
    val exportHeight: Int
) {
    RATIO_16_9("16:9", 16f / 9f, 1920, 1080),
    RATIO_9_16("9:16", 9f / 16f, 1080, 1920),
    RATIO_1_1("1:1", 1f, 1080, 1080)
}

@Immutable
enum class AudioTrackType {
    VOICEOVER,
    MUSIC,
    SFX
}

@Immutable
enum class MarkerSource {
    USER,
    AUTO_PAUSE
}

@Immutable
data class VideoClip(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val displayName: String,
    val mediaDurationMs: Long,
    val sourceStartMs: Long = 0L,
    val sourceEndMs: Long = mediaDurationMs,
    val timelineStartMs: Long = 0L,
    val speed: Float = 1.0f,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false
) {
    val originalDurationMs: Long
        get() = (sourceEndMs - sourceStartMs).coerceAtLeast(1L)

    val timelineDurationMs: Long
        get() = (originalDurationMs / speed.coerceIn(TimelineConstants.MIN_SPEED, TimelineConstants.MAX_SPEED))
            .roundToLong()
            .coerceAtLeast(1L)

    val timelineEndMs: Long
        get() = timelineStartMs + timelineDurationMs

    val effectiveVolume: Float
        get() = if (isMuted) 0f else volume.coerceIn(0f, 2f)

    fun timelineToSourceMs(timelineMs: Long): Long {
        val elapsedTimelineMs = (timelineMs - timelineStartMs).coerceIn(0L, timelineDurationMs)
        val sourceOffsetMs = (elapsedTimelineMs * speed).roundToLong()
        return (sourceStartMs + sourceOffsetMs).coerceIn(sourceStartMs, sourceEndMs)
    }
}

@Immutable
data class AudioClip(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val displayName: String,
    val trackType: AudioTrackType = AudioTrackType.VOICEOVER,
    val mediaDurationMs: Long,
    val sourceStartMs: Long = 0L,
    val sourceEndMs: Long = mediaDurationMs,
    val timelineStartMs: Long = 0L,
    val speed: Float = 1.0f,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false
) {
    val originalDurationMs: Long
        get() = (sourceEndMs - sourceStartMs).coerceAtLeast(1L)

    val timelineDurationMs: Long
        get() = (originalDurationMs / speed.coerceIn(TimelineConstants.MIN_SPEED, TimelineConstants.MAX_SPEED))
            .roundToLong()
            .coerceAtLeast(1L)

    val timelineEndMs: Long
        get() = timelineStartMs + timelineDurationMs

    val effectiveVolume: Float
        get() = if (isMuted) 0f else volume.coerceIn(0f, 2f)
}

@Immutable
data class TextOverlay(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val timelineStartMs: Long,
    val durationMs: Long = 3_000L,
    val normalizedX: Float = 0.5f,
    val normalizedY: Float = 0.82f,
    val fontSizeSp: Float = 26f,
    val textColorArgb: Long = 0xFFFFFFFF,
    val backgroundColorArgb: Long = 0x99000000
) {
    val timelineEndMs: Long
        get() = timelineStartMs + durationMs.coerceAtLeast(TimelineConstants.MIN_CLIP_DURATION_MS)
}

@Immutable
data class Marker(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long,
    val label: String = "",
    val source: MarkerSource = MarkerSource.USER
)

@Immutable
data class PauseSegment(
    val startMs: Long,
    val endMs: Long,
    val averageDb: Float
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
    val midpointMs: Long get() = startMs + (durationMs / 2L)
}

@Immutable
data class WaveformData(
    val mediaUri: Uri,
    val bucketDurationMs: Int,
    val peaks: FloatArray,
    val rms: FloatArray,
    val durationMs: Long
) {
    val bucketCount: Int get() = minOf(peaks.size, rms.size)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WaveformData) return false
        return mediaUri == other.mediaUri &&
            bucketDurationMs == other.bucketDurationMs &&
            durationMs == other.durationMs &&
            peaks.contentEquals(other.peaks) &&
            rms.contentEquals(other.rms)
    }

    override fun hashCode(): Int {
        var result = mediaUri.hashCode()
        result = 31 * result + bucketDurationMs
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + peaks.contentHashCode()
        result = 31 * result + rms.contentHashCode()
        return result
    }
}

@Immutable
data class WaveformSettings(
    val silenceThresholdDb: Float = TimelineConstants.DEFAULT_PAUSE_THRESHOLD_DB,
    val minPauseDurationMs: Long = TimelineConstants.DEFAULT_MIN_PAUSE_DURATION_MS,
    val waveBoost: Float = 1.5f
)

@Immutable
data class TimelineProject(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Untitled Project",
    val aspectRatio: AspectRatio = AspectRatio.RATIO_16_9,
    val videoClips: List<VideoClip> = emptyList(),
    val audioClips: List<AudioClip> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
    val markers: List<Marker> = emptyList(),
    val autoFitToMarkerEnabled: Boolean = true,
    val waveformSettings: WaveformSettings = WaveformSettings()
) {
    val totalDurationMs: Long
        get() {
            val maxVideo = videoClips.maxOfOrNull { it.timelineEndMs } ?: 0L
            val maxAudio = audioClips.maxOfOrNull { it.timelineEndMs } ?: 0L
            val maxText = textOverlays.maxOfOrNull { it.timelineEndMs } ?: 0L
            val maxMarker = markers.maxOfOrNull { it.timestampMs } ?: 0L
            return maxOf(maxVideo, maxAudio, maxText, maxMarker)
        }
}

@Immutable
sealed interface EditorSelection {
    data object None : EditorSelection
    data class Video(val clipId: String) : EditorSelection
    data class Audio(val clipId: String) : EditorSelection
    data class Text(val overlayId: String) : EditorSelection
}

@Immutable
sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val progress: Float) : ExportState
    data class Success(val outputUri: Uri) : ExportState
    data class Error(val message: String) : ExportState
}
