package com.minimaui.app.music.ui

import com.minimaui.app.ui.components.*
import com.minimaui.app.ui.theme.*
import com.minimaui.app.ui.FixedDesignCanvas

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.minimaui.app.R
import com.minimaui.app.music.Song
import com.minimaui.app.audio.Haptics
import com.minimaui.app.audio.Sfx
import com.minimaui.app.audio.UiSounds
import com.minimaui.app.music.formatTime
import com.minimaui.app.music.rememberSongCover
import com.minimaui.app.ui.menu.DetailsDialog
import com.minimaui.app.music.ui.menu.SettingEntry
import com.minimaui.app.music.ui.menu.SettingsCategory
import com.minimaui.app.music.ui.menu.SettingsMenuOverlay
import com.minimaui.app.music.ui.menu.SettingsMenuState
import com.minimaui.app.music.ui.menu.settingsBackdrop
import com.minimaui.app.music.ui.search.SongSearch
import com.minimaui.app.music.ui.search.SongSearchOverlay
import com.minimaui.app.music.ui.WaveBackground
import com.minimaui.app.music.ui.WaveStore
import com.minimaui.app.music.ui.rememberWaveImport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

@Composable
fun MusicScreen(
    songs: List<Song>?,
    allowed: Boolean,
    controller: MediaController?,
    sounds: UiSounds,
    haptics: Haptics,
    onRescan: () -> Unit,
    onExit: () -> Unit,
) {
    FixedDesignCanvas {
        when {
            !allowed -> Message("Allow MinimaUI Music to see your music to list your songs.")
            songs == null -> Unit
            songs.isEmpty() -> Message("No songs in the Music folder.")
            else -> PlayerScreen(songs, controller, sounds, haptics, onRescan, onExit)
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = TextSecondary, fontSize = 34.sp)
    }
}

private class PlayerState {
    var mediaId by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
    var shuffle by mutableStateOf(false)
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)

    fun sync(p: Player) {
        mediaId = p.currentMediaItem?.mediaId
        playing = p.isPlaying
        shuffle = p.shuffleModeEnabled
        repeat = p.repeatMode
        position = p.currentPosition
        duration = p.duration.takeIf { it > 0 } ?: 0L
    }
}

@Composable
private fun rememberPlayerState(controller: MediaController?): PlayerState {
    val s = remember { PlayerState() }
    val dimmed = LocalDimmed.current
    DisposableEffect(controller) {
        if (controller == null) return@DisposableEffect onDispose { }
        s.sync(controller)
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = s.sync(player)
        }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }
    // The position is polled while playing; once the screen is dimmed, only once a second.
    LaunchedEffect(controller, s.playing, dimmed) {
        while (controller != null && s.playing) {
            s.position = controller.currentPosition
            delay(if (dimmed) 1000 else 250)
        }
    }
    return s
}

/** The two views, swapped with Y: the list and the cover flow. Which songs each shows is its [Source] (a menu setting). */
private enum class Layout { List, Flow }

/** What a view shows: the favorites or all songs (both views may show the same). */
private enum class Source(val label: String) { Favorites("Favorites"), AllSongs("All Songs") }

/** Where the focus is: the songs, the now-playing pill, or, in the open Now Playing, its controls or its progress bar. */
private enum class Zone { Browse, Pill, Controls, Seek }

private fun along(table: FloatArray, at: Float): Float {
    val i = at.toInt().coerceIn(0, table.size - 2)
    val t = (at - i).coerceIn(0f, 1f)
    return table[i] + (table[i + 1] - table[i]) * t
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/** The names and details come in over the last part of the stretch (as the Apps folders' names do). */
private fun lateFade(e: Float) = ((e - 0.6f) / 0.4f).coerceIn(0f, 1f)
/** The other controls grow in mid-way (as the folder's apps do). */
private fun slotIn(e: Float) = ((e - 0.3f) / 0.4f).coerceIn(0f, 1f)

// The list layout (design px): pills down the left, the focused one in the middle and largest; the focused song's cover on the right.
private const val ListCX = 547f
private const val ListCY = 540f
private val ListOffsets = floatArrayOf(0f, 124f, 240f, 350f, 456f, 558f, 658f, 756f)
private val ListWidths = floatArrayOf(772f, 692f, 646f, 620f, 604f, 592f, 582f, 574f)
private val ListHeights = floatArrayOf(104f, 88f, 86f, 84f, 82f, 80f, 78f, 76f)
private val ListAlphas = floatArrayOf(1f, 1f, 1f, 0.8f, 0.5f, 0.25f, 0.08f, 0f)
private const val ListFont = 36f
private const val BigCoverX = 1197f
private const val BigCoverY = 146f
// The scrollbar left of the pills.
private const val BarX = 70f
private const val BarTop = 130f
private const val BarHeight = 820f

// The cover flow layout: the focused cover in the middle, the others smaller and further out, fading toward the edges.
private const val FlowCY = 417f
private const val CoverSize = 455f
private const val CoverCorner = 50f
// Like the iPod's Cover Flow: the focused cover faces you; the others turn toward the middle and stack closely on each side,
// each a little further out. A cover between the middle and its first side place (while the flow glides) turns and moves part-way.
private const val FlowCamera = 12f // how far the eye is from a turned cover (Compose units, times density): far enough that the turn reads without distortion
private const val FlowEdgeFade = 22f // the gap between the third side cover's outer edge and the screen's edge (measured: it ends at 1898): idle covers stay whole, a moving one fades as it crosses
private const val FlowSideX = 405f   // the first side cover's centre, from the middle
private const val FlowSideGap = 180f // each further side cover
private const val FlowSideScale = 0.84f
private const val FlowTurn = 38f     // degrees the side covers are turned
private val FlowAlphas = floatArrayOf(1f, 1f, 1f, 1f, 0.85f, 0.45f, 0f)

/** The horizontal distance from the middle of a cover [ad] places away (fractional while gliding). */
private fun flowX(ad: Float) = if (ad < 1f) ad * FlowSideX else FlowSideX + (ad - 1f) * FlowSideGap
private fun flowScale(ad: Float) = 1f - (1f - FlowSideScale) * ad.coerceAtMost(1f)
private fun flowTurn(ad: Float) = FlowTurn * ad.coerceAtMost(1f)

// How often a held direction may move along the songs (ms): the moves stay readable and the animation keeps up.
private const val ListStepMs = 80L
private const val FlowStepMs = 140L

// The now-playing pill (its corner on each layout), and the Now Playing panel it stretches into. The pill's corner is the mini
// cover's plus the gap around it, so the gap is the same all the way round.
private const val PW = 750f
private const val PH = 200f
private const val PillPad = 27.5f
private const val MiniCover = PH - 2 * PillPad
private const val MiniCorner = 32f
private const val PR = MiniCorner + PillPad
private val ListPill = Offset(1050f, 718f)
private val FlowPill = Offset(585f, 752f)
private const val EX = 115f
private const val EY = 125f
private const val EW = 1700f
private const val EH = 848f
private const val BigCover = 704f
private const val BigCoverCorner = 40f
private const val ER = BigCoverCorner + (198f - EY) // the big cover's corner plus its gap to the panel's edge
private const val SeekX = 994f
private const val SeekY = 520f
private const val SeekW = 715f
private const val SeekH = 44f
private const val SeekStepMs = 5_000L

private class Control(val cx: Float, val d: Float)
private val Controls = listOf(Control(1142f, 156f), Control(1365f, 184f), Control(1588f, 156f))
private const val ControlLift = 1.06f
private const val ControlsCY = 757f
private const val PillGlyph = 56f

private const val Prefs = "music"
private const val LayoutKey = "layout"
private const val SoundsKey = "sounds"
private const val WaveKey = "wave"
private const val DuplicatesKey = "hideDuplicates"
private const val FavoritesKey = "favorites"
private const val ListSourceKey = "listSource"
private const val FlowSourceKey = "flowSource"
// Start held this long opens the menu (a shorter press plays / pauses); Select released within SelectTapMs opens the details.
private const val StartHoldMs = 500L
private const val SelectTapMs = 450L

@Composable
private fun PlayerScreen(
    allSongs: List<Song>,
    controller: MediaController?,
    sounds: UiSounds,
    haptics: Haptics,
    onRescan: () -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(Prefs, Context.MODE_PRIVATE) }
    val state = rememberPlayerState(controller)
    var hideDuplicates by remember { mutableStateOf(prefs.getBoolean(DuplicatesKey, false)) }
    // Hide Duplicates: only the first song of each exact title is listed (and queued).
    val library = remember(allSongs, hideDuplicates) { if (hideDuplicates) allSongs.distinctBy { it.title } else allSongs }
    // Favorites (the cover flow), kept by the songs' ids, in the library's order.
    var favoriteIds by remember { mutableStateOf(prefs.getStringSet(FavoritesKey, emptySet()).orEmpty().toSet()) }
    val favorites = remember(library, favoriteIds) { library.filter { it.mediaId in favoriteIds } }
    val byId = remember(allSongs) { allSongs.associateBy { it.mediaId } }
    val current = state.mediaId?.let { byId[it] }

    var layout by remember { mutableStateOf(if (prefs.getString(LayoutKey, null) == Layout.Flow.name) Layout.Flow else Layout.List) }
    // By default the list shows all songs and the cover flow the favorites.
    val sources = remember {
        mutableStateMapOf(
            Layout.List to (Source.entries.firstOrNull { it.name == prefs.getString(ListSourceKey, null) } ?: Source.AllSongs),
            Layout.Flow to (Source.entries.firstOrNull { it.name == prefs.getString(FlowSourceKey, null) } ?: Source.Favorites),
        )
    }
    fun sourceOf(l: Layout) = sources.getValue(l)
    fun songsOf(l: Layout) = if (sourceOf(l) == Source.Favorites) favorites else library
    val songs = songsOf(layout)
    var iconShown by remember { mutableStateOf(com.minimaui.app.music.MusicActivity.iconShown(context)) }
    var soundsOn by remember { mutableStateOf(prefs.getBoolean(SoundsKey, true)) }
    var waveOn by remember { mutableStateOf(prefs.getBoolean(WaveKey, true)) }
    var wave by remember { mutableStateOf(WaveStore.load(context)) }
    // The launcher's Media wave look (and its wave), read again whenever the player comes back to the screen.
    var mediaLook by remember { mutableStateOf(WaveStore.mediaLook(context)) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                mediaLook = WaveStore.mediaLook(context)
                wave = WaveStore.load(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Restore Wave: pick a Custom_wave_N.xmb saved by MinimaUI (Backup/Custom Wave) and use it (turning the wave on).
    val importWave = rememberWaveImport(
        onImported = { cfg -> wave = cfg; waveOn = true; prefs.edit().putBoolean(WaveKey, true).apply() },
        onError = { sounds.play(Sfx.Error) },
    )
    sounds.enabled = soundsOn
    // Each view keeps its own place.
    val targets = remember { mutableStateMapOf(Layout.List to 0, Layout.Flow to 0) }
    val target = targets.getValue(layout)
    fun setTarget(to: Int) { targets[layout] = to }
    var placed by remember { mutableStateOf(false) }
    // Opens on the song that is playing.
    LaunchedEffect(controller) {
        if (!placed && controller != null) {
            val id = controller.currentMediaItem?.mediaId
            Layout.entries.forEach { l -> songsOf(l).indexOfFirst { it.mediaId == id }.takeIf { it >= 0 }?.let { targets[l] = it } }
            placed = true
        }
    }
    LaunchedEffect(library, favorites, sources[Layout.List], sources[Layout.Flow]) { Layout.entries.forEach { l -> targets[l] = targets.getValue(l).coerceIn(0, maxOf(songsOf(l).lastIndex, 0)) } }
    val listPos = animateFloatAsState(targets.getValue(Layout.List).toFloat(), tween(220, easing = EaseInOut), label = "listPos")
    val flowPos = animateFloatAsState(targets.getValue(Layout.Flow).toFloat(), tween(220, easing = EaseInOut), label = "flowPos")
    var zone by remember { mutableStateOf(Zone.Browse) }
    var control by remember { mutableIntStateOf(1) }
    val morph = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var pressTick by remember { mutableIntStateOf(0) }
    val lastMove = remember { longArrayOf(0L) }
    val held = remember { mutableSetOf<Key>() }
    val menu = remember { SettingsMenuState(sounds) }
    val levels = rememberLevels()
    val search = remember { SongSearch(sounds) }
    // Skipping from the pill or Now Playing brings the songs along to the new one (if it is in this view).
    LaunchedEffect(state.mediaId) {
        if (zone != Zone.Browse) songs.indexOfFirst { it.mediaId == state.mediaId }.takeIf { it >= 0 }?.let { setTarget(it) }
    }

    /** Queues [list] (the view the song is played from: all songs, or the favorites) unless it is queued already. */
    fun ensureQueue(c: MediaController, list: List<Song>) {
        val same = c.mediaItemCount == list.size && (0 until c.mediaItemCount).all { c.getMediaItemAt(it).mediaId == list[it].mediaId }
        if (!same) {
            c.setMediaItems(list.map { it.toMediaItem() })
            c.prepare()
        }
    }
    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
    }
    fun playFrom(list: List<Song>, i: Int) {
        val c = controller ?: return
        val song = list.getOrNull(i) ?: return
        if (song.mediaId == c.currentMediaItem?.mediaId) { toggle(); return }
        ensureQueue(c, list)
        c.seekTo(i, 0L)
        c.prepare()
        c.play()
    }
    fun play(i: Int) = playFrom(songs, i)
    fun shuffleAll() {
        val c = controller ?: return
        if (songs.isEmpty()) return
        ensureQueue(c, songs)
        c.shuffleModeEnabled = true
        val i = songs.indices.random()
        c.seekTo(i, 0L)
        c.prepare()
        c.play()
        setTarget(i)
    }
    fun expand() {
        if (current == null) return
        sounds.play(Sfx.CancelConfirm) // as opening an Apps folder
        haptics.play(com.minimaui.app.audio.Feel.PillOpen)
        zone = Zone.Controls
        control = 1
        scope.launch { morph.animateTo(1f, tween(450, easing = EaseInOut)) }
    }
    fun collapse() {
        zone = Zone.Pill
        scope.launch { morph.animateTo(0f, tween(380, easing = EaseInOut)) }
    }
    fun activate(k: Int) {
        val c = controller ?: return
        when (k) {
            0 -> c.seekToPrevious()
            1 -> toggle()
            2 -> c.seekToNext()
        }
    }
    fun seekBy(ms: Long) {
        val c = controller ?: return
        val d = c.duration.takeIf { it > 0 } ?: return
        val from = c.currentPosition
        c.seekTo((from + ms).coerceIn(0L, d - 500L))
        state.position = c.currentPosition
        // A low tick for each step; reaching the song's start is a firmer click (and pushing on past it, nothing).
        when {
            c.currentPosition == 0L && from > 0L -> haptics.play(com.minimaui.app.audio.Feel.SeekStart)
            c.currentPosition != from -> haptics.play(com.minimaui.app.audio.Feel.SeekStep)
        }
    }
    fun setLayout(to: Layout) {
        layout = to
        prefs.edit().putString(LayoutKey, to.name).apply()
        haptics.tick()
        if (songsOf(to).isEmpty() && zone == Zone.Browse && current != null) zone = Zone.Pill
    }
    /** Moves along the songs, at most once every [ListStepMs] / [FlowStepMs] while a direction is held. */
    fun move(to: Int, repeat: Boolean = false, jump: Boolean = false) {
        if (songs.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val gap = if (layout == Layout.List) ListStepMs else FlowStepMs
        if (repeat && now - lastMove[0] < gap) return
        val clamped = to.coerceIn(0, songs.lastIndex)
        if (clamped != target) {
            setTarget(clamped); lastMove[0] = now; sounds.play(Sfx.Navigate)
            // The cover flow turns like a wheel with detents; a letter jump is a double click.
            if (jump) haptics.play(com.minimaui.app.audio.Feel.LetterJump)
            else if (layout == Layout.Flow) haptics.play(com.minimaui.app.audio.Feel.Detent)
        }
    }
    /** L1 / R1: the first song of the previous / next letter (or, going back from inside a letter, the first song of this one). */
    fun letterStart(from: Int, dir: Int): Int {
        if (songs.isEmpty()) return 0
        fun letter(i: Int) = songs[i].title.firstOrNull()?.uppercaseChar()
        var i = from
        if (dir > 0) {
            while (i < songs.lastIndex && letter(i + 1) == letter(from)) i++
            return (i + 1).coerceAtMost(songs.lastIndex)
        }
        if (i > 0 && letter(i - 1) == letter(from)) {
            while (i > 0 && letter(i - 1) == letter(from)) i--
            return i
        }
        i = (from - 1).coerceAtLeast(0)
        val l = letter(i)
        while (i > 0 && letter(i - 1) == l) i--
        return i
    }
    fun focusZone(to: Zone) {
        if (to != zone) { zone = to; sounds.play(Sfx.Navigate) }
    }
    fun toggleFavorite(song: Song) {
        favoriteIds = if (song.mediaId in favoriteIds) favoriteIds - song.mediaId else favoriteIds + song.mediaId
        prefs.edit().putStringSet(FavoritesKey, favoriteIds).apply()
    }
    /** The menu's Cover Flow / List settings: switch what view [l] shows, staying on the song that is playing if it is there. */
    fun cycleSource(l: Layout) {
        val to = if (sourceOf(l) == Source.Favorites) Source.AllSongs else Source.Favorites
        sources[l] = to
        prefs.edit().putString(if (l == Layout.List) ListSourceKey else FlowSourceKey, to.name).apply()
        val list = songsOf(l)
        targets[l] = list.indexOfFirst { it.mediaId == state.mediaId }.takeIf { it >= 0 } ?: 0
        if (l == layout && list.isEmpty() && zone == Zone.Browse && current != null) zone = Zone.Pill
    }
    // Select's details card (the song's title, length, favorite and folder).
    var detailsSong by remember { mutableStateOf<Song?>(null) }
    val selectDown = remember { longArrayOf(0L) }
    var selectHeld by remember { mutableStateOf(false) }
    var selectCombo by remember { mutableStateOf(false) }
    var selectIgnore by remember { mutableStateOf(false) }
    // Start: a press plays / pauses, a hold opens the menu.
    var startHeld by remember { mutableStateOf(false) }
    var startJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // L1 / R1 letter jumps show the letter.
    var toastText by remember { mutableStateOf("") }
    var toastStamp by remember { mutableIntStateOf(0) }
    // A song picked in the search plays from all songs; the view moves to it (to the list, if it isn't a favorite).
    // A song picked in the search plays in this view if it is there, else in the other view (which comes to the front).
    search.onPick = { song ->
        zone = Zone.Browse
        val l = listOf(layout, Layout.entries.first { it != layout }).firstOrNull { l -> songsOf(l).any { it.mediaId == song.mediaId } }
        if (l != null) {
            if (l != layout) setLayout(l)
            val list = songsOf(l)
            val i = list.indexOfFirst { it.mediaId == song.mediaId }
            targets[l] = i
            playFrom(list, i)
        }
    }

    // The song the menu's first category (and the details card) is about, as the launcher's Edit Current Game: the focused one, or the one playing.
    val menuSong = if (zone == Zone.Browse) songs.getOrNull(target) else current
    val categories = listOfNotNull(
        menuSong?.let { song ->
            SettingsCategory("Current Song", listOf(
                SettingEntry(if (song.mediaId in favoriteIds) "Remove From Favorites" else "Add To Favorites", { null }) { toggleFavorite(song) },
            ))
        },
        SettingsCategory("Player", listOf(
            SettingEntry("Cover Flow", { sourceOf(Layout.Flow).label.uppercase() }) { cycleSource(Layout.Flow) },
            SettingEntry("List", { sourceOf(Layout.List).label.uppercase() }) { cycleSource(Layout.List) },
            SettingEntry("Hide Duplicates", { if (hideDuplicates) "ON" else "OFF" }) {
                hideDuplicates = !hideDuplicates
                prefs.edit().putBoolean(DuplicatesKey, hideDuplicates).apply()
            },
            SettingEntry("Shuffle", { if (state.shuffle) "ON" else "OFF" }) { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } },
            SettingEntry("Repeat", {
                when (state.repeat) { Player.REPEAT_MODE_ALL -> "ALL"; Player.REPEAT_MODE_ONE -> "ONE"; else -> "OFF" }
            }) {
                controller?.let {
                    it.repeatMode = when (it.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }
            },
        )),
        SettingsCategory("Background", listOf(
            SettingEntry("Wave", { if (waveOn) "ON" else "OFF" }) {
                waveOn = !waveOn
                prefs.edit().putBoolean(WaveKey, waveOn).apply()
            },
            SettingEntry("Restore Wave", { null }) { importWave() },
        )),
        SettingsCategory("System", listOf(
            SettingEntry("Menu Sounds", { if (soundsOn) "ON" else "OFF" }) {
                soundsOn = !soundsOn
                sounds.enabled = soundsOn
                prefs.edit().putBoolean(SoundsKey, soundsOn).apply()
            },
            SettingEntry("Rescan Music", { null }) { onRescan() },
            // The player's own icon in the app drawer (it can always be opened from the launcher's Music button).
            SettingEntry("App Icon", { if (iconShown) "SHOWN" else "HIDDEN" }) {
                iconShown = !iconShown
                com.minimaui.app.music.MusicActivity.showIcon(context, iconShown)
            },
        )),
    )

    val handled = remember {
        setOf(
            Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.ButtonA, Key.Enter, Key.DirectionCenter,
            Key.ButtonB, Key.Back, Key.Escape, Key.ButtonX, Key.ButtonY, Key.ButtonL1, Key.ButtonR1, Key.ButtonL2, Key.ButtonR2,
            Key.MediaPlayPause, Key.ButtonSelect, Key.ButtonStart,
        )
    }
    fun onKey(e: KeyEvent): Boolean {
        val k = e.key
        if (k !in handled) return false
        val down = e.type == KeyEventType.KeyDown
        if (e.type == KeyEventType.KeyUp) {
            held -= k
            // Start released before the hold opened the menu: play / pause.
            if (k == Key.ButtonStart && startHeld) { startHeld = false; startJob?.cancel(); toggle() }
            // Select released quickly, alone: the details card (as the launcher's, so a held Select hotkey combo doesn't open it).
            if (k == Key.ButtonSelect && selectHeld) {
                selectHeld = false
                val quick = SystemClock.uptimeMillis() - selectDown[0] <= SelectTapMs
                if (quick && !selectCombo && !selectIgnore && !menu.isOpen && !search.isOpen) {
                    menuSong?.let { detailsSong = it; sounds.play(Sfx.Navigate) }
                }
            }
            return true
        }
        if (!down) return true
        val repeat = e.nativeKeyEvent.repeatCount > 0
        if (!repeat) held += k
        if (k == Key.ButtonSelect) {
            if (!repeat) {
                selectHeld = true
                selectCombo = false
                selectDown[0] = SystemClock.uptimeMillis()
                // Select while the card is up closes it (and its release opens nothing).
                selectIgnore = detailsSong != null
                detailsSong = null
            }
            return true
        }
        // A shoulder button while Select is held is a hotkey combo (Key Mapper's volume / brightness), not a move.
        if (selectHeld && (k == Key.ButtonL1 || k == Key.ButtonR1 || k == Key.ButtonL2 || k == Key.ButtonR2)) { selectCombo = true; return true }
        if (selectHeld) selectHeld = false
        if (detailsSong != null) {
            if (!repeat && (k == Key.ButtonB || k == Key.Back || k == Key.Escape)) detailsSong = null
            return true
        }
        if (menu.isOpen) { menu.onKey(k, repeat, categories); return true }
        if (search.isOpen) { search.onKey(k, repeat); return true }
        val confirm = k == Key.ButtonA || k == Key.Enter || k == Key.DirectionCenter
        val back = k == Key.ButtonB || k == Key.Back || k == Key.Escape
        if (k == Key.MediaPlayPause) { if (!repeat) toggle(); return true }
        if (k == Key.ButtonStart) {
            if (!repeat && !startHeld) {
                startHeld = true
                startJob?.cancel()
                startJob = scope.launch {
                    delay(StartHoldMs)
                    if (startHeld) { startHeld = false; menu.open() }
                }
            }
            return true
        }
        // Y swaps all songs and the favorites (from the songs or the pill), with the page switch sound, as the launcher's pages.
        if (k == Key.ButtonY) {
            if (!repeat && (zone == Zone.Browse || zone == Zone.Pill)) {
                sounds.play(Sfx.MenuNavigate)
                setLayout(if (layout == Layout.List) Layout.Flow else Layout.List)
            }
            return true
        }
        // L2 + R2 together open the search (from the songs or the pill).
        if ((k == Key.ButtonL2 || k == Key.ButtonR2) && !repeat) {
            if (Key.ButtonL2 in held && Key.ButtonR2 in held && zone != Zone.Controls && zone != Zone.Seek) { search.open(library); haptics.play(com.minimaui.app.audio.Feel.SearchOpen) }
            return true
        }
        // The way along the songs, and the way to the pill, depend on the layout.
        val prev = if (layout == Layout.List) Key.DirectionUp else Key.DirectionLeft
        val next = if (layout == Layout.List) Key.DirectionDown else Key.DirectionRight
        val toPill = if (layout == Layout.List) Key.DirectionRight else Key.DirectionDown
        val fromPill = if (layout == Layout.List) Key.DirectionLeft else Key.DirectionUp
        when (zone) {
            Zone.Browse -> when {
                k == prev -> move(target - 1, repeat)
                k == next -> move(target + 1, repeat)
                k == Key.ButtonL1 || k == Key.ButtonR1 -> {
                    val to = letterStart(target, if (k == Key.ButtonL1) -1 else 1)
                    move(to, repeat, jump = true)
                    songs.getOrNull(to)?.title?.firstOrNull()?.let { toastText = it.uppercase(); toastStamp++ }
                }
                k == toPill -> if (current != null && !repeat) focusZone(Zone.Pill)
                confirm && !repeat -> if (songs.isNotEmpty()) { sounds.play(Sfx.CancelConfirm); pressTick++; play(target) }
                k == Key.ButtonX && !repeat -> if (songs.isNotEmpty()) { sounds.play(Sfx.CancelConfirm); shuffleAll() }
                back && !repeat -> onExit()
            }
            Zone.Pill -> when {
                (k == fromPill || back) && !repeat -> if (songs.isNotEmpty()) focusZone(Zone.Browse) else if (back) onExit()
                confirm && !repeat -> expand()
                k == Key.ButtonX && !repeat -> if (songs.isNotEmpty()) { sounds.play(Sfx.CancelConfirm); shuffleAll() }
            }
            Zone.Controls -> when {
                k == Key.DirectionLeft -> if (control > 0) { control--; sounds.play(Sfx.Navigate) }
                k == Key.DirectionRight -> if (control < Controls.lastIndex) { control++; sounds.play(Sfx.Navigate) }
                k == Key.DirectionUp && !repeat -> focusZone(Zone.Seek)
                confirm && !repeat -> { sounds.play(Sfx.CancelConfirm); pressTick++; activate(control) }
                k == Key.ButtonL1 && !repeat -> { sounds.play(Sfx.Navigate); activate(0) }
                k == Key.ButtonR1 && !repeat -> { sounds.play(Sfx.Navigate); activate(2) }
                back && !repeat -> collapse() // silent, as closing an Apps folder
            }
            Zone.Seek -> when {
                k == Key.DirectionLeft -> { if (!repeat) sounds.play(Sfx.Navigate); seekBy(-SeekStepMs) }
                k == Key.DirectionRight -> { if (!repeat) sounds.play(Sfx.Navigate); seekBy(SeekStepMs) }
                k == Key.DirectionDown && !repeat -> focusZone(Zone.Controls)
                confirm && !repeat -> { sounds.play(Sfx.CancelConfirm); toggle() }
                k == Key.ButtonL1 && !repeat -> { sounds.play(Sfx.Navigate); activate(0) }
                k == Key.ButtonR1 && !repeat -> { sounds.play(Sfx.Navigate); activate(2) }
                back && !repeat -> collapse()
            }
        }
        return true
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val e = morph.value
    val open = e >= 0.99f

    Box(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent(::onKey)) {
        // The page (and the pill) blur behind an open menu or search, as in the launcher.
        Box(
            Modifier.fillMaxSize()
                .settingsBackdrop(menu.isOpen || search.isOpen || detailsSong != null)
                .spotBlur(LevelCenterX, LevelCenterY, LevelBlurRadius, LevelBlurRadius * LevelHeightShare, maxBlur = 26.dp) { levels.alpha }
        ) {
            // The custom Minima wave behind everything (dimmed and blurred), as in the launcher.
            if (waveOn) WaveBackground(wave, mediaLook, Modifier.fillMaxSize())
            // Y (or the menu's View setting) swaps all songs and the favorites: the old view blurs and fades away as the new one comes into focus.
            BlurFadeSwitch(targetState = layout, modifier = Modifier.fillMaxSize()) { shown ->
                val pill = if (shown == Layout.List) ListPill else FlowPill
                val shownSongs = songsOf(shown)
                val shownTarget = targets.getValue(shown)
                val browsing = zone == Zone.Browse && shown == layout && shownSongs.isNotEmpty()
                // The focus, gliding from item to item (the launcher's glow and ring): on the songs or the pill, or, once Now
                // Playing is open, on a control or the progress bar. It fades out while the pill stretches or shrinks.
                val homeTarget: GlowRect? = when {
                    e > 0f -> null
                    browsing && shown == Layout.List ->
                        GlowRect(ListCX - ListWidths[0] / 2f, ListCY - ListHeights[0] / 2f, ListWidths[0], ListHeights[0])
                    browsing -> GlowRect(960f - CoverSize / 2f, FlowCY - CoverSize / 2f, CoverSize, CoverSize, CoverCorner)
                    zone == Zone.Pill -> GlowRect(pill.x, pill.y, PW, PH, PR)
                    else -> null
                }
                val openTarget: GlowRect? = when {
                    !open -> null
                    // The ring goes round the bubble at its focused (lifted) size.
                    zone == Zone.Controls -> Controls[control].let { val d = it.d * ControlLift; GlowRect(it.cx - d / 2f, ControlsCY - d / 2f, d, d, d / 2f) }
                    zone == Zone.Seek -> GlowRect(SeekX, SeekY, SeekW, SeekH)
                    else -> null
                }
                Box(Modifier.fillMaxSize()) {
                    SelectionGlow(target = homeTarget, adaptiveBlur = true)
                    // The page; it zooms away and fades as the pill stretches open (as the Apps page does around an opening folder).
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            val m = morph.value
                            val s = 1f + 0.35f * m
                            scaleX = s
                            scaleY = s
                            alpha = (1f - m / 0.6f).coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin((pill.x + PW / 2f) / 1920f, (pill.y + PH / 2f) / 1080f)
                        }
                    ) {
                        when {
                            shownSongs.isEmpty() -> Box(Modifier.offset(0.dp, (FlowCY - 60f).dp).size(1920.dp, 120.dp), contentAlignment = Alignment.Center) {
                                Text("No favorites yet. Add songs from the menu (hold Start).", color = TextSecondary, fontSize = 32.sp)
                            }
                            shown == Layout.List -> SongList(shownSongs, shownTarget, listPos, browsing, pressTick,
                                onTap = { d -> zone = Zone.Browse; if (d == 0) { sounds.play(Sfx.CancelConfirm); play(target) } else move(target + d) },
                                onDrag = { d -> zone = Zone.Browse; move(target + d) })
                            else -> CoverFlow(shownSongs, shownTarget, flowPos, browsing, pressTick,
                                onTap = { d -> zone = Zone.Browse; if (d == 0) { sounds.play(Sfx.CancelConfirm); play(target) } else move(target + d) },
                                onDrag = { d -> zone = Zone.Browse; move(target + d) })
                        }
                    }
                    run {
                        NowPlaying(
                            song = current,
                            state = state,
                            pill = pill,
                            e = e,
                            openTarget = openTarget,
                            pressTick = pressTick,
                            pillFocused = zone == Zone.Pill,
                            control = if (zone == Zone.Controls) control else -1,
                            onTapPill = { expand() },
                            onTapControl = { k -> zone = Zone.Controls; control = k; sounds.play(Sfx.CancelConfirm); activate(k) },
                            onTapSeek = { f ->
                                zone = Zone.Seek
                                controller?.let { c -> c.duration.takeIf { it > 0 }?.let { d -> c.seekTo((f * d).toLong()); state.position = c.currentPosition } }
                            },
                        )
                    }
                    FocusRing(homeTarget ?: openTarget, fadeDepth = outlineDepthFor((homeTarget ?: openTarget)?.height ?: 100f), underStrength = UnfocusedOutline)
                }
            }

            // Y names what the other view shows, or the other view itself when both show the same songs.
            val other = if (layout == Layout.List) Layout.Flow else Layout.List
            val swapLabel = if (sourceOf(other) != sourceOf(layout)) sourceOf(other).label else if (other == Layout.Flow) "Cover Flow" else "List"
            val hints = when (zone) {
                Zone.Browse -> listOf("R2+L2" to "Search", "Y" to swapLabel, "X" to "Shuffle", "A" to "Play/Pause")
                Zone.Pill -> listOf("R2+L2" to "Search", "Y" to swapLabel, "X" to "Shuffle", "A" to "Open")
                Zone.Controls -> listOf("L1/R1" to "Skip", "B" to "Back")
                Zone.Seek -> listOf("Left/Right" to "Seek", "B" to "Back")
            }
            HintRow(hints, Modifier.align(Alignment.BottomEnd).padding(end = 43.dp, bottom = 33.dp).height(50.dp))
        }
        SettingsMenuOverlay(menu, categories)
        SongSearchOverlay(search)
        AnimatedVisibility(visible = detailsSong != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
            // Kept while it fades out.
            val song = remember { mutableStateOf<Song?>(null) }.apply { detailsSong?.let { value = it } }.value
            if (song != null) OverlayMotion(scrim = true) {
                DetailsDialog(
                    heading = "Song Details",
                    title = song.title,
                    details = listOf(
                        "Length: ${formatTime(song.durationMs)}",
                        "Favorite: ${if (song.mediaId in favoriteIds) "Yes" else "No"}",
                        "Folder: ${song.folder}",
                    ),
                    modifier = Modifier.pointerInput(Unit) { detectTapGestures { detailsSong = null } },
                )
            }
        }
        // The launcher's volume / brightness bars (MinimaUI's overlay for other apps stays away while this is in front).
        LevelBackdrop(alpha = { levels.alpha })
        LevelSlider(
            label = (if (levels.volume) "Volume" else "Brightness") + ": ${(levels.fraction.coerceIn(0f, 1f) * 100f).roundToInt()}%",
            fraction = levels.fraction,
            alpha = { levels.alpha },
        )
        LetterToast(toastText, toastStamp)
    }
}

/** The short letter pill after an L1 / R1 jump (the launcher's toast). */
@Composable
private fun LetterToast(text: String, stamp: Int) {
    var shown by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 200 else 1000), label = "letterToast")
    LaunchedEffect(stamp) {
        if (stamp > 0) { shown = true; delay(1400); shown = false }
    }
    ToastPill(text = text, alpha = { alpha })
}

/** The system volume / brightness, shown as the launcher's bars when either changes. */
private class Levels {
    var visible by mutableStateOf(false)
    var volume by mutableStateOf(true)
    var stamp by mutableIntStateOf(0)
    var fraction by mutableFloatStateOf(0f)
    var alpha by mutableFloatStateOf(0f)
}

@Composable
private fun rememberLevels(): Levels {
    val context = LocalContext.current
    val levels = remember { Levels() }
    val alpha by animateFloatAsState(if (levels.visible) 1f else 0f, tween(if (levels.visible) 500 else 1000), label = "levelAlpha")
    levels.alpha = alpha
    LaunchedEffect(levels.stamp) {
        if (levels.visible) { delay(900); levels.visible = false }
    }
    val audio = remember { context.getSystemService(android.media.AudioManager::class.java) }
    LaunchedEffect(levels.visible, levels.volume) {
        while (levels.visible) {
            levels.fraction = if (levels.volume) {
                audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1).toFloat()
            } else {
                android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
            }
            delay(80)
        }
    }
    DisposableEffect(context) {
        fun show(volume: Boolean) { levels.volume = volume; levels.visible = true; levels.stamp++ }
        val volumeReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: android.content.Intent?) {
                if (intent?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == android.media.AudioManager.STREAM_MUSIC) show(true)
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, volumeReceiver, android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        fun brightness() = android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, -1)
        // Auto-brightness drifts on its own, so it shows no bar.
        fun auto() = android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, 0) ==
            android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        var last = brightness()
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                val now = brightness()
                if (now != last) { last = now; if (!auto()) show(false) }
            }
        }
        context.contentResolver.registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, observer)
        onDispose {
            context.unregisterReceiver(volumeReceiver)
            context.contentResolver.unregisterContentObserver(observer)
        }
    }
    return levels
}

/**
 * The list layout: the songs as pills down the left (the focused one in the middle, largest, the others smaller and fainter the
 * further they are), a scrollbar beside them, and the focused song's cover on the right with its title on the cover's blurred bottom.
 */
@Composable
private fun SongList(
    songs: List<Song>,
    target: Int,
    pos: State<Float>,
    focused: Boolean,
    pressTick: Int,
    onTap: (Int) -> Unit,
    onDrag: (Int) -> Unit,
) {
    // The drag handlers outlive recompositions, so they must call the latest callbacks (which know the current song); the stale
    // ones kept moving from the song the drag began on, so a drag got stuck after a step or two.
    val drag by rememberUpdatedState(onDrag)
    val visible = (target - 8..target + 8).filter { it in songs.indices }
    for (i in visible) key(songs[i].id) {
        val isFocused = i == target && focused
        val lit = animateFloatAsState(if (i == target) 1f else 0f, tween(200, easing = EaseInOut), label = "pillLit")
        val press = rememberPressScale(pressTick, isFocused)
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val d = i - pos.value
                    val ad = abs(d)
                    val w = along(ListWidths, ad)
                    val h = along(ListHeights, ad)
                    val cy = ListCY + sign(d) * along(ListOffsets, ad)
                    val placeable = measurable.measure(Constraints.fixed(w.dp.roundToPx(), h.dp.roundToPx()))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place((ListCX - w / 2f).dp.roundToPx(), (cy - h / 2f).dp.roundToPx())
                    }
                }
                .graphicsLayer {
                    alpha = along(ListAlphas, abs(i - pos.value))
                    scaleX = press.value
                    scaleY = press.value
                }
                .drawBehind {
                    val r = size.height / 2f
                    drawRoundRect(
                        Brush.verticalGradient(listOf(lerp(Color(0xC81C1C1C), Color(0xD8262626), lit.value), Color(0xC0151515))),
                        cornerRadius = CornerRadius(r)
                    )
                    drawFadingOutline(r, 18.dp.toPx(), UnfocusedOutline, gain = 1f)
                },
            contentAlignment = Alignment.Center
        ) {
            // The title is laid out once at its full size and only scaled as its pill grows or shrinks, so it never re-lays out
            // (and jitters) while the list glides.
            Box(
                Modifier
                    .size(if (i == target) 660.dp else 560.dp, 60.dp)
                    .graphicsLayer {
                        val s = mix(32f / ListFont, 1f, lit.value)
                        scaleX = s
                        scaleY = s
                    },
                contentAlignment = Alignment.Center
            ) {
                MarqueeText(
                    text = songs[i].title,
                    color = TextPrimary.copy(alpha = mix(0.88f, 1f, lit.value)),
                    fontSize = ListFont.sp,
                    scrolling = isFocused,
                    startIndent = 12.dp,
                    endIndent = 12.dp,
                    centerWhenFits = true,
                )
            }
        }
    }
    // Touch: tap a pill to bring it to the middle (or play the one there), drag up or down to move along.
    Box(
        Modifier
            .offset(130.dp, 0.dp)
            .size(840.dp, 1080.dp)
            .pointerInput(songs, target) {
                detectTapGestures { o ->
                    val y = o.y / density
                    val hit = (0..5).flatMap { listOf(it, -it) }.distinct().firstOrNull { d ->
                        val cy = ListCY + sign(d.toFloat()) * ListOffsets[abs(d)]
                        abs(y - cy) <= ListHeights[abs(d)] / 2f && (target + d) in songs.indices
                    }
                    if (hit != null) onTap(hit)
                }
            }
            .pointerInput(songs) {
                var acc = 0f
                detectVerticalDragGestures(onDragEnd = { acc = 0f }) { _, dy ->
                    acc += dy / density
                    while (acc <= -100f) { drag(1); acc += 100f }
                    while (acc >= 100f) { drag(-1); acc -= 100f }
                }
            }
    )
    // The focused song's cover; it changes with a crossfade as the list moves.
    Crossfade(targetState = songs[target], animationSpec = tween(300), label = "listCover",
        modifier = Modifier.offset(BigCoverX.dp, BigCoverY.dp).size(CoverSize.dp)) { song ->
        CoverCard(song, focused = false, modifier = Modifier.fillMaxSize(), scrollTitle = true)
    }
}

/** The cover flow layout: one cover per song, the focused one in the middle, the others smaller and fainter toward the edges. */
@Composable
private fun CoverFlow(
    songs: List<Song>,
    target: Int,
    pos: State<Float>,
    focused: Boolean,
    pressTick: Int,
    onTap: (Int) -> Unit,
    onDrag: (Int) -> Unit,
) {
    val drag by rememberUpdatedState(onDrag)
    val visible = (target - 6..target + 6).filter { it in songs.indices }.sortedByDescending { abs(it - target) }
    // The covers fade out at the screen's left and right edges (a short, sharp fade; only the covers, not the wave behind).
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val reach = FlowEdgeFade.dp.toPx()
                drawRect(
                    Brush.horizontalGradient(0f to Color.Black, 0.25f to Color.Black, 1f to Color.Transparent, startX = 0f, endX = reach),
                    size = Size(reach, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstOut
                )
                drawRect(
                    Brush.horizontalGradient(0f to Color.Transparent, 0.75f to Color.Black, 1f to Color.Black, startX = size.width - reach, endX = size.width),
                    topLeft = Offset(size.width - reach, 0f), size = Size(reach, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstOut
                )
            }
    ) {
    for (i in visible) key(songs[i].id) {
        val isFocused = i == target && focused
        val press = rememberPressScale(pressTick, isFocused)
        CoverCard(
            song = songs[i],
            focused = isFocused,
            modifier = Modifier
                .offset((960f - CoverSize / 2f).dp, (FlowCY - CoverSize / 2f).dp)
                .size(CoverSize.dp)
                .graphicsLayer {
                    val d = i - pos.value
                    val ad = abs(d)
                    val s = flowScale(ad) * press.value
                    scaleX = s
                    scaleY = s
                    translationX = sign(d) * flowX(ad) * density
                    // Turned toward the middle: a cover on the right shows its face to the left, and the other way round.
                    rotationY = -sign(d) * flowTurn(ad)
                    cameraDistance = FlowCamera * density
                    alpha = along(FlowAlphas, ad)
                }
        )
    }
    }
    // Touch: tap a cover to bring it to the middle (or play the one there), swipe to move along.
    Box(
        Modifier
            .offset(0.dp, (FlowCY - CoverSize / 2f).dp)
            .size(1920.dp, CoverSize.dp)
            .pointerInput(songs, target) {
                detectTapGestures { o ->
                    val x = o.x / density
                    val hit = (0..5).flatMap { listOf(it, -it) }.distinct().firstOrNull { d ->
                        val ad = abs(d).toFloat()
                        // A turned cover is narrower on screen (and the ones nearer the middle lie over it).
                        val half = CoverSize * flowScale(ad) * kotlin.math.cos(Math.toRadians(flowTurn(ad).toDouble())).toFloat() / 2f
                        val cx = 960f + sign(d.toFloat()) * flowX(ad)
                        x in (cx - half)..(cx + half) && (target + d) in songs.indices
                    }
                    if (hit != null) onTap(hit)
                }
            }
            .pointerInput(songs) {
                var acc = 0f
                detectHorizontalDragGestures(onDragEnd = { acc = 0f }) { _, dx ->
                    acc += dx / density
                    while (acc <= -180f) { drag(1); acc += 180f }
                    while (acc >= 180f) { drag(-1); acc -= 180f }
                }
            }
    )
}

/** The placeholder for a song without artwork: the music note, faint, in the middle of the cover. */
@Composable
private fun NoCover(fraction: Float, lift: Float = 0f) {
    Box(Modifier.fillMaxSize(), contentAlignment = BiasAlignment(0f, lift)) {
        Image(
            painterResource(R.drawable.ic_music), null,
            modifier = Modifier.fillMaxSize(fraction).graphicsLayer { alpha = 0.18f }
        )
    }
}

/**
 * A song's cover at its full size (the flow scales it down). Like a Favorites tile: the cover with the soft outline, and its title
 * on the bottom of the cover, blurred and darkened (it scrolls if it is too long and the cover is focused or [scrollTitle]).
 */
@Composable
private fun CoverCard(song: Song, focused: Boolean, modifier: Modifier, scrollTitle: Boolean = false) {
    val cover = rememberSongCover(song)
    val shape = RoundedCornerShape(CoverCorner.dp)
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .clip(shape)
            .background(if (focused) TileSurfaceFocused else TileFillIdle)
            .drawWithContent {
                drawContent()
                drawFadingOutline(CoverCorner.dp.toPx(), 26.dp.toPx(), UnfocusedOutline, gain = 1f)
            }
    ) {
        if (cover != null) {
            Image(
                cover, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(1.5.dp).clip(RoundedCornerShape((CoverCorner - 1.5f).dp))
            )
            CoverBottomBlur(cover, CoverCorner.dp, CoverSize.dp, Modifier.align(Alignment.BottomCenter))
        } else {
            NoCover(0.42f, lift = -0.25f)
        }
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp).size((CoverSize - 2 * CoverCorner).dp, 52.dp),
            contentAlignment = Alignment.Center
        ) {
            MarqueeText(
                text = song.title,
                color = if (focused || scrollTitle) TextPrimary else TextPrimary.copy(alpha = 0.85f),
                fontSize = 32.sp,
                scrolling = focused || scrollTitle,
                startIndent = 12.dp,
                endIndent = 12.dp,
                centerWhenFits = true,
            )
        }
    }
}

/** A progress bar: a dark track with the soft outline, filled [frac] of the way with white. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawProgress(frac: Float) {
    val r = size.height / 2f
    drawRoundRect(Color(0xB30E0E0E), cornerRadius = CornerRadius(r))
    drawFadingOutline(r, (size.height * 0.35f).coerceAtLeast(4f), UnfocusedOutline, gain = 1f)
    val inset = size.height * 0.14f
    val ih = size.height - 2 * inset
    val iw = (size.width - 2 * inset) * frac
    if (iw > 0.5f) drawRoundRect(Color(0xFFF2F2F2), Offset(inset, inset), Size(maxOf(iw, ih), ih), CornerRadius(ih / 2f))
}

/**
 * The now-playing pill at [pill], and the Now Playing panel it stretches into (the Apps folders' morph): the pill's outline and
 * fill become the panel's, its small cover grows into the big one, its title and progress bar move and grow into place, and the
 * controls grow out of its play button. The open panel's focus glow ([openTarget]) is drawn over its fill, under the controls.
 */
@Composable
private fun NowPlaying(
    song: Song?,
    state: PlayerState,
    pill: Offset,
    e: Float,
    openTarget: GlowRect?,
    pressTick: Int,
    pillFocused: Boolean,
    control: Int,
    onTapPill: () -> Unit,
    onTapControl: (Int) -> Unit,
    onTapSeek: (Float) -> Unit,
) {
    val cover = rememberSongCover(song)
    val px = pill.x
    val py = pill.y
    val x = mix(px, EX, e)
    val y = mix(py, EY, e)
    val w = mix(PW, EW, e)
    val h = mix(PH, EH, e)
    val r = mix(PR, ER, e)
    val press = rememberPressScale(pressTick, pillFocused)
    Box(
        Modifier
            .offset(x.dp, y.dp)
            .size(w.dp, h.dp)
            .graphicsLayer { scaleX = press.value; scaleY = press.value }
            .drawBehind {
                val corner = CornerRadius(r.dp.toPx())
                drawRoundRect(lerp(PillFill, PanelFill, e), cornerRadius = corner)
                drawFadingOutline(r.dp.toPx(), mix(22f, 28f, e).dp.toPx(), mix(UnfocusedOutline, BackgroundOutline, e), gain = 1f)
            }
            .pointerInput(song != null) { if (song != null) detectTapGestures { onTapPill() } }
    )
    SelectionGlow(target = openTarget, adaptiveBlur = true)

    // The cover: from the pill's thumbnail to the big one.
    val cs = mix(MiniCover, BigCover, e)
    val cx = mix(px + PillPad, 195f, e)
    val cy = mix(py + PillPad, 198f, e)
    val cr = mix(MiniCorner, BigCoverCorner, e)
    Box(
        Modifier
            .offset(cx.dp, cy.dp)
            .size(cs.dp)
            .clip(RoundedCornerShape(cr.dp))
            .background(TileFillIdle)
            .drawWithContent {
                drawContent()
                drawFadingOutline(cr.dp.toPx(), mix(12f, 26f, e).dp.toPx(), UnfocusedOutline, gain = 1f)
            }
    ) {
        if (cover != null) {
            Image(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            NoCover(0.5f)
        }
    }

    // The title: from the pill's (left-aligned beside the cover) into the panel's (large, centred over the controls).
    val tw = mix(410f, 820f, e) // in the pill, up to just short of the play button
    val th = mix(48f, 84f, e)
    val tx = mix(px + 210f, 1365f - 410f, e)
    val ty = mix(py + 69f - 24f, 325f - 42f, e)
    Box(Modifier.offset(tx.dp, ty.dp).size(tw.dp, th.dp)) {
        MarqueeText(
            // Nothing playing yet: the pill stays, with a note instead of a title.
            text = song?.title ?: "Nothing Playing", color = if (song == null) TextSecondary else TextPrimary, fontSize = mix(30f, 56f, e).sp,
            scrolling = e >= 1f || (e <= 0f && pillFocused),
            alignment = BiasAlignment(mix(-1f, 0f, e), 0f),
            modifier = Modifier.fillMaxSize(),
        )
    }

    // The progress bar: from the pill's into the panel's (where it can take the focus and be dragged), with the time above it.
    val frac = if (song != null && state.duration > 0) (state.position.toFloat() / state.duration).coerceIn(0f, 1f) else 0f
    val bx = mix(px + 200f, SeekX, e)
    val by = mix(py + 130f, SeekY, e)
    val bw = mix(PW - 200f - PillPad - 22f, SeekW, e)
    val bh = mix(29f, SeekH, e)
    Box(
        Modifier
            .offset(bx.dp, by.dp)
            .size(bw.dp, bh.dp)
            .drawBehind { drawProgress(frac) }
            .pointerInput(e >= 1f) {
                if (e >= 1f) detectTapGestures { o -> onTapSeek((o.x / size.width).coerceIn(0f, 1f)) }
            }
    )
    if (e > 0.6f) {
        Text(
            "${formatTime(state.position)} / ${formatTime(state.duration)}",
            color = TextSecondary.copy(alpha = lateFade(e)), fontSize = 26.sp, textAlign = TextAlign.End,
            modifier = Modifier.offset((SeekX + SeekW - 400f).dp, 458.dp).size(400.dp, 36.dp)
        )
    }

    // The controls: the middle one is the pill's play button growing into its bubble; the others grow out of it.
    val iconX = px + 668f
    val iconY = py + 69f
    Controls.forEachIndexed { k, c -> key(k) {
        val focused = k == control
        val lift = animateFloatAsState(if (focused) ControlLift else 1f, tween(200, easing = EaseInOut), label = "controlLift")
        val pressed = rememberPressScale(pressTick, focused)
        val main = k == 1
        val d0 = if (main) PillGlyph / 0.42f else 60f
        val d = mix(d0, c.d, e)
        val ccx = mix(iconX, c.cx, e)
        val ccy = mix(iconY, ControlsCY, e)
        val bubble = if (main) e else slotIn(e)
        val icon = if (main) 1f else slotIn(e)
        val glyph = when (k) {
            0 -> Glyph.Rewind
            1 -> if (state.playing && song != null) Glyph.Pause else Glyph.Play
            else -> Glyph.FastForward
        }
        if (icon > 0f) {
            Box(
                Modifier
                    .offset((ccx - d / 2f).dp, (ccy - d / 2f).dp)
                    .size(d.dp)
                    .graphicsLayer { val s = lift.value * pressed.value; scaleX = s; scaleY = s }
                    .drawBehind {
                        val rad = size.minDimension / 2f
                        drawCircle(PillFill.copy(alpha = bubble * 0.9f), rad)
                        drawFadingOutline(rad, 16.dp.toPx(), UnfocusedOutline * bubble, gain = 1f)
                        drawGlyph(glyph, center, size.width * 0.42f, Color.White.copy(alpha = icon * if (song == null) 0.35f else 1f))
                    }
                    .pointerInput(k, e >= 1f) { val isOpen = e >= 1f; detectTapGestures { if (isOpen) onTapControl(k) } }
            )
        }
    } }
}
