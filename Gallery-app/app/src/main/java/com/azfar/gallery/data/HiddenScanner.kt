package com.azfar.gallery.data

import android.net.Uri
import android.webkit.MimeTypeMap
import com.azfar.gallery.domain.MediaKind
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * MediaStore does not list media in dot-folders or .nomedia folders, so "show hidden" walks
 * storage on demand. Needs All files access. Results are not saved in the index.
 */
object HiddenScanner {
    suspend fun scan(volumes: Map<String, File>): List<MediaEntity> = withContext(Dispatchers.IO) {
        val result = mutableListOf<MediaEntity>()
        var nextId = -1L
        for ((volume, root) in volumes) {
            val queue = ArrayDeque(listOf(root to false))
            while (queue.isNotEmpty()) {
                coroutineContext.ensureActive()
                val (folder, inherited) = queue.removeLast()
                val children = folder.listFiles() ?: continue
                val hidden = inherited || folder.name.startsWith(".") || children.any { it.name == ".nomedia" }
                for (child in children) {
                    if (child.isDirectory) {
                        val relative = child.path.removePrefix(root.path).trim('/')
                        val skip = child.name == ".thumbnails" || relative == "Android/data" ||
                            relative == "Android/obb"
                        if (!skip) queue.add(child to hidden)
                        continue
                    }
                    val isHidden = hidden || child.name.startsWith(".")
                    val systemFile = child.name.startsWith(".trashed-") || child.name.startsWith(".pending-")
                    if (!isHidden || systemFile) continue
                    val mime = MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(child.extension.lowercase()) ?: continue
                    val kind = when {
                        mime.startsWith("image/") -> MediaKind.IMAGE
                        mime.startsWith("video/") -> MediaKind.VIDEO
                        else -> continue
                    }
                    val path = folder.path.removePrefix(root.path).trim('/')
                    val seconds = child.lastModified() / 1000
                    result += MediaEntity(
                        volume, nextId--, kind.ordinal, Uri.fromFile(child).toString(), child.name,
                        if (path.isEmpty()) "" else "$path/", mime, seconds, seconds, child.length(), null, true,
                    )
                }
            }
        }
        result
    }
}
