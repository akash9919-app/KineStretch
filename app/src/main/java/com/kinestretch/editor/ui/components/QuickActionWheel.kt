package com.kinestretch.editor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinestretch.editor.ui.theme.EditorColors

@Composable
fun QuickActionWheel(
    onPickMedia: () -> Unit,
    onAddLayer: () -> Unit,
    onPickAudio: () -> Unit,
    onRecordVoiceover: () -> Unit,
    onCenterPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EditorColors.Surface),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(168.dp)
                .clip(CircleShape)
                .background(EditorColors.SurfaceElevated)
                .border(2.dp, EditorColors.Border, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            WheelButton(
                icon = Icons.Default.VideoLibrary,
                label = "Media",
                onClick = onPickMedia,
                modifier = Modifier.offset(y = (-54).dp)
            )
            WheelButton(
                icon = Icons.Default.Layers,
                label = "Layer",
                onClick = onAddLayer,
                modifier = Modifier.offset(x = (-56).dp)
            )
            WheelButton(
                icon = Icons.Default.GraphicEq,
                label = "Audio",
                onClick = onPickAudio,
                modifier = Modifier.offset(x = 56.dp)
            )
            WheelButton(
                icon = Icons.Default.Mic,
                label = "Voice",
                onClick = onRecordVoiceover,
                modifier = Modifier.offset(y = 54.dp)
            )

            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(EditorColors.AccentRed)
                    .clickable(onClick = onCenterPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

@Composable
private fun WheelButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .size(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = EditorColors.TextPrimary, modifier = Modifier.size(20.dp))
        Text(label, color = EditorColors.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}
