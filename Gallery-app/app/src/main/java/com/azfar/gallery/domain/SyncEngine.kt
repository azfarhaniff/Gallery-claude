package com.azfar.gallery.domain

/** Read side. Implementations MUST throw on a failed query, never return an empty result. */
interface MediaSource {
    fun volumes(): Set<String>
    fun version(volume: String): String
    /** null where the platform has no generation API (below Android 11). */
    fun generation(volume: String): Long?
    suspend fun query(
        volume: String,
        kind: MediaKind,
        newerThan: Long?,
        onBatch: suspend (List<MediaRecord>) -> Unit,
    )
    suspend fun ids(volume: String, kind: MediaKind): Set<Long>
}

/** Local index. "Visible" means the app could access the item at the last sync. */
interface MediaIndex {
    suspend fun knownVolumes(): Set<String>
    suspend fun state(volume: String): VolumeState?
    suspend fun saveState(volume: String, state: VolumeState)
    suspend fun clearState(volume: String)
    /** Inserts or replaces, marking rows visible. */
    suspend fun upsert(records: List<MediaRecord>)
    suspend fun ids(volume: String, kind: MediaKind): Set<Long>
    suspend fun visibleIds(volume: String, kind: MediaKind): Set<Long>
    suspend fun delete(volume: String, ids: Collection<Long>)
    suspend fun hide(volume: String, ids: Collection<Long>)
}

class SyncEngine(private val source: MediaSource, private val index: MediaIndex) {

    suspend fun sync(access: MediaAccess, forceFull: Boolean) {
        if (access.none) return
        val present = source.volumes()

        // A removed volume is hidden, not deleted, and fully rescanned if it returns.
        for (volume in index.knownVolumes() - present) {
            MediaKind.entries.forEach { index.hide(volume, index.visibleIds(volume, it)) }
            index.clearState(volume)
        }

        var failure: Exception? = null
        for (volume in present) {
            try {
                syncVolume(volume, access, forceFull)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e // one bad volume must not stop the others
            }
        }
        failure?.let { throw it }
    }

    private suspend fun syncVolume(volume: String, access: MediaAccess, forceFull: Boolean) {
        // Both are read BEFORE querying, so changes made during the scan are picked up next time.
        val version = source.version(volume)
        val generation = source.generation(volume)
        val previous = index.state(volume)
        val since = previous?.generation?.takeIf {
            !forceFull && previous.version == version && generation != null && generation >= it
        }

        for (kind in MediaKind.entries) {
            val level = access.of(kind)
            if (level == Access.NONE) {
                index.hide(volume, index.visibleIds(volume, kind))
                continue
            }
            val present: Set<Long> = if (since == null) {
                fullScan(volume, kind)
            } else {
                source.query(volume, kind, since) { index.upsert(it) }
                val ids = source.ids(volume, kind)
                // Something is accessible but not visible in the index: rescan this kind.
                if ((ids - index.visibleIds(volume, kind)).isNotEmpty()) fullScan(volume, kind) else ids
            }
            // Only full access proves that a missing item is really gone.
            if (level == Access.FULL) {
                index.delete(volume, index.ids(volume, kind) - present)
            } else {
                index.hide(volume, index.visibleIds(volume, kind) - present)
            }
        }
        // Reached only if every query and write above succeeded.
        index.saveState(volume, VolumeState(version, generation))
    }

    private suspend fun fullScan(volume: String, kind: MediaKind): Set<Long> {
        val seen = HashSet<Long>()
        source.query(volume, kind, null) { batch ->
            index.upsert(batch)
            batch.forEach { seen += it.mediaStoreId }
        }
        return seen
    }
}
