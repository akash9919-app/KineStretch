package com.kinestretch.editor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinestretch.editor.domain.model.AudioClip
import com.kinestretch.editor.domain.model.TextOverlay
import com.kinestretch.editor.domain.model.TimelineConstants
import com.kinestretch.editor.domain.model.VideoClip
import com.kinestretch.editor.ui.theme.EditorColors
import java.util.Locale

@Composable
fun ContextualInspector(
    selectedVideo: VideoClip?,
    selectedAudio: AudioClip?,
    selectedText: TextOverlay?,
    autoFitToMarkerEnabled: Boolean,
    onClose: () -> Unit,
    onSplit: () -> Unit,
    onToggleAutoFit: (Boolean) -> Unit,
    onBeginDrag: () -> Unit,
    onCommitDrag: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = selectedVideo?.displayName
        ?: selectedAudio?.displayName
        ?: selectedText?.text?.let { "Text: $it" }
        ?: "Inspector"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(EditorColors.Surface)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                color = EditorColors.MarkerYellow,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = EditorColors.TextSecondary)
            }
        }

        if (selectedVideo != null || selectedAudio != null) {
            Button(
                onClick = onSplit,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = EditorColors.AccentRed)
            ) {
                Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(
                    text = if (selectedVideo != null && autoFitToMarkerEnabled) {
                        "  Split & Auto-Fit"
                    } else {
                        "  Split at Playhead"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (selectedVideo != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Auto-Fit to Marker", color = EditorColors.TextPrimary, fontSize = 12.sp)
                Switch(
                    checked = autoFitToMarkerEnabled,
                    onCheckedChange = onToggleAutoFit
                )
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Speed", color = EditorColors.TextSecondary, fontSize = 11.sp)
                    Text(
                        String.format(Locale.US, "%.2fx", selectedVideo.speed),
                        color = EditorColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = selectedVideo.speed,
                    onValueChange = {
                        onBeginDrag()
                        onSpeedChange(it)
                    },
                    onValueChangeFinished = onCommitDrag,
                    valueRange = TimelineConstants.MIN_SPEED..TimelineConstants.MAX_SPEED
                )
            }
        }

        val volume = selectedVideo?.volume ?: selectedAudio?.volume
        val isMuted = selectedVideo?.isMuted ?: selectedAudio?.isMuted
        if (volume != null && isMuted != null) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Volume (${(volume * 100).toInt()}%)", color = EditorColors.TextSecondary, fontSize = 11.sp)
                    IconButton(onClick = onToggleMute, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                            contentDescription = "Mute",
                            tint = if (isMuted) EditorColors.AccentRed else EditorColors.TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Slider(
                    value = if (isMuted) 0f else volume,
                    onValueChange = {
                        onBeginDrag()
                        onVolumeChange(it)
                    },
                    onValueChangeFinished = onCommitDrag,
                    valueRange = 0f..2f
                )
            }
        }

        OutlinedButton(
            onClick = onDelete,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Delete, contentDescription = null, tint = EditorColors.AccentRed, modifier = Modifier.size(16.dp))
            Text("  Delete", color = EditorColors.AccentRed, fontSize = 12.sp)
        }
    }
}
