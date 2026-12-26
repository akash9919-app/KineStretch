package com.kinestretch.editor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinestretch.editor.domain.model.AspectRatio
import com.kinestretch.editor.domain.model.TextOverlay
import com.kinestretch.editor.ui.theme.EditorColors
import com.kinestretch.editor.ui.theme.formatTimecode
import kotlin.math.roundToInt

@Composable
fun VideoPreviewMonitor(
    aspectRatio: AspectRatio,
    playheadMs: Long,
    totalDurationMs: Long,
    isPlaying: Boolean,
    activeOverlays: List<TextOverlay>,
    pauseCount: Int,
    onTogglePlayPause: () -> Unit,
    onAddMarker: () -> Unit,
    onJumpNextPause: () -> Unit,
    onAutoMarkPauses: () -> Unit,
    videoSurface: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(EditorColors.Background)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspectRatio.ratio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black)
                    .border(1.dp, EditorColors.Border, RoundedCornerShape(6.dp))
            ) {
                videoSurface()

                val pxW = constraints.maxWidth.toFloat()
                val pxH = constraints.maxHeight.toFloat()
                activeOverlays.forEach { overlay ->
                    Text(
                        text = overlay.text,
                        color = Color(overlay.textColorArgb),
                        fontSize = overlay.fontSizeSp.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = ((overlay.normalizedX * pxW) - pxW * 0.25f).roundToInt().coerceAtLeast(0),
                                    y = (overlay.normalizedY * pxH).roundToInt().coerceAtLeast(0)
                                )
                            }
                            .background(Color(overlay.backgroundColorArgb), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = EditorColors.TextPrimary
                    )
                }
                Text(
                    text = "${formatTimecode(playheadMs)} / ${formatTimecode(totalDurationMs)}",
                    color = EditorColors.AccentRed,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallActionChip(
                    icon = Icons.Default.BookmarkAdd,
                    label = "Marker",
                    tint = EditorColors.MarkerYellow,
                    onClick = onAddMarker
                )
                SmallActionChip(
                    icon = Icons.Default.SkipNext,
                    label = "Next Pause",
                    tint = EditorColors.WavePeak,
                    onClick = onJumpNextPause
                )
                SmallActionChip(
                    icon = Icons.Default.AutoFixHigh,
                    label = "Auto-Mark ($pauseCount)",
                    tint = EditorColors.AccentRed,
                    onClick = onAutoMarkPauses
                )
            }
        }
    }
}

@Composable
private fun SmallActionChip(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = EditorColors.SurfaceElevated,
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
            Text(label, color = EditorColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}
