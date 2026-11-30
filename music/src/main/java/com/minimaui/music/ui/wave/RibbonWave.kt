package com.minimaui.music.ui.wave

import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.ShaderBrush
import com.minimaui.music.ui.LocalResting
import com.minimaui.music.ui.awaitNextBeat

// The wave is redrawn on the shared beat (see Beat.kt): it moves slowly, so 30 a second is smooth and a quarter of the cost of 120.

/** Wave time runs this fast at Speed 100%; it is added up per frame from the real time, so the pace doesn't depend on the frame rate. */
private const val TimePerSecond = 0.36f

/**
 * How far up from the bottom of the screen the custom wave fades into black, in design px (of 540): half the screen, further
 * than the side fades reach (45% of half the width, 216), starting just below the middle of the wave.
 */
private const val WaveBottomFade = 270f

/** The most lines the shader draws: ten white ones and the red one. */
private const val MaxLines = 11

/**
 * The custom wave: a few lines that sway across the screen, the red one in the middle of them, each with a fade under it,
 * in white and red on black. Everything is in a 960 x 540 design space ([scale] converts it to pixels).
 *
 * Per pixel: the lines' heights and slopes first (and nothing more for pixels well above all of them), then, source-over on
 * black: the background lift and the band glow, the white under-fades, the red one's, the white lines, the red line, the
 * particles. A line can be a ribbon (a second edge [rib].x below it whose distance swings through zero with the twist, the
 * band between them filled, threads in between), have a halo (glow), be blurred by the depth of field, and brighten where
 * the sheen passes. Lines too far from a pixel to light it are skipped. A fade is (strength * 0.35 * (1 - u) ^ falloff) with u the
 * distance below the line over the fade's depth; half a step of dither noise keeps it from banding. The output is premultiplied.
 * Every extra is skipped while its value is 0, so a plain look costs what it always did.
 */
private const val RibbonAgsl = """
uniform float2 size;
uniform float scale;
uniform float4 L[$MaxLines];   // per line: phase, amplitude, wavelength factor, offset
uniform float n;               // lines in all
uniform float mid;             // the red one
uniform float base;            // centre height, design px
uniform float4 red;            // fade strength, fade depth, fade falloff, line opacity
uniform float4 wht;            // the same for the white lines
uniform float4 misc;           // red width, white width, dither, brightness
uniform float2 fadeWho;        // which white lines fade (0 all, 1 top, 2 bottom, 3 near), and a factor for how many
uniform float blur;            // blur of the whole wave (a page's blur)
uniform float4 rib;            // ribbon width (design px), twist 0..1, fill 0..1, threads 0..3
uniform float4 lite;           // glow, band, sheen, depth of field (0..1 each)
uniform float4 more;           // particles 0..1, edge fade (share of the width, 0 = none), tilt -1..1, background 0..1
uniform float2 tone;           // red line 1 / white 0, clock (wave time)

float lineY(float4 l, float x, float w) {
    float a = x / w * 6.2831853 * l.z;
    return base + l.w + sin(a * 0.9 + l.x) * l.y + sin(a * 1.7 - l.x * 0.6) * l.y * 0.3 + more.z * (x / w - 0.5) * 120.0;
}

float lineSlope(float4 l, float x, float w) {
    float a = x / w * 6.2831853 * l.z;
    return (cos(a * 0.9 + l.x) * 0.9 * l.y + cos(a * 1.7 - l.x * 0.6) * 1.7 * l.y * 0.3) * (6.2831853 * l.z / w) + more.z * 120.0 / w;
}

bool fades(float i) {
    if (fadeWho.x < 0.5) return true;
    if (fadeWho.x < 1.5) return i < 0.5;
    if (fadeWho.x < 2.5) return abs(i - (n - 1.0)) < 0.5;
    return abs(abs(i - mid) - 1.0) < 0.5;
}

// How much of a pixel [distance] px from a line of [width] px the line covers. With [soft] (extra px of blur) it becomes a
// soft glow instead: a bell curve that is wider the more blur there is (the caller dims it a little).
float cover(float distance, float width, float soft) {
    if (soft <= 0.5) return clamp(width * 0.5 - abs(distance) + 0.5, 0.0, 1.0);
    float sigma = width * 0.5 + soft;
    return exp(-distance * distance / (2.0 * sigma * sigma));
}

// The light of one line [dy] design px above the pixel ([k] = 1 / sqrt(1 + slope^2) turns it into the distance across the
// line): its edge, its halo, and as a ribbon its second edge [wi] below, the threads between and the fill.
float sheet(float dy, float k, float wi, float widthPx, float softPx) {
    float px = dy * scale * k;
    float a = cover(px, widthPx, softPx);
    if (lite.x > 0.0) {
        float g = (16.0 + softPx / scale) * scale;
        a += lite.x * 0.35 * exp(-px * px / (2.0 * g * g));
    }
    if (rib.x > 0.0) {
        a += cover((dy - wi) * scale * k, widthPx, softPx) * 0.8;
        for (int t = 1; t <= 3; t++) {
            if (float(t) > rib.w) break;
            a += cover((dy - wi * float(t) / (rib.w + 1.0)) * scale * k, widthPx * 0.8, softPx) * 0.45;
        }
        if (rib.z > 0.0) {
            float lo = min(0.0, wi);
            float hi = max(0.0, wi);
            float e = 0.8 / scale;
            float inside = smoothstep(lo - e, lo + e, dy) * (1.0 - smoothstep(hi - e, hi + e, dy));
            float u = abs(wi) > 0.01 ? clamp(dy / wi, 0.0, 1.0) : 0.0;
            float edgeOn = clamp(12.0 / (abs(wi) + 4.0), 0.4, 2.2);
            a += rib.z * 0.4 * inside * (0.45 + 0.55 * (1.0 - u)) * edgeOn;
        }
    }
    return a;
}

float hash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

half4 main(float2 p) {
    float2 d = p / scale;
    float w = size.x / scale;
    float ex = d.x / w;
    float clock = tone.y;
    float noise = (fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5) * misc.z / 255.0;
    float ys[$MaxLines];
    float lift = 0.0;
    float top = 1.0e5;
    float bottom = -1.0e5;
    float yb = base;   // the red line's height (arrays can only be indexed by the loop)
    for (int i = 0; i < $MaxLines; i++) {
        if (float(i) >= n) break;
        ys[i] = lineY(L[i], d.x, w);
        top = min(top, ys[i] - max(rib.x, 0.0));
        bottom = max(bottom, ys[i]);
        if (abs(float(i) - mid) < 0.5) yb = ys[i];
    }
    // Well above every line, and well below them and their fades, there is nothing to draw, unless the background is lit.
    float reach = 40.0 + lite.x * 50.0 + lite.y * 110.0 + more.x * 110.0 + lite.w * 24.0 + (blur - 1.0) * 30.0;
    if (more.w <= 0.0) {
        if (d.y < top - reach) return half4(0.0);
        float deep = max(red.x > 0.0 ? red.y : 0.0, wht.x > 0.0 ? wht.y : 0.0);
        if (d.y > bottom + max(rib.x, 0.0) + max(deep, reach + lite.y * 120.0)) return half4(0.0);
    }

    // The sheen, sliding along the width.
    float sx = fract(clock * 0.012) * 1.6 - 0.3;
    float sh = lite.z * exp(-(ex - sx) * (ex - sx) / 0.015);
    float3 redC = mix(float3(1.0), float3(1.0, 0.227, 0.227), tone.x);

    float4 acc = float4(0.0);
    if (more.w > 0.0) {
        float g = more.w * 0.07 * smoothstep(0.0, 0.65, d.y / 540.0);
        acc = float4(float3(0.92, 0.92, 1.0) * g, g);
    }
    // The band glow: wide and soft around the red line, with a pale core.
    if (lite.y > 0.0) {
        float dy = d.y - yb;
        float sb = blur;
        float g = dy < 0.0 ? exp(-dy * dy / (2.0 * 30.0 * 30.0 * sb)) : exp(-dy * dy / (2.0 * 70.0 * 70.0 * sb));
        float core = exp(-dy * dy / (2.0 * 13.0 * 13.0 * sb * (1.0 + 0.5 * sh)));
        float a = lite.y * (g * 0.28 + core * (0.42 + 0.25 * sh)) * misc.w;
        acc = float4(float3(0.88, 0.88, 0.9) * a, a) + acc * (1.0 - a);
    }
    // The white under-fades.
    for (int i = 0; i < $MaxLines; i++) {
        float fi = float(i);
        if (fi >= n) break;
        if (abs(fi - mid) < 0.5 || !fades(fi)) continue;
        float u = (d.y - ys[i]) / wht.y;
        if (u > 0.0 && u < 1.0) {
            float a = max(wht.x * 0.35 * pow(1.0 - u, wht.z) * fadeWho.y + noise, 0.0) * misc.w * (1.0 + lift * 0.5);
            acc = float4(a, a, a, a) + acc * (1.0 - a);
        }
    }
    // The red one's.
    for (int i = 0; i < $MaxLines; i++) {
        if (float(i) >= n) break;
        if (abs(float(i) - mid) > 0.5) continue;
        float u = (d.y - ys[i]) / red.y;
        if (u > 0.0 && u < 1.0) {
            float a = max(red.x * 0.35 * pow(1.0 - u, red.z) + noise, 0.0) * misc.w * (1.0 + lift * 0.5);
            acc = float4(redC * a, a) + acc * (1.0 - a);
        }
    }
    float soft0 = (blur - 1.0) * 1.65 * scale;
    float boost = (1.0 + lift) * (1.0 + 1.2 * sh) / pow(blur, 0.7);
    // The white lines, a little fainter the further they are from the red one; then the red line over them.
    for (int pass = 0; pass < 2; pass++) {
        for (int i = 0; i < $MaxLines; i++) {
            float fi = float(i);
            if (fi >= n) break;
            bool isRed = abs(fi - mid) < 0.5;
            if (isRed != (pass == 1)) continue;
            float dof = lite.w * abs(fi - mid) * 3.0 * scale;
            float softPx = soft0 + dof;
            float widthPx = (isRed ? misc.x : misc.y) * scale;
            float wi = rib.x > 0.0 ? rib.x * ((1.0 - rib.y) + rib.y * sin(ex * 6.2831853 * 1.3 + L[i].x * 0.37 + fi * 2.7)) : 0.0;
            // A line too far above or below to light this pixel is skipped (most of them, for most pixels). How far its light
            // reaches straight up or down: its edge, blur and halo across the line, stretched by the line's steepest slope.
            float dy = d.y - ys[i];
            float steep = (1.41 * L[i].y * 6.2831853 * L[i].z + abs(more.z) * 120.0) / w;
            float span = (widthPx * 0.5 + 4.0 * softPx + 1.0 + (lite.x > 0.0 ? 3.5 * (16.0 * scale + softPx) : 0.0)) / scale * sqrt(1.0 + steep * steep);
            if (dy < min(0.0, wi) - span || dy > max(0.0, wi) + span) continue;
            float sl = lineSlope(L[i], d.x, w);
            float k = 1.0 / sqrt(1.0 + sl * sl);
            float c = sheet(dy, k, wi, widthPx, softPx);
            float dim = 1.0 / (1.0 + dof / scale * 0.12);
            float opacity = isRed ? red.w : wht.w * (0.5 + 0.5 * (1.0 - abs(fi - mid) / n));
            float a = min(c * opacity * misc.w * dim * boost, 1.0);
            float3 col = isRed ? redC : float3(1.0);
            acc = float4(col * a, a) + acc * (1.0 - a);
        }
    }
    // A few small particles drifting along the wave, twinkling.
    if (more.x > 0.0) {
        float cw = 28.0;
        float drift = clock * 9.0;
        float ci = floor((d.x + drift) / cw);
        for (int j = -1; j <= 1; j++) {
            float id = ci + float(j);
            float h = hash(float2(mod(id, 997.0), 1.7));
            if (h > more.x * 0.55) continue;
            float h2 = hash(float2(mod(id, 991.0) * 1.3, 5.1));
            float h3 = hash(float2(mod(id, 983.0) * 0.7, 8.3));
            float px = (id + h2) * cw - drift;
            float py = yb + (h3 - 0.5) * 150.0;
            float2 dv = float2(d.x - px, d.y - py) * scale;
            float r = (0.9 + 1.0 * h3) * scale;
            float tw = 0.35 + 0.65 * pow(0.5 + 0.5 * sin(clock * (0.6 + h2) * 2.0 + h * 30.0), 2.0);
            float dd = dot(dv, dv);
            float a = min((exp(-dd / (r * r)) * 0.7 + exp(-dd / (r * r * 9.0)) * 0.12) * tw * misc.w / blur, 1.0);
            acc = float4(float3(a), a) + acc * (1.0 - a);
        }
    }
    // Into black at the left and right edge.
    // Not a smoothstep: that stays near zero for the last stretch, so the lines would already be gone well before the edge.
    if (more.y > 0.0) {
        float edgeIn = clamp(min(ex, 1.0 - ex) / more.y, 0.0, 1.0);
        acc *= 1.0 - pow(1.0 - edgeIn, 1.5);
    }
    // And into black toward the bottom of the screen, the same way but reaching further in (see WaveBottomFade).
    float bottomIn = clamp((540.0 - d.y) / $WaveBottomFade, 0.0, 1.0);
    acc *= 1.0 - pow(1.0 - bottomIn, 1.5);
    return half4(half3(acc.rgb), half(acc.a));
}
"""

/**
 * The custom wave as [config] says, drawn into a layer of its own that is kept between frames: the shader only runs when the wave
 * itself moves (on the shared beat), and [brightness] is the layer's opacity, so it never redraws the wave. [soft] blurs the lines
 * (1 = as drawn). Both are read only while drawing.
 */
@Composable
internal fun RibbonWave(
    modifier: Modifier = Modifier,
    config: WaveConfig = WaveConfig.Default,
    soft: () -> Float = { 1f },
    brightness: () -> Float = { 1f },
    lowRes: Boolean = false,
    timeline: WaveTimeline? = null,
) {
    val shader = remember { RuntimeShader(RibbonAgsl) }
    val lines = remember { FloatArray(MaxLines * 4) }
    val current by rememberUpdatedState(config)
    val resting by rememberUpdatedState(LocalResting.current)
    val waveClock = timeline ?: remember { WaveTimeline() }
    val currentSoft by rememberUpdatedState(soft)
    val steppedSoft = remember { mutableFloatStateOf(soft()) }
    // Only the draw reads the time, so nothing recomposes. The frame clock stops by itself while the app is in the background,
    // and the first step after it resumes is not counted.
    LaunchedEffect(waveClock) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val seconds = ((now - last) / 1e9f).coerceAtMost(0.25f)
                    waveClock.time += seconds * TimePerSecond * current[WaveKey.Speed] / 100f * (if (current[WaveKey.Reverse] > 0.5f) -1f else 1f)
                }
                last = now
                steppedSoft.floatValue = currentSoft()
                waveClock.clock = now / 1e9f // last: this is the write that redraws the wave
            }
            awaitNextBeat(last)
            // With nothing touched for a while (or the screen dimmed) the wave stops where it is, until the first input.
            if (resting) {
                snapshotFlow { resting }.first { !it }
                last = 0L
            }
        }
    }
    Box(modifier) {
        Box(
            (if (lowRes) Modifier.halfResolution(brightness) else Modifier.fillMaxSize().cachedLayer(brightness)).drawBehind {
                val c = current
                waveClock.clock // read so that each new frame of the clock redraws the wave (the time itself isn't observed)
                val scale = size.height / 540f
                val count = c.lineCount
                c.fillLines(waveClock.time, lines)
                shader.setFloatUniform("size", size.width, size.height)
                shader.setFloatUniform("scale", scale)
                shader.setFloatUniform("L", lines)
                shader.setFloatUniform("n", count.toFloat())
                shader.setFloatUniform("mid", (count / 2).toFloat())
                shader.setFloatUniform("base", 540f * c[WaveKey.Height] / 100f)
                shader.setFloatUniform("red", c[WaveKey.RedFade] / 100f, c[WaveKey.RedFadeDepth], c[WaveKey.RedFadeFalloff], c[WaveKey.RedOpacity] / 100f)
                shader.setFloatUniform("wht", c[WaveKey.WhiteFade] / 100f, c[WaveKey.WhiteFadeDepth], c[WaveKey.WhiteFadeFalloff], c[WaveKey.WhiteOpacity] / 100f)
                shader.setFloatUniform("misc", c[WaveKey.RedWidth], c[WaveKey.WhiteWidth], c[WaveKey.Dither], 1f) // brightness: the layer's opacity
                val whiteCount = (count - 1).coerceAtLeast(1)
                shader.setFloatUniform("fadeWho", c.target.ordinal.toFloat(), if (c.target == WaveFadeTarget.All) 1f / kotlin.math.sqrt(whiteCount.toFloat()) else 1f)
                shader.setFloatUniform("blur", steppedSoft.floatValue.coerceAtLeast(1f))
                shader.setFloatUniform("rib", c[WaveKey.RibbonWidth], c[WaveKey.Twist] / 100f, c[WaveKey.RibbonFill] / 100f, c[WaveKey.Threads])
                shader.setFloatUniform("lite", c[WaveKey.Glow] / 100f, c[WaveKey.Band] / 100f, c[WaveKey.Sheen] / 100f, c[WaveKey.Focus] / 100f)
                shader.setFloatUniform("more", c[WaveKey.Particles] / 100f, c[WaveKey.EdgeFade] / 200f, c[WaveKey.Tilt] / 100f, c[WaveKey.Background] / 100f)
                shader.setFloatUniform("tone", c[WaveKey.RedLine], kotlin.math.abs(waveClock.time) % 5000f)
                drawRect(ShaderBrush(shader))
            }
        )
    }
}

/**
 * The time of a wave, kept outside it: the wave keeps its place when it leaves the screen and comes back, and a second
 * wave (the frosted copy behind the Favorites dock) can follow it exactly.
 */
internal class WaveTimeline {
    /** Wave time; a plain field, since it always changes together with [clock] (one state write a frame instead of two). */
    var time = 0f
        internal set
    /** Real time in seconds; the state the waves' draws observe. */
    var clock by mutableFloatStateOf(0f)
        internal set
}

/**
 * Lays the content out at half the width and height and draws it into its own layer, which is then shown scaled up to the
 * full size: a quarter of the pixels to shade, for a wave that is blurred anyway.
 */
private fun Modifier.halfResolution(alpha: (() -> Float)? = null): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed((width + 1) / 2, (height + 1) / 2))
    layout(width, height) {
        placeable.placeWithLayer(0, 0) {
            scaleX = 2f
            scaleY = 2f
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            if (alpha != null) this.alpha = alpha().coerceIn(0f, 1f)
        }
    }
}

/** Draws the content into a layer that is kept between frames (redrawn only when the content changes), shown at [alpha]. */
private fun Modifier.cachedLayer(alpha: (() -> Float)? = null): Modifier = graphicsLayer {
    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
    if (alpha != null) this.alpha = alpha().coerceIn(0f, 1f)
}
