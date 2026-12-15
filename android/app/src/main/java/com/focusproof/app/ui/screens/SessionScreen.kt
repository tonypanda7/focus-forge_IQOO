package com.focusproof.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.focusproof.app.session.Goal
import com.focusproof.app.session.LinkStatus
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors
import com.focusproof.app.ui.Radius
import com.focusproof.app.ui.Spacing
import com.focusproof.app.ui.Type
import com.focusproof.app.ui.components.ActionTile
import com.focusproof.app.ui.components.Hairline
import com.focusproof.app.ui.components.HoldToCancel
import com.focusproof.app.ui.components.Orb
import com.focusproof.app.ui.components.PillButton
import com.focusproof.app.ui.components.StatusPill
import com.focusproof.app.ui.components.StatusTone
import com.focusproof.app.ui.components.ToggleChip
import com.focusproof.app.ui.components.formatDuration
import com.focusproof.app.ws.FocusState

/**
 * F3/F9 live session.
 *
 * Layout, top to bottom: session timer + link dot, the breathing orb with the
 * one-line judge text, a thin focus-percent ring under it, goals as a
 * checklist, a visible row of action pills (Park thought / Break / Calming
 * music / Self-view), the visible Sound nudge chip, and a single full-width
 * hold-to-cancel (5 s) bar.
 *
 * Ending the session has exactly ONE control: [HoldToCancel]. There is no
 * second "End" button and no three-dot overflow menu — music and the sound
 * nudge are always-visible first-class controls.
 */
@Composable
fun SessionScreen(
    state: UiState,
    viewModel: SessionViewModel,
    selfView: @Composable (Modifier) -> Unit,
) {
    var showThoughtSheet by remember { mutableStateOf(false) }
    val server = state.serverState
    val stateColor = OrbColors.forState(server.state)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        // ------------------------------------------------------------ top bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    formatDuration(state.localSecondsLeft),
                    style = Type.Timer,
                    maxLines = 1,
                )
                Text("remaining", style = Type.Label)
            }
            LinkDot(state.link)
        }

        // ------------------------------------------------------------ orb
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.sm),
        ) {
            Orb(
                state = server.state,
                server = server,
                modifier = Modifier.size(248.dp),
            )
        }

        // State label + focus ring under the orb.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                labelFor(server.state, state),
                style = MaterialTheme.typography.headlineMedium,
                color = stateColor,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            val subtitle = when {
                state.paused != null -> state.paused.label
                state.pickedUpFlash -> "Phone picked up · shared with your laptop"
                state.link == LinkStatus.RECONNECTING -> "Reconnecting to the laptop…"
                state.judgeLine.isNotEmpty() -> state.judgeLine
                server.state == FocusState.FOCUSED -> "You are in the zone."
                else -> "Come back to your work."
            }
            Text(
                subtitle,
                style = Type.Subtle,
                color = if (state.paused != null) OrbColors.Break else AppColors.Muted,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )

            // Thin focus-percent bar.
            FocusBar(percent = state.focusPercent, color = stateColor)

            if (state.thoughts.isNotEmpty()) {
                Text(
                    "${state.thoughts.size} thought${if (state.thoughts.size == 1) "" else "s"} parked · saved for the report",
                    style = Type.Caption,
                    color = AppColors.Muted,
                )
            }
        }

        // --------------------------------------------------------- self-view
        AnimatedVisibility(
            visible = state.showSelfView,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp)
                    .clip(RoundedCornerShape(Radius.card))
                    .border(
                        width = if (server.state == FocusState.DISTRACTED) 3.dp else 1.dp,
                        color = if (server.state == FocusState.DISTRACTED) {
                            OrbColors.Distracted
                        } else {
                            AppColors.Border
                        },
                        shape = RoundedCornerShape(Radius.card),
                    ),
            ) {
                // CameraX's front preview is mirrored automatically.
                selfView(Modifier.fillMaxSize())
            }
        }

        // -------------------------------------------------------------- goals
        if (state.goals.isNotEmpty()) {
            GoalChecklist(goals = state.goals, onGoalDone = { viewModel.markGoal(it) })
        }

        // ------------------------------------------------------------ actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            ActionTile(
                label = "Park thought",
                icon = Icons.Filled.Lightbulb,
                modifier = Modifier.weight(1f),
                onClick = { showThoughtSheet = true },
            )
            val onBreak = state.paused?.kind == "break"
            ActionTile(
                label = if (onBreak) "End break" else "Break",
                icon = Icons.Filled.Bedtime,
                selected = onBreak,
                accent = OrbColors.Break,
                modifier = Modifier.weight(1f),
                onClick = { viewModel.toggleBreak() },
            )
            ActionTile(
                label = if (state.musicPlaying) "Stop music" else "Calming music",
                selected = state.musicPlaying,
                accent = OrbColors.Break,
                leading = {
                    if (state.musicPlaying) {
                        EqualizerIcon(tint = OrbColors.Break)
                    } else {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = AppColors.OnBackground,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                modifier = Modifier.weight(1f),
                onClick = { viewModel.toggleCalmingMusic() },
            )
            ActionTile(
                label = if (state.showSelfView) "Hide view" else "Self-view",
                icon = if (state.showSelfView) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                selected = state.showSelfView,
                modifier = Modifier.weight(1f),
                onClick = { viewModel.toggleSelfView() },
            )
        }

        // Visible Sound nudge toggle (no overflow menu any more).
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            ToggleChip(
                label = "Sound nudge",
                checked = state.nudgeEnabled,
                icon = Icons.Filled.VolumeUp,
                onCheckedChange = { viewModel.setNudgeEnabled(it) },
            )
        }

        // ------------------------------------------------------- music prompt
        AnimatedVisibility(
            visible = state.musicPromptVisible,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            MusicPromptCard(
                onAccept = { viewModel.answerMusic(true) },
                onDecline = { viewModel.answerMusic(false) },
            )
        }

        // ---------------------------------------------------- hold to cancel
        Spacer(Modifier.height(Spacing.xs))
        HoldToCancel(
            enabled = true,
            onConfirmed = { viewModel.cancelSession() },
        )
        Text(
            "The only way to end early. Your session report is saved.",
            style = Type.Caption,
            modifier = Modifier.padding(bottom = Spacing.lg),
        )
    }

    if (showThoughtSheet) {
        ThoughtDialog(
            onDismiss = { showThoughtSheet = false },
            onPark = {
                viewModel.parkThought(it)
                showThoughtSheet = false
            },
        )
    }
}

// ---------------------------------------------------------------- pieces

@Composable
private fun LinkDot(link: LinkStatus) {
    val color by animateColorAsState(
        when (link) {
            LinkStatus.CONNECTED -> AppColors.Success
            LinkStatus.CONNECTING -> AppColors.Warning
            LinkStatus.RECONNECTING -> AppColors.Warning
        },
        tween(500),
        label = "linkColor",
    )
    val label = when (link) {
        LinkStatus.CONNECTED -> "Live"
        LinkStatus.CONNECTING -> "Connecting"
        LinkStatus.RECONNECTING -> "Reconnecting"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = Spacing.lg),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = Type.Label.copy(fontSize = 11.sp), color = AppColors.Muted)
    }
}

@Composable
private fun FocusBar(percent: Double, color: Color) {
    val fraction by animateFloatAsState(
        (percent / 100.0).toFloat().coerceIn(0f, 1f),
        tween(700),
        label = "focusBar",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = Spacing.xl),
    ) {
        Text(
            "${percent.toInt()}% focused",
            style = Type.Label.copy(fontSize = 11.sp),
            color = AppColors.Muted,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(Radius.pill))
                .background(AppColors.SurfaceHigh),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(color),
            )
        }
    }
}

/** Compact goal checklist card; ticking is one-way (sends `goal_done`). */
@Composable
private fun GoalChecklist(goals: List<Goal>, onGoalDone: (Int) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.card))
            .background(AppColors.Surface)
            .border(1.dp, AppColors.Border, RoundedCornerShape(Radius.card))
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("TODAY'S GOALS", style = Type.Label, modifier = Modifier.padding(bottom = 4.dp))
        goals.forEachIndexed { index, goal ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.sm))
                    .clickable(enabled = !goal.done) { onGoalDone(index) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                GoalTick(done = goal.done)
                Text(
                    goal.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (goal.done) AppColors.Muted else AppColors.OnBackground,
                    textDecoration = if (goal.done) TextDecoration.LineThrough else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun GoalTick(done: Boolean) {
    val color by animateColorAsState(
        if (done) AppColors.Success else AppColors.Border,
        tween(300),
        label = "tick",
    )
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .border(1.5.dp, color, CircleShape)
            .background(if (done) AppColors.SuccessSoft else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        if (done) {
            Text("✓", color = AppColors.Success, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The automatic music offer, shown inline (not a modal dialog). */
@Composable
private fun MusicPromptCard(onAccept: () -> Unit, onDecline: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.card))
            .background(AppColors.Surface)
            .border(1.dp, OrbColors.Break.copy(alpha = 0.45f), RoundedCornerShape(Radius.card))
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text("A little drift…", style = Type.Label.copy(color = OrbColors.Break))
        Text(
            "You keep drifting. Want calming music to settle back in?",
            style = Type.Body,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.padding(top = 4.dp)) {
            PillButton(text = "Yes, play", selected = true, accent = OrbColors.Break, onClick = onAccept)
            PillButton(text = "Not now", onClick = onDecline)
        }
    }
}

/** Three little bars that gently pulse while the music plays. */
@Composable
private fun EqualizerIcon(tint: Color) {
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
private fun ThoughtDialog(onDismiss: () -> Unit, onPark: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(Radius.hero),
        containerColor = AppColors.Surface,
        titleContentColor = AppColors.OnBackground,
        textContentColor = AppColors.Muted,
        title = { Text("Park this thought", style = MaterialTheme.typography.headlineMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(
                    "Get it out of your head now — you can handle it after the session.",
                    style = Type.Subtle,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    shape = RoundedCornerShape(Radius.sm),
                    label = { Text("I should…") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onPark(text) }, enabled = text.isNotBlank()) {
                Text("Park it", color = if (text.isNotBlank()) AppColors.Accent else AppColors.Muted)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = AppColors.Muted) }
        },
    )
}
