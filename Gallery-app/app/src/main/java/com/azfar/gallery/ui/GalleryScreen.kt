package com.azfar.gallery.ui

import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.gif.AnimatedImageDecoder
import coil3.request.ImageRequest
import com.azfar.gallery.R
import com.azfar.gallery.data.*
import com.azfar.gallery.domain.FileNames
import com.azfar.gallery.domain.Folder
import com.azfar.gallery.domain.SortBy
import kotlinx.coroutines.launch

/** A dialog waiting for the user. */
private sealed interface Ask {
    data class Delete(val items: List<MediaEntity>, val forever: Boolean) : Ask
    data class Rename(val item: MediaEntity) : Ask
    data class RenameFolder(val folder: Folder) : Ask
    data class Transfer(val items: List<MediaEntity>, val move: Boolean) : Ask
    data class Info(val items: List<MediaEntity>) : Ask
    data object NewFolder : Ask
    data object NeedAccess : Ask
    data object Sort : Ask
    data object Filter : Ask
    data object ViewType : Ask
    data object Columns : Ask
    data object About : Ask
    data class Player(val item: MediaEntity) : Ask
}

@Composable
fun GalleryScreen(vm: GalleryViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val screen by vm.screen.collectAsStateWithLifecycle()
    val allFolders by vm.allFolders.collectAsStateWithLifecycle()
    val media by vm.media.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val viewing by vm.viewing.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var ask by remember { mutableStateOf<Ask?>(null) }

    val writeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.refresh()
    }

    /** File changes need extra access; browsing never does. */
    fun guarded(action: () -> Unit) {
        when {
            vm.ops.allowed() -> action()
            Build.VERSION.SDK_INT >= 30 -> ask = Ask.NeedAccess
            else -> writeLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    fun usesOtherPlayer(item: MediaEntity) = item.isVideo && settings.otherVideoPlayer &&
        settings.players[item.mimeType] != INTERNAL_PLAYER

    /** Opens the app remembered for this format, or asks which one. */
    fun playElsewhere(item: MediaEntity) {
        val saved = settings.players[item.mimeType]
        if (saved == null || !playIn(context, item, saved)) ask = Ask.Player(item)
    }

    fun open(item: MediaEntity) {
        if (usesOtherPlayer(item)) playElsewhere(item) else vm.viewing.value = item.key
    }

    fun run(action: BottomAction, items: List<MediaEntity>) {
        val first = items.firstOrNull() ?: return
        when (action) {
            BottomAction.FAVORITE -> vm.toggleFavorite(items)
            BottomAction.SHARE -> share(context, items)
            BottomAction.EDIT -> edit(context, first)
            BottomAction.SET_AS -> setAs(context, first)
            BottomAction.INFO -> ask = Ask.Info(items)
            BottomAction.ROTATE -> Unit // handled inside the viewer
            BottomAction.DELETE -> guarded {
                val toBin = settings.recycleBin && Build.VERSION.SDK_INT >= 30
                if (settings.skipDeleteConfirm) vm.delete(items, toBin) else ask = Ask.Delete(items, !toBin || items.any { it.contentUri.startsWith("file:") })
            }
            BottomAction.RENAME -> guarded { ask = Ask.Rename(first) }
            BottomAction.COPY -> guarded { ask = Ask.Transfer(items, move = false) }
            BottomAction.MOVE -> guarded { ask = Ask.Transfer(items, move = true) }
        }
    }

    LaunchedEffect(message) {
        message?.let { toast(context, it); vm.message.value = null }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (screen == Screen.SettingsPage) {
            BackHandler { vm.go(Screen.Home) }
            SettingsScreen(vm, onNeedAccess = { guarded {} })
        } else {
            Browser(vm, run = ::run, ask = { ask = it }, guarded = ::guarded, openItem = ::open)
        }
        if (viewing != null && screen != Screen.Bin) {
            Viewer(
                vm, media, viewing!!, run = ::run,
                usesOtherPlayer = ::usesOtherPlayer, playElsewhere = ::playElsewhere,
            )
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
        }
    }

    val close = { ask = null }
    when (val dialog = ask) {
        null -> Unit
        is Ask.Delete -> ConfirmDialog(
            if (dialog.forever) "Delete permanently?" else "Move to recycle bin?",
            "${dialog.items.size} file(s)" + (dialog.items.singleOrNull()?.let { "\n${it.displayName}" } ?: ""),
            "Delete", close,
        ) {
            // Files already in the bin, and hidden files, are removed for good.
            val toBin = !dialog.forever || (screen != Screen.Bin && settings.recycleBin && Build.VERSION.SDK_INT >= 30)
            vm.delete(dialog.items, toBin)
        }
        is Ask.Rename -> TextDialog("Rename", dialog.item.displayName, FileNames::isValid, close) {
            vm.rename(dialog.item, it)
        }
        is Ask.RenameFolder -> TextDialog("Rename folder", dialog.folder.name, FileNames::isValid, close) {
            vm.renameFolder(dialog.folder, it)
        }
        is Ask.Transfer -> {
            val title = if (dialog.move) "Move to" else "Copy to"
            val pickTarget = { volume: String, path: String -> vm.transfer(dialog.items, volume, path, dialog.move) }
            if (settings.visualPicker) {
                FolderPicker(title, allFolders.orEmpty(), settings, close, pickTarget)
            } else {
                DestinationDialog(title, allFolders.orEmpty(), settings.createdFolders, close, pickTarget)
            }
        }
        is Ask.Player -> {
            val apps = remember(dialog.item.key) { videoPlayers(context, dialog.item) }
            val choices = apps + (INTERNAL_PLAYER to "Gallery player")
            ChoiceDialog(
                "Always open ${dialog.item.mimeType.substringAfter('/')} videos with",
                choices, null, { it?.second.orEmpty() }, close,
            ) { choice ->
                if (choice != null) {
                    vm.update { copy(players = players + (dialog.item.mimeType to choice.first)) }
                    if (choice.first == INTERNAL_PLAYER) vm.viewing.value = dialog.item.key
                    else if (!playIn(context, dialog.item, choice.first)) toast(context, "That app couldn't open it")
                }
            }
        }
        is Ask.Info -> PropertiesDialog(dialog.items, settings.dateFormat.pattern, close)
        Ask.NewFolder -> TextDialog("New folder", "Pictures/", { FileNames.cleanPath(it) != null }, close) {
            vm.createFolder(FileNames.cleanPath(it)!!)
        }
        Ask.NeedAccess -> ConfirmDialog(
            "All files access needed",
            "To delete, move, rename or create folders, turn on \"All files access\" for JustGallery, " +
                "then come back and try again. Browsing works without it.",
            "Open settings", close,
        ) { allFilesSettings(context) }
        Ask.Sort -> {
            val onFolders = screen == Screen.Home && !settings.allFiles
            val current = if (onFolders) settings.folderSort else settings.fileSort
            val descending = if (onFolders) settings.folderDescending else settings.fileDescending
            val options = if (onFolders) SortBy.entries.toList() else SortBy.entries.filter { it != SortBy.COUNT }
            AlertDialog(
                onDismissRequest = close,
                title = { Text("Sort by") },
                confirmButton = { TextButton(onClick = close) { Text("Done") } },
                text = {
                    Column {
                        fun set(by: SortBy, down: Boolean) = vm.update {
                            if (onFolders) copy(folderSort = by, folderDescending = down)
                            else copy(fileSort = by, fileDescending = down)
                        }
                        options.forEach { option ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(option == current, { set(option, descending) })
                                Text(option.label)
                            }
                        }
                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(descending, { set(current, it) })
                            Text("Descending")
                        }
                    }
                },
            )
        }
        Ask.Filter -> ChoiceDialog("Filter media", MediaFilter.entries.toList(), settings.filter, { it.label }, close) {
            vm.update { copy(filter = it) }
        }
        Ask.ViewType -> ChoiceDialog(
            "Change view type", listOf(false, true), settings.listView, { if (it) "List" else "Grid" }, close,
        ) { vm.update { copy(listView = it) } }
        Ask.Columns -> {
            val onFolders = screen == Screen.Home && !settings.allFiles
            ChoiceDialog(
                if (onFolders) "Columns on main screen" else "Columns for files",
                (1..6).toList(), if (onFolders) settings.columns else settings.fileColumns, { "$it" }, close,
            ) {
                vm.update { if (onFolders) copy(columns = it) else copy(fileColumns = it) }
            }
        }
        Ask.About -> AlertDialog(
            onDismissRequest = close,
            confirmButton = { TextButton(onClick = close) { Text("Close") } },
            title = { Text("JustGallery") },
            text = { Text("Version 0.4.0\nAn offline gallery. No account and no network access.") },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Browser(
    vm: GalleryViewModel,
    run: (BottomAction, List<MediaEntity>) -> Unit,
    ask: (Ask) -> Unit,
    guarded: (() -> Unit) -> Unit,
    openItem: (MediaEntity) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val screen by vm.screen.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val media by vm.media.collectAsStateWithLifecycle()
    val binItems by vm.bin.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val access by vm.access.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refresh()
    }
    val request = { launcher.launch(Permissions.toRequest()) }
    val folderGrid = rememberLazyGridState() // survives opening a folder, so Back keeps the position
    val fileGrid = key(screen) { rememberLazyGridState() }

    val showingFolders = screen == Screen.Home && !settings.allFiles
    val shown = if (screen == Screen.Bin) binItems else media
    val selected = shown.filter { it.key in selection }

    BackHandler(enabled = selection.isNotEmpty() || search.isNotEmpty() || screen != Screen.Home) {
        when {
            selection.isNotEmpty() -> vm.selection.value = emptySet()
            search.isNotEmpty() -> vm.search.value = ""
            else -> vm.go(Screen.Home)
        }
    }

    Column(Modifier.fillMaxSize()) {
        when {
            selection.isNotEmpty() -> TopAppBar(
                title = { Text("${selection.size}") },
                navigationIcon = {
                    IconButton({ vm.selection.value = emptySet() }) { Icon(Icons.Filled.Close, "Cancel") }
                },
                colors = barColors(),
                actions = {
                    var menu by remember { mutableStateOf(false) }
                    fun entry(label: String, action: () -> Unit): @Composable () -> Unit = {
                        DropdownMenuItem({ Text(label) }, { menu = false; action() })
                    }
                    val chosen = folders.orEmpty().filter { it.key in selection && !it.isVirtual }
                    fun withFolderFiles(action: BottomAction) {
                        scope.launch { run(action, vm.itemsIn(chosen.map { it.key }.toSet())) }
                    }
                    if (screen == Screen.Bin) {
                        TextButton({ guarded { vm.restore(selected) } }) { Text("Restore") }
                        TextButton({ guarded { ask(Ask.Delete(selected, forever = true)) } }) { Text("Delete") }
                    } else {
                        if (!showingFolders) {
                            IconButton({ run(BottomAction.SHARE, selected) }) { Icon(Icons.Filled.Share, "Share") }
                        }
                        IconButton({
                            if (showingFolders) withFolderFiles(BottomAction.DELETE)
                            else run(BottomAction.DELETE, selected)
                        }) { Icon(Icons.Filled.Delete, "Delete") }
                        IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            val all = if (showingFolders) folders.orEmpty().filter { !it.isVirtual }.map { it.key }
                            else shown.map { it.key }
                            entry("Select all") { vm.selection.value = all.toSet() }()
                            if (showingFolders) {
                                if (chosen.size == 1) {
                                    entry("Rename folder") { guarded { ask(Ask.RenameFolder(chosen[0])) } }()
                                }
                                entry("Copy files to") { withFolderFiles(BottomAction.COPY) }()
                                entry("Move files to") { withFolderFiles(BottomAction.MOVE) }()
                                val keys = chosen.map { it.key }.toSet()
                                entry(if (settings.pinned.containsAll(keys)) "Unpin" else "Pin to top") {
                                    vm.togglePin(keys)
                                }()
                                entry("Hide folder") { vm.hideFolders(keys) }()
                                if (settings.excluded.isNotEmpty()) {
                                    entry("Unhide folder") { vm.unhideFolders(keys) }()
                                }
                                entry("Properties") { withFolderFiles(BottomAction.INFO) }()
                            } else {
                                if (selected.size == 1) entry("Rename") { run(BottomAction.RENAME, selected) }()
                                entry("Copy to") { run(BottomAction.COPY, selected) }()
                                entry("Move to") { run(BottomAction.MOVE, selected) }()
                                entry("Favorite") { run(BottomAction.FAVORITE, selected) }()
                                entry("Properties") { run(BottomAction.INFO, selected) }()
                            }
                        }
                    }
                },
            )
            screen == Screen.Home -> SearchBar(
                text = search,
                hint = if (settings.allFiles) "Search files" else "Search folders",
                onText = { vm.search.value = it },
            ) {
                IconButton({ openCamera(context) }) {
                    Icon(painterResource(R.drawable.ic_camera), "Camera")
                }
                IconButton({ vm.update { copy(allFiles = !allFiles) }; vm.selection.value = emptySet() }) {
                    Icon(
                        painterResource(if (settings.allFiles) R.drawable.ic_folder else R.drawable.ic_photos),
                        if (settings.allFiles) "Show folders" else "Show all files",
                    )
                }
                Overflow(vm, ask, guarded)
            }
            screen is Screen.Open -> SearchBar(
                text = search,
                hint = "Search in ${(screen as? Screen.Open)?.title.orEmpty()}",
                onText = { vm.search.value = it },
                leading = {
                    IconButton({ vm.go(Screen.Home) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
            ) { Overflow(vm, ask, guarded) }
            else -> TopAppBar(
                title = { Text("Recycle bin") },
                navigationIcon = {
                    IconButton({ vm.go(Screen.Home) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                colors = barColors(),
                actions = {
                    if (binItems.isNotEmpty()) {
                        TextButton({ guarded { ask(Ask.Delete(binItems, forever = true)) } }) { Text("Empty") }
                    }
                },
            )
        }

        if (access.none) {
            Centered {
                Text("Allow access to photos and videos to show your folders.", textAlign = TextAlign.Center)
                Button(onClick = request, modifier = Modifier.padding(top = 16.dp)) { Text("Allow access") }
                TextButton(onClick = { appSettings(context) }) { Text("Open app settings") }
            }
            return@Column
        }
        if (access.partial) Banner("Only some photos and videos are shared with this app.", "Update access", request)
        error?.let { Banner(it, "Retry", vm::rescan) }

        var pulled by remember { mutableStateOf(false) }
        LaunchedEffect(syncing) { if (!syncing) pulled = false }
        val content: @Composable () -> Unit = {
            val list = folders
            when {
                showingFolders && list == null -> Centered { CircularProgressIndicator() }
                showingFolders && list.isNullOrEmpty() && syncing -> Centered { CircularProgressIndicator() }
                showingFolders && list.isNullOrEmpty() -> Empty("No folders to show.")
                showingFolders -> Tiles(list.orEmpty(), { it.key }, settings, settings.columns, folderGrid) { folder ->
                    FolderTile(
                        folder, settings, folder.key in selection,
                        pinned = folder.key in settings.pinned,
                        hidden = folder.key in settings.excluded,
                        onClick = {
                            if (selection.isEmpty()) vm.go(Screen.Open(folder.key, folder.name))
                            else if (!folder.isVirtual) vm.toggle(folder.key)
                        },
                        onLongClick = { if (!folder.isVirtual) vm.toggle(folder.key) },
                    )
                }
                shown.isEmpty() -> Empty("Nothing here.")
                else -> Tiles(shown, { it.key }, settings, settings.fileColumns, fileGrid) { item ->
                    FileTile(
                        item, settings, item.key in selection,
                        onClick = {
                            if (selection.isEmpty() && screen != Screen.Bin) openItem(item)
                            else vm.toggle(item.key)
                        },
                        onLongClick = { vm.toggle(item.key) },
                    )
                }
            }
        }
        if (settings.pullToRefresh && !settings.horizontalScroll) {
            PullToRefreshBox(
                isRefreshing = pulled && syncing,
                onRefresh = { pulled = true; vm.rescan() },
                modifier = Modifier.fillMaxSize(),
            ) { content() }
        } else {
            Box(Modifier.fillMaxSize()) { content() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun barColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = AppBarSlate,
    titleContentColor = Color.White,
    navigationIconContentColor = Color.White,
    actionIconContentColor = Color.White,
)

@Composable
private fun SearchBar(
    text: String,
    hint: String,
    onText: (String) -> Unit,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable () -> Unit,
) {
    Surface(
        Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = AppBarSlate,
    ) {
        Row(
            Modifier.padding(start = if (leading == null) 20.dp else 4.dp, end = 4.dp).height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            BasicTextField(
                value = text,
                onValueChange = onText,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                cursorBrush = SolidColor(Color.White),
                decorationBox = { field ->
                    if (text.isEmpty()) Text(hint, color = SecondaryText, maxLines = 1)
                    field()
                },
            )
            actions()
        }
    }
}

@Composable
private fun Overflow(vm: GalleryViewModel, ask: (Ask) -> Unit, guarded: (() -> Unit) -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val hidden by vm.tempHidden.collectAsStateWithLifecycle()
    val excluded by vm.tempExcluded.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Box {
        IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, "More options") }
        DropdownMenu(open, { open = false }) {
            @Composable
            fun item(label: String, action: () -> Unit) =
                DropdownMenuItem({ Text(label) }, { open = false; action() })
            item("Sort by") { ask(Ask.Sort) }
            item("Filter media") { ask(Ask.Filter) }
            item("Change view type") { ask(Ask.ViewType) }
            item(if (excluded) "Stop showing hidden folders" else "Show hidden folders") {
                if (!excluded && settings.excluded.isEmpty()) toast(context, "No hidden folders yet")
                else vm.tempExcluded.value = !excluded
            }
            if (!settings.showHidden) {
                item(if (hidden) "Stop showing .nomedia files" else "Show .nomedia files") {
                    if (hidden) vm.showHidden(false) else guarded { vm.showHidden(true) }
                }
            }
            item("Create new folder") { guarded { ask(Ask.NewFolder) } }
            item("Column count") { ask(Ask.Columns) }
            if (settings.recycleBin && Build.VERSION.SDK_INT >= 30) {
                item("Recycle bin") { guarded { vm.go(Screen.Bin) } }
            }
            item("Settings") { vm.go(Screen.SettingsPage) }
            item("About") { ask(Ask.About) }
        }
    }
}

@Composable
private fun <T> Tiles(
    items: List<T>,
    key: (T) -> Any,
    settings: com.azfar.gallery.data.Settings,
    columns: Int,
    state: LazyGridState,
    tile: @Composable (T) -> Unit,
) {
    val gap = Arrangement.spacedBy(4.dp)
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val padding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottom + 4.dp)
    if (settings.horizontalScroll && !settings.listView) {
        LazyHorizontalGrid(
            rows = GridCells.Fixed(columns + 1),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding,
            horizontalArrangement = gap,
            verticalArrangement = gap,
        ) { items(items, key = key) { tile(it) } }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (settings.listView) 1 else columns),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding,
            horizontalArrangement = gap,
            verticalArrangement = gap,
        ) { items(items, key = key) { tile(it) } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FolderTile(
    folder: Folder,
    settings: com.azfar.gallery.data.Settings,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    pinned: Boolean = false,
    hidden: Boolean = false,
    subtitle: String? = null,
) {
    val card = !folder.isVirtual && folder.volumeName != MediaStore.VOLUME_EXTERNAL_PRIMARY
    val count = subtitle ?: ("${folder.itemCount}" + (if (card) " · SD/USB" else "") +
        (if (hidden) " · Hidden" else ""))
    val click = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    if (settings.listView) {
        Row(click.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp)) {
                Thumbnail(folder.coverUri, folder.coverModified, "", settings)
                if (selected) SelectedMark()
            }
            Column(Modifier.padding(start = 16.dp)) {
                Text(folder.name, fontWeight = FontWeight.SemiBold)
                Text(count, color = SecondaryText, style = MaterialTheme.typography.bodySmall)
                if (pinned) Text("Pinned", color = Accent, style = MaterialTheme.typography.bodySmall)
            }
        }
        return
    }
    val shape = if (settings.roundedFolders) RoundedCornerShape(14.dp) else RectangleShape
    Box(Modifier.aspectRatio(1f).clip(shape).then(click)) {
        Thumbnail(folder.coverUri, folder.coverModified, "", settings)
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0000000))))
                .padding(start = 10.dp, end = 6.dp, top = 20.dp, bottom = 6.dp),
        ) {
            Text(
                folder.name, color = Color.White, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                count, color = SecondaryText, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (pinned) {
            Icon(
                painterResource(R.drawable.ic_pin), "Pinned",
                Modifier.align(Alignment.TopStart).padding(6.dp)
                    .background(AppBarSlate, RoundedCornerShape(8.dp)).padding(4.dp).size(16.dp),
                tint = Color.White,
            )
        }
        if (selected) SelectedMark()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileTile(
    item: MediaEntity,
    settings: com.azfar.gallery.data.Settings,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val click = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    val thumbnail: @Composable BoxScope.() -> Unit = {
        Thumbnail(item.contentUri, item.dateModified, item.mimeType, settings)
        if (item.isVideo) {
            Icon(
                Icons.Filled.PlayArrow, "Video",
                Modifier.align(Alignment.Center).size(32.dp).background(Color(0x88000000), RoundedCornerShape(16.dp)),
                tint = Color.White,
            )
        }
        if (selected) SelectedMark()
    }
    if (settings.listView) {
        Row(click.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp), content = thumbnail)
            Column(Modifier.padding(start = 16.dp)) {
                Text(item.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${formatSize(item.size)} · ${formatDate(item.dateModified, settings.dateFormat.pattern)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    } else {
        Box(Modifier.aspectRatio(1f).then(click), content = thumbnail)
    }
}

@Composable
private fun BoxScope.SelectedMark() {
    Box(Modifier.matchParentSize().background(Color(0x667B90C9)))
    Icon(Icons.Filled.CheckCircle, "Selected", Modifier.align(Alignment.TopEnd).padding(6.dp), tint = Color.White)
}

/** Loads a small system thumbnail, never the original resolution. */
@Composable
private fun Thumbnail(uri: String, modified: Long, mime: String, settings: com.azfar.gallery.data.Settings) {
    val context = LocalContext.current
    val request = remember(uri, modified, settings.animateGifs) {
        val builder = ImageRequest.Builder(context)
        val animate = settings.animateGifs && mime == "image/gif"
        when {
            animate -> builder.data(Uri.parse(uri)).decoderFactory(AnimatedImageDecoder.Factory())
            uri.startsWith("content:") -> builder.data(Thumb(uri, modified))
            else -> builder.data(Uri.parse(uri))
        }
        builder.build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = if (settings.cropSquare) ContentScale.Crop else ContentScale.Fit,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

@Composable
private fun Empty(text: String) = Centered { Text(text) }

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().padding(32.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
    content = content,
)

@Composable
private fun Banner(message: String, action: String, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onClick) { Text(action) }
        }
    }
}
