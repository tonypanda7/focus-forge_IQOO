package com.focusproof.app.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Front-camera streamer (F3).
 *
 * * [PreviewView] shows the mirrored self-view (CameraX mirrors the front
 *   camera automatically).
 * * [ImageAnalysis] converts YUV_420_888 -> NV21 -> JPEG, then downscales the
 *   bitmap to [TARGET_WIDTH] px and re-compresses at quality [JPEG_QUALITY].
 * * Throttled to ~[TARGET_FPS] frames per second.
 * * Frames are handed to [onFrame] with their (unmirrored) pixel size; the
 *   laptop analyses them like a webcam and mirrors for display on its side.
 *
 * All sizes are in *sensor* orientation (as sent in the JPEG).
 */
class CameraStreamer(
    private val lifecycleOwner: LifecycleOwner,
    private val onFrame: (jpeg: ByteArray, width: Int, height: Int) -> Unit,
) {

    private var provider: ProcessCameraProvider? = null

    @Volatile private var analysisExecutor: ExecutorService? = null

    @Volatile var enabled: Boolean = true
    private val busy = AtomicBoolean(false)
    private val lastSent = AtomicLong(0L)

    /** Size of the last JPEG sent (sensor orientation). 0 until first frame. */
    @Volatile var frameWidth: Int = 0
        private set

    @Volatile var frameHeight: Int = 0
        private set

    /** True while the camera is bound; start/stop must run on the main thread. */
    private var started = false

    /** Binds preview + analysis to the lifecycle owner. Idempotent. */
    fun start(context: android.content.Context, previewView: PreviewView) {
        // Idempotent from the caller's point of view: repeated Composable
        // effects may call this while the camera is already bound.
        if (started) return
        started = true
        val ctx = context.applicationContext
        // PreviewView fills the parent; the Compose side gives it a fixed box.
        previewView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            if (!started) return@addListener // stopped before the provider arrived
            try {
                val p = future.get()
                provider = p
                bind(p, previewView)
            } catch (e: Exception) {
                Log.e(TAG, "camera bind failed", e)
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun bind(p: ProcessCameraProvider, previewView: PreviewView) {
        val executor = analysisExecutor ?: Executors.newSingleThreadExecutor().also {
            analysisExecutor = it
        }

        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(previewView.surfaceProvider)
        }

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { useCase ->
                useCase.setAnalyzer(executor) { proxy -> analyze(proxy) }
            }

        try {
            p.unbindAll()
            p.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_FRONT_CAMERA,
                preview,
                analysis,
            )
        } catch (e: Exception) {
            Log.e(TAG, "unable to bind front camera", e)
        }
    }

    private fun analyze(proxy: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (!enabled || now - lastSent.get() < MIN_INTERVAL_MS) return
            // One conversion at a time; we always want the freshest view.
            if (!busy.compareAndSet(false, true)) return
            lastSent.set(now)
            try {
                val jpeg = proxyToJpeg(proxy)
                if (jpeg != null) {
                    frameWidth = lastW
                    frameHeight = lastH
                    onFrame(jpeg, lastW, lastH)
                }
            } finally {
                busy.set(false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "frame conversion failed: ${e.message}")
        } finally {
            proxy.close()
        }
    }

    // Temp for the size handshake; only touched inside the analysis thread.
    private var lastW = 0
    private var lastH = 0

    private fun proxyToJpeg(proxy: ImageProxy): ByteArray? {
        if (proxy.format != ImageFormat.YUV_420_888) return null
        val nv21 = yuv420ToNv21(proxy)
        val rot = ((proxy.imageInfo.rotationDegrees % 360) + 360) % 360

        // YuvImage expects NV21 with dimensions as stored in the buffer; the
        // JPEG it produces has no EXIF rotation, so we rotate the bitmap below.
        val bos = ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, proxy.width, proxy.height, null)
            .compressToJpeg(Rect(0, 0, proxy.width, proxy.height), 80, bos)
        val bytes = bos.toByteArray()
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null

        // The laptop wants ~480 px wide. After rotation, width is src.width
        // (0/180) or src.height (90/270).
        val rotatedW = if (rot % 180 == 0) src.width else src.height
        val scale = (TARGET_WIDTH.toFloat() / rotatedW).coerceAtMost(1f)

        val matrix = Matrix().apply {
            postRotate(rot.toFloat())
            if (scale < 1f) postScale(scale, scale)
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        src.recycle()
        lastW = out.width
        lastH = out.height

        val outStream = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, outStream)
        out.recycle()
        return outStream.toByteArray()
    }

    /**
     * Converts a CameraX YUV_420_888 ImageProxy into an NV21 byte array,
     * honouring row/pixel strides (planes are not necessarily packed).
     */
    private fun yuv420ToNv21(image: ImageProxy): ByteArray {
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val nv21 = ByteArray(w * h * 3 / 2)
        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride

        var pos = 0
        val rowBytes = ByteArray(w)
        if (yPixStride == 1) {
            for (row in 0 until h) {
                val start = row * yRowStride
                yBuf.position(start)
                yBuf.get(nv21, pos, w)
                pos += w
            }
        } else {
            for (row in 0 until h) {
                val start = row * yRowStride
                for (col in 0 until w) rowBytes[col] = yBuf.get(start + col * yPixStride)
                System.arraycopy(rowBytes, 0, nv21, pos, w)
                pos += w
            }
        }

        // NV21 = Y plane followed by interleaved V,U. Read both chroma planes
        // explicitly (U and V may be in either order/subsampling).
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val uvRowStride = uPlane.rowStride
        val uvPixStride = uPlane.pixelStride
        val uvH = h / 2
        val uvW = w / 2
        for (row in 0 until uvH) {
            val start = row * uvRowStride
            for (col in 0 until uvW) {
                val idx = start + col * uvPixStride
                nv21[pos++] = vBuf.get(idx)
                nv21[pos++] = uBuf.get(idx)
            }
        }
        return nv21
    }

    /** Unbinds the camera and releases the analysis thread. Idempotent. */
    fun stop() {
        if (!started) return
        started = false
        try {
            provider?.unbindAll()
        } catch (_: Exception) {
            // Provider may be gone if the process was recycled; ignore.
        }
        provider = null
        analysisExecutor?.shutdown()
        analysisExecutor = null
        busy.set(false)
    }

    companion object {
        private const val TAG = "CameraStreamer"
        const val TARGET_WIDTH = 480
        const val JPEG_QUALITY = 60
        const val TARGET_FPS = 5
        private const val MIN_INTERVAL_MS = 1000L / TARGET_FPS
    }
}
