package com.minimaui.music.ui

// MinimaUI's look, copied from the launcher for this test (later: a shared design module both apps use).

import android.graphics.BlurMaskFilter
import android.graphics.RuntimeShader
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Translucent, so the wave shows through the pill, the bubbles and the open Now Playing panel.
val PillFill = Color(0xB8161616)
val PanelFill = Color(0xB00B0B0B)



/** The 1920x1080 design canvas: 1dp (and 1sp) is one design pixel, scaled to fit the screen. */
@Composable
fun FixedDesignCanvas(content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(OledBlack), contentAlignment = Alignment.Center) {
        val scale = minOf(constraints.maxWidth / 1920f, constraints.maxHeight / 1080f)
        CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) {
            Box(Modifier.size(1920.dp, 1080.dp), content = content)
        }
    }
}

/** The focus pulse (0.4 to 1 and back), like the launcher's. */
@Composable
fun rememberPulse(): State<Float> = rememberInfiniteTransition(label = "pulse").animateFloat(
    0.4f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse"
)

private val glowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
private var glowSigma = -1f

/** The focus bloom: a blurred rounded rectangle (design px, in the canvas' coordinates) behind what is focused. */
fun DrawScope.drawGlow(x: Float, y: Float, w: Float, h: Float, corner: Float, alpha: Float, sigmaDp: Float = 70f) {
    if (alpha <= 0.01f) return
    val sigma = sigmaDp.dp.toPx()
    if (sigma != glowSigma) {
        glowSigma = sigma
        glowPaint.maskFilter = BlurMaskFilter(((sigma - 0.5f) / 0.57735f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    val inflate = 12.dp.toPx()
    glowPaint.color = GlowColor.copy(alpha = (0.55f * alpha).coerceIn(0f, 1f)).toArgb()
    val r = corner.dp.toPx() + inflate
    drawIntoCanvas {
        it.nativeCanvas.drawRoundRect(
            x.dp.toPx() - inflate, y.dp.toPx() - inflate, (x + w).dp.toPx() + inflate, (y + h).dp.toPx() + inflate, r, r, glowPaint
        )
    }
}

/** Button hints as bare text, "A - Play", right-aligned by the caller. */
@Composable
fun HintRow(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(43.dp), verticalAlignment = Alignment.CenterVertically) {
        hints.forEach { (key, label) ->
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.Bold)) { append("$key - ") }
                    withStyle(SpanStyle(color = HintLabel)) { append(label) }
                },
                fontSize = 27.4.sp, maxLines = 1, softWrap = false
            )
        }
    }
}

/**
 * The Favorites tiles' title band: the bottom of the cover again, blurred and darkened, fading in from [reach] of the way up
 * to full at the bottom edge (the same look as the launcher's CoverBottomBlur).
 */
@Composable
fun CoverBottomBlur(cover: ImageBitmap, corner: Dp, tile: Dp, modifier: Modifier, blur: Dp = 28.dp, reach: Float = 0.36f, shade: Float = 0.55f) {
    val inset = 1.5.dp
    val inner = tile - inset * 2
    val band = inner * reach + blur
    val shape = RoundedCornerShape(bottomStart = corner - inset, bottomEnd = corner - inset)
    Box(
        modifier
            .padding(start = inset, end = inset, bottom = inset)
            .fillMaxWidth()
            .height(band)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                this.shape = shape
                clip = true
            }
            .drawWithContent {
                drawContent()
                drawRect(Color.Black.copy(alpha = shade))
                val top = blur.toPx() / size.height
                val at = { s: Float -> top + (1f - top) * s }
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent, top to Color.Transparent,
                        at(0.45f) to Color.Black.copy(alpha = 0.6f), at(0.75f) to Color.Black, 1f to Color.Black,
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        Spacer(
            Modifier.matchParentSize().blur(blur, BlurredEdgeTreatment.Rectangle).drawBehind {
                val full = inner.toPx()
                val scale = maxOf(size.width / cover.width, full / cover.height)
                val srcW = size.width / scale
                val srcLeft = (cover.width - srcW) / 2f
                val srcTop = (cover.height - full / scale) / 2f + (full - size.height) / scale
                drawImage(
                    cover,
                    srcOffset = IntOffset(srcLeft.toInt(), srcTop.toInt().coerceAtLeast(0)),
                    srcSize = IntSize(srcW.toInt(), (size.height / scale).toInt().coerceAtLeast(1)),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.Low
                )
            }
        )
    }
}

private val roundPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.FILL }

/** Fills [path] with its corners rounded to [radius] px (the icons' soft corners). */
fun DrawScope.fillRound(path: Path, color: Color, radius: Float) {
    roundPaint.color = color.toArgb()
    roundPaint.pathEffect = android.graphics.CornerPathEffect(radius)
    drawIntoCanvas { it.nativeCanvas.drawPath(path.asAndroidPath(), roundPaint) }
}

/** How far (in the glyph's 100-unit box) the double arrows sit outward from their bubble's middle. */
private const val ArrowNudge = 7f

enum class Glyph { Play, Pause, PlayPause, Prev, Next, Rewind, FastForward, Shuffle, Repeat, RepeatOne, Note }

/** Draws a control's icon, [size] px across, centred on [c]. */
fun DrawScope.drawGlyph(glyph: Glyph, c: Offset, size: Float, color: Color = Color.White) {
    val k = size / 100f
    fun p(x: Float, y: Float) = Offset(c.x + x * k, c.y + y * k)
    fun poly(a: Offset, b: Offset, c3: Offset) = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c3.x, c3.y); close() }
    fun bar(x: Float, y: Float, w: Float, h: Float, r: Float = 4f) = drawRoundRect(
        color, p(x, y), androidx.compose.ui.geometry.Size(w * k, h * k), androidx.compose.ui.geometry.CornerRadius(r * k)
    )
    when (glyph) {
        Glyph.Play -> fillRound(poly(p(-30f, -46f), p(46f, 0f), p(-30f, 46f)), color, 10f * k)
        Glyph.Pause -> { bar(-33f, -44f, 24f, 88f, 9f); bar(9f, -44f, 24f, 88f, 9f) }
        Glyph.Next -> { fillRound(poly(p(-40f, -40f), p(25f, 0f), p(-40f, 40f)), color, 9f * k); bar(25f, -40f, 13f, 80f, 6f) }
        Glyph.Prev -> { fillRound(poly(p(40f, -40f), p(-25f, 0f), p(40f, 40f)), color, 9f * k); bar(-38f, -40f, 13f, 80f, 6f) }
        Glyph.PlayPause -> { fillRound(poly(p(-52f, -38f), p(-4f, 0f), p(-52f, 38f)), color, 8f * k); bar(6f, -38f, 19f, 76f, 7f); bar(33f, -38f, 19f, 76f, 7f) }
        // The double arrows sit a little away from the play button (outward in their bubbles): drawn exactly in the middle they
        // look pulled toward it, because their weight is at the wide ends, which face it.
        Glyph.Rewind -> {
            val o = -ArrowNudge
            fillRound(poly(p(1f + o, -36f), p(-47f + o, 0f), p(1f + o, 36f)), color, 8f * k)
            fillRound(poly(p(47f + o, -36f), p(-1f + o, 0f), p(47f + o, 36f)), color, 8f * k)
        }
        Glyph.FastForward -> {
            val o = ArrowNudge
            fillRound(poly(p(-1f + o, -36f), p(47f + o, 0f), p(-1f + o, 36f)), color, 8f * k)
            fillRound(poly(p(-47f + o, -36f), p(1f + o, 0f), p(-47f + o, 36f)), color, 8f * k)
        }
        Glyph.Shuffle -> {
            val stroke = Stroke(9f * k, cap = StrokeCap.Round)
            drawPath(Path().apply { moveTo(p(-50f, -30f).x, p(-50f, -30f).y); cubicTo(p(-10f, -30f).x, p(-10f, -30f).y, p(10f, 30f).x, p(10f, 30f).y, p(42f, 30f).x, p(42f, 30f).y) }, color, style = stroke)
            drawPath(Path().apply { moveTo(p(-50f, 30f).x, p(-50f, 30f).y); cubicTo(p(-10f, 30f).x, p(-10f, 30f).y, p(10f, -30f).x, p(10f, -30f).y, p(42f, -30f).x, p(42f, -30f).y) }, color, style = stroke)
            drawPath(poly(p(38f, -48f), p(60f, -30f), p(38f, -12f)), color)
            drawPath(poly(p(38f, 12f), p(60f, 30f), p(38f, 48f)), color)
        }
        Glyph.Repeat, Glyph.RepeatOne -> {
            // A circular arrow with its gap at the top, the arrowhead at the arc's end pointing into the gap.
            val r = 40f
            drawArc(color, -60f, 300f, false, p(-r, -r), androidx.compose.ui.geometry.Size(2 * r * k, 2 * r * k), style = Stroke(9f * k, cap = StrokeCap.Round))
            val a = Math.toRadians(240.0)
            val ex = (r * kotlin.math.cos(a)).toFloat(); val ey = (r * kotlin.math.sin(a)).toFloat()
            val tx = (-kotlin.math.sin(a)).toFloat(); val ty = kotlin.math.cos(a).toFloat()
            val nx = kotlin.math.cos(a).toFloat(); val ny = kotlin.math.sin(a).toFloat()
            drawPath(poly(p(ex + tx * 20f, ey + ty * 20f), p(ex + nx * 16f, ey + ny * 16f), p(ex - nx * 16f, ey - ny * 16f)), color)
            if (glyph == Glyph.RepeatOne) drawCircle(color, 11f * k, p(0f, 0f))
        }
        Glyph.Note -> {
            drawCircle(color, 24f * k, p(-25f, 40f))
            bar(-3f, -60f, 9f, 100f, 2f)
            bar(-3f, -60f, 50f, 18f, 6f)
        }
    }
}
