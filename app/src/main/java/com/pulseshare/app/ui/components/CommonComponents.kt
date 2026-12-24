package com.pulseshare.app.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pulseshare.app.R
import com.pulseshare.app.core.util.Formatters
import com.pulseshare.app.data.model.ActiveTransfer
import com.pulseshare.app.data.model.TransferDirection
import com.pulseshare.app.data.model.TransferStatus
import com.pulseshare.app.ui.theme.PulseCyan
import com.pulseshare.app.ui.theme.PulseEmerald
import com.pulseshare.app.ui.theme.PulseError
import com.pulseshare.app.ui.theme.PulseViolet

@Composable
fun RadarPulseView(
    centerIcon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    active: Boolean = true
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val p1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "p1"
    )
    val p2 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, delayMillis = 730, easing = LinearEasing), RepeatMode.Restart),
        label = "p2"
    )
    val p3 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, delayMillis = 1460, easing = LinearEasing), RepeatMode.Restart),
        label = "p3"
    )

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val maxR = this.size.minDimension / 2f
            if (active) {
                listOf(p1, p2, p3).forEach { progress ->
                    val r = maxR * (0.28f + 0.72f * progress)
                    val alpha = (1f - progress) * 0.55f
                    drawCircle(
                        color = PulseCyan.copy(alpha = alpha),
                        radius = r,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }
            } else {
                drawCircle(
                    color = PulseCyan.copy(alpha = 0.25f),
                    radius = maxR * 0.7f,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
        Box(
            modifier = Modifier
                .size(size * 0.36f)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(PulseCyan, PulseViolet))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = centerIcon,
                contentDescription = null,
                tint = Color(0xFF06101F),
                modifier = Modifier.size(size * 0.18f)
            )
        }
    }
}

@Composable
fun ActiveTransferCard(transfer: ActiveTransfer, modifier: Modifier = Modifier) {
    val statusColor = when (transfer.status) {
        TransferStatus.COMPLETED -> PulseEmerald
        TransferStatus.FAILED, TransferStatus.CANCELLED -> PulseError
        else -> MaterialTheme.colorScheme.primary
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (transfer.status) {
                            TransferStatus.COMPLETED -> Icons.Default.CheckCircle
                            TransferStatus.FAILED, TransferStatus.CANCELLED -> Icons.Default.Error
                            else -> if (transfer.direction == TransferDirection.SENT) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward
                        },
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = transfer.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(transfer.peerName)
                            append(" • ")
                            append(Formatters.formatBytes(transfer.bytesTransferred))
                            append(" / ")
                            append(Formatters.formatBytes(transfer.fileSize))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (transfer.encrypted) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Encrypted",
                        tint = PulseEmerald,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = {
                    if (transfer.status == TransferStatus.COMPLETED) 1f else transfer.progress
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = statusColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = transfer.errorMessage ?: when (transfer.status) {
                        TransferStatus.QUEUED -> stringResource(R.string.status_queued)
                        TransferStatus.CONNECTING -> stringResource(R.string.status_connecting)
                        TransferStatus.VERIFYING -> stringResource(R.string.status_verifying)
                        TransferStatus.COMPLETED -> stringResource(if (transfer.sha256Verified) R.string.status_verified else R.string.status_completed)
                        TransferStatus.FAILED -> stringResource(R.string.status_failed)
                        TransferStatus.CANCELLED -> stringResource(R.string.status_cancelled)
                        else -> "${(transfer.progress * 100).toInt()}% • ${Formatters.formatSpeed(transfer.speedBytesPerSec)}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor
                )
                if (transfer.status == TransferStatus.IN_PROGRESS) {
                    Text(
                        text = stringResource(R.string.eta_value, Formatters.formatEta(transfer.etaSeconds)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Overall progress of the current batch, with cancel while running and clear once done. */
@Composable
fun TransferSummaryCard(
    transfers: List<ActiveTransfer>,
    onCancel: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val running = transfers.any { it.isRunning }
    val done = transfers.count { it.status == TransferStatus.COMPLETED }
    val total = transfers.sumOf { it.fileSize }
    val moved = transfers.sumOf {
        if (it.status == TransferStatus.COMPLETED) it.fileSize else it.bytesTransferred
    }
    val speed = transfers.filter { it.status == TransferStatus.IN_PROGRESS }.sumOf { it.speedBytesPerSec }
    val fraction = if (total > 0L) (moved.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.summary_files, done, transfers.size),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(onClick = if (running) onCancel else onClear) {
                    Text(stringResource(if (running) R.string.action_cancel else R.string.action_clear))
                }
            }
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(99.dp)),
                color = PulseCyan
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = buildString {
                    append("${(fraction * 100).toInt()}% • ")
                    append("${Formatters.formatBytes(moved)} / ${Formatters.formatBytes(total)}")
                    if (speed > 0L) {
                        append(" • ${Formatters.formatSpeed(speed)}")
                        append(" • ${Formatters.formatEta((total - moved).coerceAtLeast(0L) / speed)}")
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun QrCodeCard(bitmap: Bitmap?, subtitle: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (bitmap != null) {
                Box(
                    modifier = Modifier
                        .size(200.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "QR Code",
                        modifier = Modifier.size(180.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    color: Color = PulseCyan,
    icon: ImageVector? = Icons.Default.Shield
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}
