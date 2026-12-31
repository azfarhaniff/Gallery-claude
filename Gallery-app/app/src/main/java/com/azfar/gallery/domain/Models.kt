package com.azfar.gallery.domain

enum class MediaKind { IMAGE, VIDEO }

/** NONE: not granted. PARTIAL: Android 14+ "selected photos and videos". */
enum class Access { NONE, PARTIAL, FULL }

data class MediaAccess(val images: Access, val videos: Access) {
    fun of(kind: MediaKind) = if (kind == MediaKind.IMAGE) images else videos
    val none get() = images == Access.NONE && videos == Access.NONE
    val partial get() = !none && (images != Access.FULL || videos != Access.FULL)
}

data class MediaRecord(
    val volumeName: String,
    val mediaStoreId: Long,
    val kind: MediaKind,
    val contentUri: String,
    val displayName: String,
    val relativePath: String,
    val mimeType: String,
    val dateAdded: Long,
    val dateModified: Long,
    val size: Long,
    val generationModified: Long?,
)

data class VolumeState(val version: String, val generation: Long?)

data class Folder(
    val volumeName: String,
    val relativePath: String,
    val itemCount: Int,
    val coverUri: String,
    val coverModified: Long,
    val size: Long = 0,
) {
    /** Stable logical key: two folders with the same name in different places stay separate. */
    val key get() = "$volumeName\u0000$relativePath"
    val name get() = relativePath.trimEnd('/').substringAfterLast('/').ifEmpty { "Root" }
}
