package com.focusproof.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.DirectionsRun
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.focusproof.app.session.LinkStatus
import com.focusproof.app.session.PermissionState
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.OrbColors
import com.focusproof.app.ui.Radius
import com.focusproof.app.ui.Spacing
import com.focusproof.app.ui.Type
import com.focusproof.app.ui.components.CollapsibleCard
import com.focusproof.app.ui.components.Hairline
import com.focusproof.app.ui.components.PillButton
import com.focusproof.app.ui.components.PrimaryButton
import com.focusproof.app.ui.components.SectionCard
import com.focusproof.app.ui.components.StatusPill
import com.focusproof.app.ui.components.StatusTone

/**
 * F1 Setup / welcome.
 *
 * One clear primary card ("Connect to laptop": URL + Scan QR + live status
 * pill), then a collapsible "Permissions & features" card with one state chip
 * and fix button per capability. Everything else is grouped below.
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
    val requiredGranted = perms.cameraGranted && perms.activityRecognitionGranted
    val featureCount = listOf(
        requiredGranted,
        perms.accessibilityEnabled(),
        perms.dndGranted(),
    ).count { it }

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

        // ---------------------------------------------------------- welcome
        Text("FocusProof", style = Type.HeroTitle)
        Text(
            "Stay with your work. Your laptop watches your focus — this phone keeps you honest.",
            style = Type.Subtle,
            modifier = Modifier.padding(top = Spacing.xs, bottom = Spacing.sm),
        )

        // ---------------------------------------------------------- connect
        SectionCard(
            title = "Connect to laptop",
            trailing = { LinkPill(state.link) },
        ) {
            OutlinedTextField(
                value = urlDraft,
                onValueChange = {
                    urlDraft = it
                    viewModel.setUrlDraft(it)
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Laptop URL") },
                singleLine = true,
                shape = RoundedCornerShape(Radius.sm),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = Type.Subtle.fontSize),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                placeholder = { Text("ws://192.168.1.2:8000/ws") },
            )
            PrimaryButton(
                text = if (state.link == LinkStatus.CONNECTED) "Scan QR to re-pair" else "Scan QR code",
                onClick = onScanQr,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillButton(
                    text = "Connect",
                    onClick = { viewModel.connectWithUrl(urlDraft) },
                )
                Text(
                    "or type the URL from the laptop dashboard",
                    style = Type.Caption.copy(textAlign = TextAlign.Start),
                    color = AppColors.Muted,
                    maxLines = 2,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                "Tip: join the laptop's hotspot first — the QR always has the right address.",
                style = Type.Caption,
                color = AppColors.Muted.copy(alpha = 0.85f),
            )
        }

        // ------------------------------------------------------ permissions
        CollapsibleCard(
            title = "Permissions & features",
            summary = summaryFor(requiredGranted, perms.accessibilityEnabled(), perms.dndGranted()),
            trailingHeader = {
                StatusPill(
                    text = "$featureCount/3 ready",
                    tone = when (featureCount) {
                        3 -> StatusTone.Positive
                        0 -> StatusTone.Negative
                        else -> StatusTone.Warning
                    },
                )
            },
        ) {
            Hairline()
            FeatureRow(
                icon = Icons.Filled.PhotoCamera,
                title = "Camera",
                subtitle = "Streams your front camera while you focus",
                granted = perms.cameraGranted,
                onFix = {
                    runtimeLauncher.launch(
                        arrayOf(
                            Manifest.permission.CAMERA,
                            Manifest.permission.ACTIVITY_RECOGNITION,
                            Manifest.permission.READ_PHONE_STATE,
                        ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            emptyArray()
                        },
                    )
                },
            )
            FeatureRow(
                icon = Icons.Filled.DirectionsRun,
                title = "Activity",
                subtitle = "Notices when you pick your phone up",
                granted = perms.activityRecognitionGranted,
                onFix = {
                    runtimeLauncher.launch(
                        arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACTIVITY_RECOGNITION),
                    )
                },
            )
            FeatureRow(
                icon = Icons.Filled.Notifications,
                title = "Notifications",
                subtitle = "Shows the \"is watching\" notice (optional)",
                granted = perms.notificationsGranted,
                onFix = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        onRequestNotificationPermission()
                    }
                },
            )
            FeatureRow(
                icon = Icons.Filled.Shield,
                title = "App blocking",
                subtitle = "Accessibility overlay for blocked apps",
                granted = perms.accessibilityEnabled(),
                onFix = { perms.openAccessibilitySettings() },
            )
            FeatureRow(
                icon = Icons.Filled.DoNotDisturbOn,
                title = "Do Not Disturb",
                subtitle = "Silences notifications during the block",
                granted = perms.dndGranted(),
                onFix = { perms.openDndSettings() },
            )
            if (!perms.cameraGranted) {
                Text(
                    "Greyed-out toggle? In App info, open the top-right menu → Allow restricted settings.",
                    style = Type.Caption,
                    color = AppColors.Warning.copy(alpha = 0.9f),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                PillButton(text = "App info", onClick = { perms.openAppInfo() })
                PillButton(
                    text = if (state.callDetectionEnabled) "Call pause on" else "Call pause off",
                    selected = state.callDetectionEnabled,
                    accent = OrbColors.Break,
                    onClick = { viewModel.setCallDetectionEnabled(!state.callDetectionEnabled) },
                )
            }
        }

        // ------------------------------------------------- starred contacts
        CollapsibleCard(
            title = "Starred contacts",
            summary = "Calls from these pause your session",
            trailingHeader = {
                StatusPill(
                    text = "${state.starredContacts.size}",
                    tone = if (state.starredContacts.isEmpty()) StatusTone.Neutral else StatusTone.Accent,
                )
            },
        ) {
            Hairline()
            state.starredContacts.forEach { contact ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = null,
                        tint = OrbColors.Break,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(Spacing.sm))
                    Text(
                        contact,
                        color = AppColors.OnBackground,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = { viewModel.removeStarredContact(contact) }) {
                        Text("Remove", color = AppColors.Muted)
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                OutlinedTextField(
                    value = contactDraft,
                    onValueChange = { contactDraft = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("Name or number") },
                    singleLine = true,
                    shape = RoundedCornerShape(Radius.sm),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                PillButton(
                    text = "Add",
                    enabled = contactDraft.isNotBlank(),
                    onClick = {
                        viewModel.addStarredContact(contactDraft)
                        contactDraft = ""
                    },
                )
            }
            TextButton(onClick = { viewModel.simulateStarredCall() }) {
                Text("Demo: simulate a starred call", color = AppColors.Muted)
            }
        }

        state.error?.let { StatusPill(text = it, tone = StatusTone.Negative) }

        Spacer(Modifier.height(Spacing.sm))
        PrimaryButton(
            text = if (state.link == LinkStatus.CONNECTED) "Continue  →" else "Continue offline  →",
            onClick = { viewModel.goToConfig() },
        )
        Text(
            if (state.link == LinkStatus.CONNECTED) {
                "Laptop linked. Next: plan your focus block."
            } else {
                "Not linked yet — you can still run a session offline."
            },
            style = Type.Caption,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Spacing.xl))
    }
}

@Composable
fun LinkPill(link: LinkStatus) {
    when (link) {
        LinkStatus.CONNECTED -> StatusPill("Connected", StatusTone.Positive)
        LinkStatus.CONNECTING -> StatusPill("Connecting", StatusTone.Warning)
        LinkStatus.RECONNECTING -> StatusPill("Reconnecting", StatusTone.Warning)
    }
}

private fun summaryFor(camera: Boolean, accessibility: Boolean, dnd: Boolean): String {
    val missing = listOfNotNull(
        "camera & activity".takeUnless { camera },
        "app blocking".takeUnless { accessibility },
        "Do Not Disturb".takeUnless { dnd },
    )
    return if (missing.isEmpty()) "Everything is ready." else "Still needed: ${missing.joinToString(", ")}"
}

@Composable
private fun FeatureRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onFix: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(Radius.sm))
                .background(if (granted) AppColors.SuccessSoft else AppColors.SurfaceHigh)
                .border(
                    1.dp,
                    if (granted) AppColors.Success.copy(alpha = 0.35f) else AppColors.Border,
                    RoundedCornerShape(Radius.sm),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (granted) Icons.Filled.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) AppColors.Success else AppColors.Muted,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = AppColors.OnBackground)
            Text(
                subtitle,
                style = Type.Caption.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Start),
                color = AppColors.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Spacing.sm))
        if (granted) {
            StatusPill("On", StatusTone.Positive)
        } else {
            PillButton(
                text = "Fix",
                accent = AppColors.Accent,
                onClick = onFix,
            )
        }
    }
}
