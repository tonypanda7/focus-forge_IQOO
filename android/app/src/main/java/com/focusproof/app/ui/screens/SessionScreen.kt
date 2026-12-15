package com.focusproof.app.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.focusproof.app.session.LinkStatus
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors
import com.focusproof.app.ui.components.DemoChip
import com.focusproof.app.ui.components.DemoChipRow
import com.focusproof.app.ui.components.GoalList
import com.focusproof.app.ui.components.HoldToCancel
import com.focusproof.app.ui.components.Orb
import com.focusproof.app.ui.components.formatDuration
import com.focusproof.app.ws.FocusState

/**
 * F3/F9 live session: orb, countdown, goals, self-view, thought parking,
 * break, starred-call demo, music prompt, hold-to-cancel (10 s) and End.
 */
@Composable
fun SessionScreen(
    state: UiState,
    viewModel: SessionViewModel,
    selfView: @Composable (Modifier) -> Unit,
) {
    var showThoughtDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    val server = state.serverState
    val stateColor = OrbColors.forState(server.state)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // ------------------------------------------------------------ top bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        when (state.link) {
                            LinkStatus.CONNECTED -> OrbColors.Focused
                            LinkStatus.CONNECTING, LinkStatus.RECONNECTING -> OrbColors.Drifting
                        },
                    ),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                when (state.link) {
                    LinkStatus.CONNECTED -> "Live"
                    LinkStatus.CONNECTING -> "Connecting"
                    LinkStatus.RECONNECTING -> "Reconnecting…"
                },
                color = AppColors.Muted,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.weight(1f))
            AssistChip(
                onClick = { viewModel.toggleSelfView() },
                label = { Text(if (state.showSelfView) "Hide self-view" else "Self-view") },
                leadingIcon = {
                    Icon(
                        if (state.showSelfView) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
            IconButton(onClick = { showMenu = !showMenu }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Demo actions")
            }
        }

        if (showMenu) {
            DemoChipRow {
                DemoChip(
                    label = if (state.paused?.kind == "break") "End break" else "Break",
                    active = state.paused?.kind == "break",
                    onClick = { viewModel.toggleBreak() },
                )
                DemoChip(
                    label = "Simulate starred call",
                    active = state.callActive,
                    onClick = { viewModel.simulateStarredCall() },
                )
                DemoChip(
                    label = if (state.nudgeEnabled) "Sound nudge: on" else "Sound nudge: off",
                    active = state.nudgeEnabled,
                    onClick = { viewModel.setNudgeEnabled(!state.nudgeEnabled) },
                )
            }
        }

        // ------------------------------------------------------- orb + timer
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    formatDuration(state.localSecondsLeft),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Light,
                    color = Color.White,
                )
                Text("left", style = MaterialTheme.typography.bodySmall, color = AppColors.Muted)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "${state.focusPercent.toInt()}%",
                    style = MaterialTheme.typography.headlineMedium,
                    color = stateColor,
                )
                Text("focus", style = MaterialTheme.typography.bodySmall, color = AppColors.Muted)
            }
        }

        Box(contentAlignment = Alignment.Center) {
            Orb(
                state = server.state,
                server = server,
                modifier = Modifier.size(240.dp),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    labelFor(server.state, state),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
                if (server.reason.isNotBlank()) {
                    Text(
                        server.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                }
            }
        }

        val subtitle = when {
            state.paused != null -> state.paused.label
            state.pickedUpFlash -> "Phone picked up (sent to the laptop)"
            state.link == LinkStatus.RECONNECTING -> "Reconnecting to the laptop…"
            server.state == FocusState.FOCUSED -> "You are in the zone."
            else -> "Come back to your work."
        }
        Text(
            subtitle,
            color = if (state.paused != null) OrbColors.Break else AppColors.Muted,
            style = MaterialTheme.typography.bodyMedium,
        )

        // Judge "why" (0.2): one line, truncated, only when the laptop sends it.
        if (state.judgeLine.isNotEmpty()) {
            Text(
                state.judgeLine,
                color = AppColors.Muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }

        // --------------------------------------------------------- self-view
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (state.showSelfView) 190.dp else 0.dp),
        ) {
            if (state.showSelfView) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .border(
                            width = if (server.state == FocusState.DISTRACTED) 4.dp else 1.dp,
                            color = if (server.state == FocusState.DISTRACTED) OrbColors.Distracted else Color(0x22FFFFFF),
                            shape = RoundedCornerShape(18.dp),
                        ),
                ) {
                    // CameraX's front preview is mirrored automatically.
                    selfView(Modifier.fillMaxSize())
                }
            }
        }

        // -------------------------------------------------------------- goals
        GoalList(goals = state.goals, onGoalDone = { viewModel.markGoal(it) })

        // ------------------------------------------------------------ actions
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { showThoughtDialog = true },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.Lightbulb, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Park thought")
            }
            OutlinedButton(
                onClick = { viewModel.toggleBreak() },
                modifier = Modifier.weight(1f),
            ) {
                Text(if (state.paused?.kind == "break") "End break" else "Break")
            }
        }

        // Always-available calming music (0.2). Same player as the automatic
        // "Yes" in the music prompt; the label shows the live state.
        FilledTonalButton(
            onClick = { viewModel.toggleCalmingMusic() },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = if (state.musicPlaying) OrbColors.Break else AppColors.SurfaceHigh,
                contentColor = Color.White,
            ),
        ) {
            if (state.musicPlaying) {
                AudioPlayingIcon(tint = Color.White)
            } else {
                Icon(Icons.Filled.MusicNote, contentDescription = null, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(if (state.musicPlaying) "Stop music" else "Calming music")
        }

        if (state.thoughts.isNotEmpty()) {
            Text(
                "${state.thoughts.size} thought${if (state.thoughts.size == 1) "" else "s"} parked — " +
                    "see them in the report.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.Muted,
            )
        }

        Spacer(Modifier.height(4.dp))
        OutlinedButton(
            onClick = { viewModel.endSession() },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) { Text("End session") }

        HoldToCancel(
            enabled = true,
            onConfirmed = { viewModel.cancelSession() },
        )
        Spacer(Modifier.height(16.dp))
    }

    if (showThoughtDialog) {
        ThoughtDialog(
            onDismiss = { showThoughtDialog = false },
            onPark = {
                viewModel.parkThought(it)
                showThoughtDialog = false
            },
        )
    }

    if (state.musicPromptVisible) {
        AlertDialog(
            onDismissRequest = { viewModel.answerMusic(false) },
            title = { Text("Repeated distraction") },
            text = { Text("You keep drifting. Play calming music to settle in?") },
            confirmButton = {
                TextButton(onClick = { viewModel.answerMusic(true) }) { Text("Yes, play music") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.answerMusic(false) }) { Text("Not now") }
            },
        )
    }
}

@Composable
private fun labelFor(state: FocusState, ui: UiState): String {
    if (ui.paused != null) return when (ui.paused.kind) {
        "call" -> "Paused · call"
        else -> "On a break"
    }
    return when (state) {
        FocusState.FOCUSED -> "Focused"
        FocusState.DRIFTING -> "Drifting"
        FocusState.DISTRACTED -> "Distracted"
        FocusState.BREAK -> "Break"
    }
}

@Composable
private fun AudioPlayingIcon(tint: Color) {
    // Three little bars that bounce while music plays: an animated "playing"
    // indicator that needs no extra icon dependency.
    val transition = rememberInfiniteTransition(label = "playing")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "phase",
    )
    Canvas(modifier = Modifier.size(20.dp)) {
        val barW = size.width / 5f
        val heights = floatArrayOf(0.45f, 0.95f, 0.65f)
        heights.forEachIndexed { i, base ->
            val h = size.height * (base * (0.6f + 0.4f * if (i % 2 == 0) phase else 1f - phase))
            val x = barW * (i * 2 + 1)
            drawLine(
                color = tint,
                start = Offset(x, (size.height + h) / 2f),
                end = Offset(x, (size.height - h) / 2f),
                strokeWidth = barW,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun ThoughtDialog(onDismiss: () -> Unit, onPark: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Park this thought") },
        text = {
            Column {
                Text(
                    "Get it out of your head now, handle it after the session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.Muted,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("I should…") },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onPark(text) }, enabled = text.isNotBlank()) { Text("Park it") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
