package com.minimaui.app.music.ui.search

import com.minimaui.app.ui.components.*
import com.minimaui.app.ui.theme.*
import com.minimaui.app.ui.menu.*
import com.minimaui.app.ui.FixedDesignCanvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.pointerInput
import com.minimaui.app.music.Song
import com.minimaui.app.audio.Sfx
import com.minimaui.app.audio.UiSounds
import kotlin.math.roundToInt

private const val SearchMaxHits = 20
private const val SearchMaxQuery = 28

/**
 * The music app's search: the launcher's search card with its own on-screen keyboard, finding songs by title or artist.
 * Keys while open go to [onKey]; [onPick] gets the chosen song (the search closes first).
 */
class SongSearch(private val sounds: UiSounds) {
    var isOpen by mutableStateOf(false)
        private set
    internal var query by mutableStateOf("")
        private set
    internal var cursor by mutableIntStateOf(0)
        private set
    internal var onResults by mutableStateOf(false)
        private set
    internal var index by mutableIntStateOf(0)
        private set
    internal var keyFocus by mutableIntStateOf(0)
        private set
    internal var caps by mutableStateOf(false)
        private set
    internal var digits by mutableStateOf(false)
        private set
    internal var touchTyping by mutableStateOf(false)
        private set

    var onPick: (Song) -> Unit = {}

    private var songs by mutableStateOf<List<Song>>(emptyList())

    /** Songs whose title or artist contains every word of the query; titles starting with it first, then alphabetical. */
    internal val hits: List<Song> by derivedStateOf {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return@derivedStateOf emptyList()
        val terms = q.split(' ').filter { it.isNotEmpty() }
        songs
            .filter { s ->
                val title = s.title.lowercase()
                val hay = title + " " + (s.artist ?: "").lowercase()
                terms.all { it in hay }
            }
            .sortedWith(compareBy({ !it.title.lowercase().startsWith(q) }, { it.title.lowercase() }))
            .take(SearchMaxHits)
    }

    internal val hints: List<ControlHint>
        get() = if (onResults) listOf(ControlHint("A", "Play"), ControlHint("B", "Back")) else listOf(ControlHint("B", "Back"))

    fun open(songs: List<Song>) {
        if (isOpen) return
        this.songs = songs
        query = ""
        cursor = 0
        touchTyping = false
        onResults = false
        index = 0
        keyFocus = 0
        digits = false
        caps = false
        isOpen = true
        sounds.play(Sfx.MenuNavigate)
    }

    fun close() {
        isOpen = false
    }

    private fun update(text: String, at: Int = text.length) {
        query = text
        cursor = at.coerceIn(0, text.length)
        index = 0
    }

    private fun showResults(): Boolean {
        if (hits.isEmpty()) return false
        onResults = true
        index = 0
        return true
    }

    private fun insert(c: Char) {
        update(query.substring(0, cursor) + c + query.substring(cursor), cursor + 1)
    }

    private fun spaceFits(): Boolean = cursor > 0 && query[cursor - 1] != ' ' && (cursor == query.length || query[cursor] != ' ')

    private fun press(i: Int) {
        val key = SearchKeyboardLayout.keysFor(digits).getOrNull(i) ?: return
        when (key.action) {
            KeyAction.Letter -> if (query.length < SearchMaxQuery) {
                val c = SearchKeyboardLayout.charFor(i, digits) ?: return
                insert(if (caps) c.uppercaseChar() else c.lowercaseChar())
            }
            KeyAction.Space -> if (query.length < SearchMaxQuery && spaceFits()) insert(' ')
            KeyAction.Delete -> if (cursor > 0) update(query.removeRange(cursor - 1, cursor), cursor - 1)
            KeyAction.Enter -> showResults()
            KeyAction.Shift -> {
                sounds.play(Sfx.Keyboard)
                caps = !caps
            }
        }
    }

    private fun submit() {
        if (!onResults) {
            showResults()
            return
        }
        val song = hits.getOrNull(index) ?: return
        isOpen = false
        onPick(song)
    }

    /** Handles a key while open (KeyDown events only). Returns true if consumed; plays the launcher's sounds. */
    fun onKey(key: Key, isRepeat: Boolean): Boolean {
        if (!isOpen) return false
        return if (onResults) onResultsKey(key, isRepeat) else onKeyboardKey(key, isRepeat)
    }

    private fun onResultsKey(key: Key, isRepeat: Boolean): Boolean {
        val before = index
        when (key) {
            Key.ButtonB, Key.Escape, Key.Back -> if (!isRepeat) {
                onResults = false
                sounds.play(Sfx.Navigate)
            }
            Key.ButtonA, Key.Enter, Key.DirectionCenter -> if (!isRepeat) {
                sounds.play(Sfx.CancelConfirm)
                submit()
            }
            Key.DirectionDown -> {
                index = (index + 1).coerceAtMost(maxOf(hits.lastIndex, 0))
                if (index != before) sounds.play(Sfx.Navigate)
            }
            Key.DirectionUp -> if (index == 0) {
                onResults = false
                sounds.play(Sfx.Navigate)
            } else {
                index--
                sounds.play(Sfx.Navigate)
            }
            else -> Unit
        }
        return true
    }

    private fun onKeyboardKey(key: Key, isRepeat: Boolean): Boolean {
        touchTyping = false
        val layout = SearchKeyboardLayout.keysFor(digits)
        val before = keyFocus
        when (key) {
            Key.ButtonB, Key.Escape, Key.Back -> if (!isRepeat) {
                isOpen = false
                sounds.play(Sfx.Navigate)
            }
            Key.ButtonA, Key.Enter, Key.DirectionCenter -> {
                if (layout.getOrNull(keyFocus)?.action != KeyAction.Shift) sounds.play(Sfx.Keyboard)
                press(keyFocus)
            }
            Key.ButtonX -> {
                sounds.play(Sfx.Keyboard)
                press(layout.indexOfFirst { it.action == KeyAction.Delete })
            }
            Key.ButtonY -> {
                sounds.play(Sfx.Keyboard)
                press(layout.indexOfFirst { it.action == KeyAction.Space })
            }
            Key.ButtonL1, Key.ButtonR1 -> {
                val moved = (cursor + if (key == Key.ButtonL1) -1 else 1).coerceIn(0, query.length)
                if (moved != cursor) {
                    sounds.play(Sfx.Keyboard)
                    cursor = moved
                }
            }
            Key.ButtonL2 -> if (!isRepeat && !digits) {
                sounds.play(Sfx.Keyboard)
                caps = !caps
            }
            Key.ButtonR2 -> if (!isRepeat) {
                sounds.play(Sfx.ModeSwitch)
                digits = !digits
                keyFocus = 0
            }
            Key.ButtonStart -> if (showResults()) sounds.play(Sfx.Navigate)
            Key.DirectionLeft -> keyFocus = SearchKeyboardLayout.move(keyFocus, -1, 0, digits)
            Key.DirectionRight -> keyFocus = SearchKeyboardLayout.move(keyFocus, 1, 0, digits)
            Key.DirectionUp -> keyFocus = SearchKeyboardLayout.move(keyFocus, 0, -1, digits)
            Key.DirectionDown -> keyFocus = SearchKeyboardLayout.move(keyFocus, 0, 1, digits)
            else -> return false
        }
        if (keyFocus != before) sounds.play(Sfx.Navigate)
        return true
    }

    // ---- Touch
    internal fun touchStep(delta: Int) {
        if (!isOpen || hits.isEmpty()) return
        onResults = true
        index = (index + delta).coerceIn(0, hits.lastIndex)
    }

    internal fun touchSeek(fraction: Float) {
        if (!isOpen || hits.isEmpty()) return
        onResults = true
        index = (fraction * (hits.size - 1)).roundToInt().coerceIn(0, hits.lastIndex)
    }

    internal fun touchResult(i: Int) {
        if (!isOpen || i !in hits.indices) return
        index = i
        onResults = true
        sounds.play(Sfx.CancelConfirm)
        submit()
    }

    internal fun touchKey(i: Int) {
        if (!isOpen || onResults) return
        keyFocus = i
        touchTyping = true
        if (SearchKeyboardLayout.keysFor(digits).getOrNull(i)?.action != KeyAction.Shift) sounds.play(Sfx.Keyboard)
        press(i)
    }
}

/** The search card, keyboard and results over a dimmed scrim, entering and leaving like the launcher's search. */
@Composable
fun SongSearchOverlay(search: SongSearch, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = search.isOpen,
        modifier = modifier,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(120))
    ) {
        OverlayMotion(scrim = true) {
            SearchDialog(
                query = search.query,
                cursor = search.cursor,
                results = search.hits.map { it.title },
                selected = search.index,
                onResults = search.onResults,
                keyFocus = search.keyFocus,
                focusShown = !search.touchTyping,
                digits = search.digits,
                caps = search.caps,
                hints = search.hints,
                onTapKey = search::touchKey,
                onTapResult = search::touchResult,
                onTapOutside = search::close,
                onStepResults = search::touchStep,
                onSeekResults = search::touchSeek
            )
        }
    }
}
