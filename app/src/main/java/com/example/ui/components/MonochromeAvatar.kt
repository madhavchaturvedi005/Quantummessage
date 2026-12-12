package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight

@Composable
fun MonochromeAvatar(
    avatarId: Int,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp
) {
    val bg = MaterialTheme.colorScheme.surfaceVariant
    val fg = MaterialTheme.colorScheme.onSurface

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .testTag("monochrome_avatar_$avatarId"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.6f)) {
            val w = this.size.width
            val h = this.size.height

            when (avatarId % 6) {
                0 -> { // Concentric rings
                    drawCircle(color = fg, radius = w * 0.45f, style = Stroke(width = 2.dp.toPx()))
                    drawCircle(color = fg, radius = w * 0.25f, style = Stroke(width = 2.dp.toPx()))
                    drawCircle(color = fg, radius = w * 0.08f)
                }
                1 -> { // Crosshatch lattice
                    drawLine(color = fg, start = Offset(0f, 0f), end = Offset(w, h), strokeWidth = 2.dp.toPx())
                    drawLine(color = fg, start = Offset(w, 0f), end = Offset(0f, h), strokeWidth = 2.dp.toPx())
                    drawCircle(color = fg, radius = w * 0.2f, style = Stroke(width = 2.dp.toPx()))
                }
                2 -> { // Dual Nodes
                    drawCircle(color = fg, center = Offset(w * 0.3f, h * 0.5f), radius = w * 0.2f)
                    drawCircle(color = fg, center = Offset(w * 0.7f, h * 0.5f), radius = w * 0.2f, style = Stroke(width = 2.dp.toPx()))
                    drawLine(color = fg, start = Offset(w * 0.3f, h * 0.5f), end = Offset(w * 0.7f, h * 0.5f), strokeWidth = 2.dp.toPx())
                }
                3 -> { // Geometric Diamond
                    drawRect(color = fg, topLeft = Offset(w * 0.25f, h * 0.25f), size = Size(w * 0.5f, h * 0.5f), style = Stroke(width = 2.dp.toPx()))
                    drawCircle(color = fg, center = Offset(w * 0.5f, h * 0.5f), radius = w * 0.12f)
                }
                4 -> { // Quantum Hex Mesh
                    drawCircle(color = fg, center = Offset(w * 0.5f, h * 0.3f), radius = w * 0.15f)
                    drawCircle(color = fg, center = Offset(w * 0.25f, h * 0.7f), radius = w * 0.15f)
                    drawCircle(color = fg, center = Offset(w * 0.75f, h * 0.7f), radius = w * 0.15f)
                    drawLine(color = fg, start = Offset(w * 0.5f, h * 0.3f), end = Offset(w * 0.25f, h * 0.7f), strokeWidth = 1.5.dp.toPx())
                    drawLine(color = fg, start = Offset(w * 0.5f, h * 0.3f), end = Offset(w * 0.75f, h * 0.7f), strokeWidth = 1.5.dp.toPx())
                }
                else -> { // Solid Node Core
                    drawCircle(color = fg, radius = w * 0.35f)
                }
            }
        }
    }
}


@Composable
fun GroupAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp
) {
    val initials = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        .take(2).joinToString("") { it.first().uppercase() }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .testTag("group_avatar"),
        contentAlignment = Alignment.Center
    ) {
        if (initials.isBlank()) {
            Icon(
                Icons.Default.Groups,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.55f)
            )
        } else {
            Text(
                text = initials,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.36f).sp
            )
        }
    }
}
