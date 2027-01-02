package com.azfar.gallery.data

import android.content.Context
import com.azfar.gallery.domain.SortBy
import org.json.JSONArray
import org.json.JSONObject

const val INTERNAL_PLAYER = "internal"

enum class MediaFilter(val label: String) { ALL("Images and videos"), IMAGES("Images only"), VIDEOS("Videos only") }

enum class Rotation(val label: String) { SYSTEM("System setting"), DEVICE("Device rotation"), ASPECT("Media aspect ratio") }

enum class DateFormat(val pattern: String) {
    DMY("dd/MM/yyyy HH:mm"), DMY_TEXT("d MMM yyyy h:mm a"), ISO("yyyy-MM-dd HH:mm"), MDY("MM/dd/yyyy h:mm a"),
}

enum class BottomAction(val label: String) {
    FAVORITE("Favorite"), EDIT("Edit"), SHARE("Share"), DELETE("Delete"), ROTATE("Rotate"),
    RENAME("Rename"), COPY("Copy to"), MOVE("Move to"), SET_AS("Set as"), INFO("Properties"),
}

data class Settings(
    val folderSort: SortBy = SortBy.DATE,
    val folderDescending: Boolean = true,
    val fileSort: SortBy = SortBy.DATE,
    val fileDescending: Boolean = true,
    val filter: MediaFilter = MediaFilter.ALL,
    val columns: Int = 2,
    val fileColumns: Int = 4,
    /** Folder keys. Insertion order is the order they show in. */
    val pinned: Set<String> = emptySet(),
    val otherVideoPlayer: Boolean = false,
    /** Video format (MIME type) to app component, or INTERNAL_PLAYER. */
    val players: Map<String, String> = emptyMap(),
    val visualPicker: Boolean = true,
    val listView: Boolean = false,
    val showHidden: Boolean = false,
    val allFiles: Boolean = false,
    val dateFormat: DateFormat = DateFormat.DMY,
    val excluded: Set<String> = emptySet(),
    val createdFolders: Set<String> = emptySet(),
    val autoplay: Boolean = false,
    val rememberPosition: Boolean = false,
    val loop: Boolean = false,
    val videoGestures: Boolean = true,
    val cropSquare: Boolean = true,
    val animateGifs: Boolean = false,
    val roundedFolders: Boolean = true,
    val horizontalScroll: Boolean = false,
    val pullToRefresh: Boolean = true,
    val maxBrightness: Boolean = false,
    val blackBackground: Boolean = false,
    val hideSystemUi: Boolean = false,
    val tapSides: Boolean = false,
    val brightnessGestures: Boolean = false,
    val swipeDownClose: Boolean = true,
    val showNotch: Boolean = true,
    val rotation: Rotation = Rotation.SYSTEM,
    val deepZoom: Boolean = true,
    val rotateGestures: Boolean = true,
    val highQuality: Boolean = false,
    val extendedDetails: Boolean = false,
    val deleteEmptyFolders: Boolean = true,
    val keepModified: Boolean = true,
    val skipDeleteConfirm: Boolean = false,
    val showBottomActions: Boolean = true,
    val bottomActions: Set<BottomAction> = setOf(
        BottomAction.FAVORITE, BottomAction.EDIT, BottomAction.SHARE, BottomAction.DELETE,
        BottomAction.ROTATE, BottomAction.INFO,
    ),
    val recycleBin: Boolean = false,
) {
    fun toJson(): String = JSONObject().apply {
        put("folderSort", folderSort.name); put("folderDescending", folderDescending)
        put("fileSort", fileSort.name); put("fileDescending", fileDescending)
        put("fileColumns", fileColumns); put("pinned", JSONArray(pinned.toList()))
        put("otherVideoPlayer", otherVideoPlayer); put("players", JSONObject(players))
        put("visualPicker", visualPicker)
        put("filter", filter.name); put("columns", columns); put("listView", listView)
        put("showHidden", showHidden); put("allFiles", allFiles); put("dateFormat", dateFormat.name)
        put("excluded", JSONArray(excluded.toList())); put("createdFolders", JSONArray(createdFolders.toList()))
        put("autoplay", autoplay); put("rememberPosition", rememberPosition); put("loop", loop)
        put("videoGestures", videoGestures); put("cropSquare", cropSquare); put("animateGifs", animateGifs)
        put("rounded", roundedFolders); put("horizontalScroll", horizontalScroll)
        put("pullToRefresh", pullToRefresh); put("maxBrightness", maxBrightness)
        put("blackBackground", blackBackground); put("hideSystemUi", hideSystemUi); put("tapSides", tapSides)
        put("brightnessGestures", brightnessGestures); put("swipeDownClose", swipeDownClose)
        put("showNotch", showNotch); put("rotation", rotation.name); put("deepZoom", deepZoom)
        put("rotateGestures", rotateGestures); put("highQuality", highQuality)
        put("extendedDetails", extendedDetails); put("deleteEmptyFolders", deleteEmptyFolders)
        put("keepModified", keepModified); put("skipDeleteConfirm", skipDeleteConfirm)
        put("showBottomActions", showBottomActions)
        put("bottomActions", JSONArray(bottomActions.map { it.name })); put("recycleBin", recycleBin)
    }.toString()

    companion object {
        /** Unknown or missing values fall back to defaults. Throws if the text is not JSON. */
        fun fromJson(text: String): Settings {
            val j = JSONObject(text)
            val d = Settings()
            fun b(key: String, default: Boolean) = j.optBoolean(key, default)
            fun strings(key: String): Set<String>? =
                j.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
            return Settings(
                folderSort = enumOr(j.optString("folderSort"), d.folderSort),
                folderDescending = b("folderDescending", d.folderDescending),
                fileSort = enumOr(j.optString("fileSort"), d.fileSort),
                fileDescending = b("fileDescending", d.fileDescending),
                filter = enumOr(j.optString("filter"), d.filter),
                columns = j.optInt("columns", d.columns).coerceIn(1, 6),
                listView = b("listView", d.listView),
                fileColumns = j.optInt("fileColumns", d.fileColumns).coerceIn(1, 6),
                pinned = strings("pinned") ?: d.pinned,
                otherVideoPlayer = b("otherVideoPlayer", d.otherVideoPlayer),
                players = j.optJSONObject("players")
                    ?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } } ?: d.players,
                visualPicker = b("visualPicker", d.visualPicker),
                showHidden = b("showHidden", d.showHidden),
                allFiles = b("allFiles", d.allFiles),
                dateFormat = enumOr(j.optString("dateFormat"), d.dateFormat),
                excluded = strings("excluded") ?: d.excluded,
                createdFolders = strings("createdFolders") ?: d.createdFolders,
                autoplay = b("autoplay", d.autoplay),
                rememberPosition = b("rememberPosition", d.rememberPosition),
                loop = b("loop", d.loop),
                videoGestures = b("videoGestures", d.videoGestures),
                cropSquare = b("cropSquare", d.cropSquare),
                animateGifs = b("animateGifs", d.animateGifs),
                roundedFolders = b("rounded", d.roundedFolders),
                horizontalScroll = b("horizontalScroll", d.horizontalScroll),
                pullToRefresh = b("pullToRefresh", d.pullToRefresh),
                maxBrightness = b("maxBrightness", d.maxBrightness),
                blackBackground = b("blackBackground", d.blackBackground),
                hideSystemUi = b("hideSystemUi", d.hideSystemUi),
                tapSides = b("tapSides", d.tapSides),
                brightnessGestures = b("brightnessGestures", d.brightnessGestures),
                swipeDownClose = b("swipeDownClose", d.swipeDownClose),
                showNotch = b("showNotch", d.showNotch),
                rotation = enumOr(j.optString("rotation"), d.rotation),
                deepZoom = b("deepZoom", d.deepZoom),
                rotateGestures = b("rotateGestures", d.rotateGestures),
                highQuality = b("highQuality", d.highQuality),
                extendedDetails = b("extendedDetails", d.extendedDetails),
                deleteEmptyFolders = b("deleteEmptyFolders", d.deleteEmptyFolders),
                keepModified = b("keepModified", d.keepModified),
                skipDeleteConfirm = b("skipDeleteConfirm", d.skipDeleteConfirm),
                showBottomActions = b("showBottomActions", d.showBottomActions),
                bottomActions = strings("bottomActions")
                    ?.mapNotNull { name -> BottomAction.entries.find { it.name == name } }?.toSet()
                    ?: d.bottomActions,
                recycleBin = b("recycleBin", d.recycleBin),
            )
        }

        private inline fun <reified T : Enum<T>> enumOr(name: String, default: T): T =
            enumValues<T>().find { it.name == name } ?: default
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val positions = context.getSharedPreferences("video_positions", Context.MODE_PRIVATE)

    fun load(): Settings =
        prefs.getString("json", null)?.let { runCatching { Settings.fromJson(it) }.getOrNull() } ?: Settings()

    fun save(settings: Settings) = prefs.edit().putString("json", settings.toJson()).apply()

    fun favorites(): Set<String> = prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
    fun saveFavorites(value: Set<String>) = prefs.edit().putStringSet("favorites", value).apply()

    var lastAccess: String?
        get() = prefs.getString("lastAccess", null)
        set(value) = prefs.edit().putString("lastAccess", value).apply()

    fun position(uri: String): Long = positions.getLong(uri, 0)
    fun savePosition(uri: String, millis: Long) = positions.edit().putLong(uri, millis).apply()
}

/** Favorites follow the file's place, so they survive a reinstall and can be exported. */
val MediaEntity.favoriteKey get() = "$volumeName|$relativePath$displayName"
