package com.azfar.gallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.azfar.gallery.data.Settings
import com.azfar.gallery.domain.FileNames
import com.azfar.gallery.domain.Folder

private const val PRIMARY = "external_primary"

/** Full-screen Copy/Move target chooser that looks like the main page. */
@Composable
fun FolderPicker(
    title: String,
    folders: List<Folder>,
    settings: Settings,
    onDismiss: () -> Unit,
    onPick: (volume: String, path: String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    BackHandler(onBack = onDismiss)

    val real = folders.filter { !it.isVirtual && it.relativePath.isNotEmpty() }
    val empty = settings.createdFolders
        .filter { path -> real.none { it.volumeName == PRIMARY && it.relativePath == path } }
        .map { Folder(PRIMARY, it, 0, "", 0) }
    val shown = (real + empty).filter { query.isBlank() || it.relativePath.contains(query.trim(), ignoreCase = true) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cancel") }
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton({ creating = true }) {
                    Icon(Icons.Filled.Add, null)
                    Text("New folder")
                }
            }
            OutlinedTextField(
                query, { query = it },
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                placeholder = { Text("Search folders") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(settings.columns),
                modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(shown, key = { it.key }) { folder ->
                    val pick = {
                        onDismiss()
                        onPick(folder.volumeName, folder.relativePath.trimEnd('/'))
                    }
                    FolderTile(
                        folder, settings.copy(listView = false), selected = false,
                        onClick = pick, onLongClick = pick,
                        pinned = folder.key in settings.pinned,
                        // The path tells apart folders that share a name.
                        subtitle = folder.relativePath.trimEnd('/'),
                    )
                }
            }
        }
    }

    if (creating) {
        TextDialog("New folder", "Pictures/", { FileNames.cleanPath(it) != null }, { creating = false }) {
            onDismiss()
            onPick(PRIMARY, FileNames.cleanPath(it)!!)
        }
    }
}
