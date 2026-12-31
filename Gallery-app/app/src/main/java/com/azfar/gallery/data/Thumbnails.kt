package com.azfar.gallery.data

import android.net.Uri
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import android.content.Context

data class Thumb(val uri: String, val modified: Long)

/** Uses Android's own thumbnail cache, far faster than decoding originals. */
class ThumbFetcher(private val context: Context, private val data: Thumb) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bitmap = context.contentResolver.loadThumbnail(Uri.parse(data.uri), Size(512, 512), null)
        return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory(private val context: Context) : Fetcher.Factory<Thumb> {
        override fun create(data: Thumb, options: Options, imageLoader: ImageLoader): Fetcher =
            ThumbFetcher(context, data)
    }
}

class ThumbKeyer : Keyer<Thumb> {
    override fun key(data: Thumb, options: Options) = "${data.uri}@${data.modified}"
}
