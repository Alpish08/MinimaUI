package com.minimaui.music.ui.wave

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

// The look of the launcher's Apps page, whose wave is both blurred and dimmed (Settings.defaultLook: blur 30%, brightness 50%):
// blur 30% is soft = 1 + 0.30 * 5 (the launcher's WaveMaxBlur) = 2.5, and half brightness leaves room for the content in front.
private const val WaveSoft = 2.5f
private const val WaveBrightness = 0.5f

/**
 * The custom (ribbon) Minima wave filling the screen, dimmed and blurred by default like the launcher's pages behind content.
 * Stops moving while LocalResting / LocalDimmed say so. A null [config] is the launcher's default custom wave.
 */
@Composable
fun WaveBackground(config: WaveConfig?, modifier: Modifier = Modifier) {
    // Blurred, so it is always drawn at half resolution (as in the launcher).
    RibbonWave(
        modifier = modifier.fillMaxSize(),
        config = config ?: WaveConfig.Default,
        soft = { WaveSoft },
        brightness = { WaveBrightness },
        lowRes = true,
    )
}

/** The restored wave, kept in the app's private storage. */
object WaveStore {
    private const val FILE = "custom_wave.xmb"

    fun load(context: Context): WaveConfig? = runCatching {
        val f = File(context.filesDir, FILE)
        if (f.exists()) parse(f.readText()) else null
    }.getOrNull()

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
