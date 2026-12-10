package com.stride.rpg.tracking

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.SystemClock
import com.stride.rpg.data.MotionTelemetry

/** Sensor summaries are fallible evidence; absent or stale readings remain unknown. */
internal class MotionSignalCollector(private val sensorManager: SensorManager) : SensorEventListener {
    private val evidence = MotionEvidence()
    private var running = false
    private var stepSensorRegistered = false
    private var gravity: DoubleArray? = null
    private var gravityAt = 0L

    @Synchronized
    fun start(allowStepSensor: Boolean) {
        if (running) return
        running = true
        evidence.reset(SystemClock.elapsedRealtimeNanos())
        if (!register(Sensor.TYPE_LINEAR_ACCELERATION)) {
            register(Sensor.TYPE_GRAVITY)
            register(Sensor.TYPE_ACCELEROMETER)
        }
        register(Sensor.TYPE_GYROSCOPE)
        stepSensorRegistered = allowStepSensor && register(Sensor.TYPE_STEP_DETECTOR)
    }

    private fun register(type: Int): Boolean {
        val sensor = sensorManager.getDefaultSensor(type) ?: return false
        return runCatching {
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }.getOrDefault(false)
    }

    @Synchronized
    fun stop() {
        sensorManager.unregisterListener(this)
        running = false
        stepSensorRegistered = false
        gravity = null; gravityAt = 0L
        evidence.reset(SystemClock.elapsedRealtimeNanos())
    }

    @Synchronized
    fun snapshot(location: Location, now: Long = SystemClock.elapsedRealtimeNanos()): MotionTelemetry {
        val summary = evidence.snapshot(location.elapsedRealtimeNanos, stepSensorRegistered, now)
        val speed = location.speed.takeIf {
            location.hasSpeed() && it.isFinite() && it >= 0f &&
                (!location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond in 0f..1.5f)
        }?.toDouble()
        return MotionTelemetry(
            motion = MotionEvidence.classify(speed, summary.cadence),
            stepsDelta = summary.steps,
            speedMps = speed,
            accelRms = summary.accelRms,
            gyroRms = summary.gyroRms,
        )
    }

    @Synchronized
    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        val now = SystemClock.elapsedRealtimeNanos()
        if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
            if (event.values.firstOrNull() == 1f) evidence.step(event.timestamp, now)
            return
        }
        if (event.values.size < 3) return
        val x = event.values[0].toDouble(); val y = event.values[1].toDouble(); val z = event.values[2].toDouble()
        when (event.sensor.type) {
            Sensor.TYPE_LINEAR_ACCELERATION -> evidence.linear(event.timestamp, now, x, y, z)
            Sensor.TYPE_ACCELEROMETER -> {
                val recentGravity = gravity.takeIf { event.timestamp >= gravityAt && event.timestamp - gravityAt <= 250_000_000L }
                evidence.raw(event.timestamp, now, x, y, z, recentGravity)
            }
            Sensor.TYPE_GRAVITY -> if (event.timestamp > gravityAt && event.timestamp <= now && now - event.timestamp <= 250_000_000L &&
                x.isFinite() && y.isFinite() && z.isFinite() && x * x + y * y + z * z in 25.0..225.0) {
                gravity = doubleArrayOf(x, y, z); gravityAt = event.timestamp
            }
            Sensor.TYPE_GYROSCOPE -> evidence.gyro(event.timestamp, now, x, y, z)
        }
    }

    @Synchronized
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
