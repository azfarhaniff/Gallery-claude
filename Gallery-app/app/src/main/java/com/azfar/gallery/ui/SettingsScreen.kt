package com.azfar.gallery.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import com.azfar.gallery.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Pick { DATE, ROTATION, FOLDER_STYLE, ACTIONS, EXCLUDED, PLAYERS, PICKER }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: GalleryViewModel, onNeedAccess: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by vm.settings.collectAsStateWithLifecycle()
    var pick by remember { mutableStateOf<Pick?>(null) }
    var cacheSize by remember { mutableStateOf<Long?>(null) }
    var cacheRound by remember { mutableIntStateOf(0) }
    LaunchedEffect(cacheRound) {
        cacheSize = withContext(Dispatchers.IO) {
            context.cacheDir.walk().filter { it.isFile }.sumOf { it.length() }
        }
    }

    fun write(uri: android.net.Uri, text: String) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }.isSuccess
            }
            toast(context, if (ok) "Exported" else "Export failed")
        }
    }

    fun read(uri: android.net.Uri, use: (String) -> Unit) {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                }.getOrNull()
            }
            if (text == null) toast(context, "Couldn't read that file") else use(text)
        }
    }

    val exportFavorites = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> if (uri != null) write(uri, vm.favorites.value.joinToString("\n")) }
    val importFavorites = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) read(uri) { vm.importFavorites(it.lines()) }
    }
    val exportSettings = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) write(uri, vm.settings.value.toJson()) }
    val importSettings = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) read(uri, vm::importSettings)
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = {
                IconButton({ vm.go(Screen.Home) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = AppBarSlate,
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
            ),
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Section("General", first = true)
            Entry("Change date and time format", s.dateFormat.pattern) { pick = Pick.DATE }
            Entry("Manage hidden folders") { pick = Pick.EXCLUDED }
            Check("Always show .nomedia and dot files", s.showHidden) {
                if (it && !vm.ops.allowed()) onNeedAccess() else vm.setShowHidden(it)
            }
            Check("Show all files instead of folders on the main screen", s.allFiles) {
                vm.update { copy(allFiles = it) }
            }

            Section("Videos")
            Check("Open videos with another app (VLC, MX Player…)", s.otherVideoPlayer) {
                vm.update { copy(otherVideoPlayer = it) }
            }
            if (s.otherVideoPlayer) {
                Entry("App for each video format", "${s.players.size} remembered") { pick = Pick.PLAYERS }
            }
            Check("Play videos automatically", s.autoplay) { vm.update { copy(autoplay = it) } }
            Check("Remember last video playback position", s.rememberPosition) {
                vm.update { copy(rememberPosition = it) }
            }
            Check("Loop videos", s.loop) { vm.update { copy(loop = it) } }
            Check("Allow controlling video volume and brightness with vertical gestures", s.videoGestures) {
                vm.update { copy(videoGestures = it) }
            }

            Section("Thumbnails")
            Check("Crop thumbnails into squares", s.cropSquare) { vm.update { copy(cropSquare = it) } }
            Check("Animate GIFs at thumbnails", s.animateGifs) { vm.update { copy(animateGifs = it) } }
            Entry("Folder thumbnail style", if (s.roundedFolders) "Rounded corners" else "Square") {
                pick = Pick.FOLDER_STYLE
            }

            Section("Scrolling")
            Check("Scroll thumbnails horizontally", s.horizontalScroll) {
                vm.update { copy(horizontalScroll = it) }
            }
            Check("Enable pull-to-refresh from the top", s.pullToRefresh) {
                vm.update { copy(pullToRefresh = it) }
            }

            Section("Fullscreen media")
            Check("Max brightness when viewing fullscreen media", s.maxBrightness) {
                vm.update { copy(maxBrightness = it) }
            }
            Check("Black background at fullscreen media", s.blackBackground) {
                vm.update { copy(blackBackground = it) }
            }
            Check("Automatically hide system UI at fullscreen media", s.hideSystemUi) {
                vm.update { copy(hideSystemUi = it) }
            }
            Check("Allow instantly changing media by clicking on screen sides", s.tapSides) {
                vm.update { copy(tapSides = it) }
            }
            Check("Allow controlling photo brightness with vertical gestures (left edge)", s.brightnessGestures) {
                vm.update { copy(brightnessGestures = it) }
            }
            Check("Allow closing the fullscreen view with a down gesture", s.swipeDownClose) {
                vm.update { copy(swipeDownClose = it) }
            }
            Check("Show a notch if available", s.showNotch) { vm.update { copy(showNotch = it) } }
            Entry("Rotate fullscreen media by", s.rotation.label) { pick = Pick.ROTATION }

            Section("Deep zoomable images")
            Check("Allow deep zooming images", s.deepZoom) { vm.update { copy(deepZoom = it) } }
            Check("Allow rotating images with gestures", s.rotateGestures) {
                vm.update { copy(rotateGestures = it) }
            }
            Check("Show images in the highest possible quality", s.highQuality) {
                vm.update { copy(highQuality = it) }
            }

            Section("Extended details")
            Check("Show extended details over fullscreen media", s.extendedDetails) {
                vm.update { copy(extendedDetails = it) }
            }

            Section("File operations")
            Entry("Copy / Move folder picker", if (s.visualPicker) "Folders with thumbnails" else "Simple list") {
                pick = Pick.PICKER
            }
            Check("Delete empty folders after deleting their content", s.deleteEmptyFolders) {
                vm.update { copy(deleteEmptyFolders = it) }
            }
            Check("Keep old last-modified value at file operations", s.keepModified) {
                vm.update { copy(keepModified = it) }
            }
            Check("Always skip delete confirmation dialog", s.skipDeleteConfirm) {
                vm.update { copy(skipDeleteConfirm = it) }
            }

            Section("Bottom actions")
            Check("Show some action buttons at the bottom of the screen", s.showBottomActions) {
                vm.update { copy(showBottomActions = it) }
            }
            Entry("Manage visible bottom actions") { pick = Pick.ACTIONS }

            if (Build.VERSION.SDK_INT >= 30) {
                Section("Recycle bin")
                Check("Move items into the Recycle Bin instead of deleting", s.recycleBin) {
                    vm.update { copy(recycleBin = it) }
                }
            }

            Section("Migrating")
            Entry("Clear cache", cacheSize?.let(::formatSize)) {
                scope.launch {
                    SingletonImageLoader.get(context).memoryCache?.clear()
                    withContext(Dispatchers.IO) { context.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
                    cacheRound++
                }
            }
            Entry("Export favorites") { exportFavorites.launch("justgallery-favorites.txt") }
            Entry("Import favorites") { importFavorites.launch(arrayOf("*/*")) }
            Entry("Export settings") { exportSettings.launch("justgallery-settings.json") }
            Entry("Import settings") { importSettings.launch(arrayOf("*/*")) }
        }
    }

    val close = { pick = null }
    when (pick) {
        Pick.DATE -> ChoiceDialog("Date and time format", DateFormat.entries.toList(), s.dateFormat, { it.pattern }, close) {
            vm.update { copy(dateFormat = it) }
        }
        Pick.ROTATION -> ChoiceDialog("Rotate by", Rotation.entries.toList(), s.rotation, { it.label }, close) {
            vm.update { copy(rotation = it) }
        }
        Pick.FOLDER_STYLE -> ChoiceDialog(
            "Folder thumbnail style", listOf(false, true), s.roundedFolders,
            { if (it) "Rounded corners" else "Square" }, close,
        ) { vm.update { copy(roundedFolders = it) } }
        Pick.ACTIONS -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Bottom actions") },
            confirmButton = { TextButton(onClick = close) { Text("Done") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BottomAction.entries.forEach { action ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(action in s.bottomActions, { on ->
                                vm.update {
                                    copy(bottomActions = if (on) bottomActions + action else bottomActions - action)
                                }
                            })
                            Text(action.label)
                        }
                    }
                }
            },
        )
        Pick.EXCLUDED -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Hidden folders") },
            confirmButton = { TextButton(onClick = close) { Text("Done") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (s.excluded.isEmpty()) Text("None. Long-press a folder and choose Hide folder.")
                    s.excluded.forEach { key ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(key.substringAfter('\u0000'), Modifier.weight(1f))
                            TextButton({ vm.update { copy(excluded = excluded - key) } }) { Text("Remove") }
                        }
                    }
                }
            },
        )
        Pick.PICKER -> ChoiceDialog(
            "Copy / Move folder picker", listOf(true, false), s.visualPicker,
            { if (it) "Folders with thumbnails" else "Simple list" }, close,
        ) { vm.update { copy(visualPicker = it) } }
        Pick.PLAYERS -> AlertDialog(
            onDismissRequest = close,
            title = { Text("App for each format") },
            confirmButton = { TextButton(onClick = close) { Text("Done") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (s.players.isEmpty()) Text("Nothing yet. Open a video and choose an app.")
                    s.players.forEach { (format, app) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${format.substringAfter('/')}: ${appName(app, context)}", Modifier.weight(1f))
                            TextButton({ vm.update { copy(players = players - format) } }) { Text("Change") }
                        }
                    }
                }
            },
        )
        null -> Unit
    }
}

private fun Modifier.row(onClick: () -> Unit) = fillMaxWidth()
    .padding(horizontal = 12.dp, vertical = 2.dp)
    .clip(RoundedCornerShape(12.dp))
    .background(RowColor)
    .clickable(onClick = onClick)
    .padding(horizontal = 16.dp)

@Composable
private fun Section(title: String, first: Boolean = false) {
    Text(
        title,
        Modifier.padding(start = 24.dp, top = if (first) 16.dp else 28.dp, bottom = 8.dp),
        color = Accent,
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun Entry(title: String, value: String? = null, onClick: () -> Unit) {
    Column(Modifier.row(onClick).padding(vertical = 16.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (value != null) Text(value, color = Accent, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Check(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.row { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 16.dp), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onCheckedChange = onChange)
    }
}
