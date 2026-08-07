package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Message delivery status icon rendered strictly in monochrome shapes:
 * - SENDING: Outlined circle
 * - DELIVERED: Filled circle
 * - READ: Filled circle with outer ring
 */
@Composable
fun MessageDeliveryStatusIcon(
    status: String,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    Canvas(
        modifier = modifier
            .size(size)
            .testTag("delivery_status_$status")
    ) {
        val w = this.size.width
        val h = this.size.height
        val center = Offset(w / 2f, h / 2f)
        val radius = (w / 2f) - 2.dp.toPx()

        when (status.uppercase()) {
            "SENDING" -> {
                // Outlined circle
                drawCircle(
                    color = color,
                    center = center,
                    radius = radius,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
            "DELIVERED" -> {
                // Filled circle
                drawCircle(
                    color = color,
                    center = center,
                    radius = radius * 0.7f
                )
            }
            "READ" -> {
                // Filled circle with ring
                drawCircle(
                    color = color,
                    center = center,
                    radius = radius,
                    style = Stroke(width = 1.2.dp.toPx())
                )
                drawCircle(
                    color = color,
                    center = center,
                    radius = radius * 0.5f
                )
            }
            else -> { // Default outlined
                drawCircle(
                    color = color,
                    center = center,
                    radius = radius,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }
    }
}

/**
 * Unread indicator dot: Small filled monochrome dot.
 */
@Composable
fun UnreadDot(
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    color: Color = MaterialTheme.colorScheme.primary
) {
    Canvas(
        modifier = modifier
            .size(size)
            .testTag("unread_dot")
    ) {
        drawCircle(color = color, radius = this.size.width / 2f)
    }
}

/**
 * Mesh Hop Indicator: Displays hop count as plain monochrome text + thin node icon
 */
@Composable
fun MeshHopIndicator(
    hopCount: Int,
    isDirect: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.testTag("mesh_hop_indicator")
    ) {
        Canvas(modifier = Modifier.size(10.dp)) {
            val r = size.width / 2f
            if (isDirect) {
                // Solid dot for direct
                drawCircle(color = Color.Gray, radius = r * 0.8f)
            } else {
                // Hollow ring for relayed
                drawCircle(color = Color.Gray, radius = r * 0.8f, style = Stroke(width = 1.5.dp.toPx()))
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = if (isDirect) "Direct" else "$hopCount hops",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
