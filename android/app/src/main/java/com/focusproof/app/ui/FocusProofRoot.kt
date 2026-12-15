package com.focusproof.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focusproof.app.qr.QrScanner
import com.focusproof.app.session.Screen
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.session.UiState
import com.focusproof.app.ui.screens.CalibrationScreen
import com.focusproof.app.ui.screens.ConfigScreen
import com.focusproof.app.ui.screens.ReportScreen
import com.focusproof.app.ui.screens.SessionScreen
import com.focusproof.app.ui.screens.SetupScreen
import kotlinx.coroutines.delay

/**
 * Application root: subscribes to the ViewModel and hosts the screen state
 * machine plus the QR scanner overlay.
 */
@Composable
fun FocusProofRoot(
    viewModel: SessionViewModel,
    onRequestCameraPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    selfView: @Composable (Modifier) -> Unit,
) {
    val state: UiState by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.toast) {
        state.toast?.let { snackbar.showSnackbar(it) }
    }
    LaunchedEffect(state.error) {
        val message = state.error ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        delay(1500)
        viewModel.clearError()
    }

    Surface(color = AppColors.Background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = AppColors.Background,
                // Screens handle their own top/bottom insets so a pinned
                // bottom action stays clear of the navigation bar.
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(snackbar) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = AppColors.SurfaceHigh,
                            contentColor = AppColors.OnBackground,
                            shape = RoundedCornerShape(16.dp),
                        )
                    }
                },
            ) { padding ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(padding),
                ) {
                    AnimatedContent(
                        targetState = state.screen,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "screen",
                    ) { screen ->
                        when (screen) {
                            Screen.SETUP -> SetupScreen(
                                state = state,
                                viewModel = viewModel,
                                onRequestCameraPermission = onRequestCameraPermission,
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                onScanQr = { viewModel.setShowQr(true) },
                            )

                            Screen.CONFIG -> ConfigScreen(state = state, viewModel = viewModel)
                            Screen.CALIBRATION -> CalibrationScreen(state = state, viewModel = viewModel)
                            Screen.SESSION -> SessionScreen(
                                state = state,
                                viewModel = viewModel,
                                selfView = selfView,
                            )

                            Screen.REPORT -> ReportScreen(state = state, viewModel = viewModel)
                        }
                    }
                }
            }

            if (state.showQr) {
                QrScanner(
                    modifier = Modifier.fillMaxSize(),
                    onScanned = { viewModel.onQrScanned(it) },
                    onClose = { viewModel.setShowQr(false) },
                )
            }
        }
    }
}
