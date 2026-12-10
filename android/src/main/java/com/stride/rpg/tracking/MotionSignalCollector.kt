package com.stride.rpg.tracking

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.SystemClock
import com.stride.rpg.data.MotionTelemetry
import kotlin.math.sqrt

/**
 * Keeps only short-window motion summaries. Raw sensor streams are not written
 * to disk. All labels are fallible evidence; absent sensors yield "unknown".
 */
internal class MotionSignalCollector(
    private val sensorManager: SensorManager,
) : SensorEventListener {
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null
    private var stepDetector: Sensor? = null
    private var stepSensorRegistered = false
    private var running = false
    private var windowStartedAtNs = SystemClock.elapsedRealtimeNanos()
    private var lastAccelerometerAtNs = 0L
    private var lastGyroscopeAtNs = 0L
    private var lastStepAtNs = 0L
    private val gravity = FloatArray(3)
    private var gravityInitialized = false
    private var accelerationSquaredSum = 0.0
    private var accelerationSamples = 0
    private var gyroscopeSquaredSum = 0.0
    private var gyroscopeSamples = 0
    private var steps = 0

    @Synchronized
    fun start(allowStepSensor: Boolean) {
        if (running) return
        running = true
        windowStartedAtNs = SystemClock.elapsedRealtimeNanos()
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        stepDetector = if (allowStepSensor) sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) else null
        listOfNotNull(accelerometer, gyroscope, stepDetector).forEach { sensor ->
            val registered = runCatching {
                sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            }.getOrDefault(false)
            if (sensor.type == Sensor.TYPE_STEP_DETECTOR) stepSensorRegistered = registered
        }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        sensorManager.unregisterListener(this)
        running = false
        stepSensorRegistered = false
        resetWindow(SystemClock.elapsedRealtimeNanos())
        gravityInitialized = false
    }

    @Synchronized
    fun snapshot(mode: String, location: Location): MotionTelemetry {
        val now = SystemClock.elapsedRealtimeNanos()
        val elapsedSeconds = ((now - windowStartedAtNs).coerceAtLeast(1L)) / 1_000_000_000.0
        val accelRms = accelerationSquaredSum.takeIf { accelerationSamples > 0 }
            ?.let { sqrt(it / accelerationSamples) }
        val gyroRms = gyroscopeSquaredSum.takeIf { gyroscopeSamples > 0 }
            ?.let { sqrt(it / gyroscopeSamples) }
        // A zero inside a short GPS window is not proof that the person was
        // stationary; omit it and let the server rely on the complete route.
        val stepsDelta = steps.takeIf { stepSensorRegistered && it > 0 }
        val speedMps = location.speed.takeIf { location.hasSpeed() && it.isFinite() && it >= 0f }?.toDouble()
        val cadence = stepsDelta?.div(elapsedSeconds)

        val label = when {
            speedMps != null && speedMps > MAX_PLAUSIBLE_SPEED_MPS -> "vehicle"
            stepsDelta != null && stepsDelta > 0 && cadence != null ->
                if (cadence >= RUNNING_STEP_RATE_PER_SECOND) "running" else "walking"
            mode == "cycling" && speedMps != null && speedMps >= MIN_CYCLING_SPEED_MPS &&
                (accelRms ?: 0.0) >= MIN_DYNAMIC_ACCEL_RMS_MPS2 &&
                (gyroRms ?: 0.0) >= MIN_GYRO_RMS_RAD_S -> "cycling"
            else -> "unknown"
        }

        resetWindow(now)
        return MotionTelemetry(
            motion = label,
            stepsDelta = stepsDelta,
            speedMps = speedMps,
            accelRms = accelRms,
            gyroRms = gyroRms,
        )
    }

    @Synchronized
    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        val now = SystemClock.elapsedRealtimeNanos()
        if (event.timestamp < windowStartedAtNs || now - event.timestamp > MAX_SENSOR_AGE_NS) return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                if (event.timestamp <= lastAccelerometerAtNs) return
                lastAccelerometerAtNs = event.timestamp
                accumulateLinearAcceleration(event.values)
            }
            Sensor.TYPE_GYROSCOPE -> {
                if (event.timestamp <= lastGyroscopeAtNs) return
                lastGyroscopeAtNs = event.timestamp
                val x = event.values.getOrNull(0)?.toDouble() ?: return
                val y = event.values.getOrNull(1)?.toDouble() ?: return
                val z = event.values.getOrNull(2)?.toDouble() ?: return
                if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
                gyroscopeSquaredSum += x * x + y * y + z * z
                gyroscopeSamples++
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                if (event.timestamp <= lastStepAtNs) return
                lastStepAtNs = event.timestamp
                if (steps < MAX_STEPS_PER_WINDOW) steps++
            }
        }
    }

    private fun accumulateLinearAcceleration(values: FloatArray) {
        if (values.size < 3 || values.take(3).any { !it.isFinite() }) return
        if (!gravityInitialized) {
            values.copyInto(gravity, endIndex = 3)
            gravityInitialized = true
            return
        }
        var squared = 0.0
        for (axis in 0..2) {
            gravity[axis] = GRAVITY_FILTER_ALPHA * gravity[axis] + (1f - GRAVITY_FILTER_ALPHA) * values[axis]
            val dynamic = (values[axis] - gravity[axis]).toDouble()
            squared += dynamic * dynamic
        }
        accelerationSquaredSum += squared
        accelerationSamples++
    }

    @Synchronized
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun resetWindow(now: Long) {
        windowStartedAtNs = now
        lastAccelerometerAtNs = 0L
        lastGyroscopeAtNs = 0L
        lastStepAtNs = 0L
        accelerationSquaredSum = 0.0
        accelerationSamples = 0
        gyroscopeSquaredSum = 0.0
        gyroscopeSamples = 0
        steps = 0
    }

    private companion object {
        const val MAX_PLAUSIBLE_SPEED_MPS = 12.0
        const val MIN_CYCLING_SPEED_MPS = 1.5
        const val MIN_DYNAMIC_ACCEL_RMS_MPS2 = 0.15
        const val MIN_GYRO_RMS_RAD_S = 0.04
        const val RUNNING_STEP_RATE_PER_SECOND = 2.2
        const val MAX_STEPS_PER_WINDOW = 1_000
        const val MAX_SENSOR_AGE_NS = 10_000_000_000L
        const val GRAVITY_FILTER_ALPHA = 0.8f
    }
}
