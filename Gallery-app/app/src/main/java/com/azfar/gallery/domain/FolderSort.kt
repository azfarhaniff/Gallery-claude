package com.azfar.gallery.domain

enum class SortBy(val label: String) {
    NAME("Name"), PATH("Path"), SIZE("Size"), DATE("Date modified"), COUNT("Item count"),
}

fun List<Folder>.sortedBy(by: SortBy, descending: Boolean): List<Folder> {
    val name = compareBy<Folder, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
    val primary: Comparator<Folder> = when (by) {
        SortBy.NAME -> name
        SortBy.PATH -> compareBy { it.relativePath.lowercase() }
        SortBy.SIZE -> compareBy { it.size }
        SortBy.DATE -> compareBy { it.coverModified }
        SortBy.COUNT -> compareBy { it.itemCount }
    }
    val directed = if (descending) primary.reversed() else primary
    return sortedWith(directed.thenBy { it.key })
}
