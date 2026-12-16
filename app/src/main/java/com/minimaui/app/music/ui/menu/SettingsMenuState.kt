package com.minimaui.app.music.ui.menu

import com.minimaui.app.ui.components.*
import com.minimaui.app.ui.theme.*
import com.minimaui.app.ui.FixedDesignCanvas

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.minimaui.app.audio.Sfx
import com.minimaui.app.audio.UiSounds

/** One row of a settings category. [value] null = an action (no value shown); otherwise it is shown as "Label [VALUE]". */
class SettingEntry(val label: String, val value: () -> String?, val onActivate: () -> Unit)

/** A category of the menu's left-hand column and the entries shown on the right while it is highlighted. */
class SettingsCategory(val title: String, val entries: List<SettingEntry>)

/** What the menu is navigating: the category column or the entries of the highlighted category. */
enum class SettingsFocus { Categories, Entries }

/** The launcher blurs the screen behind an open menu by this much (animated over [SettingsBackdropMillis]). */
val SettingsBackdropBlur: Dp = 28.dp
const val SettingsBackdropMillis = 200

/**
 * Blurs the page behind the menu the way the launcher does: apply it to the page content (the thing behind the overlay),
 * not to [SettingsMenuOverlay]. While the menu is open the page is also rendered once into a texture (offscreen) so the blur
 * isn't recomputed every frame.
 */
@Composable
fun Modifier.settingsBackdrop(open: Boolean): Modifier {
    val radius by animateDpAsState(if (open) SettingsBackdropBlur else 0.dp, tween(SettingsBackdropMillis), label = "settingsBackdropBlur")
    return this
        .graphicsLayer { compositingStrategy = if (open) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .then(if (radius > 0.dp) Modifier.blur(radius) else Modifier)
}

/** The small settings menu's state and keys (opened by holding Start, closed by Start or B) (the launcher's Start menu behaviour: categories <-> entries, A activates, B steps back then closes). */
class SettingsMenuState(private val sounds: UiSounds) {
    var isOpen by mutableStateOf(false)
        private set

    internal var categoryIndex by mutableIntStateOf(0)
    internal var entryIndex by mutableIntStateOf(0)
    internal var focus by mutableStateOf(SettingsFocus.Categories)

    /** Opens on the first category (with the launcher's menu sound). */
    fun open() {
        if (isOpen) return
        categoryIndex = 0
        entryIndex = 0
        focus = SettingsFocus.Categories
        isOpen = true
        sounds.play(Sfx.MenuNavigate)
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        sounds.play(Sfx.MenuNavigate)
    }

    /** Closing by B or by a tap outside is silent in the launcher. */
    internal fun closeSilently() {
        isOpen = false
    }

    private fun enterEntries(categories: List<SettingsCategory>): Boolean {
        if (categories.getOrNull(categoryIndex)?.entries.isNullOrEmpty()) return false
        focus = SettingsFocus.Entries
        entryIndex = 0
        return true
    }

    private fun selectCategory(index: Int, categories: List<SettingsCategory>): Boolean {
        val target = index.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
        if (target == categoryIndex) return false
        categoryIndex = target
        entryIndex = 0
        return true
    }

    private fun activate(categories: List<SettingsCategory>) {
        categories.getOrNull(categoryIndex)?.entries?.getOrNull(entryIndex)?.onActivate?.invoke()
    }

    /** Keys while open (KeyDown only). Returns true if consumed. */
    fun onKey(key: Key, isRepeat: Boolean, categories: List<SettingsCategory>): Boolean {
        if (!isOpen) return false
        val inCategories = focus == SettingsFocus.Categories
        val count = categories.getOrNull(categoryIndex)?.entries?.size ?: 0
        // Moves (and the step back) play the navigation sound, A the confirm sound, pushing against an end nothing; closing is silent.
        when (key) {
            Key.DirectionUp -> {
                if (inCategories) { if (selectCategory(categoryIndex - 1, categories)) sounds.play(Sfx.Navigate) }
                else if (entryIndex > 0) { entryIndex--; sounds.play(Sfx.Navigate) }
            }
            Key.DirectionDown -> {
                if (inCategories) { if (selectCategory(categoryIndex + 1, categories)) sounds.play(Sfx.Navigate) }
                else if (entryIndex < count - 1) { entryIndex++; sounds.play(Sfx.Navigate) }
            }
            Key.DirectionRight ->
                if (inCategories && !isRepeat && enterEntries(categories)) sounds.play(Sfx.Navigate)
            Key.DirectionLeft ->
                if (!inCategories) { focus = SettingsFocus.Categories; sounds.play(Sfx.Navigate) }
            Key.ButtonA, Key.Enter, Key.DirectionCenter ->
                if (!isRepeat) {
                    if (inCategories) { if (enterEntries(categories)) sounds.play(Sfx.CancelConfirm) }
                    else { activate(categories); sounds.play(Sfx.CancelConfirm) }
                }
            Key.ButtonB, Key.Escape, Key.Back ->
                if (!isRepeat) {
                    if (!inCategories) { focus = SettingsFocus.Categories; sounds.play(Sfx.Navigate) } else closeSilently()
                }
            Key.ButtonStart -> if (!isRepeat) close()
            else -> return false
        }
        return true
    }

    // ---- Touch ----

    internal fun touchCategory(index: Int, categories: List<SettingsCategory>) {
        if (!isOpen) return
        focus = SettingsFocus.Categories
        if (selectCategory(index, categories)) sounds.play(Sfx.Navigate)
    }

    internal fun touchEntry(index: Int, categories: List<SettingsCategory>) {
        if (!isOpen) return
        if (categories.getOrNull(categoryIndex)?.entries?.getOrNull(index) == null) return
        focus = SettingsFocus.Entries
        entryIndex = index
        activate(categories)
        sounds.play(Sfx.CancelConfirm)
    }
}
