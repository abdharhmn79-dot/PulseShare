package com.pulseshare.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulseshare.app.R
import com.pulseshare.app.core.discovery.HotspotInfo
import com.pulseshare.app.data.model.ActiveTransfer
import com.pulseshare.app.ui.components.ActiveTransferCard
import com.pulseshare.app.ui.components.TransferSummaryCard
import com.pulseshare.app.ui.components.QrCodeCard
import com.pulseshare.app.ui.components.RadarPulseView
import com.pulseshare.app.ui.components.StatusPill
import com.pulseshare.app.ui.theme.PulseCyan
import com.pulseshare.app.ui.theme.PulseEmerald

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveScreen(
    localIp: String,
    port: Int,
    pairingPin: String,
    isReceiving: Boolean,
    hotspotInfo: HotspotInfo?,
    hotspotError: String?,
    qrBitmap: Bitmap?,
    activeTransfers: List<ActiveTransfer>,
    onStartReceiving: () -> Unit,
    onStopReceiving: () -> Unit,
    onRegeneratePin: () -> Unit,
    onToggleHotspot: () -> Unit,
    onCancelTransfers: () -> Unit,
    onClearTransfers: () -> Unit,
    onBack: () -> Unit
) {
    DisposableEffect(Unit) {
        onStartReceiving()
        onDispose { onStopReceiving() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.receive_screen_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = onRegeneratePin) {
                        Icon(Icons.Default.Refresh, contentDescription = "New PIN")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                RadarPulseView(
                    centerIcon = Icons.Default.ArrowDownward,
                    size = 132.dp,
                    active = isReceiving
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.receive_waiting),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = stringResource(R.string.saved_to),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.pairing_pin),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = pairingPin,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                color = PulseCyan,
                                letterSpacing = 4.sp
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = stringResource(R.string.device_ip),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "$localIp:$port",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }

            item {
                QrCodeCard(
                    bitmap = qrBitmap,
                    subtitle = "$localIp:$port • PIN $pairingPin"
                )
            }

            item {
                if (hotspotInfo != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(label = stringResource(R.string.hotspot_active), color = PulseEmerald)
                            Text("SSID: ${hotspotInfo.ssid}", style = MaterialTheme.typography.titleMedium)
                            Text("Password: ${hotspotInfo.password}", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            OutlinedButton(onClick = onToggleHotspot, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.stop_hotspot))
                            }
                        }
                    }
                } else {
                    Button(onClick = onToggleHotspot, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.WifiTethering, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.start_hotspot))
                    }
                    hotspotError?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (activeTransfers.isNotEmpty()) {
                item {
                    TransferSummaryCard(
                        transfers = activeTransfers,
                        onCancel = onCancelTransfers,
                        onClear = onClearTransfers
                    )
                }
                items(activeTransfers, key = { it.id }) { t ->
                    ActiveTransferCard(transfer = t)
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
