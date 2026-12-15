package com.focusproof.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.focusproof.app.camera.CameraStreamer
import com.focusproof.app.session.SessionViewModel
import com.focusproof.app.ui.FocusProofRoot
import com.focusproof.app.ui.FocusProofTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: SessionViewModel by viewModels()

    /**
     * CameraStreamer is created lazily and kept for the whole activity so that
     * hiding/showing the self-view (or navigating between screens) does not
     * rebind the camera. It is only *bound* while the self-view is on screen.
     */
    private var streamer: CameraStreamer? = null
    private var previewView: PreviewView? = null

    /** The self-view composable registers its PreviewView here. */
    private fun previewOrCreate(ctx: android.content.Context): PreviewView =
        previewView ?: PreviewView(ctx).also {
            it.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            it.scaleType = PreviewView.ScaleType.FILL_CENTER
            previewView = it
        }

    private fun streamerOrCreate(): CameraStreamer =
        streamer ?: CameraStreamer(this) { jpeg, w, h -> viewModel.onFrame(jpeg, w, h) }
            .also { streamer = it }

    /**
     * Fallback single-permission launcher: the Setup screen normally requests
     * CAMERA together with the other runtime permissions in one dialog.
     */
    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                viewModel.showToast("Camera ready")
                previewView?.let { streamerOrCreate().start(this, it) }
            } else {
                viewModel.showToast("Camera permission denied")
            }
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // A focus session is meant to be watched; keep the screen from sleeping.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Re-check accessibility / DND grants whenever the app comes forward
        // (the user flips them in system settings).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.refreshSystemGrants()
            }
        }

        setContent {
            FocusProofTheme {
                FocusProofRoot(
                    viewModel = viewModel,
                    onRequestCameraPermission = {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            previewView?.let { streamerOrCreate().start(this@MainActivity, it) }
                        } else {
                            cameraPermission.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onRequestNotificationPermission = {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    selfView = { modifier -> CameraSelfView(modifier) },
                )
            }
        }
    }

    /** Compose host for the single shared PreviewView (mirrored by CameraX). */
    @Composable
    private fun CameraSelfView(modifier: Modifier) {
        val lifecycleOwner = LocalLifecycleOwner.current
        val ctx = LocalContext.current
        val view = remember { previewOrCreate(ctx) }

        AndroidView(factory = { view }, modifier = modifier)

        DisposableEffect(lifecycleOwner) {
            val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) streamerOrCreate().start(ctx, view)
            onDispose {
                // Reached on every resume (DisposableEffect restarts with the
                // lifecycle owner) and on teardown: rebind cleanly next time.
                streamer?.stop()
            }
        }
    }

    override fun onDestroy() {
        streamer?.stop()
        streamer = null
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        // The PreviewView leaves the window when the activity is not visible;
        // keep the streamer object but release the camera until resumed.
        streamer?.stop()
    }
}
