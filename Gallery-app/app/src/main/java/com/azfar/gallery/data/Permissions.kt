package com.azfar.gallery.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.azfar.gallery.domain.Access
import com.azfar.gallery.domain.MediaAccess

object Permissions {
    fun toRequest(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun current(context: Context): MediaAccess {
        fun granted(permission: String) =
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT < 33) {
            val level =
                if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) Access.FULL else Access.NONE
            return MediaAccess(level, level)
        }
        val selected = Build.VERSION.SDK_INT >= 34 &&
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        fun level(permission: String) = when {
            granted(permission) -> Access.FULL
            selected -> Access.PARTIAL
            else -> Access.NONE
        }
        return MediaAccess(
            level(Manifest.permission.READ_MEDIA_IMAGES),
            level(Manifest.permission.READ_MEDIA_VIDEO),
        )
    }
}
