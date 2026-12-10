package com.stride.rpg.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsQualityTest {
    @Test fun staleAndImpreciseFixesCannotMoveTheTrail() {
        assertTrue(GpsQuality.usableFix(12.0, 77.0, 8.0, 2_000))
        assertFalse(GpsQuality.usableFix(12.0, 77.0, 80.0, 2_000))
        assertFalse(GpsQuality.usableFix(12.0, 77.0, 8.0, 60_000))
        assertFalse(GpsQuality.usableFix(91.0, 77.0, 8.0, 0))
        assertFalse(GpsQuality.usableFix(12.0, Double.NaN, 8.0, 0))
        assertFalse(GpsQuality.usableFix(12.0, 77.0, 8.0, -2_000))
    }

    @Test fun stationaryDriftDoesNotAccumulateDistance() {
        assertEquals(0.0, GpsQuality.creditedMeters(9.0, 5.0, 10.0, 10.0, 0.0), 0.0)
        assertEquals(0.0, GpsQuality.creditedMeters(9.0, 5.0, 10.0, 10.0, null), 0.0)
    }

    @Test fun walkingRetainsFractionalMetersAndSlowCycling() {
        val total = (1..100).sumOf { GpsQuality.creditedMeters(2.7, 2.0, 5.0, 5.0, 1.35) }
        assertEquals(270.0, total, 0.00001)
        assertEquals(7.5, GpsQuality.creditedMeters(7.5, 5.0, 5.0, 5.0, 1.5), 0.0)
    }

    @Test fun GapsAndImpossibleJumpsDoNotAddDistance() {
        assertEquals(0.0, GpsQuality.creditedMeters(100.0, 2.0, 5.0, 5.0, 1.0), 0.0)
        assertEquals(0.0, GpsQuality.creditedMeters(100.0, 60.0, 5.0, 5.0, 1.0), 0.0)
        assertEquals(0.0, GpsQuality.creditedMeters(1.0, 0.0, 5.0, 5.0, 1.0), 0.0)
    }

    @Test fun GeodesicHandlesAntimeridianAndIdenticalFixes() {
        assertEquals(0.0, GpsQuality.distanceMeters(12.0, 77.0, 12.0, 77.0), 0.0)
        assertEquals(222.39, GpsQuality.distanceMeters(0.0, 179.999, 0.0, -179.999), 0.1)
        assertTrue(GpsQuality.distanceMeters(0.0, 0.0, 0.0, 180.0).isFinite())
    }
}
