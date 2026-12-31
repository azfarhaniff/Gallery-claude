package com.azfar.gallery.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.azfar.gallery.data.MediaEntity
import com.azfar.gallery.domain.FileNames
import com.azfar.gallery.domain.Folder

@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            options.forEach { option ->
                val pick = { onPick(option); onDismiss() }
                Row(Modifier.fillMaxWidth().clickable(onClick = pick), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = option == selected, onClick = pick)
                    Text(label(option))
                }
            }
        }
    },
)

@Composable
fun ConfirmDialog(title: String, message: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

@Composable
fun TextDialog(
    title: String,
    initial: String,
    valid: (String) -> Boolean,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, isError = !valid(text)) },
        confirmButton = {
            TextButton(enabled = valid(text), onClick = { onDismiss(); onDone(text) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Pick an existing folder, or type a new path under internal storage. */
@Composable
fun DestinationDialog(
    title: String,
    folders: List<Folder>,
    created: Set<String>,
    onDismiss: () -> Unit,
    onPick: (volume: String, path: String) -> Unit,
) {
    var path by remember { mutableStateOf("Pictures/") }
    val primary = "external_primary"
    val choices = remember(folders, created) {
        val existing = folders.filter { !it.isVirtual && it.relativePath.isNotEmpty() }
            .map { it.volumeName to it.relativePath }
        (existing + created.map { primary to it }).distinct().sortedBy { it.second.lowercase() }
    }
    val clean = FileNames.cleanPath(path)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(path, { path = it }, label = { Text("New folder path") }, singleLine = true)
                TextButton(enabled = clean != null, onClick = {
                    onDismiss()
                    onPick(primary, clean!!)
                }) { Text("Use this path") }
                HorizontalDivider()
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    choices.forEach { (volume, folder) ->
                        Text(
                            folder.trimEnd('/') + if (volume == primary) "" else "  (SD/USB)",
                            Modifier.fillMaxWidth().clickable {
                                onDismiss()
                                onPick(volume, folder.trimEnd('/'))
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun PropertiesDialog(items: List<MediaEntity>, datePattern: String, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Properties") },
    text = {
        val one = items.singleOrNull()
        Text(
            if (one == null) "${items.size} files\n${formatSize(items.sumOf { it.size })}"
            else "Name: ${one.displayName}\nFolder: ${one.relativePath}\nType: ${one.mimeType}\n" +
                "Size: ${formatSize(one.size)}\nModified: ${formatDate(one.dateModified, datePattern)}"
        )
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
)
