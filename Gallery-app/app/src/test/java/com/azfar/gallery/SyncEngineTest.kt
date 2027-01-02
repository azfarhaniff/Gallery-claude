package com.azfar.gallery

import com.azfar.gallery.domain.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

private const val V = "external_primary"

private class FakeSource : MediaSource {
    val items = mutableMapOf<Pair<String, Long>, MediaRecord>()
    var vols = mutableSetOf(V)
    var ver = "1"
    var gen: Long? = 0
    var fail = false
    var fullQueries = 0

    fun put(id: Long, path: String = "DCIM/", volume: String = V, kind: MediaKind = MediaKind.IMAGE) {
        gen = gen?.plus(1)
        items[volume to id] = MediaRecord(volume, id, kind, "content://$volume/$id", "$id", path,
            "image/jpeg", id, id, 1, gen)
    }

    private fun of(v: String, k: MediaKind) = items.values.filter { it.volumeName == v && it.kind == k }
    override fun volumes() = vols.toSet()
    override fun version(volume: String) = ver
    override fun generation(volume: String) = gen
    override suspend fun query(volume: String, kind: MediaKind, newerThan: Long?,
                               onBatch: suspend (List<MediaRecord>) -> Unit) {
        if (fail) error("query failed")
        if (newerThan == null) fullQueries++
        of(volume, kind).filter { newerThan == null || it.generationModified!! > newerThan }
            .chunked(2).forEach { onBatch(it) }
    }
    override suspend fun ids(volume: String, kind: MediaKind): Set<Long> {
        if (fail) error("query failed")
        return of(volume, kind).map { it.mediaStoreId }.toSet()
    }
}

private class FakeIndex : MediaIndex {
    val rows = mutableMapOf<Pair<String, Long>, Pair<MediaRecord, Boolean>>()
    val states = mutableMapOf<String, VolumeState>()
    fun visible() = rows.values.filter { it.second }.map { it.first.mediaStoreId }.toSet()
    private fun of(v: String, k: MediaKind) = rows.values.filter { it.first.volumeName == v && it.first.kind == k }
    override suspend fun knownVolumes() = rows.keys.map { it.first }.toSet() + states.keys
    override suspend fun state(volume: String) = states[volume]
    override suspend fun saveState(volume: String, state: VolumeState) { states[volume] = state }
    override suspend fun clearState(volume: String) { states.remove(volume) }
    override suspend fun upsert(records: List<MediaRecord>) =
        records.forEach { rows[it.volumeName to it.mediaStoreId] = it to true }
    override suspend fun ids(volume: String, kind: MediaKind) = of(volume, kind).map { it.first.mediaStoreId }.toSet()
    override suspend fun visibleIds(volume: String, kind: MediaKind) =
        of(volume, kind).filter { it.second }.map { it.first.mediaStoreId }.toSet()
    override suspend fun delete(volume: String, ids: Collection<Long>) = ids.forEach { rows.remove(volume to it) }
    override suspend fun hide(volume: String, ids: Collection<Long>) = ids.forEach { id ->
        rows[volume to id]?.let { rows[volume to id] = it.first to false }
    }
}

class SyncEngineTest {
    private val source = FakeSource()
    private val index = FakeIndex()
    private val engine = SyncEngine(source, index)
    private val full = MediaAccess(Access.FULL, Access.FULL)
    private val partial = MediaAccess(Access.PARTIAL, Access.PARTIAL)
    private fun sync(access: MediaAccess = full, force: Boolean = false) = runBlocking { engine.sync(access, force) }

    @Test fun additionsUpdatesAndNoDuplicates() {
        source.put(1); source.put(2); source.put(3); sync()
        source.put(1, "Pictures/"); source.put(4); sync()
        assertEquals(setOf(1L, 2L, 3L, 4L), index.visible())
        assertEquals(4, index.rows.size)
        assertEquals("Pictures/", index.rows[V to 1L]!!.first.relativePath)
    }

    @Test fun secondSyncIsIncremental() {
        source.put(1); sync()
        val before = source.fullQueries
        source.put(2); sync()
        assertEquals(before, source.fullQueries)
        assertEquals(source.gen, index.states[V]!!.generation)
    }

    @Test fun deletionIsReconciled() {
        source.put(1); source.put(2); sync()
        source.items.remove(V to 1L); sync()
        assertEquals(setOf(2L), index.rows.keys.map { it.second }.toSet())
    }

    @Test fun versionChangeForcesFullScan() {
        source.put(1); sync()
        val before = source.fullQueries
        source.ver = "2"; sync()
        assertEquals(before + 2, source.fullQueries)
    }

    @Test fun noGenerationApiAlwaysScansFully() {
        source.gen = null
        source.items[V to 1L] = MediaRecord(V, 1, MediaKind.IMAGE, "u", "1", "DCIM/", "image/jpeg", 1, 1, 1, null)
        sync(); sync()
        assertEquals(4, source.fullQueries)
    }

    @Test fun failedQueryKeepsCursorAndRows() {
        source.put(1); sync()
        val state = index.states[V]
        source.put(2); source.fail = true
        assertThrows(IllegalStateException::class.java) { sync() }
        assertEquals(state, index.states[V])
        assertEquals(setOf(1L), index.visible())
    }

    @Test fun reducedPermissionHidesButNeverDeletes() {
        source.put(1); source.put(2); sync()
        val hidden = source.items.remove(V to 2L)!!
        sync(partial, force = true)
        assertEquals(setOf(1L), index.visible())
        assertEquals(2, index.rows.size)
        source.items[V to 2L] = hidden // access restored, generation unchanged
        sync()
        assertEquals(setOf(1L, 2L), index.visible())
    }

    @Test fun oneKindRevokedHidesOnlyThatKind() {
        source.put(1); source.put(2, kind = MediaKind.VIDEO); sync()
        sync(MediaAccess(Access.FULL, Access.NONE))
        assertEquals(setOf(1L), index.visible())
        assertEquals(2, index.rows.size)
    }

    @Test fun removedVolumeIsHiddenThenRestored() {
        source.vols.add("sd"); source.put(1); source.put(2, volume = "sd"); sync()
        source.vols.remove("sd"); sync()
        assertEquals(setOf(1L), index.visible())
        assertNull(index.states["sd"])
        source.vols.add("sd"); sync()
        assertEquals(setOf(1L, 2L), index.visible())
    }

    @Test fun folderKeyNameAndSorting() {
        val a = Folder(V, "DCIM/Camera/", 1, "u", 10)
        val b = Folder("sd", "DCIM/Camera/", 5, "u", 20)
        assertEquals("Camera", a.name)
        assertNotEquals(a.key, b.key)
        assertEquals("Root", Folder(V, "", 1, "u", 1).name)
        assertEquals(listOf(b, a), listOf(a, b).sortedBy(SortBy.DATE, descending = true))
        assertEquals(listOf(a, b), listOf(b, a).sortedBy(SortBy.COUNT, descending = false))
    }

    @Test fun fileNamesAreSafeAndNeverOverwrite() {
        assertFalse(FileNames.isValid("a/b"))
        assertFalse(FileNames.isValid(".."))
        assertNull(FileNames.cleanPath("Pictures/../x"))
        assertEquals("Pictures/Trip", FileNames.cleanPath("/Pictures//Trip/"))
        val taken = setOf("a.jpg", "a (1).jpg")
        assertEquals("a (2).jpg", FileNames.unique("a.jpg") { it in taken })
        assertEquals(".env (1)", FileNames.unique(".env") { it == ".env" })
    }

    @Test fun burstOfRequestsRunsOnceAndKeepsFullFlag() = runBlocking {
        val queue = SyncQueue(debounceMillis = 20)
        val runs = mutableListOf<Boolean>()
        val job = launch { queue.consume { runs += it; false } }
        queue.request(); queue.request(forceFull = true); queue.request()
        delay(150)
        queue.request() // the forced run failed, so it is retried as full
        delay(150)
        job.cancel()
        assertEquals(listOf(true, true), runs)
    }

    @Test fun pinnedFoldersStayInPinOrder() {
        fun folder(name: String, modified: Long) = Folder(V, "$name/", 1, "", modified)
        val a = folder("A", 1)
        val b = folder("B", 2)
        val c = folder("C", 3)
        val pinned = setOf(a.key) + b.key

        val before = listOf(c, b, a).withPinnedFirst(pinned)
        assertEquals(listOf("A", "B", "C"), before.map { it.name })

        // B gets a newer file and sorts first, but its pinned place does not change.
        val after = listOf(folder("B", 9), c, a).withPinnedFirst(pinned)
        assertEquals(listOf("A", "B", "C"), after.map { it.name })
    }
}
