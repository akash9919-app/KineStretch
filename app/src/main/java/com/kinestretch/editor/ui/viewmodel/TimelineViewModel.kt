package com.kinestretch.editor.ui.viewmodel

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import com.kinestretch.editor.domain.engine.AutoStretchEngine
import com.kinestretch.editor.domain.engine.SplitOutcome
import com.kinestretch.editor.domain.engine.UndoRedoManager
import com.kinestretch.editor.domain.model.AspectRatio
import com.kinestretch.editor.domain.model.AudioClip
import com.kinestretch.editor.domain.model.AudioTrackType
import com.kinestretch.editor.domain.model.EditorSelection
import com.kinestretch.editor.domain.model.ExportState
import com.kinestretch.editor.domain.model.Marker
import com.kinestretch.editor.domain.model.MarkerSource
import com.kinestretch.editor.domain.model.PauseSegment
import com.kinestretch.editor.domain.model.TextOverlay
import com.kinestretch.editor.domain.model.TimelineConstants
import com.kinestretch.editor.domain.model.TimelineProject
import com.kinestretch.editor.domain.model.VideoClip
import com.kinestretch.editor.domain.model.WaveformData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10

@Immutable
data class EditorUiState(
    val project: TimelineProject = TimelineProject(),
    val playheadMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isTimelineExpanded: Boolean = false,
    val pixelsPerSecond: Float = 120f,
    val selection: EditorSelection = EditorSelection.None,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val waveforms: Map<Uri, WaveformData> = emptyMap(),
    val detectedPauses: List<PauseSegment> = emptyList(),
    val exportState: ExportState = ExportState.Idle,
    val statusMessage: String? = null
) {
    val selectedVideoClip: VideoClip?
        get() = (selection as? EditorSelection.Video)?.let { sel ->
            project.videoClips.firstOrNull { it.id == sel.clipId }
        }

    val selectedAudioClip: AudioClip?
        get() = (selection as? EditorSelection.Audio)?.let { sel ->
            project.audioClips.firstOrNull { it.id == sel.clipId }
        }

    val selectedTextOverlay: TextOverlay?
        get() = (selection as? EditorSelection.Text)?.let { sel ->
            project.textOverlays.firstOrNull { it.id == sel.overlayId }
        }
}

class TimelineViewModel : ViewModel() {

    private val undoRedoManager = UndoRedoManager(maxHistorySize = 50)

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    fun onScrubTo(timeMs: Long) {
        val maxMs = _uiState.value.project.totalDurationMs.coerceAtLeast(0L)
        _uiState.update { it.copy(playheadMs = timeMs.coerceIn(0L, maxMs)) }
    }

    fun onPlaybackTick(timeMs: Long) {
        val maxMs = _uiState.value.project.totalDurationMs
        if (timeMs >= maxMs && maxMs > 0L) {
            _uiState.update { it.copy(playheadMs = maxMs, isPlaying = false) }
        } else {
            _uiState.update { it.copy(playheadMs = timeMs.coerceAtLeast(0L)) }
        }
    }

    fun togglePlayPause() {
        _uiState.update { state ->
            if (state.project.totalDurationMs <= 0L) return@update state
            val restart = !state.isPlaying && state.playheadMs >= state.project.totalDurationMs
            state.copy(
                isPlaying = !state.isPlaying,
                playheadMs = if (restart) 0L else state.playheadMs
            )
        }
    }

    fun setPlaying(playing: Boolean) {
        _uiState.update { it.copy(isPlaying = playing) }
    }

    fun onZoomBy(scaleFactor: Float) {
        _uiState.update { state ->
            val updated = (state.pixelsPerSecond * scaleFactor).coerceIn(24f, 600f)
            state.copy(pixelsPerSecond = updated)
        }
    }

    fun toggleTimelineExpanded() {
        _uiState.update { it.copy(isTimelineExpanded = !it.isTimelineExpanded) }
    }

    fun setAspectRatio(aspectRatio: AspectRatio) {
        mutateProject { it.copy(aspectRatio = aspectRatio) }
    }

    fun selectVideoClip(clipId: String) {
        _uiState.update { it.copy(selection = EditorSelection.Video(clipId)) }
    }

    fun selectAudioClip(clipId: String) {
        _uiState.update { it.copy(selection = EditorSelection.Audio(clipId)) }
    }

    fun selectTextOverlay(overlayId: String) {
        _uiState.update { it.copy(selection = EditorSelection.Text(overlayId)) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selection = EditorSelection.None) }
    }

    fun addVideoClip(uri: Uri, displayName: String, durationMs: Long) {
        mutateProject { project ->
            val startMs = project.videoClips.maxOfOrNull { it.timelineEndMs } ?: 0L
            val newClip = VideoClip(
                uri = uri,
                displayName = displayName,
                mediaDurationMs = durationMs.coerceAtLeast(TimelineConstants.MIN_CLIP_DURATION_MS),
                timelineStartMs = startMs
            )
            project.copy(videoClips = project.videoClips + newClip)
        }
        recomputePauses()
    }

    fun addAudioClip(
        uri: Uri,
        displayName: String,
        durationMs: Long,
        trackType: AudioTrackType = AudioTrackType.VOICEOVER,
        timelineStartMs: Long = _uiState.value.playheadMs
    ) {
        mutateProject { project ->
            val newClip = AudioClip(
                uri = uri,
                displayName = displayName,
                trackType = trackType,
                mediaDurationMs = durationMs.coerceAtLeast(TimelineConstants.MIN_CLIP_DURATION_MS),
                timelineStartMs = timelineStartMs.coerceAtLeast(0L)
            )
            project.copy(audioClips = project.audioClips + newClip)
        }
        recomputePauses()
    }

    fun addTextOverlay(text: String) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        val startMs = _uiState.value.playheadMs
        val overlay = TextOverlay(text = cleanText, timelineStartMs = startMs)
        mutateProject { it.copy(textOverlays = it.textOverlays + overlay) }
        _uiState.update { it.copy(selection = EditorSelection.Text(overlay.id)) }
    }

    fun toggleAutoFitToMarker(enabled: Boolean) {
        mutateProject { it.copy(autoFitToMarkerEnabled = enabled) }
    }

    fun splitSelectedClip() {
        val state = _uiState.value
        val playhead = state.playheadMs

        when (val sel = state.selection) {
            is EditorSelection.Video -> {
                when (val outcome = AutoStretchEngine.splitVideoClip(state.project, sel.clipId, playhead)) {
                    is SplitOutcome.Ignored -> postStatus(outcome.reason)
                    is SplitOutcome.Success -> {
                        undoRedoManager.pushSnapshot(state.project)
                        val updatedProject = state.project.copy(videoClips = outcome.updatedClips)
                        val message = when {
                            outcome.matchedMarker == null -> "Clip split"
                            outcome.wasSpeedClamped -> String.format(
                                Locale.US,
                                "Auto-Fit clamped to %.2fx (marker limit)",
                                outcome.leftClip.speed
                            )
                            else -> String.format(
                                Locale.US,
                                "Auto-Fit: %.2fx to align with marker",
                                outcome.leftClip.speed
                            )
                        }
                        _uiState.update {
                            it.copy(
                                project = updatedProject,
                                selection = EditorSelection.Video(outcome.rightClip.id),
                                playheadMs = outcome.rightClip.timelineStartMs,
                                canUndo = undoRedoManager.canUndo,
                                canRedo = undoRedoManager.canRedo,
                                statusMessage = message
                            )
                        }
                        recomputePauses()
                    }
                }
            }

            is EditorSelection.Audio -> {
                val (updatedAudio, rightClip) = AutoStretchEngine.splitAudioClip(
                    state.project.audioClips,
                    sel.clipId,
                    playhead
                )
                if (rightClip == null) {
                    postStatus("Move playhead inside the audio clip to split")
                    return
                }
                undoRedoManager.pushSnapshot(state.project)
                _uiState.update {
                    it.copy(
                        project = it.project.copy(audioClips = updatedAudio),
                        selection = EditorSelection.Audio(rightClip.id),
                        canUndo = undoRedoManager.canUndo,
                        canRedo = undoRedoManager.canRedo,
                        statusMessage = "Audio clip split"
                    )
                }
                recomputePauses()
            }

            else -> postStatus("Select a video or audio clip to split")
        }
    }

    fun updateSelectedClipSpeed(newSpeed: Float, isDragging: Boolean = false) {
        val sel = _uiState.value.selection as? EditorSelection.Video ?: return
        mutateProject(recordHistory = !isDragging) { project ->
            project.copy(
                videoClips = AutoStretchEngine.updateVideoClipSpeed(
                    project.videoClips,
                    sel.clipId,
                    newSpeed
                )
            )
        }
        if (!isDragging) recomputePauses()
    }

    fun trimSelectedVideoClip(
        newSourceStartMs: Long,
        newSourceEndMs: Long,
        isDragging: Boolean = false
    ) {
        val sel = _uiState.value.selection as? EditorSelection.Video ?: return
        mutateProject(recordHistory = !isDragging) { project ->
            project.copy(
                videoClips = AutoStretchEngine.trimVideoClip(
                    project.videoClips,
                    sel.clipId,
                    newSourceStartMs,
                    newSourceEndMs
                )
            )
        }
        if (!isDragging) recomputePauses()
    }

    fun updateSelectedClipVolume(volume: Float, isDragging: Boolean = false) {
        val safeVolume = volume.coerceIn(0f, 2f)
        when (val sel = _uiState.value.selection) {
            is EditorSelection.Video -> mutateProject(recordHistory = !isDragging) { project ->
                project.copy(
                    videoClips = project.videoClips.map {
                        if (it.id == sel.clipId) it.copy(volume = safeVolume, isMuted = false) else it
                    }
                )
            }
            is EditorSelection.Audio -> mutateProject(recordHistory = !isDragging) { project ->
                project.copy(
                    audioClips = project.audioClips.map {
                        if (it.id == sel.clipId) it.copy(volume = safeVolume, isMuted = false) else it
                    }
                )
            }
            else -> Unit
        }
    }

    fun toggleSelectedClipMute() {
        when (val sel = _uiState.value.selection) {
            is EditorSelection.Video -> mutateProject { project ->
                project.copy(
                    videoClips = project.videoClips.map {
                        if (it.id == sel.clipId) it.copy(isMuted = !it.isMuted) else it
                    }
                )
            }
            is EditorSelection.Audio -> mutateProject { project ->
                project.copy(
                    audioClips = project.audioClips.map {
                        if (it.id == sel.clipId) it.copy(isMuted = !it.isMuted) else it
                    }
                )
            }
            else -> Unit
        }
    }

    fun deleteSelectedItem() {
        when (val sel = _uiState.value.selection) {
            is EditorSelection.Video -> {
                mutateProject { project ->
                    project.copy(
                        videoClips = AutoStretchEngine.deleteVideoClipAndRipple(
                            project.videoClips,
                            sel.clipId
                        )
                    )
                }
                clearSelection()
                recomputePauses()
            }
            is EditorSelection.Audio -> {
                mutateProject { project ->
                    project.copy(audioClips = project.audioClips.filterNot { it.id == sel.clipId })
                }
                clearSelection()
                recomputePauses()
            }
            is EditorSelection.Text -> {
                mutateProject { project ->
                    project.copy(textOverlays = project.textOverlays.filterNot { it.id == sel.overlayId })
                }
                clearSelection()
            }
            EditorSelection.None -> Unit
        }
    }

    fun addMarkerAtPlayhead() {
        val timeMs = _uiState.value.playheadMs
        val duplicate = _uiState.value.project.markers.any { abs(it.timestampMs - timeMs) < 30L }
        if (duplicate) {
            postStatus("Marker already exists near this timestamp")
            return
        }
        mutateProject { project ->
            val updated = (project.markers + Marker(timestampMs = timeMs))
                .sortedBy { it.timestampMs }
            project.copy(markers = updated)
        }
    }

    fun moveMarker(markerId: String, newTimestampMs: Long, isDragging: Boolean = true) {
        val maxMs = _uiState.value.project.totalDurationMs.coerceAtLeast(newTimestampMs)
        val clamped = newTimestampMs.coerceIn(0L, maxMs)
        mutateProject(recordHistory = !isDragging) { project ->
            val updated = project.markers
                .map { if (it.id == markerId) it.copy(timestampMs = clamped) else it }
                .sortedBy { it.timestampMs }
            project.copy(markers = updated)
        }
    }

    fun removeMarker(markerId: String) {
        mutateProject { project ->
            project.copy(markers = project.markers.filterNot { it.id == markerId })
        }
        postStatus("Marker removed (tap Undo to restore)")
    }

    fun onWaveformDecoded(uri: Uri, waveform: WaveformData) {
        _uiState.update { state ->
            state.copy(waveforms = state.waveforms + (uri to waveform))
        }
        recomputePauses()
    }

    fun updateSilenceThresholdDb(thresholdDb: Float) {
        val clamped = thresholdDb.coerceIn(
            TimelineConstants.MIN_PAUSE_THRESHOLD_DB,
            TimelineConstants.MAX_PAUSE_THRESHOLD_DB
        )
        mutateProject(recordHistory = false) { project ->
            project.copy(
                waveformSettings = project.waveformSettings.copy(silenceThresholdDb = clamped)
            )
        }
        recomputePauses()
    }

    fun updateWaveBoost(boost: Float) {
        val clamped = boost.coerceIn(
            TimelineConstants.MIN_WAVE_BOOST,
            TimelineConstants.MAX_WAVE_BOOST
        )
        mutateProject(recordHistory = false) { project ->
            project.copy(
                waveformSettings = project.waveformSettings.copy(waveBoost = clamped)
            )
        }
    }

    fun jumpToNextPause() {
        val state = _uiState.value
        val next = state.detectedPauses.firstOrNull { it.midpointMs > state.playheadMs + 25L }
            ?: state.detectedPauses.firstOrNull()
        if (next == null) {
            postStatus("No pauses detected at current sensitivity")
            return
        }
        _uiState.update { it.copy(playheadMs = next.midpointMs, isPlaying = false) }
    }

    fun autoMarkAllPauses() {
        val pauses = _uiState.value.detectedPauses
        if (pauses.isEmpty()) {
            postStatus("No pauses detected to mark")
            return
        }
        mutateProject { project ->
            val existingUserMarkers = project.markers.filter { it.source == MarkerSource.USER }
            val pauseMarkers = pauses.map { pause ->
                Marker(
                    timestampMs = pause.midpointMs,
                    label = "Pause",
                    source = MarkerSource.AUTO_PAUSE
                )
            }
            project.copy(
                markers = (existingUserMarkers + pauseMarkers).sortedBy { it.timestampMs }
            )
        }
        postStatus("Placed ${pauses.size} pause markers")
    }

    fun beginEditTransaction() {
        undoRedoManager.beginTransaction(_uiState.value.project)
    }

    fun commitEditTransaction() {
        undoRedoManager.commitTransaction(_uiState.value.project)
        _uiState.update {
            it.copy(
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo
            )
        }
        recomputePauses()
    }

    fun undo() {
        val restored = undoRedoManager.undo(_uiState.value.project) ?: return
        _uiState.update {
            it.copy(
                project = restored,
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo,
                statusMessage = "Undone"
            )
        }
        recomputePauses()
    }

    fun redo() {
        val restored = undoRedoManager.redo(_uiState.value.project) ?: return
        _uiState.update {
            it.copy(
                project = restored,
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo,
                statusMessage = "Redone"
            )
        }
        recomputePauses()
    }

    fun updateExportState(exportState: ExportState) {
        _uiState.update { it.copy(exportState = exportState) }
    }

    fun showMessage(message: String) {
        postStatus(message)
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun mutateProject(
        recordHistory: Boolean = true,
        transform: (TimelineProject) -> TimelineProject
    ) {
        _uiState.update { state ->
            val updated = transform(state.project)
            if (updated == state.project) return@update state
            if (recordHistory) {
                undoRedoManager.pushSnapshot(state.project)
            }
            state.copy(
                project = updated,
                playheadMs = state.playheadMs.coerceIn(0L, updated.totalDurationMs.coerceAtLeast(0L)),
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo
            )
        }
    }

    private fun postStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    private fun recomputePauses() {
        val state = _uiState.value
        val settings = state.project.waveformSettings
        val thresholdDb = settings.silenceThresholdDb
        val minPauseMs = settings.minPauseDurationMs

        val pauses = mutableListOf<PauseSegment>()

        val voiceClips = state.project.audioClips.filter { it.trackType == AudioTrackType.VOICEOVER && !it.isMuted }
        if (voiceClips.isNotEmpty()) {
            voiceClips.forEach { clip ->
                val wf = state.waveforms[clip.uri] ?: return@forEach
                pauses += detectPausesForWindow(
                    waveform = wf,
                    sourceStartMs = clip.sourceStartMs,
                    sourceEndMs = clip.sourceEndMs,
                    timelineStartMs = clip.timelineStartMs,
                    speed = clip.speed,
                    thresholdDb = thresholdDb,
                    minPauseMs = minPauseMs
                )
            }
        } else {
            state.project.videoClips.filterNot { it.isMuted }.forEach { clip ->
                val wf = state.waveforms[clip.uri] ?: return@forEach
                pauses += detectPausesForWindow(
                    waveform = wf,
                    sourceStartMs = clip.sourceStartMs,
                    sourceEndMs = clip.sourceEndMs,
                    timelineStartMs = clip.timelineStartMs,
                    speed = clip.speed,
                    thresholdDb = thresholdDb,
                    minPauseMs = minPauseMs
                )
            }
        }

        _uiState.update { it.copy(detectedPauses = pauses.sortedBy { p -> p.startMs }) }
    }

    private fun detectPausesForWindow(
        waveform: WaveformData,
        sourceStartMs: Long,
        sourceEndMs: Long,
        timelineStartMs: Long,
        speed: Float,
        thresholdDb: Float,
        minPauseMs: Long
    ): List<PauseSegment> {
        if (waveform.bucketCount == 0 || waveform.bucketDurationMs <= 0) return emptyList()
        val startIdx = (sourceStartMs / waveform.bucketDurationMs).toInt().coerceIn(0, waveform.bucketCount - 1)
        val endIdx = (sourceEndMs / waveform.bucketDurationMs).toInt().coerceIn(startIdx, waveform.bucketCount - 1)

        val result = mutableListOf<PauseSegment>()
        var runStartIdx = -1
        var dbSum = 0f
        var dbCount = 0

        for (i in startIdx..endIdx) {
            val amp = waveform.rms[i].coerceAtLeast(1e-5f)
            val db = 20f * log10(amp)
            if (db <= thresholdDb) {
                if (runStartIdx == -1) {
                    runStartIdx = i
                    dbSum = 0f
                    dbCount = 0
                }
                dbSum += db
                dbCount++
            } else if (runStartIdx != -1) {
                emitIfLongEnough(
                    result, runStartIdx, i - 1, dbSum / dbCount,
                    waveform.bucketDurationMs, sourceStartMs, timelineStartMs, speed, minPauseMs
                )
                runStartIdx = -1
            }
        }

        if (runStartIdx != -1) {
            emitIfLongEnough(
                result, runStartIdx, endIdx, dbSum / dbCount,
                waveform.bucketDurationMs, sourceStartMs, timelineStartMs, speed, minPauseMs
            )
        }
        return result
    }

    private fun emitIfLongEnough(
        target: MutableList<PauseSegment>,
        startBucket: Int,
        endBucket: Int,
        avgDb: Float,
        bucketMs: Int,
        sourceStartMs: Long,
        timelineStartMs: Long,
        speed: Float,
        minPauseMs: Long
    ) {
        val sourceRunStart = startBucket.toLong() * bucketMs
        val sourceRunEnd = (endBucket + 1L) * bucketMs
        val timelineRunStart = (timelineStartMs + ((sourceRunStart - sourceStartMs) / speed).toLong())
            .coerceAtLeast(timelineStartMs)
        val timelineRunEnd = timelineStartMs + ((sourceRunEnd - sourceStartMs) / speed).toLong()
        if (timelineRunEnd - timelineRunStart >= minPauseMs) {
            target.add(PauseSegment(timelineRunStart, timelineRunEnd, avgDb))
        }
    }
}
