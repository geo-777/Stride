package com.stride.rpg.tracking

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Local display policy only; the server remains authoritative for rewards. */
internal object GpsQuality {
    fun usableFix(latitude: Double, longitude: Double, accuracyM: Double, ageMs: Long): Boolean =
        latitude.isFinite() && latitude in -90.0..90.0 &&
            longitude.isFinite() && longitude in -180.0..180.0 &&
            accuracyM.isFinite() && accuracyM in 0.0..50.0 && ageMs in -1_000L..15_000L

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = (sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) *
            cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)).coerceIn(0.0, 1.0)
        return 12_742_000.0 * atan2(sqrt(a), sqrt(1 - a))
    }

    fun creditedMeters(meters: Double, seconds: Double, accuracyM: Double, previousAccuracyM: Double, speedMps: Double?): Double {
        if (!meters.isFinite() || meters < 0 || seconds <= 0 || seconds > 30 || meters / seconds > 12.0) return 0.0
        // Doppler speed is more reliable than coordinate jitter when the phone is stationary.
        if (speedMps != null && speedMps < 0.35) return 0.0
        if (speedMps == null && meters < maxOf(3.0, (accuracyM + previousAccuracyM) / 2)) return 0.0
        return meters
    }
}
