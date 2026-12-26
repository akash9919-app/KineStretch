package com.kinestretch.editor.domain.engine

import com.kinestretch.editor.domain.model.AudioClip
import com.kinestretch.editor.domain.model.Marker
import com.kinestretch.editor.domain.model.TimelineConstants
import com.kinestretch.editor.domain.model.TimelineProject
import com.kinestretch.editor.domain.model.VideoClip
import java.util.UUID

sealed interface SplitOutcome {
    data class Success(
        val updatedClips: List<VideoClip>,
        val leftClip: VideoClip,
        val rightClip: VideoClip,
        val matchedMarker: Marker?,
        val wasSpeedClamped: Boolean
    ) : SplitOutcome

    data class Ignored(val reason: String) : SplitOutcome
}

object AutoStretchEngine {

    fun splitVideoClip(
        project: TimelineProject,
        clipId: String,
        playheadMs: Long
    ): SplitOutcome {
        val sortedClips = project.videoClips.sortedBy { it.timelineStartMs }
        val targetIndex = sortedClips.indexOfFirst { it.id == clipId }
        if (targetIndex == -1) return SplitOutcome.Ignored("Selected clip not found")

        val clip = sortedClips[targetIndex]
        val minSplitMargin = TimelineConstants.MIN_CLIP_DURATION_MS
        if (playheadMs <= clip.timelineStartMs + minSplitMargin ||
            playheadMs >= clip.timelineEndMs - minSplitMargin
        ) {
            return SplitOutcome.Ignored("Move playhead inside the clip to split")
        }

        val splitSourceMs = clip.timelineToSourceMs(playheadMs)
            .coerceIn(clip.sourceStartMs + 1L, clip.sourceEndMs - 1L)

        var leftClip = clip.copy(sourceEndMs = splitSourceMs)
        var rightClip = clip.copy(
            id = UUID.randomUUID().toString(),
            sourceStartMs = splitSourceMs,
            timelineStartMs = playheadMs
        )

        var matchedMarker: Marker? = null
        var wasClamped = false

        if (project.autoFitToMarkerEnabled) {
            val nextMarker = project.markers
                .asSequence()
                .filter { it.timestampMs > leftClip.timelineStartMs }
                .minByOrNull { it.timestampMs }

            if (nextMarker != null) {
                matchedMarker = nextMarker
                val targetDurationMs = (nextMarker.timestampMs - leftClip.timelineStartMs)
                    .coerceAtLeast(1L)

                val rawSpeed = leftClip.originalDurationMs.toFloat() / targetDurationMs.toFloat()
                val clampedSpeed = rawSpeed.coerceIn(
                    TimelineConstants.MIN_SPEED,
                    TimelineConstants.MAX_SPEED
                )
                wasClamped = clampedSpeed != rawSpeed

                leftClip = leftClip.copy(speed = clampedSpeed)

                val newRightStartMs = if (wasClamped) {
                    leftClip.timelineEndMs
                } else {
                    maxOf(nextMarker.timestampMs, leftClip.timelineEndMs)
                }
                rightClip = rightClip.copy(timelineStartMs = newRightStartMs)
            }
        }

        val rippleDeltaMs = rightClip.timelineStartMs - playheadMs

        val result = ArrayList<VideoClip>(sortedClips.size + 1)
        for (i in 0 until targetIndex) {
            result.add(sortedClips[i])
        }
        result.add(leftClip)
        result.add(rightClip)

        var previousEndMs = rightClip.timelineEndMs
        for (i in (targetIndex + 1) until sortedClips.size) {
            val following = sortedClips[i]
            val shiftedStartMs = (following.timelineStartMs + rippleDeltaMs)
                .coerceAtLeast(previousEndMs)
            val shiftedClip = following.copy(timelineStartMs = shiftedStartMs)
            result.add(shiftedClip)
            previousEndMs = shiftedClip.timelineEndMs
        }

        return SplitOutcome.Success(
            updatedClips = result,
            leftClip = leftClip,
            rightClip = rightClip,
            matchedMarker = matchedMarker,
            wasSpeedClamped = wasClamped
        )
    }

    fun updateVideoClipSpeed(
        clips: List<VideoClip>,
        clipId: String,
        newSpeed: Float
    ): List<VideoClip> {
        val sorted = clips.sortedBy { it.timelineStartMs }
        val index = sorted.indexOfFirst { it.id == clipId }
        if (index == -1) return clips

        val oldClip = sorted[index]
        val safeSpeed = newSpeed.coerceIn(TimelineConstants.MIN_SPEED, TimelineConstants.MAX_SPEED)
        val updatedClip = oldClip.copy(speed = safeSpeed)
        val deltaMs = updatedClip.timelineEndMs - oldClip.timelineEndMs

        return applyRippleFromIndex(sorted, index, updatedClip, deltaMs)
    }

    fun trimVideoClip(
        clips: List<VideoClip>,
        clipId: String,
        newSourceStartMs: Long,
        newSourceEndMs: Long
    ): List<VideoClip> {
        val sorted = clips.sortedBy { it.timelineStartMs }
        val index = sorted.indexOfFirst { it.id == clipId }
        if (index == -1) return clips

        val oldClip = sorted[index]
        val maxStart = (oldClip.mediaDurationMs - TimelineConstants.MIN_CLIP_DURATION_MS)
            .coerceAtLeast(0L)
        val clampedStart = newSourceStartMs.coerceIn(0L, maxStart)
        val minEnd = (clampedStart + TimelineConstants.MIN_CLIP_DURATION_MS)
            .coerceAtMost(oldClip.mediaDurationMs)
        val clampedEnd = newSourceEndMs.coerceIn(minEnd, oldClip.mediaDurationMs)

        val updatedClip = oldClip.copy(
            sourceStartMs = clampedStart,
            sourceEndMs = clampedEnd
        )
        val deltaMs = updatedClip.timelineEndMs - oldClip.timelineEndMs

        return applyRippleFromIndex(sorted, index, updatedClip, deltaMs)
    }

    fun deleteVideoClipAndRipple(
        clips: List<VideoClip>,
        clipId: String
    ): List<VideoClip> {
        val sorted = clips.sortedBy { it.timelineStartMs }
        val index = sorted.indexOfFirst { it.id == clipId }
        if (index == -1) return clips

        val removed = sorted[index]
        val removedDurationMs = removed.timelineDurationMs
        val result = ArrayList<VideoClip>(sorted.size - 1)

        var previousEndMs = 0L
        for (i in sorted.indices) {
            if (i == index) continue
            val clip = sorted[i]
            val adjusted = if (i > index) {
                clip.copy(
                    timelineStartMs = (clip.timelineStartMs - removedDurationMs)
                        .coerceAtLeast(previousEndMs)
                )
            } else {
                clip
            }
            result.add(adjusted)
            previousEndMs = adjusted.timelineEndMs
        }
        return result
    }

    fun splitAudioClip(
        clips: List<AudioClip>,
        clipId: String,
        playheadMs: Long
    ): Pair<List<AudioClip>, AudioClip?> {
        val index = clips.indexOfFirst { it.id == clipId }
        if (index == -1) return clips to null

        val clip = clips[index]
        val margin = TimelineConstants.MIN_CLIP_DURATION_MS
        if (playheadMs <= clip.timelineStartMs + margin ||
            playheadMs >= clip.timelineEndMs - margin
        ) {
            return clips to null
        }

        val elapsedTimelineMs = playheadMs - clip.timelineStartMs
        val splitSourceMs = (clip.sourceStartMs + (elapsedTimelineMs * clip.speed).toLong())
            .coerceIn(clip.sourceStartMs + 1L, clip.sourceEndMs - 1L)

        val left = clip.copy(sourceEndMs = splitSourceMs)
        val right = clip.copy(
            id = UUID.randomUUID().toString(),
            sourceStartMs = splitSourceMs,
            timelineStartMs = playheadMs
        )

        val updated = clips.toMutableList().apply {
            this[index] = left
            add(index + 1, right)
        }
        return updated to right
    }

    private fun applyRippleFromIndex(
        sorted: List<VideoClip>,
        index: Int,
        updatedClip: VideoClip,
        deltaMs: Long
    ): List<VideoClip> {
        val result = ArrayList<VideoClip>(sorted.size)
        for (i in 0 until index) result.add(sorted[i])
        result.add(updatedClip)

        var previousEndMs = updatedClip.timelineEndMs
        for (i in (index + 1) until sorted.size) {
            val following = sorted[i]
            val shiftedStart = (following.timelineStartMs + deltaMs).coerceAtLeast(previousEndMs)
            val shifted = following.copy(timelineStartMs = shiftedStart)
            result.add(shifted)
            previousEndMs = shifted.timelineEndMs
        }
        return result
    }
}
