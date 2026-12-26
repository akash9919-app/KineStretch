package com.kinestretch.editor.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kinestretch.editor.domain.model.AspectRatio
import com.kinestretch.editor.domain.model.EditorSelection
import com.kinestretch.editor.domain.model.TimelineConstants
import com.kinestretch.editor.ui.components.ContextualInspector
import com.kinestretch.editor.ui.components.LeftToolbar
import com.kinestretch.editor.ui.components.QuickActionWheel
import com.kinestretch.editor.ui.components.TimelineCanvas
import com.kinestretch.editor.ui.components.VideoPreviewMonitor
import com.kinestretch.editor.ui.theme.EditorColors
import com.kinestretch.editor.ui.viewmodel.TimelineViewModel
import java.util.Locale

@Composable
fun EditorScreen(
    viewModel: TimelineViewModel,
    filmstripFrameProvider: (Uri, Long) -> ImageBitmap?,
    videoSurface: @Composable () -> Unit,
    onPickVideo: () -> Unit,
    onPickAudio: () -> Unit,
    onRecordVoiceover: () -> Unit,
    onExport: () -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAddTextDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeStatusMessage()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EditorColors.Background)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            LeftToolbar(
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                isTimelineExpanded = state.isTimelineExpanded,
                onBack = onBack,
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onOpenSettings = { showSettingsDialog = true },
                onToggleExpandTimeline = viewModel::toggleTimelineExpanded,
                onExport = onExport
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                val topWeight = if (state.isTimelineExpanded) 0.28f else 0.52f
                val bottomWeight = 1f - topWeight

                Row(
                    modifier = Modifier
                        .weight(topWeight)
                        .fillMaxWidth()
                ) {
                    val activeOverlays = remember(state.project.textOverlays, state.playheadMs) {
                        state.project.textOverlays.filter {
                            state.playheadMs in it.timelineStartMs..it.timelineEndMs
                        }
                    }

                    VideoPreviewMonitor(
                        aspectRatio = state.project.aspectRatio,
                        playheadMs = state.playheadMs,
                        totalDurationMs = state.project.totalDurationMs,
                        isPlaying = state.isPlaying,
                        activeOverlays = activeOverlays,
                        pauseCount = state.detectedPauses.size,
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onAddMarker = viewModel::addMarkerAtPlayhead,
                        onJumpNextPause = viewModel::jumpToNextPause,
                        onAutoMarkPauses = viewModel::autoMarkAllPauses,
                        videoSurface = videoSurface,
                        modifier = Modifier.weight(0.65f)
                    )

                    if (state.selection == EditorSelection.None) {
                        QuickActionWheel(
                            onPickMedia = onPickVideo,
                            onAddLayer = { showAddTextDialog = true },
                            onPickAudio = onPickAudio,
                            onRecordVoiceover = onRecordVoiceover,
                            onCenterPlay = viewModel::togglePlayPause,
                            modifier = Modifier.weight(0.35f)
                        )
                    } else {
                        ContextualInspector(
                            selectedVideo = state.selectedVideoClip,
                            selectedAudio = state.selectedAudioClip,
                            selectedText = state.selectedTextOverlay,
                            autoFitToMarkerEnabled = state.project.autoFitToMarkerEnabled,
                            onClose = viewModel::clearSelection,
                            onSplit = viewModel::splitSelectedClip,
                            onToggleAutoFit = viewModel::toggleAutoFitToMarker,
                            onBeginDrag = viewModel::beginEditTransaction,
                            onCommitDrag = viewModel::commitEditTransaction,
                            onSpeedChange = { viewModel.updateSelectedClipSpeed(it, isDragging = true) },
                            onVolumeChange = { viewModel.updateSelectedClipVolume(it, isDragging = true) },
                            onToggleMute = viewModel::toggleSelectedClipMute,
                            onDelete = viewModel::deleteSelectedItem,
                            modifier = Modifier.weight(0.35f)
                        )
                    }
                }

                TimelineCanvas(
                    project = state.project,
                    playheadMs = state.playheadMs,
                    pixelsPerSecond = state.pixelsPerSecond,
                    selection = state.selection,
                    waveforms = state.waveforms,
                    detectedPauses = state.detectedPauses,
                    filmstripFrameProvider = filmstripFrameProvider,
                    onScrubTo = viewModel::onScrubTo,
                    onZoomBy = viewModel::onZoomBy,
                    onSelectVideo = viewModel::selectVideoClip,
                    onSelectAudio = viewModel::selectAudioClip,
                    onSelectText = viewModel::selectTextOverlay,
                    onClearSelection = viewModel::clearSelection,
                    onBeginEditTransaction = viewModel::beginEditTransaction,
                    onCommitEditTransaction = viewModel::commitEditTransaction,
                    onMoveMarker = { id, ms -> viewModel.moveMarker(id, ms, isDragging = true) },
                    onRemoveMarker = viewModel::removeMarker,
                    onTrimSelectedVideo = { start, end ->
                        viewModel.trimSelectedVideoClip(start, end, isDragging = true)
                    },
                    modifier = Modifier
                        .weight(bottomWeight)
                        .fillMaxWidth()
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        )
    }

    if (showSettingsDialog) {
        val wfSettings = state.project.waveformSettings
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Editor & Waveform Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Aspect Ratio", fontSize = 12.sp, color = EditorColors.TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AspectRatio.entries.forEach { ratio ->
                            FilterChip(
                                selected = state.project.aspectRatio == ratio,
                                onClick = { viewModel.setAspectRatio(ratio) },
                                label = { Text(ratio.label) }
                            )
                        }
                    }

                    Text(
                        String.format(Locale.US, "Pause Sensitivity: %.0f dB", wfSettings.silenceThresholdDb),
                        fontSize = 12.sp
                    )
                    Slider(
                        value = wfSettings.silenceThresholdDb,
                        onValueChange = viewModel::updateSilenceThresholdDb,
                        valueRange = TimelineConstants.MIN_PAUSE_THRESHOLD_DB..TimelineConstants.MAX_PAUSE_THRESHOLD_DB
                    )

                    Text(
                        String.format(Locale.US, "Wave Boost: %.1fx", wfSettings.waveBoost),
                        fontSize = 12.sp
                    )
                    Slider(
                        value = wfSettings.waveBoost,
                        onValueChange = viewModel::updateWaveBoost,
                        valueRange = TimelineConstants.MIN_WAVE_BOOST..TimelineConstants.MAX_WAVE_BOOST
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("Done") }
            }
        )
    }

    if (showAddTextDialog) {
        var textInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            title = { Text("Add Text Overlay") },
            text = {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    label = { Text("Caption / Title") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.addTextOverlay(textInput)
                        showAddTextDialog = false
                    }
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddTextDialog = false }) { Text("Cancel") }
            }
        )
    }
}
