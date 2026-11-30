package com.minimaui.music.ui.menu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minimaui.music.ui.ControlHint
import com.minimaui.music.ui.ControlHintBar
import com.minimaui.music.ui.Dimens
import com.minimaui.music.ui.FocusRing
import com.minimaui.music.ui.GlowColor
import com.minimaui.music.ui.GlowRect
import com.minimaui.music.ui.ListGrow
import com.minimaui.music.ui.MenuPanelFill
import com.minimaui.music.ui.MenuPillActive
import com.minimaui.music.ui.MenuPillIdle
import com.minimaui.music.ui.OverlayMotion
import com.minimaui.music.ui.SelectionGlow
import com.minimaui.music.ui.TextPrimary
import com.minimaui.music.ui.UnfocusedOutline
import com.minimaui.music.ui.backgroundOutline
import com.minimaui.music.ui.listGrowth
import com.minimaui.music.ui.outlineDepthFor
import com.minimaui.music.ui.pillOutline

// Layout, in design pixels inside the panel (taken from the launcher's menu).
private class MenuRect(val x: Float, val y: Float, val width: Float, val height: Float) {
    fun grown(byW: Float, byH: Float = 0f) = MenuRect(x - byW / 2f, y - byH / 2f, width + byW, height + byH)
    fun toGlow(corner: Float = height / 2f) = GlowRect(x, y, width, height, corner)
    fun contains(px: Float, py: Float) = px >= x && px <= x + width && py >= y && py <= y + height
}

private val SubBox = MenuRect(718f, 43f, 926f, 759f)
private const val SubBoxCorner = 56f
private const val SubCenterX = 1181f
private const val SubCenterY = 422.5f
private const val CategoryGrow = 67f
private const val CategoryNeighbor = 0.5f
private const val SettingsNeighbor = 0.3f
private const val EntriesFadeOutMillis = 90
private const val EntriesFadeInMillis = 140
private val SubBoxFill = Color(0xCC0A0A0A)

private fun categoryRect(index: Int, count: Int) = MenuRect(130f, 160f + (5 - count) * 53f + index * 106f, 456f, 82f)

private fun entryRect(index: Int, count: Int): MenuRect {
    // Fewer entries sit further apart; five or more squeeze together to fit the box.
    val pitch = when {
        count <= 3 -> 197f
        count == 4 -> 164f
        count == 5 -> 135f
        else -> 675f / count
    }
    val height = if (count <= 4) 123f else minOf(112f, pitch * 0.83f)
    return MenuRect(SubCenterX - 309f, SubCenterY - (count - 1) * pitch / 2f - height / 2f + index * pitch, 618f, height)
}

private val MenuHints = listOf(ControlHint("A", "Enter"), ControlHint("B", "Back"))

/**
 * The settings menu: categories on the left, the highlighted category's entries on the right, the launcher's look and motion
 * (blur-and-scale in, dimmed scrim). Draw it on top of the page and blur the page itself with `Modifier.settingsBackdrop(state.isOpen)`.
 */
@Composable
fun SettingsMenuOverlay(state: SettingsMenuState, categories: List<SettingsCategory>, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = state.isOpen, enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
        OverlayMotion(scrim = true) {
            MenuContent(state, categories, modifier)
        }
    }
}

@Composable
private fun MenuContent(state: SettingsMenuState, categories: List<SettingsCategory>, modifier: Modifier) {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val panelShape = RoundedCornerShape(Dimens.PanelCorner)
    val subBoxShape = RoundedCornerShape(SubBoxCorner.dp)
    val category = state.categoryIndex.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
    val inEntries = state.focus == SettingsFocus.Entries

    // Changing category fades the entries out, swaps them, and fades them in; the old ones are kept for the fade-out.
    var shownCategory by remember { mutableStateOf(category) }
    val settled = shownCategory == category
    val entriesFade = remember { Animatable(1f) }
    LaunchedEffect(category) {
        if (shownCategory == category) return@LaunchedEffect
        entriesFade.animateTo(0f, tween(EntriesFadeOutMillis))
        shownCategory = category
        entriesFade.animateTo(1f, tween(EntriesFadeInMillis))
    }
    val shownEntries = categories.getOrNull(shownCategory.coerceAtMost((categories.size - 1).coerceAtLeast(0)))?.entries.orEmpty()
    val selected = if (settled) state.entryIndex else -1
    val entriesFocused = inEntries && settled

    Box(
        modifier = modifier
            .fillMaxSize()
            // Touch: tap a category or an entry, or outside the panel to close the menu.
            .pointerInput(categories, category, shownEntries.size) {
                detectTapGestures { offset ->
                    val x = offset.x / density - Dimens.PanelX.value
                    val y = offset.y / density - Dimens.PanelY.value
                    if (x < 0f || y < 0f || x > Dimens.PanelWidth.value || y > Dimens.PanelHeight.value) {
                        state.closeSilently()
                        return@detectTapGestures
                    }
                    categories.indices.firstOrNull { categoryRect(it, categories.size).contains(x, y) }?.let {
                        state.touchCategory(it, categories)
                        return@detectTapGestures
                    }
                    if (settled) shownEntries.indices.firstOrNull { entryRect(it, shownEntries.size).contains(x, y) }?.let {
                        state.touchEntry(it, categories)
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .offset(Dimens.PanelX, Dimens.PanelY)
                .size(Dimens.PanelWidth, Dimens.PanelHeight)
                .clip(panelShape)
                .background(MenuPanelFill)
                .backgroundOutline(depth = 24.dp, corner = Dimens.PanelCorner)
        ) {
            // Only the part of the menu being navigated glows; the category left behind keeps just its white border.
            val categoriesFocused = state.focus == SettingsFocus.Categories
            SelectionGlow(
                if (categoriesFocused && categories.isNotEmpty()) categoryRect(category, categories.size).grown(CategoryGrow).toGlow() else null
            )
            categories.forEachIndexed { i, item ->
                // The highlighted category is wider than the others while you are choosing among them.
                val grow by animateFloatAsState(
                    if (categoriesFocused) listGrowth((i - category).toFloat(), CategoryGrow, CategoryNeighbor) else 0f,
                    tween(200), label = "categoryGrow"
                )
                MenuPill(title = item.title, active = i == category, rect = categoryRect(i, categories.size).grown(grow), fontSize = 32)
            }
            if (categories.isNotEmpty()) {
                FocusRing(
                    categoryRect(category, categories.size).grown(if (categoriesFocused) CategoryGrow else 0f).toGlow(),
                    pulsing = categoriesFocused,
                    fadeDepth = outlineDepthFor(categoryRect(category, categories.size).height),
                    underStrength = UnfocusedOutline
                )
            }

            // The darker box the entries sit in.
            Box(
                modifier = Modifier
                    .offset(SubBox.x.dp, SubBox.y.dp)
                    .size(SubBox.width.dp, SubBox.height.dp)
                    .clip(subBoxShape)
                    .background(SubBoxFill)
                    .backgroundOutline(depth = 22.dp, corner = SubBoxCorner.dp)
            )

            Box(Modifier.fillMaxSize().graphicsLayer { alpha = entriesFade.value }) {
                val count = shownEntries.size
                val selectedGrow = if (selected in shownEntries.indices) listGrowth(0f, ListGrow, SettingsNeighbor) else 0f
                // Glow sits behind every item so it shows through neighbouring (translucent) pills.
                SelectionGlow(
                    if (entriesFocused && selected in shownEntries.indices) entryRect(selected, count).grown(selectedGrow).toGlow() else null,
                    color = GlowColor
                )
                shownEntries.forEachIndexed { i, entry ->
                    // The focused entry grows, and its neighbours a little.
                    val growTarget = if (entriesFocused) listGrowth((i - selected).toFloat(), ListGrow, SettingsNeighbor) else 0f
                    val grow by animateFloatAsState(growTarget, tween(200), label = "entryGrow")
                    val value = entry.value()
                    MenuPill(
                        title = if (value != null) "${entry.label} [$value]" else entry.label,
                        active = entriesFocused && i == selected,
                        rect = entryRect(i, count).grown(grow),
                        fontSize = 34
                    )
                }
                FocusRing(
                    if (entriesFocused && selected in shownEntries.indices) entryRect(selected, count).grown(selectedGrow).toGlow() else null,
                    fadeDepth = outlineDepthFor(if (selected in shownEntries.indices) entryRect(selected, count).height else 0f),
                    underStrength = UnfocusedOutline
                )
            }
        }

        // On the screen's bottom right, where the page hints normally are, not inside the panel.
        ControlHintBar(
            hints = MenuHints,
            pill = false,
            pageSize = true,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = Dimens.HintBarEnd + 17.dp, bottom = Dimens.HintBarBottom + 9.dp)
        )
    }
}

@Composable
private fun MenuPill(title: String, active: Boolean, rect: MenuRect, fontSize: Int) {
    Box(
        modifier = Modifier
            .offset(rect.x.dp, rect.y.dp)
            .size(rect.width.dp, rect.height.dp)
            .clip(CircleShape)
            .background(if (active) MenuPillActive else MenuPillIdle)
            .pillOutline(outlineDepthFor(rect.height)) { UnfocusedOutline },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 40.dp)
        )
    }
}
