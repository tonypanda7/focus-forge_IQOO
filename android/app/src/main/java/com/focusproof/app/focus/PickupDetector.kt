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
 * Two signals:
 *  * high-pass magnitude: |a| deviates from 1 g when the phone is lifted;
 *  * tilt: the gravity vector changes away from the "lying flat" baseline.
 *
 * Either crossing fires [onPickup] once, then the detector is quiet for
 * [DEBOUNCE_MS] so a single pickup is sent, not a burst. Units are g.
 */
class PickupDetector(
    context: Context,
    private val onPickup: () -> Unit,
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val gravity = floatArrayOf(0f, 0f, 0f)
    private var lastFlatZ = 1f // initialised for a phone lying screen-up on the desk
    private val gravitySamples = ArrayDeque<FloatArray>()
    private var hasGravity = false
    private var lastFire = 0L

    /** Only report while a session is running and not paused for a call/break. */
    @Volatile var armed: Boolean = false

    fun start() {
        sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        hasGravity = false
        gravitySamples.clear()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH

        if (!hasGravity) {
            gravity[0] = x; gravity[1] = y; gravity[2] = z
            hasGravity = true
            return
        }

        // Low-pass gravity estimate (about 1 s at GAME rate), high-pass = raw - gravity.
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
        val flatness = abs(gravity[2]) / gMag

        // Remember the "flat" baseline from the most recent quiet samples so a
        // phone set down on a stand (tilted) is not immediately reported.
        if (flatness > 0.85f) {
            while (gravitySamples.size >= 25) gravitySamples.removeFirst()
            gravitySamples.addLast(floatArrayOf(gravity[0], gravity[1], gravity[2]))
        }
        if (gravitySamples.isNotEmpty() && flatness > 0.85f) {
            val oldest = gravitySamples.first()
            val norm = sqrt(oldest[0] * oldest[0] + oldest[1] * oldest[1] + oldest[2] * oldest[2])
            if (norm > 0f) lastFlatZ = abs(oldest[2]) / norm
        }

        val tilted = flatness < 0.4f && lastFlatZ > 0.85f
        val moved = abs(magnitude - 1f) > MOVEMENT_THRESHOLD || linear > MOVEMENT_THRESHOLD

        if (!armed || !(moved || tilted)) return
        val now = System.currentTimeMillis()
        if (now - lastFire < DEBOUNCE_MS) return
        lastFire = now
        onPickup()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /** g-units of linear acceleration considered "picked up" (0.6 g). */
        private const val MOVEMENT_THRESHOLD = 0.6f
        private const val DEBOUNCE_MS = 4000L
    }
}
