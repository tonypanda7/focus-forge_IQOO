package com.focusproof.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.focusproof.app.data.Defaults
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors
import com.focusproof.app.ui.Radius
import com.focusproof.app.ui.Spacing
import com.focusproof.app.ui.Type
import com.focusproof.app.ui.components.ChoiceCard
import com.focusproof.app.ui.components.PrimaryButton
import com.focusproof.app.ui.components.SectionCard
import com.focusproof.app.ui.components.SegmentedChoice
import com.focusproof.app.ui.components.StatusPill
import com.focusproof.app.ui.components.StatusTone
import com.focusproof.app.ui.components.ToggleChip
import com.focusproof.app.ws.WorkMode

/** Timer presets: 90 min default, 5 min for testing, 1 min demo. */
private data class Preset(val label: String, val seconds: Int)

private val presets = listOf(
    Preset("1.5 h", 90 * 60),
    Preset("5 min", 5 * 60),
    Preset("1 min", 60),
)

private fun iconFor(mode: WorkMode): ImageVector = when (mode) {
    WorkMode.SCREEN -> Icons.Filled.Laptop
    WorkMode.BOOK -> Icons.Filled.AutoStories
    WorkMode.WRITING -> Icons.Filled.Edit
}

/**
 * F12 (setup half): what you're about to do. Timer as segmented chips, work
 * mode as three selectable cards, two goals, and one big primary
 * "Start calibration →" button pinned at the bottom. Secondary settings
 * (blocked apps, quiet mode) live in an expandable section below.
 */
@Composable
fun ConfigScreen(state: UiState, viewModel: SessionViewModel) {
    var showExtras by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            // ---------------------------------------------------------- header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = Spacing.sm),
            ) {
                IconButton(onClick = { viewModel.backToSetup() }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = AppColors.OnBackground,
                    )
                }
                Spacer(Modifier.width(Spacing.sm))
                Text("Plan your session", style = MaterialTheme.typography.headlineLarge)
            }

            // ----------------------------------------------------------- timer
            SectionCard(title = "Timer") {
                SegmentedChoice(
                    options = presets.map { it.label to it.seconds },
                    selected = state.durationSeconds,
                    onSelect = { viewModel.setDuration(it) },
                )
                Text(
                    "Focus happens in blocks. Start small if this is your first go.",
                    style = Type.Subtle,
                )
            }

            // ------------------------------------------------------- work mode
            SectionCard(title = "What are you doing?") {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    WorkMode.entries.forEach { mode ->
                        ChoiceCard(
                            title = mode.title,
                            description = mode.hint,
                            icon = iconFor(mode),
                            selected = state.mode == mode,
                            onClick = { viewModel.setMode(mode) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // ----------------------------------------------------------- goals
            SectionCard(title = "Two goals for this block") {
                OutlinedTextField(
                    value = state.goalInputs.getOrElse(0) { "" },
                    onValueChange = { viewModel.setGoal(0, it) },
                    label = { Text("Goal 1") },
                    placeholder = { Text("Read chapter 4") },
                    singleLine = true,
                    shape = RoundedCornerShape(Radius.sm),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.goalInputs.getOrElse(1) { "" },
                    onValueChange = { viewModel.setGoal(1, it) },
                    label = { Text("Goal 2 (optional)") },
                    placeholder = { Text("Draft outline") },
                    singleLine = true,
                    shape = RoundedCornerShape(Radius.sm),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // ---------------------------------------------- secondary settings
            SectionCard(
                title = "Session extras",
                trailing = {
                    TextButton(onClick = { showExtras = !showExtras }) {
                        Text(if (showExtras) "Hide" else "Show", color = AppColors.Accent)
                    }
                },
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ToggleChip(
                        label = "Do Not Disturb",
                        checked = state.dndEnabled,
                        accent = OrbColors.Break,
                        onCheckedChange = { viewModel.setDndEnabled(it) },
                    )
                    Text(
                        if (state.dndGranted) "Silenced during the block" else "Grant DND on Setup",
                        style = Type.Caption,
                        color = AppColors.Muted,
                    )
                }
                AnimatedVisibility(
                    visible = showExtras,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text("BLOCK DURING THE SESSION", style = Type.Label)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.sm))
                                .border(1.dp, AppColors.Border, RoundedCornerShape(Radius.sm)),
                        ) {
                            Column {
                                Defaults.knownBlockedApps.forEachIndexed { index, (pkg, label) ->
                                    if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.Border))
                                    BlockedAppRow(
                                        label = label,
                                        checked = state.blockedApps.contains(pkg),
                                        onToggle = { viewModel.toggleBlockedApp(pkg) },
                                        modifier = Modifier.padding(horizontal = Spacing.md),
                                    )
                                }
                            }
                        }
                        Text(
                            "Needs the FocusProof accessibility service (see Setup).",
                            style = Type.Caption,
                            color = AppColors.Muted,
                        )
                    }
                }
            }

            state.error?.let {
                StatusPill(text = it, tone = StatusTone.Negative)
            }
            Spacer(Modifier.height(Spacing.xl))
        }

        // --------------------------------------------- pinned primary action
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.Background)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
                .navigationBarsPadding(),
        ) {
            PrimaryButton(
                text = "Start calibration  →",
                onClick = { viewModel.beginCalibration() },
            )
            Text(
                "Just 5 seconds to learn your focus baseline.",
                style = Type.Caption,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.sm),
            )
        }
    }
}

@Composable
private fun BlockedAppRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = { onToggle() })
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = AppColors.OnBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}

