package com.azfar.gallery.domain

object FileNames {
    private const val FORBIDDEN = "/\\:*?\"<>|"

    fun isValid(name: String) = name.isNotBlank() && name != "." && name != ".." &&
        name.none { it in FORBIDDEN || it.code < 32 } && name.encodeToByteArray().size <= 255

    /** A folder path relative to the storage root, or null if unsafe. */
    fun cleanPath(path: String): String? {
        val parts = path.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.isNotEmpty() && parts.all(::isValid)) parts.joinToString("/") else null
    }

    /** "a.jpg" becomes "a (1).jpg" and so on until [exists] says it is free. */
    fun unique(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val stem = name.substring(0, dot)
        val ext = name.substring(dot)
        var n = 1
        while (exists("$stem ($n)$ext")) n++
        return "$stem ($n)$ext"
    }
}
