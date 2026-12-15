package com.focusproof.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.focusproof.app.session.LinkStatus
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors

/**
 * F2/F12: 30-second calibration. The camera already streams, the user looks at
 * their work, and the countdown gives the laptop time to learn the baseline.
 */
@Composable
fun CalibrationScreen(state: UiState, viewModel: SessionViewModel) {
    val total = SessionViewModel.CALIBRATION_SECONDS
    val left = state.calibrationSecondsLeft.coerceIn(0, total)
    val progress = (total - left).toFloat() / total

    Box(Modifier.fillMaxSize().background(AppColors.Background), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(28.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(180.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(OrbColors.Focused.copy(alpha = 0.9f), OrbColors.Focused.copy(alpha = 0.15f)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$left",
                    style = MaterialTheme.typography.displayLarge,
                    color = Color.White,
                )
            }
            Spacer(Modifier.height(28.dp))
            Text(
                "Look at your work",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Sit how you normally would and look at the ${state.mode.title.lowercase()} " +
                    "area for 30 seconds. The laptop learns what focused looks like for you.",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.Muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = OrbColors.Focused,
                trackColor = AppColors.SurfaceHigh,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                if (state.link == LinkStatus.CONNECTED) {
                    "Streaming to the laptop"
                } else {
                    "Waiting for the laptop… (session will still start)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.Muted,
            )
            Spacer(Modifier.height(20.dp))
            TextButton(onClick = { viewModel.startSession() }) {
                Text("Skip calibration and start now", color = AppColors.Muted)
            }
        }
    }
}
