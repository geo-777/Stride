package com.stride.rpg.tracking

import kotlin.math.exp
import kotlin.math.sqrt
import java.util.ArrayDeque

/** Bounded monotonic-time sensor summaries. Accelerometer readings never integrate into distance. */
internal class MotionEvidence {
    data class Summary(val accelRms: Double?, val gyroRms: Double?, val steps: Int?, val cadence: Double?)
    private data class Reading(val timestamp: Long, val squared: Double)
    private val acceleration = ArrayDeque<Reading>()
    private val rotation = ArrayDeque<Reading>()
    private val steps = ArrayDeque<Long>()
    private var lastAcceleration = Long.MIN_VALUE
    private var lastRotation = Long.MIN_VALUE
    private var lastStep = Long.MIN_VALUE
    private var lastSnapshot = Long.MIN_VALUE
    private var startedAt = 0L
    private var gravityMagnitude: Double? = null
    private var rawStartedAt = 0L

    fun reset(now: Long) {
        acceleration.clear(); rotation.clear(); steps.clear()
        lastAcceleration = Long.MIN_VALUE; lastRotation = Long.MIN_VALUE; lastStep = Long.MIN_VALUE
        lastSnapshot = now; startedAt = now; gravityMagnitude = null; rawStartedAt = 0L
    }

    fun linear(timestamp: Long, now: Long, x: Double, y: Double, z: Double) {
        if (!valid(timestamp, now, lastAcceleration) || !vectorValid(x, y, z)) return
        lastAcceleration = timestamp
        append(acceleration, Reading(timestamp, x * x + y * y + z * z), now)
    }

    fun raw(timestamp: Long, now: Long, x: Double, y: Double, z: Double, gravity: DoubleArray? = null) {
        if (!valid(timestamp, now, lastAcceleration) || !vectorValid(x, y, z)) return
        if (gravity != null && gravity.size == 3 && vectorValid(gravity[0], gravity[1], gravity[2])) {
            linear(timestamp, now, x - gravity[0], y - gravity[1], z - gravity[2])
            return
        }
        val magnitude = sqrt(x * x + y * y + z * z)
        val previousAt = lastAcceleration
        lastAcceleration = timestamp
        if (gravityMagnitude == null || previousAt == Long.MIN_VALUE || timestamp - previousAt > FRESH_NS) {
            gravityMagnitude = magnitude; rawStartedAt = timestamp
            return
        }
        // Magnitude is orientation invariant: pure tilt does not look like translation.
        // Time-based smoothing keeps the fallback stable across vendor sensor rates.
        val alpha = exp(-(timestamp - previousAt) / 1_000_000_000.0 / 0.8)
        gravityMagnitude = alpha * gravityMagnitude!! + (1 - alpha) * magnitude
        if (timestamp - rawStartedAt < 1_000_000_000L) return
        val dynamic = magnitude - gravityMagnitude!!
        append(acceleration, Reading(timestamp, dynamic * dynamic), now)
    }

    fun gyro(timestamp: Long, now: Long, x: Double, y: Double, z: Double) {
        if (!valid(timestamp, now, lastRotation) || !vectorValid(x, y, z)) return
        lastRotation = timestamp
        append(rotation, Reading(timestamp, x * x + y * y + z * z), now)
    }

    fun step(timestamp: Long, now: Long) {
        if (!valid(timestamp, now, lastStep)) return
        lastStep = timestamp
        steps.addLast(timestamp)
        trimSteps(now)
    }

    fun snapshot(at: Long, stepSensorAvailable: Boolean, now: Long = at): Summary {
        if (!usableFixTime(at, now) || at < startedAt || at < lastSnapshot) {
            return Summary(null, null, null, null)
        }
        trim(acceleration, now)
        trim(rotation, now)
        trimSteps(now)
        val windowStart = maxOf(startedAt, at - WINDOW_NS)
        val windowSteps = steps.filter { it in windowStart..at }
        val newSteps = windowSteps.count { it > lastSnapshot }.takeIf { stepSensorAvailable && it > 0 }
        val duration = (at - windowStart) / 1_000_000_000.0
        val cadence = if (stepSensorAvailable && duration >= 3.0 && windowSteps.size >= 4 &&
            at - windowSteps.last() <= FRESH_NS) {
            windowSteps.size / duration
        } else null
        lastSnapshot = at
        return Summary(rms(acceleration, at), rms(rotation, at), newSteps, cadence)
    }

    private fun valid(timestamp: Long, now: Long, previous: Long): Boolean =
        timestamp >= startedAt && timestamp > previous && timestamp <= now && now - timestamp <= FRESH_NS

    private fun vectorValid(x: Double, y: Double, z: Double) =
        x.isFinite() && y.isFinite() && z.isFinite() && x * x + y * y + z * z <= 10_000.0

    private fun append(queue: ArrayDeque<Reading>, value: Reading, now: Long) {
        queue.addLast(value); trim(queue, now)
    }

    private fun trim(queue: ArrayDeque<Reading>, now: Long) {
        while (queue.isNotEmpty() && (queue.size > 512 || queue.first.timestamp < now - RETAIN_NS)) queue.removeFirst()
    }

    private fun trimSteps(now: Long) {
        while (steps.isNotEmpty() && (steps.size > 200 || steps.first < now - RETAIN_NS)) steps.removeFirst()
    }

    private fun rms(queue: ArrayDeque<Reading>, at: Long): Double? {
        if (queue.size < 2) return null
        var previous: Reading? = null
        var weighted = 0.0
        var coverage = 0L
        for (sample in queue) {
            if (sample.timestamp > at) break
            if (sample.timestamp < at - WINDOW_NS) continue
            previous?.let { prior ->
                val duration = sample.timestamp - prior.timestamp
                // Do not extrapolate old motion over a sensor delivery gap.
                if (duration in 1..250_000_000L) {
                    weighted += (sample.squared + prior.squared) * 0.5 * duration
                    coverage += duration
                }
            }
            previous = sample
        }
        val newest = previous ?: return null
        return if (at - newest.timestamp <= FRESH_NS && coverage >= 500_000_000L) {
            sqrt(weighted / coverage)
        } else null
    }

    companion object {
        private const val WINDOW_NS = 8_000_000_000L
        private const val FRESH_NS = 2_000_000_000L
        private const val RETAIN_NS = WINDOW_NS + FRESH_NS

        fun usableFixTime(at: Long, now: Long): Boolean =
            at >= 0L && at <= now && now - at <= FRESH_NS

        fun addTransition(sensorMotion: String, recognized: String?, speedMps: Double?, steps: Int?): String {
            if (sensorMotion != "unknown" || recognized == null || (speedMps != null && speedMps <= 0.5)) {
                return sensorMotion
            }
            if ((recognized == "cycling" || recognized == "vehicle") && steps != null && steps > 0) {
                return sensorMotion
            }
            return recognized
        }

        fun classify(speedMps: Double?, cadence: Double?): String = when {
            speedMps != null && speedMps > 12.0 -> "vehicle"
            // A mode selection, phone shake, or rotation cannot establish cycling.
            // Cadence alone cannot reliably distinguish a slow run from a brisk walk.
            speedMps != null && cadence != null && speedMps >= 2.0 && cadence >= 2.4 -> "running"
            speedMps != null && cadence != null && speedMps in 0.35..2.2 && cadence in 0.5..2.1 -> "walking"
            else -> "unknown"
        }
    }
}
