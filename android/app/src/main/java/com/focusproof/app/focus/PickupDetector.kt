package com.focusproof.app.focus

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Accelerometer pickup detector (F3 / PRD "Phone picked up" -> `pickup` event).
 *
 * Two independent triggers:
 *  * motion: |a| deviates from 1 g, or the high-pass (raw minus low-passed
 *    gravity) exceeds a threshold. A phone lying still on the desk is ~0.
 *  * tilt: the normalised gravity vector deviates from the orientation it had
 *    when the session started, e.g. lying flat -> held upright.
 *
 * The first pickup fires [onPickup] immediately, then a [DEBOUNCE_MS] cooldown
 * stops a single lift from producing a burst of events. Units are g.
 */
class PickupDetector(
    context: Context,
    private val onPickup: () -> Unit,
    private val clockMs: () -> Long = System::currentTimeMillis,
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val gravity = FloatArray(3)
    private var hasGravity = false
    private var baseline: FloatArray? = null
    private var lastFire = 0L
    private var shakeWindowStart = 0L
    private var shakeCount = 0

    /** Only report while a session is running and not paused for a call/break. */
    @Volatile var armed: Boolean = false

    /** Re-learn the resting orientation (called once calibration ends). */
    fun resetBaseline() {
        hasGravity = false
        baseline = null
    }

    fun start() {
        sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        hasGravity = false
        baseline = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH

        if (!hasGravity) {
            gravity[0] = x; gravity[1] = y; gravity[2] = z
            baseline = null
            hasGravity = true
            return
        }

        // Low-pass gravity estimate, high-pass = raw - gravity.
        val alpha = 0.8f
        gravity[0] = alpha * gravity[0] + (1 - alpha) * x
        gravity[1] = alpha * gravity[1] + (1 - alpha) * y
        gravity[2] = alpha * gravity[2] + (1 - alpha) * z

        val hx = x - gravity[0]
        val hy = y - gravity[1]
        val hz = z - gravity[2]
        val linear = sqrt(hx * hx + hy * hy + hz * hz) / SensorManager.GRAVITY_EARTH

        val gMag = sqrt(
            gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2],
        ).coerceAtLeast(1f)
        val now = clockMs()
        val still = linear < 0.05f && abs(magnitude - 1f) < 0.05f

        // Learn the resting orientation from the first stable moment.
        val base = baseline
        if (base == null) {
            if (still) baseline = floatArrayOf(gravity[0] / gMag, gravity[1] / gMag, gravity[2] / gMag)
            return
        }
        if (still && now - lastFire > DEBOUNCE_MS) {
            // Drift the baseline slowly so the phone can be repositioned between
            // sessions without re-calibrating the accelerometer.
            base[0] = 0.99f * base[0] + 0.01f * gravity[0] / gMag
            base[1] = 0.99f * base[1] + 0.01f * gravity[1] / gMag
            base[2] = 0.99f * base[2] + 0.01f * gravity[2] / gMag
        }

        val cosine = (base[0] * gravity[0] + base[1] * gravity[1] + base[2] * gravity[2]) / gMag
        val tiltCos = cosine.coerceIn(-1f, 1f)
        val tilted = tiltCos < TILT_COS_THRESHOLD // > ~25 degrees from rest

        // Shaking = several strong linear spikes in a short window. A single
        // bump or a page turn does not reach this; continuous shaking does
        // within a fraction of a second.
        if (linear >= SHAKE_SPIKE_G) {
            if (now - shakeWindowStart > SHAKE_WINDOW_MS) {
                shakeWindowStart = now
                shakeCount = 0
            }
            shakeCount++
        } else if (now - shakeWindowStart > SHAKE_WINDOW_MS) {
            shakeCount = 0
        }
        val shaking = shakeCount >= SHAKE_SPIKES

        val moved = abs(magnitude - 1f) > MOVEMENT_THRESHOLD || linear > MOVEMENT_THRESHOLD || shaking
        if (!armed || !(moved || tilted)) return
        if (now - lastFire < DEBOUNCE_MS) return
        lastFire = now
        onPickup()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /** g-units of linear acceleration considered "picked up" (0.6 g). */
        private const val MOVEMENT_THRESHOLD = 0.6f

        /** cos(25°) — a tilt of 25 degrees from the resting pose is a pickup. */
        private const val TILT_COS_THRESHOLD = 0.906f
        /** A single strong linear spike during shaking, in g (0.25 g). */
        private const val SHAKE_SPIKE_G = 0.25f
        /** Spikes needed within [SHAKE_WINDOW_MS] to call it shaking. */
        private const val SHAKE_SPIKES = 4
        private const val SHAKE_WINDOW_MS = 1200L
        /** Cooldown between reports, so shaking does not spam the laptop. */
        private const val DEBOUNCE_MS = 3000L
    }
}
