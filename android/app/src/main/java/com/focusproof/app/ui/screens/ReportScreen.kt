package com.focusproof.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors
import com.focusproof.app.ui.components.formatDuration
import com.focusproof.app.ws.FocusState

/**
 * F8 report: focus %, time, goals, thoughts parked during the session and the
 * laptop's state breakdown when it sent the `report` message on `end`.
 */
@Composable
fun ReportScreen(state: UiState, viewModel: SessionViewModel) {
    val goalsDone = state.goals.count { it.done }
    val breakdown = state.serverReport?.breakdown.orEmpty()
    val duration = state.serverReport?.durationS?.toInt() ?: state.localElapsed
    val focus = state.focusPercent

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            if (state.endedCancelled) "Session cancelled" else "Session complete",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
        )
        Text(
            if (state.endedCancelled) {
                "You ended the session early. Here is where you got to."
            } else {
                "Nice work. Here is how focused you stayed."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.Muted,
        )

        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "${focus.toInt()}%",
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Bold,
                    color = OrbColors.Focused,
                )
                Text("focus", color = AppColors.Muted)
                LinearProgressIndicator(
                    progress = { (focus / 100.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = OrbColors.Focused,
                    trackColor = AppColors.SurfaceHigh,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Stat("Time", formatDuration(duration))
                    Stat("Goals", "$goalsDone/${state.goals.size}")
                    Stat("Thoughts", "${state.thoughts.size}")
                }
            }
        }

        if (breakdown.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Where the time went", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    FocusState.entries.forEach { s ->
                        val pct = breakdown[s.wire] ?: 0.0
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(OrbColors.forState(s)),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                s.wire.replaceFirstChar { it.uppercase() },
                                modifier = Modifier.weight(1f),
                                color = Color.White,
                            )
                            Text("${pct.toInt()}%", color = AppColors.Muted)
                        }
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Goals", style = MaterialTheme.typography.titleMedium, color = Color.White)
                if (state.goals.isEmpty()) {
                    Text("No goals set.", color = AppColors.Muted)
                }
                state.goals.forEach { goal ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (goal.done) "✓" else "○",
                            color = if (goal.done) OrbColors.Focused else AppColors.Muted,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            goal.text,
                            color = if (goal.done) Color.White else AppColors.Muted,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Parked thoughts", style = MaterialTheme.typography.titleMedium, color = Color.White)
                if (state.thoughts.isEmpty()) {
                    Text("None — your head stayed on task.", color = AppColors.Muted)
                }
                state.thoughts.forEach { thought ->
                    Text(
                        "${formatDuration(thought.atSeconds)}  ${thought.text}",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        if (state.serverReport == null) {
            Text(
                "The laptop did not send a report (offline or early cancel). Numbers above are from the last live state.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.Muted,
            )
        }

        OutlinedButton(
            onClick = { viewModel.restartFlow() },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) { Text("Start another session") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(label, style = MaterialTheme.typography.bodySmall, color = AppColors.Muted)
    }
}
