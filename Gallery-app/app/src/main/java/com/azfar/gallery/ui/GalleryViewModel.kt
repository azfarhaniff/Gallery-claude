package com.azfar.gallery.ui

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.azfar.gallery.GalleryApp
import com.azfar.gallery.data.*
import com.azfar.gallery.domain.*
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data class Open(val key: String, val title: String) : Screen
    data object Bin : Screen
    data object SettingsPage : Screen
}

private const val VIRTUAL = "virtual"
private const val FAVORITES = "Favorites/"

val Folder.isVirtual get() = volumeName == VIRTUAL
val MediaEntity.key get() = "$volumeName/$mediaStoreId"
val MediaEntity.folderKey get() = "$volumeName\u0000$relativePath"
val MediaEntity.isVideo get() = kind == MediaKind.VIDEO.ordinal

/** Excluding a folder also excludes its subfolders. */
private fun Set<String>.excludes(folderKey: String) =
    any { folderKey == it || (it.endsWith("/") && folderKey.startsWith(it)) }

private data class View(
    val settings: Settings,
    val favorites: Set<String>,
    val hidden: List<MediaEntity>,
    val showExcluded: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = (app as GalleryApp).database.dao()
    private val engine = SyncEngine(MediaStoreSource(app), RoomMediaIndex(dao))
    private val queue = SyncQueue()
    val store = SettingsStore(app)
    val ops = FileOps(app)

    val settings = MutableStateFlow(store.load())
    val favorites = MutableStateFlow(store.favorites())
    val access = MutableStateFlow(Permissions.current(app))
    val syncing = MutableStateFlow(!Permissions.current(app).none)
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val message = MutableStateFlow<String?>(null)
    val screen = MutableStateFlow<Screen>(Screen.Home)
    val viewing = MutableStateFlow<String?>(null)
    val search = MutableStateFlow("")
    val selection = MutableStateFlow<Set<String>>(emptySet())
    val tempHidden = MutableStateFlow(false)
    val tempExcluded = MutableStateFlow(false)
    val bin = MutableStateFlow<List<MediaEntity>>(emptyList())
    private val hidden = MutableStateFlow<List<MediaEntity>>(emptyList())
    private var hiddenJob: Job? = null

    private val view = combine(settings, favorites, hidden, tempExcluded, ::View)
    private val indexed = dao.all().safely().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1)

    /** A failed database read is retried, never allowed to crash the app. */
    private fun <T> Flow<T>.safely(): Flow<T> = retryWhen { cause, attempt ->
        Log.e("GalleryData", "read failed", cause)
        delay(500)
        attempt < 3
    }.catch { error.value = "Couldn't read the library." }

    private fun kinds(filter: MediaFilter) = when (filter) {
        MediaFilter.ALL -> listOf(0, 1)
        MediaFilter.IMAGES -> listOf(MediaKind.IMAGE.ordinal)
        MediaFilter.VIDEOS -> listOf(MediaKind.VIDEO.ordinal)
    }

    private val rows = settings.map { kinds(it.filter) }.distinctUntilChanged()
        .flatMapLatest { dao.folders(it).safely() }

    /** null until the database has answered. */
    val allFolders: StateFlow<List<Folder>?> = combine(rows, indexed, view) { rows, all, v ->
        val s = v.settings
        val byKey = LinkedHashMap<String, Folder>()
        rows.forEach {
            val f = Folder(it.volumeName, it.relativePath, it.itemCount, it.coverUri, it.coverModified, it.size)
            byKey[f.key] = f
        }
        v.hidden.filter { it.kind in kinds(s.filter) }.groupBy { it.folderKey }.forEach { (key, list) ->
            val cover = list.maxBy { it.dateModified }
            val old = byKey[key]
            byKey[key] = Folder(
                cover.volumeName, cover.relativePath, list.size + (old?.itemCount ?: 0),
                cover.contentUri, cover.dateModified, list.sumOf { it.size } + (old?.size ?: 0),
            )
        }
        var list = byKey.values.toList()
        if (!v.showExcluded) list = list.filterNot { s.excluded.excludes(it.key) }
        list = list.sortedBy(s.folderSort, s.folderDescending)
        val favorite = all.filter {
            it.favoriteKey in v.favorites && it.kind in kinds(s.filter) &&
                (v.showExcluded || !s.excluded.excludes(it.folderKey))
        }
        if (favorite.isNotEmpty()) {
            val cover = favorite.first()
            list = listOf(
                Folder(VIRTUAL, FAVORITES, favorite.size, cover.contentUri, cover.dateModified, favorite.sumOf { it.size })
            ) + list
        }
        list.sortedByDescending { it.key in s.pinned } // stable, so pinned keep the chosen order
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The main screen's folders, narrowed by its search box. */
    val folders: StateFlow<List<Folder>?> = combine(allFolders, search, screen) { list, query, at ->
        if (at != Screen.Home || query.isBlank()) list
        else list?.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Files of the open folder, or every file when "all files" is the main screen. */
    val media: StateFlow<List<MediaEntity>> = combine(indexed, view, screen, search) { all, v, at, query ->
        val s = v.settings
        val source = (all + v.hidden).filter { it.kind in kinds(s.filter) }
        val list = when {
            at is Screen.Open && at.key.startsWith(VIRTUAL) -> source.filter {
                it.favoriteKey in v.favorites && (v.showExcluded || !s.excluded.excludes(it.folderKey))
            }
            at is Screen.Open -> source.filter { it.folderKey == at.key }
            v.showExcluded -> source
            else -> source.filterNot { s.excluded.excludes(it.folderKey) }
        }.let { found ->
            if (query.isNotBlank()) {
                found.filter { it.displayName.contains(query.trim(), ignoreCase = true) }
            } else found
        }
        val comparator: Comparator<MediaEntity> = when (s.fileSort) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName }
            SortBy.PATH -> compareBy { it.relativePath + it.displayName }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.DATE, SortBy.COUNT -> compareBy { it.dateModified }
        }
        list.sortedWith(if (s.fileDescending) comparator.reversed() else comparator)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = queue.request()
    }

    init {
        app.contentResolver.registerContentObserver(MediaStore.AUTHORITY_URI, true, observer)
        viewModelScope.launch(Dispatchers.IO) { queue.consume(::runSync) }
    }

    private suspend fun runSync(forceFull: Boolean): Boolean {
        val current = Permissions.current(getApplication())
        if (current.none) {
            syncing.value = false
            return false
        }
        syncing.value = true
        val started = SystemClock.elapsedRealtime()
        return try {
            engine.sync(current, forceFull)
            store.lastAccess = current.toString()
            error.value = null
            Log.i("GallerySync", "full=$forceFull took ${SystemClock.elapsedRealtime() - started} ms")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("GallerySync", "sync failed", e)
            error.value = "Couldn't update the library. Showing the last saved view."
            false
        } finally {
            syncing.value = false
        }
    }

    fun refresh() {
        val now = Permissions.current(getApplication())
        access.value = now
        if (now.none) return
        val changed = store.lastAccess != now.toString()
        syncing.value = true
        queue.request(forceFull = changed || now.partial)
        reloadExtras()
    }

    fun rescan() {
        syncing.value = true
        queue.request(forceFull = true)
        reloadExtras()
    }

    /** Hidden files and the bin are read on demand, not indexed. */
    private fun reloadExtras() {
        if (screen.value == Screen.Bin) loadBin()
        hiddenJob?.cancel()
        if (!(settings.value.showHidden || tempHidden.value) || !ops.allowed()) {
            hidden.value = emptyList()
            return
        }
        hiddenJob = viewModelScope.launch {
            val roots = MediaStore.getExternalVolumeNames(getApplication())
                .associateWith { ops.volumeRoot(it) }
            hidden.value = HiddenScanner.scan(roots)
        }
    }

    private fun loadBin() {
        viewModelScope.launch {
            bin.value = runCatching { ops.trashed() }.getOrDefault(emptyList())
        }
    }

    fun go(to: Screen) {
        selection.value = emptySet()
        search.value = ""
        screen.value = to
        if (to == Screen.Bin) loadBin()
    }

    fun update(change: Settings.() -> Settings) {
        val new = settings.value.change()
        settings.value = new
        store.save(new)
    }

    fun showHidden(temporary: Boolean) {
        tempHidden.value = temporary
        reloadExtras()
    }

    fun setShowHidden(value: Boolean) {
        update { copy(showHidden = value) }
        reloadExtras()
    }

    fun toggle(key: String) {
        selection.value = selection.value.let { if (key in it) it - key else it + key }
    }

    fun togglePin(keys: Set<String>) {
        update { copy(pinned = if (pinned.containsAll(keys)) pinned - keys else pinned + keys) }
        selection.value = emptySet()
    }

    /** Hiding is inside this app only; files are not touched. Subfolders are hidden too. */
    fun hideFolders(keys: Set<String>) {
        update { copy(excluded = excluded + keys) }
        selection.value = emptySet()
    }

    fun unhideFolders(keys: Set<String>) {
        update { copy(excluded = excluded.filterNot { mark -> keys.any { setOf(mark).excludes(it) } }.toSet()) }
        selection.value = emptySet()
    }

    private fun setFavorites(value: Set<String>) {
        favorites.value = value
        store.saveFavorites(value)
    }

    fun toggleFavorite(items: List<MediaEntity>) {
        val keys = items.map { it.favoriteKey }.toSet()
        setFavorites(if (favorites.value.containsAll(keys)) favorites.value - keys else favorites.value + keys)
        selection.value = emptySet()
    }

    fun importFavorites(lines: List<String>) {
        val valid = lines.map { it.trim() }.filter { '|' in it }
        setFavorites(favorites.value + valid)
        message.value = "Imported ${valid.size} favorites"
    }

    fun importSettings(text: String) {
        val imported = runCatching { Settings.fromJson(text) }.getOrNull()
        if (imported == null) {
            message.value = "That file is not a settings export"
            return
        }
        update { imported }
        reloadExtras()
        message.value = "Settings imported"
    }

    /** Every indexed file in the given folders, whatever the current filter. */
    suspend fun itemsIn(folderKeys: Set<String>): List<MediaEntity> =
        (indexed.first() + hidden.value).filter { it.folderKey in folderKeys }

    private fun operate(verb: String, block: suspend () -> OpResult) {
        if (busy.value) return
        busy.value = true
        selection.value = emptySet()
        viewModelScope.launch {
            try {
                val result = block()
                if (result.renamed.isNotEmpty()) {
                    setFavorites(favorites.value.map { result.renamed[it] ?: it }.toSet())
                }
                message.value = "$verb ${result.done}" +
                    if (result.failed > 0) ", ${result.failed} failed" else ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("GalleryFiles", "operation failed", e)
                message.value = "That didn't work: ${e.message}"
            } finally {
                busy.value = false
                queue.request()
                reloadExtras()
            }
        }
    }

    fun delete(items: List<MediaEntity>, toBin: Boolean) = operate(if (toBin) "Moved to bin:" else "Deleted") {
        ops.delete(items, toBin, settings.value.deleteEmptyFolders)
    }

    fun restore(items: List<MediaEntity>) = operate("Restored") { ops.restore(items) }

    fun rename(item: MediaEntity, name: String) = operate("Renamed") { ops.rename(item, name) }

    fun transfer(items: List<MediaEntity>, volume: String, path: String, move: Boolean) =
        operate(if (move) "Moved" else "Copied") {
            ops.transfer(
                items, volume, path, move,
                settings.value.keepModified, settings.value.deleteEmptyFolders,
            )
        }

    fun renameFolder(folder: Folder, name: String) = operate("Renamed folder") {
        val ok = ops.renameFolder(folder.volumeName, folder.relativePath, name)
        if (ok) {
            val old = "${folder.volumeName}|${folder.relativePath}"
            val parent = folder.relativePath.trimEnd('/').substringBeforeLast('/', "")
            val new = "${folder.volumeName}|" + (if (parent.isEmpty()) "" else "$parent/") + "$name/"
            setFavorites(favorites.value.map { if (it.startsWith(old)) new + it.removePrefix(old) else it }.toSet())
            // Pins and hidden marks follow the folder too.
            fun moved(keys: Set<String>) = keys.map {
                val plain = it.replace('\u0000', '|')
                if (plain.startsWith(old)) (new + plain.removePrefix(old)).replaceFirst('|', '\u0000') else it
            }.toSet()
            update { copy(pinned = moved(pinned), excluded = moved(excluded)) }
        }
        OpResult(if (ok) 1 else 0, if (ok) 0 else 1)
    }

    fun createFolder(path: String) = operate("Created folder") {
        val ok = ops.createFolder(path)
        if (ok) {
            update { copy(createdFolders = createdFolders + "$path/") }
        }
        OpResult(if (ok) 1 else 0, if (ok) 0 else 1)
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }
}
