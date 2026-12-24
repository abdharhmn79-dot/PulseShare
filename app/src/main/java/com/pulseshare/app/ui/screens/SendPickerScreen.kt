package com.pulseshare.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items as listItems
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pulseshare.app.R
import com.pulseshare.app.core.util.Formatters
import com.pulseshare.app.data.model.FileCategory
import com.pulseshare.app.data.model.ShareableFile
import com.pulseshare.app.ui.theme.PulseCyan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendPickerScreen(
    selectedCategory: FileCategory,
    categoryFiles: List<ShareableFile>,
    selectedFiles: List<ShareableFile>,
    onCategorySelected: (FileCategory) -> Unit,
    onToggleFile: (ShareableFile) -> Unit,
    onAddSystemUris: (List<Uri>) -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit,
    isLoading: Boolean,
    onSelectAll: (List<ShareableFile>) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<ShareableFile?>(null) }
    val visible = remember(categoryFiles, query) {
        val q = query.trim()
        categoryFiles.filter { it.name.contains(q, true) || it.subtitle.contains(q, true) }
    }
    val selectedIds = remember(selectedFiles) { selectedFiles.mapTo(HashSet()) { it.id } }
    val systemPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAddSystemUris(uris)
    }

    val totalBytes = selectedFiles.sumOf { it.sizeBytes }
    val categories = listOf(
        FileCategory.PHOTO to stringResource(R.string.tab_photos),
        FileCategory.VIDEO to stringResource(R.string.tab_videos),
        FileCategory.AUDIO to stringResource(R.string.tab_audio),
        FileCategory.APP to stringResource(R.string.tab_apps),
        FileCategory.DOCUMENT to stringResource(R.string.tab_files)
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.picker_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(
                            R.string.selected_count,
                            selectedFiles.size,
                            Formatters.formatBytes(totalBytes)
                        ),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Button(
                        onClick = onContinue,
                        enabled = selectedFiles.isNotEmpty()
                    ) {
                        Text(stringResource(R.string.continue_to_send))
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ScrollableTabRow(
                selectedTabIndex = categories.indexOfFirst { it.first == selectedCategory }.coerceAtLeast(0),
                edgePadding = 12.dp
            ) {
                categories.forEach { (cat, label) ->
                    Tab(
                        selected = cat == selectedCategory,
                        onClick = { onCategorySelected(cat) },
                        text = { Text(label) }
                    )
                }
            }

            OutlinedButton(
                onClick = { systemPicker.launch(arrayOf("*/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.pick_system_files))
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(stringResource(R.string.search_files)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp)
            )
            TextButton(
                onClick = { onSelectAll(visible) },
                enabled = visible.isNotEmpty(),
                modifier = Modifier.align(Alignment.End).padding(horizontal = 12.dp)
            ) { Text("${stringResource(R.string.select_all)} (${visible.size})") }

            val isMedia = selectedCategory == FileCategory.PHOTO || selectedCategory == FileCategory.VIDEO
            if (visible.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (isLoading) CircularProgressIndicator()
                    else Text(stringResource(R.string.empty_category), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (isMedia) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(108.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(visible, key = { it.id }) { file ->
                        MediaTile(file, file.id in selectedIds, { onToggleFile(file) }, { preview = file })
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listItems(visible, key = { it.id }) { file ->
                        FileRowItem(file, file.id in selectedIds) { onToggleFile(file) }
                    }
                }
            }
        }
    }

    preview?.let { MediaPreview(it) { preview = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaTile(file: ShareableFile, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(
        Modifier.aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        AsyncImage(file.uri, file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (file.category == FileCategory.VIDEO) {
            Icon(Icons.Default.PlayCircle, null, Modifier.align(Alignment.Center).size(34.dp), tint = Color.White)
        }
        val seconds = file.durationMs / 1000
        Text(
            text = if (seconds > 0) "%d:%02d".format(seconds / 60, seconds % 60)
            else Formatters.formatBytes(file.sizeBytes),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                .padding(horizontal = 5.dp, vertical = 1.dp)
        )
        if (selected) {
            Box(Modifier.fillMaxSize().background(PulseCyan.copy(alpha = 0.3f)).border(3.dp, PulseCyan, RoundedCornerShape(10.dp)))
            Icon(Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(6.dp), tint = PulseCyan)
        }
    }
}

@Composable
private fun MediaPreview(file: ShareableFile, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (file.category == FileCategory.VIDEO) {
                AndroidView(
                    factory = { context ->
                        VideoView(context).apply {
                            setMediaController(MediaController(context).also { it.setAnchorView(this) })
                            setVideoURI(file.uri)
                            setOnPreparedListener { start() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().align(Alignment.Center),
                    onRelease = { it.stopPlayback() }
                )
            } else {
                AsyncImage(file.uri, file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopStart).padding(12.dp)) {
                Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White)
            }
        }
    }
}

@Composable
private fun FileRowItem(
    file: ShareableFile,
    selected: Boolean,
    onClick: () -> Unit
) {
    val icon = when (file.category) {
        FileCategory.PHOTO -> Icons.Default.Image
        FileCategory.VIDEO -> Icons.Default.VideoFile
        FileCategory.AUDIO -> Icons.Default.AudioFile
        FileCategory.APP -> Icons.Default.Android
        FileCategory.DOCUMENT -> Icons.Default.Description
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) PulseCyan.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surface
            )
            .border(
                1.dp,
                if (selected) PulseCyan else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (file.category == FileCategory.APP) {
                val context = LocalContext.current
                val appIcon = remember(file.id) {
                    runCatching { context.packageManager.getApplicationIcon(file.id.removePrefix("APP_")) }.getOrNull()
                }
                AsyncImage(appIcon, null, Modifier.fillMaxSize())
            } else {
                Icon(icon, contentDescription = null, tint = PulseCyan)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(Formatters.formatBytes(file.sizeBytes))
                    if (file.subtitle.isNotBlank()) {
                        append(" • ")
                        append(file.subtitle)
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = PulseCyan)
        } else {
            Checkbox(checked = false, onCheckedChange = { onClick() })
        }
    }
}
