package com.azfar.gallery.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.gif.AnimatedImageDecoder
import coil3.request.ImageRequest
import com.azfar.gallery.R
import com.azfar.gallery.data.*
import kotlin.math.abs
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

@Composable
fun Viewer(
    vm: GalleryViewModel,
    items: List<MediaEntity>,
    startKey: String,
    run: (BottomAction, List<MediaEntity>) -> Unit,
    usesOtherPlayer: (MediaEntity) -> Boolean,
    playElsewhere: (MediaEntity) -> Unit,
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { vm.viewing.value = null }
        return
    }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val pager = rememberPagerState(
        initialPage = items.indexOfFirst { it.key == startKey }.coerceAtLeast(0),
    ) { items.size }
    val item = items[pager.currentPage.coerceIn(0, items.lastIndex)]
    var bars by remember { mutableStateOf(true) }
    val rotations = remember { mutableStateMapOf<String, Int>() }
    var step by remember { mutableIntStateOf(0) }

    val close = { vm.viewing.value = null }
    BackHandler(onBack = close)
    WindowEffects(settings, item, bars)

    LaunchedEffect(step) {
        if (step != 0) {
            pager.scrollToPage((pager.currentPage + step).coerceIn(0, items.lastIndex))
            step = 0
        }
    }

    fun act(action: BottomAction) {
        if (action == BottomAction.ROTATE) rotations[item.key] = ((rotations[item.key] ?: 0) + 90) % 360
        else run(action, listOf(item))
    }

    val background = if (settings.blackBackground) Color.Black else MaterialTheme.colorScheme.background
    Box(
        Modifier.fillMaxSize().background(background)
            // Swallow touches so the grid underneath never receives them.
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].key }) { page ->
            val current = items[page]
            val turn = rotations[current.key] ?: 0
            val onTap: (Float) -> Unit = { fraction ->
                if (settings.tapSides && fraction < 0.2f) step = -1
                else if (settings.tapSides && fraction > 0.8f) step = 1
                else bars = !bars
            }
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val sideways = turn % 180 != 0
                val size = if (sideways) Modifier.requiredSize(maxHeight, maxWidth) else Modifier.fillMaxSize()
                Box(size.rotate(turn.toFloat())) {
                    if (current.isVideo) {
                        VideoPage(
                            vm, current, settings, page == pager.currentPage, close,
                            external = if (usesOtherPlayer(current)) ({ playElsewhere(current) }) else null,
                        ) { bars = !bars }
                    } else {
                        ImagePage(current, settings, close, onTap) { delta ->
                            rotations[current.key] = ((turn + delta) % 360 + 360) % 360
                        }
                    }
                }
            }
        }

        if (bars) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x99000000))
                    .statusBarsPadding(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Text(
                    item.displayName, Modifier.weight(1f), color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = Color.White) }
                    DropdownMenu(menu, { menu = false }) {
                        BottomAction.entries.forEach { action ->
                            DropdownMenuItem({ Text(action.label) }, { menu = false; act(action) })
                        }
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                if (settings.extendedDetails) {
                    Text(
                        "${item.relativePath}${item.displayName}\n${formatSize(item.size)} · " +
                            formatDate(item.dateModified, settings.dateFormat.pattern),
                        Modifier.fillMaxWidth().background(Color(0x99000000)).padding(12.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (settings.showBottomActions) {
                    Row(
                        Modifier.fillMaxWidth().background(Color(0x99000000)).navigationBarsPadding()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        BottomAction.entries.filter { it in settings.bottomActions }.forEach { action ->
                            IconButton({ act(action) }, Modifier.padding(horizontal = 4.dp)) {
                                ActionIcon(action, item.favoriteKey in favorites)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionIcon(action: BottomAction, favorite: Boolean) {
    val white = Color.White
    when (action) {
        BottomAction.FAVORITE -> Icon(
            if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, action.label, tint = white,
        )
        BottomAction.EDIT -> Icon(Icons.Filled.Edit, action.label, tint = white)
        BottomAction.SHARE -> Icon(Icons.Filled.Share, action.label, tint = white)
        BottomAction.DELETE -> Icon(Icons.Filled.Delete, action.label, tint = white)
        BottomAction.INFO -> Icon(Icons.Filled.Info, action.label, tint = white)
        BottomAction.ROTATE -> Icon(painterResource(R.drawable.ic_rotate), action.label, tint = white)
        BottomAction.RENAME -> Icon(Icons.Filled.Create, action.label, tint = white)
        BottomAction.COPY -> Icon(painterResource(R.drawable.ic_copy), action.label, tint = white)
        BottomAction.MOVE -> Icon(painterResource(R.drawable.ic_folder), action.label, tint = white)
        BottomAction.SET_AS -> Icon(painterResource(R.drawable.ic_photos), action.label, tint = white)
    }
}

@Composable
private fun ImagePage(
    item: MediaEntity,
    settings: Settings,
    onClose: () -> Unit,
    onTap: (Float) -> Unit,
    onRotate: (Int) -> Unit,
) {
    val context = LocalContext.current
    val zoomable = rememberZoomableState(
        zoomSpec = ZoomSpec(maxZoomFactor = if (settings.deepZoom) 8f else 1f)
    )
    val state = rememberZoomableImageState(zoomable)
    var width by remember { mutableIntStateOf(1) }
    val request = remember(item.contentUri, item.dateModified, settings.highQuality) {
        val builder = ImageRequest.Builder(context)
            .data(Uri.parse(item.contentUri))
            .memoryCacheKey("full:${item.contentUri}@${item.dateModified}")
        if (item.mimeType == "image/gif") builder.decoderFactory(AnimatedImageDecoder.Factory())
        if (settings.highQuality) builder.size(4096, 4096)
        builder.build()
    }
    var turned by remember { mutableFloatStateOf(0f) }
    val rotate = Modifier.pointerInput(settings.rotateGestures, onRotate) {
        if (!settings.rotateGestures) return@pointerInput
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            turned = 0f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) turned += event.calculateRotation()
            } while (event.changes.any { it.pressed })
            if (abs(turned) > 45f) onRotate(if (turned > 0) 90 else -90)
        }
    }
    val swipes = Modifier.verticalSwipes(
        context = context,
        brightness = settings.brightnessGestures,
        volume = false,
        close = if (settings.swipeDownClose) onClose else null,
        enabled = { (zoomable.zoomFraction ?: 0f) < 0.01f },
    )
    ZoomableAsyncImage(
        model = request,
        contentDescription = item.displayName,
        state = state,
        modifier = Modifier.fillMaxSize().onSizeChanged { width = it.width }.then(rotate).then(swipes),
        onClick = { offset -> onTap(offset.x / width) },
    )
}

@Composable
private fun VideoPage(
    vm: GalleryViewModel,
    item: MediaEntity,
    settings: Settings,
    current: Boolean,
    onClose: () -> Unit,
    external: (() -> Unit)?,
    onTap: () -> Unit,
) {
    val context = LocalContext.current
    var started by remember(current) { mutableStateOf(current && settings.autoplay && external == null) }
    val swipes = Modifier.verticalSwipes(
        context = context,
        brightness = settings.videoGestures,
        volume = settings.videoGestures,
        close = if (settings.swipeDownClose && !settings.videoGestures) onClose else null,
        enabled = { true },
    )
    Box(Modifier.fillMaxSize().then(swipes), contentAlignment = Alignment.Center) {
        if (started && current && external == null) {
            val player = remember(item.contentUri) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(item.contentUri))
                    repeatMode = if (settings.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    if (settings.rememberPosition) seekTo(vm.store.position(item.contentUri))
                    prepare()
                    playWhenReady = true
                }
            }
            DisposableEffect(player) {
                onDispose {
                    val ended = player.playbackState == Player.STATE_ENDED
                    vm.store.savePosition(item.contentUri, if (ended) 0 else player.currentPosition)
                    player.release()
                }
            }
            LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { player.pause() }
            AndroidView(
                factory = { PlayerView(it) },
                modifier = Modifier.fillMaxSize(),
                update = { it.player = player },
                onRelease = { it.player = null },
            )
        } else {
            AsyncImage(
                model = Thumb(item.contentUri, item.dateModified).takeIf { item.contentUri.startsWith("content:") }
                    ?: Uri.parse(item.contentUri),
                contentDescription = item.displayName,
                modifier = Modifier.fillMaxSize().clickable(onClick = onTap),
            )
            IconButton({ if (external != null) external() else started = true }, Modifier.size(72.dp).background(Color(0x99000000))) {
                Icon(Icons.Filled.PlayArrow, "Play", Modifier.size(48.dp), tint = Color.White)
            }
        }
    }
}

/** Left half: brightness. Right half: volume. A downward swipe closes when nothing else claims it. */
private fun Modifier.verticalSwipes(
    context: Context,
    brightness: Boolean,
    volume: Boolean,
    close: (() -> Unit)?,
    enabled: () -> Boolean,
): Modifier = pointerInput(brightness, volume, close != null) {
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val window = (context as? Activity)?.window
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled()) return@awaitEachGesture
        val left = down.position.x < size.width / 2
        val adjustsBrightness = brightness && (left || !volume)
        val adjustsVolume = volume && !left
        // For photos, brightness uses only the left edge, so swipe-down still closes elsewhere.
        val edge = !volume && down.position.x < size.width / 4
        val startBrightness = window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
        val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        var x = 0f
        var y = 0f
        var vertical = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.size > 1) return@awaitEachGesture
            val change = event.changes[0]
            if (!change.pressed) break
            x += change.positionChange().x
            y += change.positionChange().y
            if (!vertical) {
                if (abs(x) > viewConfiguration.touchSlop) return@awaitEachGesture
                if (abs(y) > viewConfiguration.touchSlop) vertical = true else continue
            }
            change.consume()
            val delta = -y / size.height
            if (adjustsVolume) {
                val value = (startVolume + delta * maxVolume).toInt().coerceIn(0, maxVolume)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, AudioManager.FLAG_SHOW_UI)
            } else if (adjustsBrightness && (volume || edge) && window != null) {
                val attributes = window.attributes
                attributes.screenBrightness = (startBrightness + delta).coerceIn(0.02f, 1f)
                window.attributes = attributes
            }
        }
        val adjusted = adjustsVolume || (adjustsBrightness && (volume || edge))
        if (vertical && !adjusted && y > size.height / 6) close?.invoke()
    }
}

/** Brightness, system bars, notch and rotation apply only while the viewer is open. */
@Composable
private fun WindowEffects(settings: Settings, item: MediaEntity, bars: Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    val window = activity.window
    DisposableEffect(Unit) {
        val oldBrightness = window.attributes.screenBrightness
        val oldCutout = window.attributes.layoutInDisplayCutoutMode
        val oldOrientation = activity.requestedOrientation
        val attributes = window.attributes
        if (settings.maxBrightness) attributes.screenBrightness = 1f
        attributes.layoutInDisplayCutoutMode =
            if (settings.showNotch) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
        window.attributes = attributes
        onDispose {
            val restore = window.attributes
            restore.screenBrightness = oldBrightness
            restore.layoutInDisplayCutoutMode = oldCutout
            window.attributes = restore
            activity.requestedOrientation = oldOrientation
            WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        }
    }
    LaunchedEffect(settings.hideSystemUi, bars) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (settings.hideSystemUi || !bars) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
    }
    LaunchedEffect(settings.rotation, item.key) {
        when (settings.rotation) {
            Rotation.SYSTEM -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            Rotation.DEVICE -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
            Rotation.ASPECT -> {
                val landscape = runCatching { isLandscape(activity, item) }.getOrDefault(false)
                activity.requestedOrientation =
                    if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
    }
}

private fun isLandscape(context: Context, item: MediaEntity): Boolean {
    val bitmap = context.contentResolver.loadThumbnail(
        Uri.parse(item.contentUri), android.util.Size(256, 256), null,
    )
    return bitmap.width > bitmap.height
}
