package com.azfar.gallery.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import com.azfar.gallery.domain.MediaKind
import com.azfar.gallery.domain.MediaRecord
import com.azfar.gallery.domain.MediaSource
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

private const val BATCH = 500

class MediaStoreSource(private val context: Context) : MediaSource {

    override fun volumes(): Set<String> = MediaStore.getExternalVolumeNames(context)

    override fun version(volume: String): String = MediaStore.getVersion(context, volume)

    override fun generation(volume: String): Long? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) MediaStore.getGeneration(context, volume)
        else null

    private fun collection(volume: String, kind: MediaKind): Uri = when (kind) {
        MediaKind.IMAGE -> MediaStore.Images.Media.getContentUri(volume)
        MediaKind.VIDEO -> MediaStore.Video.Media.getContentUri(volume)
    }

    override suspend fun query(
        volume: String,
        kind: MediaKind,
        newerThan: Long?,
        onBatch: suspend (List<MediaRecord>) -> Unit,
    ) {
        val collection = collection(volume, kind)
        val hasGeneration = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val projection = buildList {
            add(MediaColumns._ID)
            add(MediaColumns.DISPLAY_NAME)
            add(MediaColumns.RELATIVE_PATH)
            add(MediaColumns.MIME_TYPE)
            add(MediaColumns.DATE_ADDED)
            add(MediaColumns.DATE_MODIFIED)
            add(MediaColumns.SIZE)
            if (hasGeneration) add(MediaColumns.GENERATION_MODIFIED)
        }.toTypedArray()
        val incremental = newerThan != null && hasGeneration
        val selection = if (incremental) "${MediaColumns.GENERATION_MODIFIED} > ?" else null
        val args = if (incremental) arrayOf(newerThan.toString()) else null

        val cursor = context.contentResolver.query(collection, projection, selection, args, null)
            ?: throw IOException("MediaStore query failed for $volume")
        cursor.use { c ->
            var batch = ArrayList<MediaRecord>(BATCH)
            while (c.moveToNext()) {
                val id = c.getLong(0)
                batch.add(
                    MediaRecord(
                        volumeName = volume,
                        mediaStoreId = id,
                        kind = kind,
                        contentUri = ContentUris.withAppendedId(collection, id).toString(),
                        displayName = c.getString(1).orEmpty(),
                        relativePath = c.getString(2).orEmpty(),
                        mimeType = c.getString(3).orEmpty(),
                        dateAdded = c.getLong(4),
                        dateModified = c.getLong(5),
                        size = c.getLong(6),
                        generationModified = if (hasGeneration) c.getLong(7) else null,
                    )
                )
                if (batch.size == BATCH) {
                    coroutineContext.ensureActive()
                    onBatch(batch)
                    batch = ArrayList(BATCH)
                }
            }
            if (batch.isNotEmpty()) onBatch(batch)
        }
    }

    override suspend fun ids(volume: String, kind: MediaKind): Set<Long> {
        val cursor = context.contentResolver.query(
            collection(volume, kind), arrayOf(MediaColumns._ID), null, null, null,
        ) ?: throw IOException("MediaStore query failed for $volume")
        return cursor.use { c ->
            val ids = HashSet<Long>(c.count)
            while (c.moveToNext()) ids.add(c.getLong(0))
            ids
        }
    }
}
