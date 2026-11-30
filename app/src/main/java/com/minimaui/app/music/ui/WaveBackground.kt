package com.minimaui.app.music.ui

import com.minimaui.app.ui.components.*
import com.minimaui.app.ui.theme.*
import com.minimaui.app.ui.FixedDesignCanvas
import com.minimaui.app.data.LibraryStore
import com.minimaui.app.model.Settings
import com.minimaui.app.model.WaveConfig
import com.minimaui.app.model.WavePage
import com.minimaui.app.model.WavePageLook

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.File

// How far the launcher's blur goes (its WaveMaxBlur): blur 100% is soft = 1 + 5.
private const val WaveMaxBlur = 5f

/**
 * The custom (ribbon) Minima wave filling the screen, dimmed and blurred by default like the launcher's pages behind content.
 * Stops moving while LocalResting / LocalDimmed say so. A null [config] is the launcher's default custom wave.
 */
@Composable
fun WaveBackground(config: WaveConfig?, look: WavePageLook, modifier: Modifier = Modifier) {
    if (!look.shown) return
    // Blurred, so it is always drawn at half resolution (as in the launcher).
    XmbWave(
        style = WaveRibbon,
        modifier = modifier.fillMaxSize(),
        config = config ?: WaveConfig.Default,
        soft = { 1f + look.blur / 100f * WaveMaxBlur },
        brightness = { look.brightness / 100f },
        lowRes = true,
    )
}

/** The restored wave, kept in the app's private storage. */
object WaveStore {
    private const val FILE = "custom_wave.xmb"

    /** The wave restored here, else the launcher's own custom wave (the music player is part of MinimaUI, so it can read it). */
    fun load(context: Context): WaveConfig? = runCatching {
        val f = File(context.filesDir, FILE)
        if (f.exists()) parse(f.readText()) else LibraryStore.readFresh(context, Settings.KEY_WAVE)?.let(WaveConfig::parse)
    }.getOrNull()

    /** The Media page of the launcher's wave Customize screen: how blurred and bright the wave is behind the media apps. */
    fun mediaLook(context: Context): WavePageLook =
        LibraryStore.readFresh(context, Settings.KEY_WAVE_LOOK + WavePage.Media.name)?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.size == 2 }?.let { WavePageLook(it[0].coerceIn(0, 100), it[1].coerceIn(0, 100)) }
            ?: WavePageLook(30, 50)

    fun save(context: Context, config: WaveConfig) {
        runCatching { File(context.filesDir, FILE).writeText(WaveConfig.backupText(config)) }
    }

    /** Reads the contents of a .xmb file as the launcher writes it (`key = value` lines); null if it isn't one. */
    fun parse(text: String): WaveConfig? = WaveConfig.fromBackupText(text)
}

/**
 * Returns a function that opens the system file picker (any type, since .xmb has no MIME type) and, when the user picks a .xmb,
 * parses it, saves it with [WaveStore] and calls [onImported] (or [onError] on a bad file).
 */
@Composable
fun rememberWaveImport(onImported: (WaveConfig) -> Unit, onError: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val imported by rememberUpdatedState(onImported)
    val failed by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val config = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }?.let(WaveStore::parse)
            }.getOrNull()
            if (config != null) {
                WaveStore.save(context, config)
                imported(config)
            } else failed()
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}
