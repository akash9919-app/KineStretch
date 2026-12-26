package com.kinestretch.editor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinestretch.editor.data.media.VoiceoverRecordingState
import com.kinestretch.editor.ui.theme.EditorColors
import com.kinestretch.editor.ui.theme.formatTimecode

@Composable
fun VoiceoverRecordingBar(
    recordingState: VoiceoverRecordingState,
    onStopAndSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(EditorColors.SurfaceElevated.copy(alpha = 0.96f))
            .border(1.5.dp, EditorColors.AccentRed, RoundedCornerShape(24.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(EditorColors.AccentRed)
        )

        Text(
            text = "REC ${formatTimecode(recordingState.elapsedMs)}",
            color = EditorColors.TextPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )

        Box(
            modifier = Modifier
                .width(96.dp)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(EditorColors.Background)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(recordingState.normalizedLevel.coerceIn(0.05f, 1f))
                    .clip(RoundedCornerShape(5.dp))
                    .background(
                        if (recordingState.normalizedLevel > 0.85f) EditorColors.AccentRed
                        else EditorColors.VoicePeak
                    )
            )
        }

        Button(
            onClick = onStopAndSave,
            colors = ButtonDefaults.buttonColors(containerColor = EditorColors.AccentRed)
        ) {
            Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(16.dp))
            Text(" Stop", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        IconButton(onClick = onCancel, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Cancel", tint = EditorColors.TextSecondary)
        }
    }
}
