package com.minimaui.app.audio

import android.content.Context
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager

/** The vibration patterns of MinimaUI and MinimaUI Music (see [Haptics.play]). */
enum class Feel {
    /** Random Game: ticks that slow down like a roulette wheel, landing on a click. */
    Random,
    /** A folder grows open: a quick rise. */
    FolderOpen,
    /** Pushing against the end of a page, list or grid: a soft thud. */
    Edge,
    /** Edit Mode picks a tile up: a heavy click. */
    Lift,
    /** Edit Mode puts it down: a click that settles. */
    Drop,
    /** The carried tile moves a slot: a low tick. */
    Shift,
    /** Music: a cover passes in the cover flow (a detent wheel). */
    Detent,
    /** Music: L1 / R1 jump to another letter: a double click. */
    LetterJump,
    /** Music: the seek bar moves 5 seconds: a low tick. */
    SeekStep,
    /** Music: the seek bar reaches the song's start: a firmer click. */
    SeekStart,
    /** Music: the pill grows into Now Playing: a quick rise. */
    PillOpen,
    /** The search pops up: a short rise that ends on a light tap. */
    SearchOpen,
    /** A control hint is tapped: a short, sharp click like a button going down. */
    Press,
    /** Touch typing: a finger lands on a keyboard key, a lighter click than [Press]. */
    KeyTap,
}

/** The device's vibration motor: a weak tick for page and platform changes, and the [Feel] patterns. */
class Haptics(context: Context) {
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private var last = 0L

    fun tick() {
        if (level <= 0f || !gap()) return
        vibrate(longArrayOf(10), intArrayOf(115))
    }

    fun play(feel: Feel) {
        if (level <= 0f) return
        when (feel) {
            // Steps that repeat while a button is held keep the tick's spacing, so they never blur into a buzz.
            Feel.Detent, Feel.Shift, Feel.SeekStep, Feel.Edge -> if (!gap()) return
            else -> last = SystemClock.uptimeMillis()
        }
        val (timings, amplitudes) = pattern(feel)
        // The steps you feel over and over (moving a carried tile, cover detents, letter jumps) play at their full written strength.
        val strength = if (feel == Feel.Shift || feel == Feel.Detent || feel == Feel.LetterJump) 1f else PatternStrength
        vibrate(timings, amplitudes, strength)
    }

    private fun gap(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - last < MIN_GAP_MS) return false
        last = now
        return true
    }

    private fun vibrate(timings: LongArray, amplitudes: IntArray, strength: Float = 1f) {
        val scaled = IntArray(amplitudes.size) { if (amplitudes[it] == 0) 0 else (amplitudes[it] * strength * level).toInt().coerceIn(1, 255) }
        runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(timings, scaled, -1)) }
    }

    companion object {
        private const val MIN_GAP_MS = 70L
        /** Most patterns below are played at this share of their written strength (the page tick is not). */
        private const val PatternStrength = 0.5f

        /** 0 off, [Subtle] or 1 (full): the Vibration setting, for the whole process. */
        @Volatile var level = 1f
        const val Subtle = 0.55f

        /** Each pattern as segments of (milliseconds, amplitude 0..255); 0 is a pause. */
        private fun pattern(feel: Feel): Pair<LongArray, IntArray> = when (feel) {
            // Kept near the page tick's strength (10 ms at 115), so none of them stands out much more than it.
            Feel.Random -> roulette()
            // At this strength the motor is felt by how long it runs more than how hard, so these are short as well as soft.
            Feel.FolderOpen -> ramp(15, 50, steps = 3, stepMs = 15)
            Feel.PillOpen -> ramp(30, 100, steps = 6, stepMs = 15)
            Feel.Edge -> seg(18L to 105)
            Feel.Lift -> seg(14L to 140)
            Feel.Drop -> seg(10L to 120, 45L to 0, 7L to 70)
            Feel.Shift, Feel.SeekStep -> seg(8L to 70)
            Feel.Detent -> seg(9L to 85)
            Feel.LetterJump -> seg(10L to 120, 60L to 0, 10L to 120)
            Feel.SeekStart -> seg(14L to 130)
            Feel.Press -> seg(6L to 190)
            Feel.KeyTap -> seg(5L to 150)
            Feel.SearchOpen -> ramp(15, 45, steps = 2, stepMs = 15) + seg(30L to 0, 6L to 55)
        }

        private fun seg(vararg parts: Pair<Long, Int>) = LongArray(parts.size) { parts[it].first } to IntArray(parts.size) { parts[it].second }

        private fun ramp(from: Int, to: Int, steps: Int, stepMs: Long): Pair<LongArray, IntArray> =
            LongArray(steps) { stepMs } to IntArray(steps) { from + (to - from) * it / (steps - 1) }

        /** Ticks with growing gaps, then the click it lands on. */
        private fun roulette(): Pair<LongArray, IntArray> {
            val gaps = longArrayOf(35, 40, 50, 60, 75, 95, 120, 150, 190)
            val parts = gaps.flatMap { listOf(9L to 90, it to 0) } + (18L to 150)
            return seg(*parts.toTypedArray())
        }

        private operator fun Pair<LongArray, IntArray>.plus(other: Pair<LongArray, IntArray>) =
            (first + other.first) to (second + other.second)
    }
}
