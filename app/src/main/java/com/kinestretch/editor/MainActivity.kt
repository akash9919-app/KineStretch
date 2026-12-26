package com.kinestretch.editor

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kinestretch.editor.data.media.ExoPlayerSyncController
import com.kinestretch.editor.data.media.FilmstripExtractor
import com.kinestretch.editor.data.media.Media3ExportEngine
import com.kinestretch.editor.data.media.PcmWaveformExtractor
import com.kinestretch.editor.data.media.VoiceoverRecorder
import com.kinestretch.editor.domain.model.AudioTrackType
import com.kinestretch.editor.domain.model.ExportState
import com.kinestretch.editor.ui.components.VoiceoverRecordingBar
import com.kinestretch.editor.ui.screens.EditorScreen
import com.kinestretch.editor.ui.theme.EditorColors
import com.kinestretch.editor.ui.theme.EditorTheme
import com.kinestretch.editor.ui.viewmodel.TimelineViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: TimelineViewModel by viewModels()

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        setContent {
            EditorTheme {
                EditorHost()
            }
        }
    }

    @OptIn(UnstableApi::class)
    @Composable
    private fun EditorHost() {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()

        val filmstripExtractor = remember { FilmstripExtractor(applicationContext) }
        val filmstripTick by filmstripExtractor.cacheVersion.collectAsStateWithLifecycle()

        val exportEngine = remember { Media3ExportEngine(applicationContext, lifecycleScope) }
        val voiceoverRecorder = remember { VoiceoverRecorder(applicationContext, lifecycleScope) }
        val recordingState by voiceoverRecorder.state.collectAsStateWithLifecycle()

        val playerSync = remember {
            ExoPlayerSyncController(
                context = applicationContext,
                coroutineScope = lifecycleScope,
                onPlayheadTick = viewModel::onPlaybackTick,
                onEndReached = { viewModel.setPlaying(false) }
            )
        }

        // Safely pause playback & stop active mic recording if app is backgrounded
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) {
                    viewModel.setPlaying(false)
                    if (voiceoverRecorder.state.value.isRecording) {
                        voiceoverRecorder.cancelRecording()
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        DisposableEffect(Unit) {
            onDispose {
                playerSync.release()
                filmstripExtractor.release()
                exportEngine.cancel()
                voiceoverRecorder.release()
            }
        }

        LaunchedEffect(uiState.project, uiState.playheadMs, uiState.isPlaying, recordingState.isRecording) {
            playerSync.sync(
                project = uiState.project,
                playheadMs = uiState.playheadMs,
                isPlaying = uiState.isPlaying,
                muteMonitor = recordingState.isRecording
            )
        }

        fun beginLiveVoiceover() {
            val liveState = viewModel.uiState.value
            if (voiceoverRecorder.startRecording(atTimelineMs = liveState.playheadMs)) {
                if (liveState.project.totalDurationMs > 0L) {
                    viewModel.setPlaying(true)
                }
            } else {
                viewModel.showMessage("Could not start microphone recording")
            }
        }

        val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                beginLiveVoiceover()
            } else {
                viewModel.showMessage("Microphone permission denied — enable it in Settings to record voiceover")
            }
        }

        val pickVideoLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                takeReadPermission(uri)
                importVideoUri(uri)
            }
        }

        val pickAudioLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                takeReadPermission(uri)
                importAudioUri(uri, AudioTrackType.VOICEOVER)
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            EditorScreen(
                viewModel = viewModel,
                filmstripFrameProvider = { uri, sourceMs ->
                    @Suppress("UNUSED_EXPRESSION")
                    filmstripTick
                    filmstripExtractor.getFrameOrRequest(uri, sourceMs)
                },
                videoSurface = {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                player = playerSync.videoPlayer
                            }
                        },
                        update = { view ->
                            if (view.player !== playerSync.videoPlayer) {
                                view.player = playerSync.videoPlayer
                            }
                        }
                    )
                },
                onPickVideo = { pickVideoLauncher.launch(arrayOf("video/*")) },
                onPickAudio = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                onRecordVoiceover = {
                    val hasPermission = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED

                    if (hasPermission) {
                        beginLiveVoiceover()
                    } else {
                        recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onExport = {
                    exportEngine.exportTimeline(uiState.project) { exportState ->
                        viewModel.updateExportState(exportState)
                    }
                },
                onBack = { finish() }
            )

            if (recordingState.isRecording) {
                VoiceoverRecordingBar(
                    recordingState = recordingState,
                    onStopAndSave = {
                        viewModel.setPlaying(false)
                        val recorded = voiceoverRecorder.stopRecording()
                        if (recorded == null) {
                            viewModel.showMessage("Recording too short — discarded")
                            return@VoiceoverRecordingBar
                        }
                        lifecycleScope.launch {
                            val exactDurationMs = PcmWaveformExtractor
                                .readDurationMs(applicationContext, recorded.uri)
                                .takeIf { it > 0L } ?: recorded.durationMs

                            viewModel.addAudioClip(
                                uri = recorded.uri,
                                displayName = recorded.displayName,
                                durationMs = exactDurationMs,
                                trackType = AudioTrackType.VOICEOVER,
                                timelineStartMs = recorded.startTimelineMs
                            )
                            PcmWaveformExtractor.extractWaveform(applicationContext, recorded.uri)?.let { wf ->
                                viewModel.onWaveformDecoded(recorded.uri, wf)
                            }
                        }
                    },
                    onCancel = {
                        viewModel.setPlaying(false)
                        voiceoverRecorder.cancelRecording()
                    },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                )
            }

            if (uiState.exportState != ExportState.Idle) {
                ExportStatusOverlay(
                    exportState = uiState.exportState,
                    onCancel = {
                        exportEngine.cancel()
                        viewModel.updateExportState(ExportState.Idle)
                    },
                    onDismiss = { viewModel.updateExportState(ExportState.Idle) }
                )
            }
        }
    }

    private fun importVideoUri(uri: Uri) {
        lifecycleScope.launch {
            val name = resolveFileName(uri) ?: "Video Clip"
            val durationMs = PcmWaveformExtractor.readDurationMs(applicationContext, uri)
            if (durationMs > 0L) {
                viewModel.addVideoClip(uri, name, durationMs)
                PcmWaveformExtractor.extractWaveform(applicationContext, uri)?.let { wf ->
                    viewModel.onWaveformDecoded(uri, wf)
                }
            }
        }
    }

    private fun importAudioUri(uri: Uri, trackType: AudioTrackType) {
        lifecycleScope.launch {
            val name = resolveFileName(uri) ?: "Audio Clip"
            val durationMs = PcmWaveformExtractor.readDurationMs(applicationContext, uri)
            if (durationMs > 0L) {
                viewModel.addAudioClip(uri, name, durationMs, trackType)
                PcmWaveformExtractor.extractWaveform(applicationContext, uri)?.let { wf ->
                    viewModel.onWaveformDecoded(uri, wf)
                }
            }
        }
    }

    private fun takeReadPermission(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    private fun resolveFileName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment
    }
}

@Composable
private fun ExportStatusOverlay(
    exportState: ExportState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.7f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.45f)
                .background(EditorColors.SurfaceElevated, RoundedCornerShape(12.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (exportState) {
                is ExportState.Exporting -> {
                    Text("Exporting MP4 (${(exportState.progress * 100).toInt()}%)", color = EditorColors.TextPrimary)
                    LinearProgressIndicator(
                        progress = { exportState.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = onCancel) { Text("Cancel") }
                }
                is ExportState.Success -> {
                    Text("Saved to Gallery (Movies/KineStretch)", color = EditorColors.TextPrimary)
                    Button(onClick = onDismiss) { Text("Done") }
                }
                is ExportState.Error -> {
                    Text("Export Error: ${exportState.message}", color = EditorColors.AccentRed)
                    Button(onClick = onDismiss) { Text("Close") }
                }
                ExportState.Idle -> Unit
            }
        }
    }
}
