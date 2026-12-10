package com.stride.rpg.ui

internal data class MapPoint(val latitude: Double, val longitude: Double) {
    val isValid: Boolean
        get() = latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
}

/** Camera decisions are independent of rendering and never treat an old route as a live fix. */
internal class MapCameraPolicy {
    private var selection: String? = null
    private var lastPoint: MapPoint? = null
    private var needsCenter = true
    var following: Boolean = true
        private set

    fun select(key: String) {
        if (selection == key) return
        selection = key
        recenter()
    }

    fun gesture() { following = false }

    fun recenter() {
        following = true
        needsCenter = true
        lastPoint = null
    }

    fun shouldCenter(point: MapPoint, live: Boolean): Boolean {
        if (!point.isValid || !following) return false
        if (!needsCenter && (!live || lastPoint == point)) return false
        needsCenter = false
        lastPoint = point
        return true
    }
}
