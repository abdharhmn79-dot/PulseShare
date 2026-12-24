package com.pulseshare.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pulseshare.app.core.util.PermissionHelper
import com.pulseshare.app.ui.navigation.AppNavigation
import com.pulseshare.app.ui.theme.PulseShareTheme
import com.pulseshare.app.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var hasPermissions by mutableStateOf(false)
    private var openConnectFromShare by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermissions = PermissionHelper.hasDiscoveryPermission(this)
        viewModel.loadCategory(viewModel.selectedCategory.value)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasPermissions = PermissionHelper.hasDiscoveryPermission(this)
        // Only on a real launch, or a recreated activity would add the files again.
        if (savedInstanceState == null) handleIncomingShareIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            PulseShareTheme(darkTheme = settings.darkTheme) {
                AppNavigation(
                    viewModel = viewModel,
                    hasPermissions = hasPermissions,
                    onRequestPermissions = {
                        permissionLauncher.launch(PermissionHelper.allRequiredPermissions())
                    },
                    openConnectImmediately = openConnectFromShare,
                    onConsumedOpenConnect = { openConnectFromShare = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) uris.add(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (!list.isNullOrEmpty()) uris.addAll(list)
            }
        }
        if (uris.isNotEmpty()) {
            viewModel.addUrisToSendSelection(uris)
            openConnectFromShare = true
        }
    }
}
