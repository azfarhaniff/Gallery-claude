package com.azfar.gallery.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import com.azfar.gallery.domain.FileNames
import com.azfar.gallery.domain.MediaKind
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** renamed maps old favorite keys to new ones. */
data class OpResult(val done: Int, val failed: Int, val renamed: Map<String, String> = emptyMap())

/**
 * File operations need "All files access" (Android 11+) or legacy storage write (Android 10).
 * Browsing does not.
 */
class FileOps(private val context: Context) {
    private val resolver = context.contentResolver

    fun allowed(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    fun volumeRoot(volume: String): File {
        if (volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) return Environment.getExternalStorageDirectory()
        if (Build.VERSION.SDK_INT >= 30) {
            context.getSystemService(StorageManager::class.java).storageVolumes
                .firstOrNull { it.mediaStoreVolumeName == volume }?.directory?.let { return it }
        }
        return File("/storage/${volume.uppercase()}")
    }

    fun file(item: MediaEntity): File? {
        val uri = Uri.parse(item.contentUri)
        if (uri.scheme == "file") return uri.path?.let(::File)
        @Suppress("DEPRECATION")
        val column = MediaColumns.DATA
        return resolver.query(uri, arrayOf(column), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0)?.let(::File) else null
        }
    }

    suspend fun delete(items: List<MediaEntity>, toBin: Boolean, removeEmptyFolders: Boolean): OpResult =
        withContext(Dispatchers.IO) {
            var done = 0
            val touched = mutableListOf<String>()
            val folders = mutableSetOf<File>()
            for (item in items) {
                val ok = runCatching {
                    val file = file(item)
                    val uri = Uri.parse(item.contentUri)
                    val success = when {
                        uri.scheme == "file" -> file?.delete() == true
                        toBin && Build.VERSION.SDK_INT >= 30 -> resolver.update(
                            uri, ContentValues().apply { put(MediaColumns.IS_TRASHED, 1) }, null, null,
                        ) > 0
                        else -> resolver.delete(uri, null, null) > 0
                    }
                    if (success && file != null) {
                        touched += file.path
                        file.parentFile?.let(folders::add)
                    }
                    success
                }.getOrDefault(false)
                if (ok) done++
            }
            // Files in the bin still live in their folder, so it is never removed then.
            if (removeEmptyFolders && !toBin) folders.forEach(::removeIfEmpty)
            scan(touched)
            OpResult(done, items.size - done)
        }

    /** Only ever removes a truly empty folder, and never a top-level one such as DCIM. */
    private fun removeIfEmpty(folder: File) {
        val roots = MediaStore.getExternalVolumeNames(context).map(::volumeRoot)
        if (folder !in roots && folder.parentFile !in roots && folder.list()?.isEmpty() == true) folder.delete()
    }

    suspend fun rename(item: MediaEntity, newName: String): OpResult = withContext(Dispatchers.IO) {
        val source = file(item)
        if (source == null || !FileNames.isValid(newName)) return@withContext OpResult(0, 1)
        val target = File(source.parentFile, newName)
        val modified = source.lastModified()
        if (target.exists() || !source.renameTo(target)) return@withContext OpResult(0, 1)
        target.setLastModified(modified)
        scan(listOf(source.path, target.path))
        OpResult(1, 0, mapOf(item.favoriteKey to "${item.volumeName}|${item.relativePath}$newName"))
    }

    /** [path] is relative to the root of [volume]. Existing files are never overwritten. */
    suspend fun transfer(
        items: List<MediaEntity>,
        volume: String,
        path: String,
        move: Boolean,
        keepModified: Boolean,
        removeEmptyFolders: Boolean,
    ): OpResult = withContext(Dispatchers.IO) {
        val directory = File(volumeRoot(volume), path)
        if (!directory.isDirectory && !directory.mkdirs()) return@withContext OpResult(0, items.size)
        var done = 0
        val touched = mutableListOf<String>()
        val folders = mutableSetOf<File>()
        val renamed = mutableMapOf<String, String>()
        for (item in items) {
            val ok = runCatching {
                val source = file(item) ?: return@runCatching false
                if (move && source.parentFile == directory) return@runCatching true
                val target = File(directory, FileNames.unique(source.name) { File(directory, it).exists() })
                val modified = source.lastModified()
                var success = move && source.renameTo(target)
                if (!success) {
                    try {
                        source.copyTo(target)
                    } catch (e: Exception) {
                        target.delete() // no half-written copies
                        throw e
                    }
                    success = target.length() == source.length()
                    if (success && move) success = source.delete()
                    if (!success) target.delete()
                }
                if (success) {
                    target.setLastModified(if (keepModified) modified else System.currentTimeMillis())
                    touched += target.path
                    if (move) {
                        touched += source.path
                        source.parentFile?.let(folders::add)
                        renamed[item.favoriteKey] = "$volume|$path/${target.name}"
                    }
                }
                success
            }.getOrDefault(false)
            if (ok) done++
        }
        if (removeEmptyFolders) folders.forEach(::removeIfEmpty)
        scan(touched)
        OpResult(done, items.size - done, renamed)
    }

    suspend fun renameFolder(volume: String, path: String, newName: String): Boolean =
        withContext(Dispatchers.IO) {
            val source = File(volumeRoot(volume), path)
            // Android's standard top-level folders must keep their names.
            val standard = setOf("Android", "DCIM", "Pictures", "Movies", "Download", "Music", "Documents")
            if (path.isBlank() || path.trimEnd('/') in standard || !FileNames.isValid(newName)) {
                return@withContext false
            }
            val target = File(source.parentFile, newName)
            val before = source.walk().filter { it.isFile }.map { it.path }.toList()
            if (target.exists() || !source.renameTo(target)) return@withContext false
            scan(before + before.map { target.path + it.removePrefix(source.path) })
            true
        }

    suspend fun createFolder(path: String): Boolean = withContext(Dispatchers.IO) {
        File(Environment.getExternalStorageDirectory(), path).mkdirs()
    }

    private suspend fun scan(paths: List<String>) {
        if (paths.isEmpty()) return
        withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val left = AtomicInteger(paths.size)
                MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
                    if (left.decrementAndGet() == 0 && continuation.isActive) continuation.resume(Unit)
                }
            }
        }
    }

    /** Recycle bin contents (Android 11+). The system empties entries after about 30 days. */
    suspend fun trashed(): List<MediaEntity> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 30) return@withContext emptyList()
        val result = mutableListOf<MediaEntity>()
        for (volume in MediaStore.getExternalVolumeNames(context)) {
            for (kind in MediaKind.entries) {
                val collection = if (kind == MediaKind.IMAGE) MediaStore.Images.Media.getContentUri(volume)
                else MediaStore.Video.Media.getContentUri(volume)
                val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
                val projection = arrayOf(
                    MediaColumns._ID, MediaColumns.DISPLAY_NAME, MediaColumns.RELATIVE_PATH,
                    MediaColumns.MIME_TYPE, MediaColumns.DATE_MODIFIED, MediaColumns.SIZE,
                )
                resolver.query(collection, projection, args, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        result += MediaEntity(
                            volume, id, kind.ordinal, "$collection/$id", c.getString(1).orEmpty(),
                            c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4), c.getLong(4),
                            c.getLong(5), null, true,
                        )
                    }
                }
            }
        }
        result.sortedByDescending { it.dateModified }
    }

    suspend fun restore(items: List<MediaEntity>): OpResult = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 30) return@withContext OpResult(0, items.size)
        val done = items.count { item ->
            runCatching {
                resolver.update(
                    Uri.parse(item.contentUri),
                    ContentValues().apply { put(MediaColumns.IS_TRASHED, 0) }, null, null,
                ) > 0
            }.getOrDefault(false)
        }
        OpResult(done, items.size - done)
    }
}
