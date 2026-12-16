package com.minimaui.app.music

import com.minimaui.app.ui.components.*
import com.minimaui.app.ui.theme.*
import com.minimaui.app.ui.FixedDesignCanvas

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.minimaui.app.audio.Haptics
import com.minimaui.app.audio.UiSounds
import com.minimaui.app.music.ui.MusicScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MusicActivity : ComponentActivity() {
    private var songs by mutableStateOf<List<Song>?>(null)
    private var allowed by mutableStateOf(false)
    private var controller by mutableStateOf<MediaController?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private lateinit var sounds: UiSounds
    private lateinit var haptics: Haptics

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // MinimaUI's own sounds, from MinimaUI/Sounds (read with the music permission), at the launcher's loudness.
        sounds = UiSounds(this, volume = UiSounds.MUSIC_VOLUME)
        haptics = Haptics(this)
        hideSystemBars()
        allowed = checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (allowed) loadLibrary() else permissions.launch(arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
        setContent {
            // The launcher's focus pulse, which holds still once idle or dimmed (as do the scrolling titles and the wave).
            com.minimaui.app.ui.components.ProvideFocusPulse(dimmed = dimState.value, idle = idleState.value) {
                MusicScreen(songs = songs, allowed = allowed, controller = controller, sounds = sounds, haptics = haptics, onRescan = { loadLibrary() }, onExit = { finish() })
            }
        }
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (allowed) { loadLibrary(); sounds.loadCustom() }
    }

    override fun onResume() {
        super.onResume()
        // MinimaUI's Vibration setting (saved by the launcher's process).
        Haptics.level = com.minimaui.app.model.Settings.vibrationLevel(
            com.minimaui.app.data.LibraryStore.readFresh(this, com.minimaui.app.model.Settings.KEY_VIBRATION)?.toIntOrNull() ?: 2
        )
        scheduleDim()
        // The launcher's own volume / brightness bars show here (drawn by MusicScreen), not the overlay used over other apps.
        com.minimaui.app.overlay.LevelOverlayService.tellMusicFront(this, true)
    }

    override fun onPause() {
        com.minimaui.app.overlay.LevelOverlayService.tellMusicFront(this, false)
        dimHandler.removeCallbacks(dimRunnable)
        dimHandler.removeCallbacks(idleRunnable)
        dimAnimator?.cancel()
        if (dimmed) { dimmed = false; dimState.value = false }
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        super.onPause()
    }

    // Idle dimming, as in the launcher: after IdleDimMs without input the screen dims; the first input after that only wakes it.
    private val dimHandler = Handler(Looper.getMainLooper())
    private val dimRunnable = Runnable { setDimmed(true) }
    private var dimmed = false
    private val dimState = mutableStateOf(false)
    // After IdleFreezeMs without input the focus glow and the title scroll stop (nothing is left to redraw).
    private val idleRunnable = Runnable { idleState.value = true }
    private val idleState = mutableStateOf(false)
    private val swallowedKeys = HashSet<Int>()
    private var swallowTouch = false
    private var dimAnimator: ValueAnimator? = null

    private fun scheduleDim() {
        dimHandler.removeCallbacks(dimRunnable)
        dimHandler.postDelayed(dimRunnable, IdleDimMs)
        idleState.value = false
        dimHandler.removeCallbacks(idleRunnable)
        dimHandler.postDelayed(idleRunnable, IdleFreezeMs)
    }

    private fun setDimmed(on: Boolean) {
        if (dimmed == on) return
        if (on && !getSystemService(PowerManager::class.java).isInteractive) return
        dimmed = on
        dimState.value = on
        dimAnimator?.cancel()
        val system = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
        val from = window.attributes.screenBrightness.takeIf { it >= 0f } ?: system
        val to = if (on) (system * DimFraction).coerceAtLeast(0.02f) else system
        dimAnimator = ValueAnimator.ofFloat(from, to).apply {
            duration = DimFadeMs
            addUpdateListener { window.attributes = window.attributes.apply { screenBrightness = it.animatedValue as Float } }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (!on && !cancelled) window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
                }
            })
            start()
        }
    }

    /** True if this input only woke the dimmed screen (and so must not reach the UI). */
    private fun wakeIfDimmed(): Boolean {
        val was = dimmed
        if (was) setDimmed(false)
        scheduleDim()
        return was
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) {
            if (swallowedKeys.remove(event.keyCode)) return true
        } else {
            if (event.keyCode in swallowedKeys) return true
            if (wakeIfDimmed()) { swallowedKeys.add(event.keyCode); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) swallowTouch = wakeIfDimmed()
        if (swallowTouch) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) swallowTouch = false
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    companion object {
        /** What the launcher's Music button asks for (instead of a package name). */
        const val ID = "minimaui.music"
        /** The drawer icon: an alias of this activity, so hiding the icon never disables the player itself. */
        private const val IconAlias = "com.minimaui.app.music.MusicIcon"

        fun iconShown(context: android.content.Context): Boolean =
            context.packageManager.getComponentEnabledSetting(android.content.ComponentName(context, IconAlias)) !=
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED

        fun showIcon(context: android.content.Context, shown: Boolean) {
            context.packageManager.setComponentEnabledSetting(
                android.content.ComponentName(context, IconAlias),
                if (shown) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                android.content.pm.PackageManager.DONT_KILL_APP,
            )
        }

        private const val IdleDimMs = 30_000L
        private const val IdleFreezeMs = 30_000L
        private const val DimFraction = 0.2f // the launcher's dim without its idle clock
        private const val DimFadeMs = 1000L
    }

    override fun onDestroy() {
        sounds.release()
        super.onDestroy()
    }

    private fun loadLibrary() {
        lifecycleScope.launch { songs = withContext(Dispatchers.IO) { loadSongs(this@MusicActivity) } }
    }

    override fun onStart() {
        super.onStart()
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        controllerFuture = future
        future.addListener({ if (controllerFuture === future) controller = runCatching { future.get() }.getOrNull() }, MoreExecutors.directExecutor())
    }

    override fun onStop() {
        controller = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
