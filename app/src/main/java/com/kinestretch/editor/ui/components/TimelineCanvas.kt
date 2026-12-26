package com.kinestretch.editor.ui.components

import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinestretch.editor.domain.model.EditorSelection
import com.kinestretch.editor.domain.model.Marker
import com.kinestretch.editor.domain.model.PauseSegment
import com.kinestretch.editor.domain.model.TimelineProject
import com.kinestretch.editor.domain.model.VideoClip
import com.kinestretch.editor.domain.model.WaveformData
import com.kinestretch.editor.ui.theme.EditorColors
import com.kinestretch.editor.ui.theme.formatTimecode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class DragTarget {
    NONE,
    SCRUB_TIMELINE,
    DRAG_MARKER,
    TRIM_LEFT_HANDLE,
    TRIM_RIGHT_HANDLE
}

@Composable
fun TimelineCanvas(
    project: TimelineProject,
    playheadMs: Long,
    pixelsPerSecond: Float,
    selection: EditorSelection,
    waveforms: Map<Uri, WaveformData>,
    detectedPauses: List<PauseSegment>,
    filmstripFrameProvider: (Uri, Long) -> ImageBitmap?,
    onScrubTo: (Long) -> Unit,
    onZoomBy: (Float) -> Unit,
    onSelectVideo: (String) -> Unit,
    onSelectAudio: (String) -> Unit,
    onSelectText: (String) -> Unit,
    onClearSelection: () -> Unit,
    onBeginEditTransaction: () -> Unit,
    onCommitEditTransaction: () -> Unit,
    onMoveMarker: (String, Long) -> Unit,
    onRemoveMarker: (String) -> Unit,
    onTrimSelectedVideo: (Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val rulerHeightPx = with(density) { 30.dp.toPx() }
    val videoTrackTopPx = rulerHeightPx + with(density) { 6.dp.toPx() }
    val videoTrackHeightPx = with(density) { 62.dp.toPx() }
    val waveTrackTopPx = videoTrackTopPx + videoTrackHeightPx + with(density) { 8.dp.toPx() }
    val waveTrackHeightPx = with(density) { 54.dp.toPx() }
    val textTrackTopPx = waveTrackTopPx + waveTrackHeightPx + with(density) { 8.dp.toPx() }
    val textTrackHeightPx = with(density) { 26.dp.toPx() }
    val handleHitSlopPx = with(density) { 18.dp.toPx() }
    val markerHitRadiusPx = with(density) { 18.dp.toPx() }

    val latestProject by rememberUpdatedState(project)
    val latestPlayhead by rememberUpdatedState(playheadMs)
    val latestPps by rememberUpdatedState(pixelsPerSecond)
    val latestSelection by rememberUpdatedState(selection)

    var draggingMarkerId by remember { mutableStateOf<String?>(null) }
    var draggingMarkerTooltipX by remember { mutableFloatStateOf(0f) }
    var draggingMarkerTimeMs by remember { mutableStateOf<Long?>(null) }

    val labelPaint = remember(density) {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.parseColor("#B0B0C0")
            textSize = with(density) { 10.sp.toPx() }
        }
    }

    val badgePaint = remember(density) {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = with(density) { 10.sp.toPx() }
            isFakeBoldText = true
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EditorColors.Background)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val centerX = size.width / 2f

                        fun timeToX(ms: Long): Float =
                            centerX + ((ms - latestPlayhead) / 1000f) * latestPps

                        fun xToTime(x: Float): Long =
                            (latestPlayhead + (((x - centerX) / latestPps) * 1000f).roundToLong())
                                .coerceAtLeast(0L)

                        var dragTarget = DragTarget.SCRUB_TIMELINE
                        var activeMarkerId: String? = null
                        var totalDragPx = 0f
                        var isPinching = false

                        if (firstDown.position.y <= rulerHeightPx + 10f) {
                            val hitMarker = latestProject.markers.minByOrNull {
                                abs(timeToX(it.timestampMs) - firstDown.position.x)
                            }?.takeIf { abs(timeToX(it.timestampMs) - firstDown.position.x) <= markerHitRadiusPx }

                            if (hitMarker != null) {
                                dragTarget = DragTarget.DRAG_MARKER
                                activeMarkerId = hitMarker.id
                                draggingMarkerId = hitMarker.id
                                draggingMarkerTooltipX = firstDown.position.x
                                draggingMarkerTimeMs = hitMarker.timestampMs
                                onBeginEditTransaction()
                            }
                        }

                        val selectedVideo = (latestSelection as? EditorSelection.Video)?.let { sel ->
                            latestProject.videoClips.firstOrNull { it.id == sel.clipId }
                        }
                        if (dragTarget == DragTarget.SCRUB_TIMELINE &&
                            selectedVideo != null &&
                            firstDown.position.y in videoTrackTopPx..(videoTrackTopPx + videoTrackHeightPx)
                        ) {
                            val leftX = timeToX(selectedVideo.timelineStartMs)
                            val rightX = timeToX(selectedVideo.timelineEndMs)
                            when {
                                abs(firstDown.position.x - leftX) <= handleHitSlopPx -> {
                                    dragTarget = DragTarget.TRIM_LEFT_HANDLE
                                    onBeginEditTransaction()
                                }
                                abs(firstDown.position.x - rightX) <= handleHitSlopPx -> {
                                    dragTarget = DragTarget.TRIM_RIGHT_HANDLE
                                    onBeginEditTransaction()
                                }
                            }
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.filter { it.pressed }
                            if (activePointers.isEmpty()) break

                            if (activePointers.size >= 2) {
                                isPinching = true
                                val zoom = event.calculateZoom()
                                if (abs(zoom - 1f) > 0.005f) {
                                    onZoomBy(zoom)
                                }
                                event.changes.forEach { it.consume() }
                                continue
                            }

                            if (isPinching) continue

                            val change = activePointers.first()
                            val dx = change.positionChange().x
                            totalDragPx += abs(dx)

                            if (abs(dx) > 0.25f) {
                                when (dragTarget) {
                                    DragTarget.SCRUB_TIMELINE -> {
                                        val deltaMs = (-dx / latestPps * 1000f).roundToLong()
                                        onScrubTo(latestPlayhead + deltaMs)
                                    }
                                    DragTarget.DRAG_MARKER -> {
                                        val mId = activeMarkerId
                                        if (mId != null) {
                                            val newMs = xToTime(change.position.x)
                                            draggingMarkerTooltipX = change.position.x
                                            draggingMarkerTimeMs = newMs
                                            onMoveMarker(mId, newMs)
                                        }
                                    }
                                    DragTarget.TRIM_LEFT_HANDLE -> {
                                        val clip = (latestSelection as? EditorSelection.Video)?.let { s ->
                                            latestProject.videoClips.firstOrNull { it.id == s.clipId }
                                        }
                                        if (clip != null) {
                                            val deltaSourceMs = ((dx / latestPps) * 1000f * clip.speed).roundToLong()
                                            onTrimSelectedVideo(clip.sourceStartMs + deltaSourceMs, clip.sourceEndMs)
                                        }
                                    }
                                    DragTarget.TRIM_RIGHT_HANDLE -> {
                                        val clip = (latestSelection as? EditorSelection.Video)?.let { s ->
                                            latestProject.videoClips.firstOrNull { it.id == s.clipId }
                                        }
                                        if (clip != null) {
                                            val deltaSourceMs = ((dx / latestPps) * 1000f * clip.speed).roundToLong()
                                            onTrimSelectedVideo(clip.sourceStartMs, clip.sourceEndMs + deltaSourceMs)
                                        }
                                    }
                                    DragTarget.NONE -> Unit
                                }
                                change.consume()
                            }
                        }

                        if (!isPinching && totalDragPx < 10f) {
                            val tapX = firstDown.position.x
                            val tapY = firstDown.position.y
                            val tapTimeMs = xToTime(tapX)

                            when {
                                dragTarget == DragTarget.DRAG_MARKER && activeMarkerId != null -> {
                                    onCommitEditTransaction()
                                    onRemoveMarker(activeMarkerId)
                                }
                                tapY in videoTrackTopPx..(videoTrackTopPx + videoTrackHeightPx) -> {
                                    val hit = latestProject.videoClips.firstOrNull {
                                        tapTimeMs in it.timelineStartMs..it.timelineEndMs
                                    }
                                    if (hit != null) onSelectVideo(hit.id) else onClearSelection()
                                }
                                tapY in waveTrackTopPx..(waveTrackTopPx + waveTrackHeightPx) -> {
                                    val hit = latestProject.audioClips.firstOrNull {
                                        tapTimeMs in it.timelineStartMs..it.timelineEndMs
                                    }
                                    if (hit != null) onSelectAudio(hit.id) else onClearSelection()
                                }
                                tapY in textTrackTopPx..(textTrackTopPx + textTrackHeightPx) -> {
                                    val hit = latestProject.textOverlays.firstOrNull {
                                        tapTimeMs in it.timelineStartMs..it.timelineEndMs
                                    }
                                    if (hit != null) onSelectText(hit.id) else onClearSelection()
                                }
                                else -> onClearSelection()
                            }
                        } else if (dragTarget == DragTarget.DRAG_MARKER ||
                            dragTarget == DragTarget.TRIM_LEFT_HANDLE ||
                            dragTarget == DragTarget.TRIM_RIGHT_HANDLE
                        ) {
                            onCommitEditTransaction()
                        }

                        draggingMarkerId = null
                        draggingMarkerTimeMs = null
                    }
                }
        ) {
            val centerX = size.width / 2f
            fun timeToX(ms: Long): Float = centerX + ((ms - playheadMs) / 1000f) * pixelsPerSecond

            drawRuler(rulerHeightPx, playheadMs, pixelsPerSecond, labelPaint, ::timeToX)
            drawVideoTrack(
                clips = project.videoClips,
                selectedId = (selection as? EditorSelection.Video)?.clipId,
                trackTop = videoTrackTopPx,
                trackHeight = videoTrackHeightPx,
                timeToX = ::timeToX,
                filmstripFrameProvider = filmstripFrameProvider,
                badgePaint = badgePaint
            )
            drawWaveformTrack(
                project = project,
                selectedAudioId = (selection as? EditorSelection.Audio)?.clipId,
                waveforms = waveforms,
                detectedPauses = detectedPauses,
                trackTop = waveTrackTopPx,
                trackHeight = waveTrackHeightPx,
                timeToX = ::timeToX
            )
            drawTextOverlayTrack(
                project = project,
                selectedTextId = (selection as? EditorSelection.Text)?.overlayId,
                trackTop = textTrackTopPx,
                trackHeight = textTrackHeightPx,
                timeToX = ::timeToX,
                badgePaint = badgePaint
            )
            drawMarkers(project.markers, draggingMarkerId, rulerHeightPx, ::timeToX)
            drawCenterPlayhead(centerX, rulerHeightPx)
        }

        val tooltipMs = draggingMarkerTimeMs
        if (tooltipMs != null) {
            Text(
                text = formatTimecode(tooltipMs),
                color = Color.Black,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (draggingMarkerTooltipX - 42f).roundToInt().coerceAtLeast(4),
                            y = 4
                        )
                    }
                    .background(EditorColors.MarkerYellow, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

private fun DrawScope.drawRuler(
    rulerHeight: Float,
    playheadMs: Long,
    pixelsPerSecond: Float,
    labelPaint: Paint,
    timeToX: (Long) -> Float
) {
    drawRect(color = EditorColors.Surface, size = Size(size.width, rulerHeight))
    drawLine(EditorColors.Border, Offset(0f, rulerHeight), Offset(size.width, rulerHeight), 1f)

    val stepMs = when {
        pixelsPerSecond >= 350f -> 200L
        pixelsPerSecond >= 160f -> 500L
        pixelsPerSecond >= 70f -> 1_000L
        pixelsPerSecond >= 35f -> 2_000L
        else -> 5_000L
    }

    val halfSpanMs = ((size.width / 2f) / pixelsPerSecond * 1000f).toLong() + stepMs
    val firstTick = ((playheadMs - halfSpanMs).coerceAtLeast(0L) / stepMs) * stepMs
    val lastTick = (playheadMs + halfSpanMs).coerceAtLeast(0L)

    var t = firstTick
    while (t <= lastTick) {
        val x = timeToX(t)
        if (x in -20f..(size.width + 20f)) {
            val isMajor = t % (stepMs * 2) == 0L || stepMs >= 1_000L
            drawLine(
                color = if (isMajor) EditorColors.TextSecondary else EditorColors.Border,
                start = Offset(x, if (isMajor) rulerHeight * 0.45f else rulerHeight * 0.7f),
                end = Offset(x, rulerHeight),
                strokeWidth = if (isMajor) 1.5f else 1f
            )
            if (isMajor) {
                val sec = t / 1000L
                val tenths = (t % 1000L) / 100L
                val label = if (stepMs < 1_000L) "${sec}.${tenths}s" else String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
                drawContext.canvas.nativeCanvas.drawText(label, x + 4f, rulerHeight * 0.4f, labelPaint)
            }
        }
        t += stepMs
    }
}

private fun DrawScope.drawVideoTrack(
    clips: List<VideoClip>,
    selectedId: String?,
    trackTop: Float,
    trackHeight: Float,
    timeToX: (Long) -> Float,
    filmstripFrameProvider: (Uri, Long) -> ImageBitmap?,
    badgePaint: Paint
) {
    drawRect(
        color = EditorColors.Surface.copy(alpha = 0.55f),
        topLeft = Offset(0f, trackTop),
        size = Size(size.width, trackHeight)
    )

    clips.forEach { clip ->
        val left = timeToX(clip.timelineStartMs)
        val right = timeToX(clip.timelineEndMs)
        if (right < 0f || left > size.width) return@forEach

        val width = (right - left).coerceAtLeast(2f)
        val isSelected = clip.id == selectedId

        clipRect(left = left.coerceAtLeast(0f), top = trackTop, right = right.coerceAtMost(size.width), bottom = trackTop + trackHeight) {
            drawRect(EditorColors.SurfaceElevated, Offset(left, trackTop), Size(width, trackHeight))

            val tileW = trackHeight * 1.15f
            val firstTile = floor(((0f - left).coerceAtLeast(0f)) / tileW).toInt()
            val lastTile = floor((right.coerceAtMost(size.width) - left) / tileW).toInt()

            for (tileIdx in firstTile..lastTile) {
                val tileLeft = left + tileIdx * tileW
                val fraction = ((tileIdx * tileW) / width).coerceIn(0f, 1f)
                val sourceMs = clip.sourceStartMs + (clip.originalDurationMs * fraction).roundToLong()
                val bitmap = filmstripFrameProvider(clip.uri, sourceMs)
                if (bitmap != null) {
                    drawImage(
                        image = bitmap,
                        dstOffset = IntOffset(tileLeft.roundToInt(), trackTop.roundToInt()),
                        dstSize = IntSize(tileW.roundToInt() + 1, trackHeight.roundToInt())
                    )
                }
            }

            if (abs(clip.speed - 1.0f) > 0.01f) {
                val badge = String.format(Locale.US, "%.2fx", clip.speed)
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.7f),
                    topLeft = Offset(left + 6f, trackTop + 6f),
                    size = Size(44f, 18f),
                    cornerRadius = CornerRadius(4f, 4f)
                )
                drawContext.canvas.nativeCanvas.drawText(badge, left + 10f, trackTop + 19f, badgePaint)
            }
        }

        drawRect(
            color = if (isSelected) EditorColors.ClipSelected else EditorColors.Border,
            topLeft = Offset(left, trackTop),
            size = Size(width, trackHeight),
            style = Stroke(width = if (isSelected) 3f else 1f)
        )
        if (isSelected) {
            val handleW = 10f
            drawRect(EditorColors.ClipSelected, Offset(left, trackTop), Size(handleW, trackHeight))
            drawRect(EditorColors.ClipSelected, Offset(right - handleW, trackTop), Size(handleW, trackHeight))
        }
    }
}

private fun DrawScope.drawWaveformTrack(
    project: TimelineProject,
    selectedAudioId: String?,
    waveforms: Map<Uri, WaveformData>,
    detectedPauses: List<PauseSegment>,
    trackTop: Float,
    trackHeight: Float,
    timeToX: (Long) -> Float
) {
    drawRect(
        color = EditorColors.Surface.copy(alpha = 0.45f),
        topLeft = Offset(0f, trackTop),
        size = Size(size.width, trackHeight)
    )

    val boost = project.waveformSettings.waveBoost
    val centerY = trackTop + trackHeight / 2f
    val maxHalfAmp = (trackHeight / 2f) - 4f

    project.videoClips.filterNot { it.isMuted }.forEach { clip ->
        val wf = waveforms[clip.uri] ?: return@forEach
        drawDualLayerWave(
            waveform = wf,
            sourceStartMs = clip.sourceStartMs,
            sourceEndMs = clip.sourceEndMs,
            timelineStartMs = clip.timelineStartMs,
            timelineEndMs = clip.timelineEndMs,
            centerY = centerY,
            maxHalfAmp = maxHalfAmp,
            boost = boost,
            peakColor = EditorColors.WavePeak.copy(alpha = 0.45f),
            rmsColor = EditorColors.WaveRms.copy(alpha = 0.7f),
            timeToX = timeToX
        )
    }

    project.audioClips.forEach { clip ->
        val left = timeToX(clip.timelineStartMs)
        val right = timeToX(clip.timelineEndMs)
        if (right < 0f || left > size.width) return@forEach

        val isSelected = clip.id == selectedAudioId
        drawRect(
            color = EditorColors.VoiceRms.copy(alpha = 0.14f),
            topLeft = Offset(left, trackTop),
            size = Size((right - left).coerceAtLeast(2f), trackHeight)
        )

        val wf = waveforms[clip.uri]
        if (wf != null && !clip.isMuted) {
            drawDualLayerWave(
                waveform = wf,
                sourceStartMs = clip.sourceStartMs,
                sourceEndMs = clip.sourceEndMs,
                timelineStartMs = clip.timelineStartMs,
                timelineEndMs = clip.timelineEndMs,
                centerY = centerY,
                maxHalfAmp = maxHalfAmp,
                boost = boost,
                peakColor = EditorColors.VoicePeak.copy(alpha = 0.55f),
                rmsColor = EditorColors.VoiceRms,
                timeToX = timeToX
            )
        }

        drawRect(
            color = if (isSelected) EditorColors.ClipSelected else EditorColors.VoiceRms.copy(alpha = 0.5f),
            topLeft = Offset(left, trackTop),
            size = Size((right - left).coerceAtLeast(2f), trackHeight),
            style = Stroke(width = if (isSelected) 2.5f else 1f)
        )
    }

    detectedPauses.forEach { pause ->
        val pLeft = timeToX(pause.startMs)
        val pRight = timeToX(pause.endMs)
        if (pRight < 0f || pLeft > size.width) return@forEach
        drawRect(
            color = EditorColors.PauseHighlight,
            topLeft = Offset(pLeft.coerceAtLeast(0f), trackTop),
            size = Size((pRight.coerceAtMost(size.width) - pLeft.coerceAtLeast(0f)).coerceAtLeast(2f), trackHeight)
        )
    }
}

private fun DrawScope.drawDualLayerWave(
    waveform: WaveformData,
    sourceStartMs: Long,
    sourceEndMs: Long,
    timelineStartMs: Long,
    timelineEndMs: Long,
    centerY: Float,
    maxHalfAmp: Float,
    boost: Float,
    peakColor: Color,
    rmsColor: Color,
    timeToX: (Long) -> Float
) {
    val leftPx = timeToX(timelineStartMs)
    val rightPx = timeToX(timelineEndMs)
    if (rightPx < 0f || leftPx > size.width || waveform.bucketCount == 0) return

    val visibleStart = leftPx.coerceAtLeast(0f).toInt()
    val visibleEnd = rightPx.coerceAtMost(size.width).toInt()
    val clipSpanPx = (rightPx - leftPx).coerceAtLeast(1f)
    val sourceSpanMs = (sourceEndMs - sourceStartMs).coerceAtLeast(1L)

    var x = visibleStart
    while (x <= visibleEnd) {
        val frac = ((x - leftPx) / clipSpanPx).coerceIn(0f, 1f)
        val srcMs = sourceStartMs + (sourceSpanMs * frac).toLong()
        val bucket = (srcMs / waveform.bucketDurationMs).toInt().coerceIn(0, waveform.bucketCount - 1)

        val peakH = (waveform.peaks[bucket] * boost).coerceIn(0f, 1f) * maxHalfAmp
        val rmsH = (waveform.rms[bucket] * boost).coerceIn(0f, 1f) * maxHalfAmp

        if (peakH > 0.5f) {
            drawLine(peakColor, Offset(x.toFloat(), centerY - peakH), Offset(x.toFloat(), centerY + peakH), 1.6f)
        }
        if (rmsH > 0.5f) {
            drawLine(rmsColor, Offset(x.toFloat(), centerY - rmsH), Offset(x.toFloat(), centerY + rmsH), 1.6f)
        }
        x += 2
    }
}

private fun DrawScope.drawTextOverlayTrack(
    project: TimelineProject,
    selectedTextId: String?,
    trackTop: Float,
    trackHeight: Float,
    timeToX: (Long) -> Float,
    badgePaint: Paint
) {
    project.textOverlays.forEach { overlay ->
        val left = timeToX(overlay.timelineStartMs)
        val right = timeToX(overlay.timelineEndMs)
        if (right < 0f || left > size.width) return@forEach

        val width = (right - left).coerceAtLeast(24f)
        val isSelected = overlay.id == selectedTextId
        drawRoundRect(
            color = EditorColors.TextTrackPill.copy(alpha = 0.85f),
            topLeft = Offset(left, trackTop),
            size = Size(width, trackHeight),
            cornerRadius = CornerRadius(6f, 6f)
        )
        if (isSelected) {
            drawRoundRect(
                color = EditorColors.ClipSelected,
                topLeft = Offset(left, trackTop),
                size = Size(width, trackHeight),
                cornerRadius = CornerRadius(6f, 6f),
                style = Stroke(width = 2f)
            )
        }
        clipRect(left, trackTop, right, trackTop + trackHeight) {
            drawContext.canvas.nativeCanvas.drawText(
                overlay.text,
                left + 8f,
                trackTop + trackHeight * 0.68f,
                badgePaint
            )
        }
    }
}

private fun DrawScope.drawMarkers(
    markers: List<Marker>,
    draggingMarkerId: String?,
    rulerHeight: Float,
    timeToX: (Long) -> Float
) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
    markers.forEach { marker ->
        val x = timeToX(marker.timestampMs)
        if (x < -16f || x > size.width + 16f) return@forEach

        val isDragging = marker.id == draggingMarkerId
        val pinColor = if (isDragging) Color.White else EditorColors.MarkerYellow

        drawLine(
            color = pinColor.copy(alpha = if (isDragging) 0.9f else 0.5f),
            start = Offset(x, rulerHeight),
            end = Offset(x, size.height),
            strokeWidth = if (isDragging) 2f else 1.2f,
            pathEffect = dash
        )

        val pinPath = Path().apply {
            moveTo(x, rulerHeight)
            lineTo(x - 8f, rulerHeight - 10f)
            lineTo(x - 8f, rulerHeight - 20f)
            lineTo(x + 8f, rulerHeight - 20f)
            lineTo(x + 8f, rulerHeight - 10f)
            close()
        }
        drawPath(pinPath, color = pinColor)
    }
}

private fun DrawScope.drawCenterPlayhead(centerX: Float, rulerHeight: Float) {
    drawLine(EditorColors.AccentRed, Offset(centerX, 0f), Offset(centerX, size.height), 2.5f)
    val diamond = Path().apply {
        moveTo(centerX, rulerHeight + 2f)
        lineTo(centerX - 6f, rulerHeight - 6f)
        lineTo(centerX, rulerHeight - 14f)
        lineTo(centerX + 6f, rulerHeight - 6f)
        close()
    }
    drawPath(diamond, color = EditorColors.AccentRed)
}
