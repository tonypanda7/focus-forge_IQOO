package com.focusproof.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.focusproof.app.data.Defaults
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors
import com.focusproof.app.ws.WorkMode

/** Timer presets: 90 min default, 5 min for testing, 1 min demo. */
private data class Preset(val label: String, val seconds: Int)

private val presets = listOf(
    Preset("1 h 30 m", 90 * 60),
    Preset("5 min", 5 * 60),
    Preset("1 min demo", 60),
)

/**
 * F12 (setup half): timer, two goals and the work mode that tells the laptop
 * what "looking at your work" means. Sent as the `config` message on start.
 */
@Composable
fun ConfigScreen(state: UiState, viewModel: SessionViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { viewModel.backToSetup() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Set up your session", style = MaterialTheme.typography.headlineSmall, color = Color.White)
        }

        ConfigCard("Timer") {
            Column {
                presets.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = state.durationSeconds == preset.seconds,
                                role = Role.RadioButton,
                                onClick = { viewModel.setDuration(preset.seconds) },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = state.durationSeconds == preset.seconds,
                            onClick = null,
                        )
                        Text(preset.label, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                    }
                }
            }
        }

        ConfigCard("Goals") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.goalInputs.getOrElse(0) { "" },
                    onValueChange = { viewModel.setGoal(0, it) },
                    label = { Text("Goal 1") },
                    placeholder = { Text("Read chapter 4") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.goalInputs.getOrElse(1) { "" },
                    onValueChange = { viewModel.setGoal(1, it) },
                    label = { Text("Goal 2") },
                    placeholder = { Text("Draft outline") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        ConfigCard("Work mode") {
            Column {
                WorkMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = state.mode == mode,
                                role = Role.RadioButton,
                                onClick = { viewModel.setMode(mode) },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = state.mode == mode, onClick = null)
                        Column {
                            Text(mode.title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                            Text(mode.hint, style = MaterialTheme.typography.bodySmall, color = AppColors.Muted)
                        }
                    }
                }
            }
        }

        ConfigCard("Block during the session (F4)") {
            Column {
                Defaults.knownBlockedApps.forEach { (pkg, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = state.blockedApps.contains(pkg),
                                role = Role.Switch,
                                onValueChange = { viewModel.toggleBlockedApp(pkg) },
                            )
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                            Text(pkg, style = MaterialTheme.typography.bodySmall, color = AppColors.Muted)
                        }
                        Switch(
                            checked = state.blockedApps.contains(pkg),
                            onCheckedChange = null,
                        )
                    }
                }
                Text(
                    "Needs the FocusProof accessibility service (see Setup).",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.Muted,
                )
            }
        }

        ConfigCard("Quiet mode") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Do Not Disturb", style = MaterialTheme.typography.bodyLarge, color = Color.White)
                    Text(
                        if (state.dndGranted) "Silences notifications; restored at the end." else
                            "Grant DND access on the Setup screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.Muted,
                    )
                }
                Switch(checked = state.dndEnabled, onCheckedChange = { viewModel.setDndEnabled(it) })
            }
        }

        state.error?.let {
            Text(it, color = OrbColors.Distracted, style = MaterialTheme.typography.bodyMedium)
        }

        Button(
            onClick = { viewModel.beginCalibration() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(top = 4.dp),
            shape = RoundedCornerShape(28.dp),
        ) {
            Text("Start 30 s calibration", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ConfigCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            content()
            Spacer(Modifier.width(2.dp))
        }
    }
}
