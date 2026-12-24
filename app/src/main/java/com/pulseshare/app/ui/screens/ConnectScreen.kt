package com.pulseshare.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pulseshare.app.R
import com.pulseshare.app.data.model.ActiveTransfer
import com.pulseshare.app.data.model.DevicePeer
import com.pulseshare.app.data.model.PeerTransport
import com.pulseshare.app.ui.components.ActiveTransferCard
import com.pulseshare.app.ui.components.RadarPulseView
import com.pulseshare.app.ui.components.StatusPill
import com.pulseshare.app.ui.theme.PulseCyan
import com.pulseshare.app.ui.theme.PulseViolet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    peers: List<DevicePeer>,
    activeTransfers: List<ActiveTransfer>,
    defaultPin: String,
    wifiDirectStatus: String?,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onSendToPeer: (DevicePeer, String) -> Unit,
    onSendManual: (host: String, pin: String) -> Unit,
    onQrScanned: (String) -> Unit,
    onBack: () -> Unit
) {
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(onQrScanned)
    }
    val scanPrompt = stringResource(R.string.scan_prompt)
    var manualIp by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf(defaultPin) }

    DisposableEffect(Unit) {
        onStartDiscovery()
        onDispose { onStopDiscovery() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.connect_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = onStartDiscovery) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.rescan_btn))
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    RadarPulseView(centerIcon = Icons.Default.Radar, size = 156.dp, active = true)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.radar_scanning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    wifiDirectStatus?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(text = it, style = MaterialTheme.typography.labelMedium, color = PulseCyan)
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        scanner.launch(
                            ScanOptions()
                                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                .setPrompt(scanPrompt)
                                .setBeepEnabled(false)
                                .setOrientationLocked(false)
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.scan_to_send), style = MaterialTheme.typography.titleMedium)
                }
            }

            item {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 6) pinInput = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.pin_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Text(
                    text = stringResource(R.string.nearby_devices),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (peers.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Text(
                            text = stringResource(R.string.no_peers_yet),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(peers, key = { it.id }) { peer ->
                    PeerCard(peer = peer, onClick = { onSendToPeer(peer, pinInput) })
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(18.dp)),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.manual_ip_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            label = { Text(stringResource(R.string.manual_ip_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onSendManual(manualIp, pinInput) },
                            enabled = manualIp.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.connect_btn))
                        }
                    }
                }
            }

            if (activeTransfers.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.active_transfers),
                        style = MaterialTheme.typography.titleMedium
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

@Composable
private fun PeerCard(peer: DevicePeer, onClick: () -> Unit) {
    val isWfd = peer.transport == PeerTransport.WIFI_DIRECT
    val badgeColor = if (isWfd) PulseViolet else PulseCyan
    val badgeLabel = stringResource(if (isWfd) R.string.peer_wifi_direct else R.string.peer_lan)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, badgeColor.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(badgeColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Devices, contentDescription = null, tint = badgeColor)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = peer.name, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${peer.host}:${peer.port}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        StatusPill(label = badgeLabel, color = badgeColor, icon = null)
    }
}
