package com.stride.rpg.tracking

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class MotionEvidenceTest {
    private val second = 1_000_000_000L
    private fun evidence() = MotionEvidence().apply { reset(0) }

    @Test fun linearSensorProducesPhysicalRmsWithoutGravity() {
        val evidence = evidence()
        for (i in 0..50) evidence.linear(i * second / 50, i * second / 50, 3.0, 4.0, 0.0)
        assertEquals(5.0, evidence.snapshot(second, false).accelRms!!, 0.000001)
    }

    @Test fun staticGravityAndPhoneTiltDoNotBecomeMovement() {
        val evidence = evidence()
        for (i in 0..200) {
            val t = i * second / 50
            val angle = i * 0.07
            evidence.raw(t, t, 9.81 * sin(angle), 0.0, 9.81 * cos(angle))
        }
        assertEquals(0.0, evidence.snapshot(4 * second, false).accelRms!!, 0.000001)
    }

    @Test fun gravitySensorIsSubtractedInDeviceCoordinates() {
        val evidence = evidence()
        for (i in 0..100) {
            val t = i * second / 50
            evidence.raw(t, t, 0.0, 9.81, 2.0, doubleArrayOf(0.0, 9.81, 0.0))
        }
        assertEquals(2.0, evidence.snapshot(2 * second, false).accelRms!!, 0.000001)
    }

    @Test fun gravityFallbackIsComparableAcrossSensorSamplingRates() {
        fun rms(rate: Int): Double {
            val evidence = evidence()
            for (i in 0..8 * rate) {
                val t = i * second / rate
                evidence.raw(t, t, 0.0, 0.0, 9.81 + sin(i * 2.0 * Math.PI * 2 / rate))
            }
            return evidence.snapshot(8 * second, false).accelRms!!
        }
        assertEquals(rms(25), rms(100), 0.06)
    }

    @Test fun noDataStaleDataGapsAndSingleSpikesCannotEstablishMotion() {
        val evidence = evidence()
        assertNull(evidence.snapshot(second, false).accelRms)
        evidence.linear(2 * second, 2 * second, 10.0, 0.0, 0.0)
        assertNull(evidence.snapshot(2 * second, false).accelRms)
        evidence.linear(4 * second, 4 * second, 10.0, 0.0, 0.0)
        assertNull(evidence.snapshot(4 * second, false).accelRms)
        assertNull(evidence.snapshot(7 * second, false).accelRms)
    }

    @Test fun duplicateFutureAndInvalidEventsDoNotPoisonSummary() {
        val evidence = evidence()
        for (i in 0..50) {
            val t = i * second / 50
            evidence.linear(t, t, 1.0, 0.0, 0.0)
            evidence.linear(t, t, 99.0, 0.0, 0.0)
            evidence.linear(t + second, t, 99.0, 0.0, 0.0)
            evidence.linear(t + 1, t + 1, Double.NaN, 0.0, 0.0)
        }
        assertEquals(1.0, evidence.snapshot(second, false).accelRms!!, 0.000001)
    }

    @Test fun stepCadenceUsesRollingWindowAndUploadsOnlyNewSteps() {
        val evidence = evidence()
        for (i in 1..8) evidence.step(i * second / 2, i * second / 2)
        val first = evidence.snapshot(4 * second, true)
        assertEquals(8, first.steps)
        assertEquals(2.0, first.cadence!!, 0.000001)
        assertNull(evidence.snapshot(4 * second, true).steps)
        assertNull(evidence.snapshot(8 * second, true).cadence)
        assertNull(evidence.snapshot(8 * second, false).steps)
    }

    @Test fun shakeRotationAndSelectedModeCannotProveCyclingOrRunning() {
        assertEquals("unknown", MotionEvidence.classify(3.0, null))
        assertEquals("unknown", MotionEvidence.classify(0.0, 3.0))
        assertEquals("unknown", MotionEvidence.classify(null, 3.0))
        assertEquals("walking", MotionEvidence.classify(1.4, 1.8))
        assertEquals("running", MotionEvidence.classify(3.0, 2.8))
        assertEquals("vehicle", MotionEvidence.classify(20.0, null))
    }

    @Test fun delayedFixExcludesNewerMotionAndDoesNotConsumeNewerSteps() {
        val evidence = evidence()
        for (i in 0..100) {
            val t = i * second / 50
            evidence.linear(t, t, if (i <= 50) 1.0 else 20.0, 0.0, 0.0)
        }
        evidence.step(second / 2, second / 2)
        evidence.step(3 * second / 2, 3 * second / 2)
        val earlier = evidence.snapshot(second, stepSensorAvailable = true, now = 2 * second)
        assertEquals(1.0, earlier.accelRms!!, 0.000001)
        assertEquals(1, earlier.steps)
        val newest = evidence.snapshot(2 * second, stepSensorAvailable = true)
        assertTrue(newest.accelRms!! > 10)
        assertEquals(1, newest.steps)
        assertNull(evidence.snapshot(3 * second / 2, stepSensorAvailable = true, now = 2 * second).accelRms)
    }

    @Test fun staleAndFutureFixesDoNotTakeCurrentSteps() {
        val evidence = evidence()
        evidence.step(3 * second, 3 * second)
        assertNull(evidence.snapshot(0, stepSensorAvailable = true, now = 3 * second).steps)
        assertNull(evidence.snapshot(4 * second, stepSensorAvailable = true, now = 3 * second).steps)
        assertEquals(1, evidence.snapshot(3 * second, stepSensorAvailable = true).steps)
    }

    @Test fun activityTransitionCannotOverrideRecentPhysicalSignals() {
        assertEquals("walking", MotionEvidence.addTransition("walking", "vehicle", 1.4, 3))
        assertEquals("unknown", MotionEvidence.addTransition("unknown", "vehicle", 1.4, 1))
        assertEquals("unknown", MotionEvidence.addTransition("unknown", "cycling", 0.0, null))
        assertEquals("cycling", MotionEvidence.addTransition("unknown", "cycling", 4.2, null))
        assertEquals("vehicle", MotionEvidence.addTransition("vehicle", "walking", 15.0, null))
    }

    @Test fun resetDiscardsMotionAcrossPauseAndOldWindowExpires() {
        val evidence = evidence()
        for (i in 0..100) evidence.gyro(i * second / 50, i * second / 50, 1.0, 0.0, 0.0)
        assertEquals(1.0, evidence.snapshot(2 * second, false).gyroRms!!, 0.000001)
        assertNull(evidence.snapshot(20 * second, false).gyroRms)
        evidence.reset(21 * second)
        evidence.step(20 * second, 21 * second)
        assertNull(evidence.snapshot(22 * second, true).steps)
    }
}
