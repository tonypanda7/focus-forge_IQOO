package com.focusproof.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.focusproof.app.session.LinkStatus
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors
import com.focusproof.app.ui.Spacing
import com.focusproof.app.ui.Type
import com.focusproof.app.ui.components.StatusPill
import com.focusproof.app.ui.components.StatusTone

/**
 * F2/F12: a quick 5-second calibration (was 30 s). The camera already streams;
 * the user briefly pretends to read / looks at their work while the laptop
 * learns the baseline. One calm moment, no form.
 */
@Composable
fun CalibrationScreen(state: UiState, viewModel: SessionViewModel) {
    val total = SessionViewModel.CALIBRATION_SECONDS
    val left = state.calibrationSecondsLeft.coerceIn(0, total)
    val progress by animateFloatAsState(
        targetValue = (total - left).toFloat() / total.toFloat(),
        animationSpec = tween(900),
        label = "calibrationProgress",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(AppColors.Background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl, vertical = Spacing.xxl),
        ) {
            Spacer(Modifier.height(Spacing.xxl))
            Text("CALIBRATING", style = Type.Label, color = AppColors.Accent)

            Spacer(Modifier.height(Spacing.md))
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(220.dp)) {
                val track = AppColors.SurfaceHigh
                val accent = OrbColors.Focused
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 10.dp.toPx()
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    val topLeft = Offset(inset, inset)
                    // Soft glow behind the ring.
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.width / 2f,
                        ),
                        radius = size.width / 2f,
                        center = Offset(size.width / 2f, size.height / 2f),
                    )
                    drawArc(
                        color = track,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
                Text(
                    "$left",
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Light,
                    color = Color.White,
                )
            }

            Spacer(Modifier.height(Spacing.md))
            Text(
                "Look at your work",
                style = MaterialTheme.typography.headlineLarge,
                color = AppColors.OnBackground,
                textAlign = TextAlign.Center,
            )
            Text(
                "Pretend you're reading — settle into the ${state.mode.title.lowercase()} " +
                    "you'll be studying for the next few seconds. The laptop is learning " +
                    "what focused looks like for you.",
                style = Type.Body,
                color = AppColors.Muted,
                textAlign = TextAlign.Center,
            )
            Text(
                "Hold still, calibrating…",
                style = Type.Subtle,
                color = AppColors.Accent.copy(alpha = 0.9f),
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(Spacing.lg))
            StatusPill(
                text = if (state.link == LinkStatus.CONNECTED) "Streaming to laptop" else "Laptop offline · starting anyway",
                tone = if (state.link == LinkStatus.CONNECTED) StatusTone.Positive else StatusTone.Warning,
            )

            Spacer(Modifier.height(Spacing.lg))
            TextButton(onClick = { viewModel.startSession() }) {
                Text("Skip · start now", color = AppColors.Muted, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}
