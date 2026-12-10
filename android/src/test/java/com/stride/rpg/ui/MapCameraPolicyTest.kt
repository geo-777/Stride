package com.stride.rpg.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapCameraPolicyTest {
    private val first = MapPoint(12.0, 77.0)
    private val moved = MapPoint(12.001, 77.001)

    @Test fun followsNewFixesWithoutResettingCameraOnTimerRecomposition() {
        val camera = MapCameraPolicy()
        camera.select("live:one")
        assertTrue(camera.shouldCenter(first, live = true))
        assertFalse(camera.shouldCenter(first, live = true))
        assertTrue(camera.shouldCenter(moved, live = true))
    }

    @Test fun allowsBrowsingUntilExplicitRecenter() {
        val camera = MapCameraPolicy()
        assertTrue(camera.shouldCenter(first, live = true))
        camera.gesture()
        assertFalse(camera.shouldCenter(moved, live = true))
        camera.recenter()
        assertTrue(camera.shouldCenter(moved, live = true))
    }

    @Test fun newRouteSelectionRestoresCenteringAfterHistoryAndGestures() {
        val camera = MapCameraPolicy()
        camera.select("history:one")
        assertTrue(camera.shouldCenter(first, live = false))
        assertFalse(camera.shouldCenter(moved, live = false))
        camera.gesture()
        camera.select("history:two")
        assertTrue(camera.shouldCenter(moved, live = false))
        camera.select("live:one")
        assertTrue(camera.shouldCenter(first, live = true))
    }

    @Test fun selectingSameRouteDoesNotOverrideUserPan() {
        val camera = MapCameraPolicy()
        camera.select("live:one")
        camera.gesture()
        camera.select("live:one")
        assertFalse(camera.shouldCenter(first, live = true))
    }

    @Test fun invalidFixDoesNotConsumeInitialCenter() {
        val camera = MapCameraPolicy()
        listOf(MapPoint(Double.NaN, 1.0), MapPoint(91.0, 1.0), MapPoint(1.0, 181.0), MapPoint(1.0, Double.POSITIVE_INFINITY)).forEach {
            assertFalse(camera.shouldCenter(it, live = true))
        }
        assertTrue(camera.shouldCenter(first, live = true))
        assertTrue(MapPoint(0.0, 0.0).isValid)
        assertTrue(MapPoint(-90.0, -180.0).isValid)
    }
}
