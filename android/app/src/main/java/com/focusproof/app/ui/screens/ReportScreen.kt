package com.focusproof.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors
import com.focusproof.app.ui.Radius
import com.focusproof.app.ui.Spacing
import com.focusproof.app.ui.Type
import com.focusproof.app.ui.components.Hairline
import com.focusproof.app.ui.components.PrimaryButton
import com.focusproof.app.ui.components.SectionCard
import com.focusproof.app.ui.components.StatBlock
import com.focusproof.app.ui.components.StatusPill
import com.focusproof.app.ui.components.StatusTone
import com.focusproof.app.ui.components.formatDuration
import com.focusproof.app.ws.FocusState

/**
 * F8 report: celebratory but calm. Big focus %, segmented breakdown bar with a
 * legend, completed goals, parked thoughts, and the raw state events collapsed
 * behind "Show all events". Primary "Done" returns to setup.
 */
@Composable
fun ReportScreen(state: UiState, viewModel: SessionViewModel) {
    val goalsDone = state.goals.count { it.done }
    val breakdown = state.serverReport?.breakdown.orEmpty()
    val duration = state.serverReport?.durationS?.toInt() ?: state.localElapsed
    val focus = state.focusPercent
    val shownFocus by animateFloatAsState(
        focus.toFloat().coerceIn(0f, 100f),
        tween(900),
        label = "focusNumber",
    )
    var showEvents by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Spacer(Modifier.height(Spacing.lg))
        Text(
            if (state.endedCancelled) "Session ended" else "Session complete",
            style = MaterialTheme.typography.headlineLarge,
        )
        Text(
            if (state.endedCancelled) {
                "You ended early. Here is where you got to — that still counts."
            } else {
                "Nice work. Here is how focused you stayed."
            },
            style = Type.Subtle,
        )

        // ------------------------------------------------------- hero focus
        SectionCard {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(
                    "${shownFocus.toInt()}%",
                    style = Type.HeroNumber,
                    fontWeight = FontWeight.Light,
                    color = if (focus >= 70) AppColors.Success else OrbColors.Drifting,
                )
                Text("FOCUSED", style = Type.Label)
                Spacer(Modifier.height(Spacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    StatBlock("Time", formatDuration(duration))
                    StatBlock("Goals", "$goalsDone/${state.goals.size}")
                    StatBlock("Thoughts", "${state.thoughts.size}")
                }
            }
        }

        // ------------------------------------------------------- breakdown
        SectionCard(title = "Where the time went") {
            if (breakdown.isEmpty()) {
                Text(
                    "The laptop didn't send a breakdown (offline or early cancel).",
                    style = Type.Subtle,
                )
            } else {
                BreakdownBar(breakdown)
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    FocusState.entries.forEach { s ->
                        val pct = breakdown[s.wire] ?: 0.0
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(OrbColors.forState(s)),
                            )
                            Spacer(Modifier.width(Spacing.sm))
                            Text(
                                s.wire.replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Text("${pct.toInt()}%", style = Type.Subtle)
                        }
                    }
                }
            }
        }

        // ------------------------------------------------------------- goals
        SectionCard(title = "Goals", trailing = {
            if (state.goals.isNotEmpty()) {
                StatusPill(
                    text = "$goalsDone of ${state.goals.size} done",
                    tone = if (goalsDone == state.goals.size) StatusTone.Positive else StatusTone.Accent,
                )
            }
        }) {
            if (state.goals.isEmpty()) {
                Text("No goals set this time.", style = Type.Subtle)
            }
            state.goals.forEach { goal ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = if (goal.done) AppColors.Success else AppColors.Border,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(Spacing.md))
                    Text(
                        goal.text,
                        color = if (goal.done) AppColors.OnBackground else AppColors.Muted,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // ----------------------------------------------------- parked thoughts
        SectionCard(title = "Parked thoughts") {
            if (state.thoughts.isEmpty()) {
                Text("None — your head stayed on task.", style = Type.Subtle)
            }
            state.thoughts.forEachIndexed { index, thought ->
                if (index > 0) Hairline()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        formatDuration(thought.atSeconds),
                        style = Type.Label.copy(fontSize = 11.sp),
                        modifier = Modifier.width(48.dp),
                    )
                    Text(
                        thought.text,
                        color = AppColors.OnBackground,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        // -------------------------------------------------------------- events
        SectionCard(title = "Session events", trailing = {
            TextButton(onClick = { showEvents = !showEvents }) {
                Text(if (showEvents) "Hide" else "Show all events", color = AppColors.Accent)
            }
        }) {
            if (!showEvents) {
                Text(
                    "Focus state changes, pickups, breaks and goal ticks are logged on your laptop.",
                    style = Type.Subtle,
                )
            } else {
                EventList(state)
            }
        }

        if (state.serverReport == null) {
            StatusPill(
                text = "No laptop report · numbers from last live state",
                tone = StatusTone.Warning,
            )
        }

        Spacer(Modifier.height(Spacing.sm))
        PrimaryButton(text = "Done", onClick = { viewModel.restartFlow() })
        Spacer(Modifier.height(Spacing.xl))
    }
}

@Composable
private fun BreakdownBar(breakdown: Map<String, Double>) {
    val segments = FocusState.entries.map { it to (breakdown[it.wire] ?: 0.0).coerceAtLeast(0.0) }
    val total = segments.sumOf { it.second }
    Box(
        Modifier
            .fillMaxWidth()
            .height(14.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(AppColors.SurfaceHigh),
    ) {
        Row(Modifier.fillMaxSize()) {
            if (total <= 0.0) {
                Box(Modifier.weight(1f).fillMaxSize().background(AppColors.SurfaceHigh))
            } else {
                segments.forEach { (state, value) ->
                    val weight = (value / total).toFloat()
                    if (weight > 0f) {
                        Box(
                            Modifier
                                .weight(weight)
                                .fillMaxSize()
                                .background(OrbColors.forState(state)),
                        )
                    }
                }
            }
        }
    }
}

/** Compact timeline derived from local data (thoughts, goals, pause state). */
@Composable
private fun EventList(state: UiState) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        state.thoughts.forEach { thought ->
            EventRow(formatDuration(thought.atSeconds), "Parked a thought", thought.text)
        }
        state.goals.filter { it.done }.forEach { goal ->
            EventRow("✓", "Completed a goal", goal.text)
        }
        if (state.thoughts.isEmpty() && state.goals.none { it.done }) {
            Text("Nothing else was logged on the phone.", style = Type.Subtle)
        }
    }
}

@Composable
private fun EventRow(time: String, title: String, detail: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(time, style = Type.Label.copy(fontSize = 11.sp), modifier = Modifier.width(48.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = Type.Subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
