package com.pulseshare.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pulseshare.app.R
import com.pulseshare.app.ui.screens.ConnectScreen
import com.pulseshare.app.ui.screens.HistoryScreen
import com.pulseshare.app.ui.screens.HomeScreen
import com.pulseshare.app.ui.screens.ReceiveScreen
import com.pulseshare.app.ui.screens.SendPickerScreen
import com.pulseshare.app.ui.screens.SettingsScreen
import com.pulseshare.app.ui.screens.WebShareScreen
import com.pulseshare.app.ui.viewmodel.MainViewModel

object Routes {
    const val HOME = "home"
    const val WEBSHARE = "webshare"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val PICKER = "picker"
    const val CONNECT = "connect"
    const val RECEIVE = "receive"
}

private data class BottomNavItem(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector
)

@Composable
fun AppNavigation(
    viewModel: MainViewModel,
    hasPermissions: Boolean,
    onRequestPermissions: () -> Unit,
    openConnectImmediately: Boolean,
    onConsumedOpenConnect: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val totalSent by viewModel.totalSentBytes.collectAsStateWithLifecycle()
    val totalReceived by viewModel.totalReceivedBytes.collectAsStateWithLifecycle()
    val activeTransfers by viewModel.activeTransfers.collectAsStateWithLifecycle()
    val category by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val categoryFiles by viewModel.categoryFiles.collectAsStateWithLifecycle()
    val selectedFiles by viewModel.selectedFiles.collectAsStateWithLifecycle()
    val peers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val localIp by viewModel.localIp.collectAsStateWithLifecycle()
    val pairingPin by viewModel.pairingPin.collectAsStateWithLifecycle()
    val isReceiving by viewModel.isReceiving.collectAsStateWithLifecycle()
    val isWebShareRunning by viewModel.isWebShareRunning.collectAsStateWithLifecycle()
    val hotspotInfo by viewModel.hotspotInfo.collectAsStateWithLifecycle()
    val hotspotError by viewModel.hotspotError.collectAsStateWithLifecycle()
    val wfdStatus by viewModel.wifiDirectStatus.collectAsStateWithLifecycle()
    val receiveQr by viewModel.receiveQrBitmap.collectAsStateWithLifecycle()
    val webShareQr by viewModel.webShareQrBitmap.collectAsStateWithLifecycle()
    val webShareFiles by viewModel.webShareFiles.collectAsStateWithLifecycle()
    val webShareLogs by viewModel.webShareLogs.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val banner by viewModel.statusBanner.collectAsStateWithLifecycle()

    LaunchedEffect(banner) {
        banner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearBanner()
        }
    }

    LaunchedEffect(openConnectImmediately) {
        if (openConnectImmediately) {
            navController.navigate(Routes.CONNECT)
            onConsumedOpenConnect()
        }
    }

    val bottomItems = listOf(
        BottomNavItem(Routes.HOME, R.string.nav_home, Icons.Default.Home),
        BottomNavItem(Routes.WEBSHARE, R.string.nav_webshare, Icons.Default.Language),
        BottomNavItem(Routes.HISTORY, R.string.nav_history, Icons.Default.History),
        BottomNavItem(Routes.SETTINGS, R.string.nav_settings, Icons.Default.Settings)
    )
    val showBottomBar = currentRoute in bottomItems.map { it.route }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomItems.forEach { item ->
                        NavigationBarItem(
                            selected = currentRoute == item.route,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(stringResource(item.labelRes)) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    deviceName = settings.deviceName,
                    totalSentBytes = totalSent,
                    totalReceivedBytes = totalReceived,
                    activeTransfers = activeTransfers,
                    hasPermissions = hasPermissions,
                    onRequestPermissions = onRequestPermissions,
                    onSendClick = { navController.navigate(Routes.PICKER) },
                    onReceiveClick = { navController.navigate(Routes.RECEIVE) },
                    onWebShareClick = { navController.navigate(Routes.WEBSHARE) }
                )
            }

            composable(Routes.PICKER) {
                SendPickerScreen(
                    selectedCategory = category,
                    categoryFiles = categoryFiles,
                    selectedFiles = selectedFiles,
                    onCategorySelected = viewModel::loadCategory,
                    onToggleFile = viewModel::toggleFileSelection,
                    isLoading = isLoading,
                    onSelectAll = viewModel::selectAll,
                    onAddSystemUris = viewModel::addUrisToSendSelection,
                    onContinue = { navController.navigate(Routes.CONNECT) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.CONNECT) {
                ConnectScreen(
                    peers = peers,
                    activeTransfers = activeTransfers,
                    wifiDirectStatus = wfdStatus,
                    onStartDiscovery = viewModel::startDiscovery,
                    onStopDiscovery = viewModel::stopDiscovery,
                    onSendToPeer = viewModel::sendToPeer,
                    onSendManual = viewModel::sendToManualIp,
                    onQrScanned = viewModel::sendFromQr,
                    onCancelTransfers = viewModel::cancelTransfers,
                    onClearTransfers = viewModel::clearFinishedTransfers,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.RECEIVE) {
                ReceiveScreen(
                    localIp = localIp,
                    port = settings.transferPort,
                    pairingPin = pairingPin,
                    isReceiving = isReceiving,
                    hotspotInfo = hotspotInfo,
                    hotspotError = hotspotError,
                    qrBitmap = receiveQr,
                    activeTransfers = activeTransfers,
                    onStartReceiving = viewModel::startReceiving,
                    onStopReceiving = viewModel::stopReceiving,
                    onRegeneratePin = viewModel::regeneratePin,
                    onToggleHotspot = viewModel::toggleHotspot,
                    onCancelTransfers = viewModel::cancelTransfers,
                    onClearTransfers = viewModel::clearFinishedTransfers,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.WEBSHARE) {
                WebShareScreen(
                    localIp = localIp,
                    port = settings.webSharePort,
                    pin = pairingPin,
                    isRunning = isWebShareRunning,
                    qrBitmap = webShareQr,
                    sharedFiles = webShareFiles,
                    logs = webShareLogs,
                    onStartServer = viewModel::startWebShare,
                    onStopServer = viewModel::stopWebShare,
                    onAddFiles = viewModel::addUrisToWebShare,
                    onRemoveFile = viewModel::removeWebShareFile
                )
            }

            composable(Routes.HISTORY) {
                HistoryScreen(
                    items = history,
                    onOpenItem = { viewModel.openFileUri(it.localUri, it.mimeType) },
                    onDeleteItem = viewModel::deleteHistoryItem,
                    onClearAll = viewModel::clearHistory
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    settings = settings,
                    onDeviceNameChange = viewModel::setDeviceName,
                    onEncryptionChange = viewModel::setEncryptionEnabled,
                    onVerifyShaChange = viewModel::setVerifySha256,
                    onChunkSizeChange = viewModel::setChunkSizeKb,
                    onDarkThemeChange = viewModel::setDarkTheme
                )
            }
        }
    }
}
