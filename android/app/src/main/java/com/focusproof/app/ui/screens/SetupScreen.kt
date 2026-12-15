package com.focusproof.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.focusproof.app.session.LinkStatus
import com.focusproof.app.session.PermissionState
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors

/**
 * F1 Setup / Connect.
 *
 * * Pair with the laptop: QR scan (F1) or manual ws:// URL.
 * * Permissions: one button requests CAMERA + ACTIVITY_RECOGNITION
 *   (+ READ_PHONE_STATE and notifications), with an explanation for the OEM
 *   "restricted settings" grey-out.
 * * Deep links for the grants Android never shows as a dialog:
 *   accessibility (app blocking) and DND policy access.
 */
@Composable
fun SetupScreen(
    state: UiState,
    viewModel: SessionViewModel,
    onRequestCameraPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onScanQr: () -> Unit,
) {
    val ctx = LocalContext.current
    val perms = remember { PermissionState(ctx) }
    // Re-read the runtime + system grants every time the screen resumes (e.g.
    // the user comes back from the Accessibility settings page). Reading
    // perms.* below makes Compose recompose when a value changes.
    LifecycleResumeEffect(Unit) {
        perms.refresh()
        onPauseOrDispose { }
    }

    val runtimeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        perms.refresh()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            result[Manifest.permission.POST_NOTIFICATIONS] == true
        ) {
            onRequestNotificationPermission()
        }
    }

    var urlDraft by remember(state.wsUrl) { mutableStateOf(state.wsUrl) }
    var contactDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("FocusProof", style = MaterialTheme.typography.headlineLarge, color = Color.White)
        Text(
            "Stay on task without drifting into scrolling. Your laptop watches your focus; " +
                "this phone streams your front camera and keeps you accountable.",
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.Muted,
        )

        // ------------------------------------------------------------ connect
        SectionCard(title = "1 · Pair with the laptop") {
            val linkColor = when (state.link) {
                LinkStatus.CONNECTED -> OrbColors.Focused
                LinkStatus.CONNECTING -> OrbColors.Drifting
                LinkStatus.RECONNECTING -> OrbColors.Distracted
            }
            val linkText = when (state.link) {
                LinkStatus.CONNECTED -> "● Connected"
                LinkStatus.CONNECTING -> "○ Connecting…"
                LinkStatus.RECONNECTING -> "● Reconnecting…"
            }
            Text(linkText, color = linkColor, style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = urlDraft,
                onValueChange = {
                    urlDraft = it
                    viewModel.setUrlDraft(it)
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Laptop WebSocket URL") },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                placeholder = { Text("ws://192.168.1.2:8000/ws") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.connectWithUrl(urlDraft) },
                    modifier = Modifier.weight(1f),
                ) { Text("Connect") }
                OutlinedButton(onClick = onScanQr, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Scan QR")
                }
            }
            Text(
                "Tip: turn on the laptop hotspot, join it on the phone, then scan the QR code " +
                    "shown at http://localhost:8000/ on the laptop.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.Muted,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pause for starred calls", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Watches the call state (phone permission).",
                        color = AppColors.Muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = state.callDetectionEnabled,
                    onCheckedChange = { viewModel.setCallDetectionEnabled(it) },
                )
            }
        }

        // -------------------------------------------------------- permissions
        SectionCard(title = "2 · Permissions") {
            PermRow("Camera", "Streams the front camera (~5 frames/s).", perms.cameraGranted)
            PermRow(
                "Physical activity",
                "Detects \"Phone picked up\" (ACTIVITY_RECOGNITION).",
                perms.activityRecognitionGranted,
            )
            PermRow(
                "Phone state (optional)",
                "Pauses the session for a call from a starred contact.",
                perms.phoneStateGranted,
            )
            PermRow(
                "Notifications (optional)",
                "Shows the \"FocusProof is watching\" notice while streaming.",
                perms.notificationsGranted,
            )
            Button(
                onClick = {
                    val list = buildList {
                        add(Manifest.permission.CAMERA)
                        add(Manifest.permission.ACTIVITY_RECOGNITION)
                        add(Manifest.permission.READ_PHONE_STATE)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }.toTypedArray()
                    runtimeLauncher.launch(list)
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Grant camera + activity recognition") }

            if (!perms.cameraGranted) {
                Text(
                    "Camera refused? If the toggle is greyed out: App info → menu (⋮) → " +
                        "\"Allow restricted settings\", then grant it again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrbColors.Drifting,
                )
            }
        }

        // ------------------------------------------------------ system access
        SectionCard(title = "3 · Android system access") {
            SystemRow(
                title = "App blocking (accessibility)",
                description = "Shows the focus overlay when you open a blocked app.",
                granted = perms.accessibilityEnabled(),
                onOpen = { perms.openAccessibilitySettings() },
            )
            HorizontalDivider(color = Color(0x22FFFFFF))
            SystemRow(
                title = "Do Not Disturb access",
                description = "Silences notifications for the session, restores them at the end.",
                granted = perms.dndGranted(),
                onOpen = { if (perms.dndGranted()) viewModel.enableDndNow() else perms.openDndSettings() },
            )
            HorizontalDivider(color = Color(0x22FFFFFF))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "A toggle greyed out? Use the app's ⋮ menu → \"Allow restricted settings\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.Muted,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { perms.openAppInfo() }) { Text("App info") }
            }
        }

        // -------------------------------------------------- starred contacts
        SectionCard(title = "4 · Starred contact (call pause)") {
            Text(
                "Incoming calls from these numbers pause the session.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.Muted,
            )
            state.starredContacts.forEach { contact ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = OrbColors.Break,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(contact, color = Color.White, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.removeStarredContact(contact) }) { Text("Remove") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = contactDraft,
                    onValueChange = { contactDraft = it },
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 0.dp),
                    label = { Text("Name or number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.addStarredContact(contactDraft)
                        contactDraft = ""
                    },
                    enabled = contactDraft.isNotBlank(),
                ) { Text("Add") }
            }
            TextButton(onClick = { viewModel.simulateStarredCall() }) {
                Text("Demo: simulate a starred call (during a session)")
            }
        }

        Button(
            onClick = { viewModel.goToConfig() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(28.dp),
        ) {
            Text(
                if (state.link == LinkStatus.CONNECTED) "Next: configure session" else "Continue (offline)",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

@Composable
private fun PermRow(title: String, subtitle: String, granted: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (granted) OrbColors.Focused else AppColors.Muted,
        )
        Spacer(Modifier.width(6.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AppColors.Muted)
        }
    }
}

@Composable
private fun SystemRow(
    title: String,
    description: String,
    granted: Boolean,
    onOpen: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Text(description, style = MaterialTheme.typography.bodySmall, color = AppColors.Muted)
        }
        if (granted) {
            AssistChip(onClick = onOpen, label = { Text("Quiet now") })
        } else {
            TextButton(onClick = onOpen) { Text("Enable") }
        }
    }
}
