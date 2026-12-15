package com.focusproof.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.focusproof.app.ws.FocusState
import com.focusproof.app.ws.ServerState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The FocusProof orb (F3): a soft sphere whose colour follows the laptop state,
 * with a breathing halo (faster when distracted) and the face's eye points
 * drawn on top as tiny dots, so the user sees the analysis respond.
 */
@Composable
fun Orb(
    state: FocusState,
    server: ServerState,
    modifier: Modifier = Modifier,
) {
    val target = when (state) {
        FocusState.FOCUSED -> Color(0xFF1B3FD6)
        FocusState.DRIFTING -> Color(0xFFF5A524)
        FocusState.DISTRACTED -> Color(0xFFE5484D)
        FocusState.BREAK -> Color(0xFF7C6CFF)
    }
    val color by animateColorAsState(targetValue = target, animationSpec = tween(700), label = "orbColor")

    val transition = rememberInfiniteTransition(label = "orbBreath")
    // Gentle breathing only: slow and calm in every state (0.3 redesign).
    val period = when (state) {
        FocusState.FOCUSED -> 5000
        FocusState.DRIFTING -> 3800
        FocusState.DISTRACTED -> 2800
        FocusState.BREAK -> 4200
    }
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = InfiniteRepeatableSpec(
            animation = tween(period, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )
    val core = color

    Box(modifier = modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .semantics { contentDescription = "Focus orb, ${state.name.lowercase()}" },
        ) {
            val w = size.width
            val h = size.height
            val center = Offset(w / 2f, h / 2f)
            val r = minOf(w, h) * 0.33f
            val alphaPulse = 0.35f + 0.15f * breath

            // Outer halo: soft radial gradient, grows with the breath.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(core.copy(alpha = alphaPulse), Color.Transparent),
                    center = center,
                    radius = r * (1.9f + 0.25f * breath),
                ),
                radius = r * (1.9f + 0.25f * breath),
                center = center,
            )
            // Ring.
            drawCircle(
                color = core.copy(alpha = 0.55f),
                radius = r * (1.12f + 0.06f * breath),
                center = center,
                style = Stroke(width = r * 0.03f),
            )
            // Sphere: gradient from light top-left to deep bottom-right.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.55f), core, core.copy(alpha = 0.85f)),
                    center = Offset(center.x - r * 0.3f, center.y - r * 0.35f),
                    radius = r * 1.5f,
                ),
                radius = r,
                center = center,
            )

            // Eye points from the laptop are normalised (0..1) over the frame,
            // which is mirrored for display: flip X to match the selfie view.
            if (server.eyePoints.isNotEmpty()) {
                for (p in server.eyePoints) {
                    val x = (1f - p[0]) * w
                    val y = p[1] * h
                    drawCircle(Color.White.copy(alpha = 0.85f), radius = r * 0.055f, center = Offset(x, y))
                }
            } else {
                // Focus percentage as a ring segment when no eye points arrive.
                // NOTE: focus_percent is 0..100 (the orb itself lives inside the
                // ring), so it is clamped before use.
                val pct = server.focusPercent.coerceIn(0.0, 100.0).toFloat()
                val sweep = 360f * pct / 100f
                drawArc(
                    color = Color.White.copy(alpha = 0.8f),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(center.x - r * 1.35f, center.y - r * 1.35f),
                    size = Size(r * 2.7f, r * 2.7f),
                    style = Stroke(width = r * 0.04f, cap = StrokeCap.Round),
                )
            }
            // Sparkles around the orb when the user is in flow.
            if (state == FocusState.FOCUSED) {
                val n = 12
                for (i in 0 until n) {
                    val a = (i.toDouble() / n) * 2 * PI
                    val rr = r * (1.5f + 0.08f * sin(a * 3 + breath * PI).toFloat())
                    drawCircle(
                        color = Color.White.copy(alpha = 0.25f),
                        radius = 2.dp.toPx(),
                        center = Offset(center.x + (cos(a) * rr).toFloat(), center.y + (sin(a) * rr).toFloat()),
                    )
                }
            }
        }
    }
}

/** Formats seconds as m:ss (H:mm:ss past an hour). */
fun formatDuration(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
