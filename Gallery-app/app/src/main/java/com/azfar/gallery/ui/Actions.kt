package com.azfar.gallery.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.azfar.gallery.data.MediaEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

private fun start(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        toast(context, "No app can do that")
    }
}

private fun shareable(context: Context, item: MediaEntity): Uri {
    val uri = Uri.parse(item.contentUri)
    val path = uri.path
    return if (uri.scheme == "file" && path != null) {
        FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))
    } else uri
}

fun share(context: Context, items: List<MediaEntity>) {
    if (items.isEmpty()) return
    val uris = ArrayList(items.map { shareable(context, it) })
    val types = items.map { it.mimeType.substringBefore('/') }.distinct()
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(items[0].mimeType)
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .setType(if (types.size == 1) "${types[0]}/*" else "*/*")
    }
    intent.clipData = ClipData.newRawUri("", uris[0]).also { clip ->
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    start(context, Intent.createChooser(intent, "Share"))
}

fun edit(context: Context, item: MediaEntity) = start(
    context,
    Intent(Intent.ACTION_EDIT).setDataAndType(shareable(context, item), item.mimeType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION),
)

fun setAs(context: Context, item: MediaEntity) = start(
    context,
    Intent.createChooser(
        Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(shareable(context, item), item.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        "Set as",
    ),
)

fun openCamera(context: Context) = start(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))

fun appSettings(context: Context) = start(
    context,
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
)

fun allFilesSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= 30) start(
        context,
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.fromParts("package", context.packageName, null),
        ),
    )
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}

fun formatDate(seconds: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.getDefault()).format(Date(seconds * 1000))
