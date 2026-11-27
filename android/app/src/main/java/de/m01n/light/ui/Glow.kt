package de.m01n.light.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** Colour of the light for a warm/cool mix (0..100 each). */
fun lightColor(warm: Int, cool: Int): Color {
    val total = warm + cool
    if (total == 0) return LampColors.Warm
    return lerp(LampColors.Warm, LampColors.Cool, cool.toFloat() / total)
}

/** Flash / dark time in ms for strobe time indices, for [LampGlow]'s blink. */
fun strobeBlink(onIdx: Int, offIdx: Int): Pair<Long, Long> =
    (de.m01n.light.protocol.Protocol.STROBE_TIMES.getOrElse(onIdx) { 0.5 } * 1000).toLong() to
        (de.m01n.light.protocol.Protocol.STROBE_TIMES.getOrElse(offIdx) { 0.5 } * 1000).toLong()

/** 0..1 visual intensity for a warm/cool setting. */
fun lightLevel(warm: Int, cool: Int): Float = ((warm + cool) / 120f).coerceIn(0f, 1f)

/**
 * The lamp as a glowing disc. Its colour follows the warm/cool mix, its halo the brightness.
 * [appear] plays a one-off "sunrise" (rings rippling out) when a lamp is first found.
 */
@Composable
fun LampGlow(
    on: Boolean,
    warm: Int,
    cool: Int,
    size: Dp,
    modifier: Modifier = Modifier,
    appear: Boolean = false,
    pulsing: Boolean = false,
    inRange: Boolean = false,
    blink: Pair<Long, Long>? = null,
    boost: Boolean = false,
) {
    val color by animateColorAsState(lightColor(warm, cool), tween(400), label = "c")
    val smooth by animateFloatAsState(if (on) 0.25f + 0.75f * lightLevel(warm, cool) else 0f, tween(500), label = "l")
    // While strobing, flash at the lamp's rhythm (very short flashes are stretched so they stay visible).
    var lit by remember { mutableStateOf(true) }
    LaunchedEffect(blink) {
        lit = true
        val (onMs, offMs) = blink ?: return@LaunchedEffect
        while (true) {
            lit = true; delay(onMs.coerceAtLeast(60))
            lit = false; delay(offMs.coerceAtLeast(60))
        }
    }
    val level = if (blink != null) (if (lit) 0.25f + 0.75f * lightLevel(warm, cool) else 0f) else smooth
    val off = MaterialTheme.colorScheme.outlineVariant
    val core = MaterialTheme.colorScheme.surfaceContainerHighest

    val ripple = remember { Animatable(if (appear) 0f else 1f) }
    LaunchedEffect(appear) { if (appear) ripple.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }

    val inf = rememberInfiniteTransition(label = "pulse")
    val breathe by inf.animateFloat(
        0.92f, 1.08f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b",
    )

    Canvas(modifier.size(size)) {
        val c = center
        val r = this.size.minDimension / 2f
        val disc = r * 0.42f
        // super brightness: a wider, stronger halo that breathes
        val haloScale = (if (pulsing || boost) breathe else 1f) * (if (boost) 1.0f else 0.85f)
        val haloAlpha = if (boost) 1.25f else 1f
        // halo
        if (level > 0f) {
            drawCircle(
                Brush.radialGradient(
                    0f to color.copy(alpha = (0.75f * level * haloAlpha).coerceAtMost(1f)),
                    0.45f to color.copy(alpha = (0.32f * level * haloAlpha).coerceAtMost(1f)),
                    1f to Color.Transparent,
                    center = c, radius = r * haloScale,
                ),
                radius = r * haloScale, center = c,
            )
        }
        // sunrise rings on first appearance
        if (ripple.value < 1f) {
            for (i in 0 until 3) {
                val t = (ripple.value * 1.6f - i * 0.25f).coerceIn(0f, 1f)
                if (t <= 0f || t >= 1f) continue
                drawCircle(
                    LampColors.Amber.copy(alpha = (1f - t) * 0.8f),
                    radius = disc + (r - disc) * t, center = c, style = Stroke(width = 2.dp.toPx() * (1f - t) + 1f),
                )
            }
        }
        // disc
        if (level > 0f) {
            drawCircle(
                Brush.radialGradient(
                    0f to Color.White.copy(alpha = 0.95f),
                    0.55f to lerp(color, Color.White, 0.35f),
                    1f to color,
                    center = c - Offset(disc * 0.2f, disc * 0.25f), radius = disc * 1.3f,
                ),
                radius = disc, center = c,
            )
        } else {
            drawCircle(core, radius = disc, center = c)
            drawCircle(
                if (inRange) LampColors.Amber.copy(alpha = 0.7f) else off,
                radius = disc, center = c, style = Stroke((if (inRange) 2.5 else 1.5).dp.toPx()),
            )
        }
    }
}

/** Animated sun used while searching: rotating rays and a breathing core. */
@Composable
fun ScanSun(active: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "sun")
    val angle by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "a")
    val wave by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "w")
    val strength by animateFloatAsState(if (active) 1f else 0.35f, tween(600), label = "s")
    val amber = LampColors.Amber
    val honey = LampColors.Honey
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val c = center
            val r = this.size.minDimension / 2f
            val core = r * 0.30f
            if (active) {
                for (i in 0 until 2) {
                    val t = (wave + i * 0.5f) % 1f
                    drawCircle(amber.copy(alpha = (1f - t) * 0.45f), radius = core + (r - core) * t, center = c,
                        style = Stroke(2.dp.toPx()))
                }
            }
            rotate(if (active) angle else 0f, c) {
                val rays = 12
                for (i in 0 until rays) {
                    val a = Math.toRadians(i * 360.0 / rays)
                    val inner = core * 1.35f
                    val outer = core * (if (i % 2 == 0) 2.2f else 1.85f)
                    drawLine(
                        honey.copy(alpha = 0.85f * strength),
                        Offset(c.x + inner * cos(a).toFloat(), c.y + inner * sin(a).toFloat()),
                        Offset(c.x + outer * cos(a).toFloat(), c.y + outer * sin(a).toFloat()),
                        strokeWidth = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                }
            }
            drawCircle(
                Brush.radialGradient(listOf(Color.White, honey, amber), center = c, radius = core * 1.1f),
                radius = core, center = c, alpha = 0.4f + 0.6f * strength,
            )
        }
    }
}
