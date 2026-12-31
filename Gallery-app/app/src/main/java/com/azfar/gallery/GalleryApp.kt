package com.azfar.gallery

import android.app.Application
import androidx.room.Room
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import com.azfar.gallery.data.GalleryDatabase
import com.azfar.gallery.data.ThumbFetcher
import com.azfar.gallery.data.ThumbKeyer

class GalleryApp : Application(), SingletonImageLoader.Factory {
    val database by lazy {
        Room.databaseBuilder(this, GalleryDatabase::class.java, "gallery.db").build()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(ThumbKeyer())
                add(ThumbFetcher.Factory(this@GalleryApp))
                add(VideoFrameDecoder.Factory())
            }
            .build()
}
