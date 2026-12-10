package com.stride.rpg.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Hardware integration only: does not presume that the user is standing still or moving. */
@RunWith(AndroidJUnit4::class)
class MotionSensorDeviceTest {
    @Test fun realAccelerometerDeliversFiniteEvidenceAndResetsOnRestart() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        assumeTrue("Device has no acceleration sensor",
            manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null ||
                manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null)
        val collector = MotionSignalCollector(manager)
        try {
            // No activity-recognition permission or live GPS is needed to validate sensor wiring.
            collector.start(allowStepSensor = false)
            val first = awaitAcceleration(collector)
            assertTrue("Acceleration RMS must be finite", first.isFinite())
            assertTrue("Acceleration RMS must be nonnegative", first >= 0.0)
            val delayed = collector.snapshot(sensorTestFix().apply {
                elapsedRealtimeNanos -= 3_000_000_000L
                speed = 1.5f
            })
            assertNull("A cached fix must not inherit live acceleration", delayed.accelRms)
            assertNull(delayed.gyroRms)
            assertEquals(1.5, requireNotNull(delayed.speedMps), 0.000001)
            collector.stop()
            val stopped = collector.snapshot(sensorTestFix())
            assertNull(stopped.accelRms)
            assertNull(stopped.gyroRms)
            assertNull(stopped.stepsDelta)
            assertEquals("unknown", stopped.motion)

            collector.start(allowStepSensor = false)
            assertNull(collector.snapshot(sensorTestFix()).accelRms)
            val restarted = awaitAcceleration(collector)
            assertTrue(restarted.isFinite() && restarted >= 0.0)
        } finally {
            collector.stop()
        }
    }

    private fun awaitAcceleration(collector: MotionSignalCollector): Double {
        val deadline = SystemClock.elapsedRealtime() + 8_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(200)
            val summary = collector.snapshot(sensorTestFix())
            assertNull("Disabled step sensor must stay absent", summary.stepsDelta)
            assertNull("Missing GPS speed must stay absent", summary.speedMps)
            assertEquals("Acceleration alone must not prove a movement mode", "unknown", summary.motion)
            summary.gyroRms?.let { assertTrue(it.isFinite() && it >= 0.0) }
            summary.accelRms?.let { return it }
        }
        throw AssertionError("Acceleration sensor did not deliver sufficient fresh data within eight seconds")
    }

    private fun sensorTestFix() = Location("sensor-test").apply {
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }
}
