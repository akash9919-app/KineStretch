package com.kinestretch.editor.domain.engine

import android.net.Uri
import com.kinestretch.editor.domain.model.Marker
import com.kinestretch.editor.domain.model.TimelineConstants
import com.kinestretch.editor.domain.model.TimelineProject
import com.kinestretch.editor.domain.model.VideoClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito

class AutoStretchEngineTest {

    private val fakeUri: Uri = Mockito.mock(Uri::class.java)

    private fun sampleClip(
        id: String,
        timelineStartMs: Long,
        durationMs: Long,
        speed: Float = 1.0f
    ) = VideoClip(
        id = id,
        uri = fakeUri,
        displayName = id,
        mediaDurationMs = durationMs,
        sourceStartMs = 0L,
        sourceEndMs = durationMs,
        timelineStartMs = timelineStartMs,
        speed = speed
    )

    @Test
    fun split_withAutoFitOn_stretchesLeftClipToMarker_andRipplesFollowingClips() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 0L, durationMs = 10_000L)
        val clip2 = sampleClip(id = "c2", timelineStartMs = 10_000L, durationMs = 5_000L)
        val project = TimelineProject(
            videoClips = listOf(clip1, clip2),
            markers = listOf(Marker(id = "m1", timestampMs = 6_000L)),
            autoFitToMarkerEnabled = true
        )

        val outcome = AutoStretchEngine.splitVideoClip(project, clipId = "c1", playheadMs = 3_000L)
        assertTrue(outcome is SplitOutcome.Success)
        val success = outcome as SplitOutcome.Success

        assertEquals(0.5f, success.leftClip.speed, 0.001f)
        assertEquals(0L, success.leftClip.timelineStartMs)
        assertEquals(6_000L, success.leftClip.timelineEndMs)
        assertFalse(success.wasSpeedClamped)
        assertEquals("m1", success.matchedMarker?.id)

        assertEquals(6_000L, success.rightClip.timelineStartMs)
        assertEquals(13_000L, success.rightClip.timelineEndMs)

        val updatedClip2 = success.updatedClips.first { it.id == "c2" }
        assertEquals(13_000L, updatedClip2.timelineStartMs)
        assertEquals(18_000L, updatedClip2.timelineEndMs)
        assertNoOverlaps(success.updatedClips)
    }

    @Test
    fun split_withAutoFitOn_compressesLeftClipWhenMarkerPrecedesPlayhead_andRipplesBack() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 0L, durationMs = 10_000L)
        val clip2 = sampleClip(id = "c2", timelineStartMs = 10_000L, durationMs = 4_000L)
        val project = TimelineProject(
            videoClips = listOf(clip1, clip2),
            markers = listOf(Marker(id = "m1", timestampMs = 2_000L)),
            autoFitToMarkerEnabled = true
        )

        val outcome = AutoStretchEngine.splitVideoClip(project, clipId = "c1", playheadMs = 4_000L)
        assertTrue(outcome is SplitOutcome.Success)
        val success = outcome as SplitOutcome.Success

        assertEquals(2.0f, success.leftClip.speed, 0.001f)
        assertEquals(2_000L, success.leftClip.timelineEndMs)
        assertFalse(success.wasSpeedClamped)

        assertEquals(2_000L, success.rightClip.timelineStartMs)
        assertEquals(8_000L, success.rightClip.timelineEndMs)
        assertEquals(8_000L, success.updatedClips.first { it.id == "c2" }.timelineStartMs)
        assertNoOverlaps(success.updatedClips)
    }

    @Test
    fun split_withAutoFitOn_clampsAtMinSpeed0_2x_andAvoidsOverlap() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 0L, durationMs = 10_000L)
        val clip2 = sampleClip(id = "c2", timelineStartMs = 10_000L, durationMs = 3_000L)
        val project = TimelineProject(
            videoClips = listOf(clip1, clip2),
            markers = listOf(Marker(id = "far", timestampMs = 20_000L)),
            autoFitToMarkerEnabled = true
        )

        val outcome = AutoStretchEngine.splitVideoClip(project, clipId = "c1", playheadMs = 2_000L)
        assertTrue(outcome is SplitOutcome.Success)
        val success = outcome as SplitOutcome.Success

        assertTrue(success.wasSpeedClamped)
        assertEquals(TimelineConstants.MIN_SPEED, success.leftClip.speed, 0.001f)
        assertEquals(10_000L, success.leftClip.timelineEndMs)
        assertEquals(10_000L, success.rightClip.timelineStartMs)
        assertEquals(18_000L, success.updatedClips.first { it.id == "c2" }.timelineStartMs)
        assertNoOverlaps(success.updatedClips)
    }

    @Test
    fun split_withAutoFitOn_clampsAtMaxSpeed10_0x_andAvoidsOverlap() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 0L, durationMs = 10_000L)
        val project = TimelineProject(
            videoClips = listOf(clip1),
            markers = listOf(Marker(id = "close", timestampMs = 200L)),
            autoFitToMarkerEnabled = true
        )

        val outcome = AutoStretchEngine.splitVideoClip(project, clipId = "c1", playheadMs = 4_000L)
        assertTrue(outcome is SplitOutcome.Success)
        val success = outcome as SplitOutcome.Success

        assertTrue(success.wasSpeedClamped)
        assertEquals(TimelineConstants.MAX_SPEED, success.leftClip.speed, 0.001f)
        assertEquals(400L, success.leftClip.timelineEndMs)
        assertEquals(400L, success.rightClip.timelineStartMs)
        assertNoOverlaps(success.updatedClips)
    }

    @Test
    fun split_picksNearestMarkerStrictlyAfterLeftClipStart() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 2_000L, durationMs = 6_000L)
        val project = TimelineProject(
            videoClips = listOf(clip1),
            markers = listOf(
                Marker(id = "before", timestampMs = 1_000L),
                Marker(id = "equal", timestampMs = 2_000L),
                Marker(id = "target", timestampMs = 7_000L),
                Marker(id = "later", timestampMs = 12_000L)
            ),
            autoFitToMarkerEnabled = true
        )

        val outcome = AutoStretchEngine.splitVideoClip(project, clipId = "c1", playheadMs = 4_000L)
        assertTrue(outcome is SplitOutcome.Success)
        val success = outcome as SplitOutcome.Success

        assertNotNull(success.matchedMarker)
        assertEquals("target", success.matchedMarker?.id)
        assertEquals(0.4f, success.leftClip.speed, 0.001f)
        assertEquals(7_000L, success.leftClip.timelineEndMs)
        assertEquals(7_000L, success.rightClip.timelineStartMs)
    }

    @Test
    fun split_withAutoFitOff_preservesSpeedAndPositions() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 0L, durationMs = 10_000L)
        val clip2 = sampleClip(id = "c2", timelineStartMs = 10_000L, durationMs = 4_000L)
        val project = TimelineProject(
            videoClips = listOf(clip1, clip2),
            markers = listOf(Marker(id = "m1", timestampMs = 6_000L)),
            autoFitToMarkerEnabled = false
        )

        val outcome = AutoStretchEngine.splitVideoClip(project, clipId = "c1", playheadMs = 3_000L)
        assertTrue(outcome is SplitOutcome.Success)
        val success = outcome as SplitOutcome.Success

        assertNull(success.matchedMarker)
        assertEquals(1.0f, success.leftClip.speed, 0.001f)
        assertEquals(3_000L, success.rightClip.timelineStartMs)
        assertEquals(10_000L, success.updatedClips.first { it.id == "c2" }.timelineStartMs)
    }

    @Test
    fun split_outsideClipOrInsideMinMargin_isIgnored() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 1_000L, durationMs = 5_000L)
        val project = TimelineProject(videoClips = listOf(clip1))

        assertTrue(AutoStretchEngine.splitVideoClip(project, "c1", playheadMs = 500L) is SplitOutcome.Ignored)
        assertTrue(AutoStretchEngine.splitVideoClip(project, "c1", playheadMs = 1_050L) is SplitOutcome.Ignored)
        assertTrue(AutoStretchEngine.splitVideoClip(project, "c1", playheadMs = 5_950L) is SplitOutcome.Ignored)
        assertTrue(AutoStretchEngine.splitVideoClip(project, "c1", playheadMs = 7_000L) is SplitOutcome.Ignored)
    }

    @Test
    fun updateVideoClipSpeed_ripplesFollowingClipsWithoutOverlap() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 0L, durationMs = 4_000L)
        val clip2 = sampleClip(id = "c2", timelineStartMs = 4_000L, durationMs = 3_000L)

        val updated = AutoStretchEngine.updateVideoClipSpeed(listOf(clip1, clip2), "c1", 0.5f)
        assertEquals(8_000L, updated[0].timelineEndMs)
        assertEquals(8_000L, updated[1].timelineStartMs)
        assertNoOverlaps(updated)
    }

    @Test
    fun deleteVideoClipAndRipple_closesGapForFollowingClips() {
        val clip1 = sampleClip(id = "c1", timelineStartMs = 0L, durationMs = 3_000L)
        val clip2 = sampleClip(id = "c2", timelineStartMs = 3_000L, durationMs = 4_000L)
        val clip3 = sampleClip(id = "c3", timelineStartMs = 7_000L, durationMs = 2_000L)

        val remaining = AutoStretchEngine.deleteVideoClipAndRipple(listOf(clip1, clip2, clip3), "c2")
        assertEquals(2, remaining.size)
        assertEquals(0L, remaining[0].timelineStartMs)
        assertEquals(3_000L, remaining[1].timelineStartMs)
        assertNoOverlaps(remaining)
    }

    private fun assertNoOverlaps(clips: List<VideoClip>) {
        val sorted = clips.sortedBy { it.timelineStartMs }
        for (i in 1 until sorted.size) {
            assertTrue(
                "Clip ${sorted[i].id} overlaps ${sorted[i - 1].id}",
                sorted[i].timelineStartMs >= sorted[i - 1].timelineEndMs
            )
        }
    }
}
