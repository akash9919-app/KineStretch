package com.kinestretch.editor.data.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.kinestretch.editor.domain.model.AudioClip
import com.kinestretch.editor.domain.model.TimelineProject
import com.kinestretch.editor.domain.model.VideoClip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(UnstableApi::class)
class ExoPlayerSyncController(
    context: Context,
    private val coroutineScope: CoroutineScope,
    private val onPlayheadTick: (Long) -> Unit,
    private val onEndReached: () -> Unit
) {
    val videoPlayer: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        playWhenReady = false
    }

    private val audioTrackPlayer: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        playWhenReady = false
    }

    private var activeVideoClipId: String? = null
    private var activeVideoUri: Uri? = null
    private var activeAudioUri: Uri? = null
    private var playbackJob: Job? = null
    private var currentProject: TimelineProject = TimelineProject()
    private var isMonitorMuted: Boolean = false

    fun sync(
        project: TimelineProject,
        playheadMs: Long,
        isPlaying: Boolean,
        muteMonitor: Boolean = false
    ) {
        currentProject = project
        isMonitorMuted = muteMonitor
        val videoClip = project.videoClips.firstOrNull { playheadMs in it.timelineStartMs..it.timelineEndMs }
            ?: project.videoClips.minByOrNull { abs(it.timelineStartMs - playheadMs) }
        val audioClip = project.audioClips.firstOrNull { !it.isMuted && playheadMs in it.timelineStartMs..it.timelineEndMs }

        syncVideo(videoClip, playheadMs, isPlaying, muteMonitor)
        syncAudio(audioClip, playheadMs, isPlaying, muteMonitor)

        if (isPlaying) startClock() else stopClock()
    }

    private fun syncVideo(
        clip: VideoClip?,
        playheadMs: Long,
        isPlaying: Boolean,
        muteMonitor: Boolean
    ) {
        if (clip == null) {
            videoPlayer.pause()
            return
        }
        activeVideoClipId = clip.id
        if (activeVideoUri != clip.uri) {
            activeVideoUri = clip.uri
            videoPlayer.setMediaItem(MediaItem.fromUri(clip.uri))
            videoPlayer.prepare()
        }

        videoPlayer.volume = if (muteMonitor) 0f else clip.effectiveVolume.coerceIn(0f, 1f)
        videoPlayer.playbackParameters = PlaybackParameters(clip.speed)
        videoPlayer.setSeekParameters(if (isPlaying) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)

        val targetSrcMs = clip.timelineToSourceMs(playheadMs)
        if (!isPlaying || abs(videoPlayer.currentPosition - targetSrcMs) > 80L) {
            videoPlayer.seekTo(targetSrcMs)
        }

        if (isPlaying && !videoPlayer.isPlaying) videoPlayer.play()
        else if (!isPlaying && videoPlayer.isPlaying) videoPlayer.pause()
    }

    private fun syncAudio(
        clip: AudioClip?,
        playheadMs: Long,
        isPlaying: Boolean,
        muteMonitor: Boolean
    ) {
        if (clip == null || !isPlaying || muteMonitor) {
            audioTrackPlayer.pause()
            return
        }
        if (activeAudioUri != clip.uri) {
            activeAudioUri = clip.uri
            audioTrackPlayer.setMediaItem(MediaItem.fromUri(clip.uri))
            audioTrackPlayer.prepare()
        }

        audioTrackPlayer.volume = clip.effectiveVolume.coerceIn(0f, 1f)
        audioTrackPlayer.playbackParameters = PlaybackParameters(clip.speed)

        val elapsedMs = (playheadMs - clip.timelineStartMs).coerceAtLeast(0L)
        val targetSrcMs = (clip.sourceStartMs + (elapsedMs * clip.speed).toLong())
            .coerceIn(clip.sourceStartMs, clip.sourceEndMs)

        if (abs(audioTrackPlayer.currentPosition - targetSrcMs) > 90L) {
            audioTrackPlayer.seekTo(targetSrcMs)
        }
        if (!audioTrackPlayer.isPlaying) audioTrackPlayer.play()
    }

    private fun startClock() {
        if (playbackJob?.isActive == true) return
        playbackJob = coroutineScope.launch {
            while (isActive) {
                delay(16L)
                val clips = currentProject.videoClips.sortedBy { it.timelineStartMs }
                val playingClip = clips.firstOrNull { it.id == activeVideoClipId } ?: continue
                if (!videoPlayer.isPlaying) continue

                val srcPos = videoPlayer.currentPosition.coerceIn(playingClip.sourceStartMs, playingClip.sourceEndMs)
                if (srcPos >= playingClip.sourceEndMs - 20L) {
                    val next = clips.firstOrNull { it.timelineStartMs >= playingClip.timelineEndMs }
                    if (next != null) {
                        syncVideo(next, next.timelineStartMs, isPlaying = true, muteMonitor = isMonitorMuted)
                        onPlayheadTick(next.timelineStartMs)
                    } else {
                        videoPlayer.pause()
                        audioTrackPlayer.pause()
                        onEndReached()
                        break
                    }
                } else {
                    val mappedTimelineMs = playingClip.timelineStartMs +
                        ((srcPos - playingClip.sourceStartMs) / playingClip.speed).toLong()
                    onPlayheadTick(mappedTimelineMs)
                }
            }
        }
    }

    private fun stopClock() {
        playbackJob?.cancel()
        playbackJob = null
    }

    fun release() {
        stopClock()
        videoPlayer.release()
        audioTrackPlayer.release()
    }
}
