package com.stride.rpg.ui

import android.content.Context
import java.io.File
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.stride.rpg.data.ActivitySample
import com.stride.rpg.model.NearbySpawn
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.PolylineOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.module.http.HttpRequestImpl
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean

/** Real style-backed map with only recorded route points and backend-provided spawn coordinates. */
@Composable
internal fun TrailMap(
    route: List<ActivitySample>,
    spawns: List<NearbySpawn>,
    currentLatitude: Double?,
    currentLongitude: Double?,
    styleUrl: String,
    onSpawnSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val controller = remember { TrailMapController(context, lifecycle, styleUrl, onSpawnSelected) }
    controller.update(route, spawns, currentLatitude, currentLongitude, onSpawnSelected)

    Box(modifier.clip(RoundedCornerShape(22.dp)).height(230.dp)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { controller.createView() },
            update = { controller.render() },
        )
    }

    DisposableEffect(lifecycle, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> controller.onStart()
                Lifecycle.Event.ON_RESUME -> controller.onResume()
                Lifecycle.Event.ON_PAUSE -> controller.onPause()
                Lifecycle.Event.ON_STOP -> controller.onStop()
                Lifecycle.Event.ON_DESTROY -> controller.onDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            controller.onDestroy()
        }
    }
}

private class TrailMapController(
    context: Context,
    private val lifecycle: Lifecycle,
    private val styleUrl: String,
    onSpawnSelected: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val styleLoaded = AtomicBoolean(false)
    private val destroyed = AtomicBoolean(false)
    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var route: List<ActivitySample> = emptyList()
    private var spawns: List<NearbySpawn> = emptyList()
    private var latitude: Double? = null
    private var longitude: Double? = null
    private var onSpawnSelected: (String) -> Unit = onSpawnSelected
    private var hasCentered = false

    fun createView(): MapView {
        StrideMapNetwork.configure(appContext)
        val options = MapLibreMapOptions.createFromAttributes(appContext).apply { prefetchZoomDelta = 0 }
        return MapView(appContext, options).also { view ->
            destroyed.set(false)
            mapView = view
            view.onCreate(null)
            // MapLibre only renders between onStart and onStop. Navigating to the
            // Trail happens after ON_RESUME, so replay the current state here.
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStart()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
            view.getMapAsync { readyMap ->
                map = readyMap
                readyMap.setStyle(styleUrl) {
                    styleLoaded.set(true)
                    readyMap.uiSettings.isAttributionEnabled = true
                    readyMap.uiSettings.isLogoEnabled = true
                    readyMap.setPrefetchZoomDelta(0)
                    readyMap.setOnMarkerClickListener { marker ->
                        val spawnId = marker.snippet
                        if (!spawnId.isNullOrBlank()) {
                            onSpawnSelected(spawnId)
                            true
                        } else false
                    }
                    render()
                }
            }
        }
    }

    fun update(route: List<ActivitySample>, spawns: List<NearbySpawn>, latitude: Double?, longitude: Double?, onSpawnSelected: (String) -> Unit) {
        this.route = route
        this.spawns = spawns
        this.latitude = latitude
        this.longitude = longitude
        this.onSpawnSelected = onSpawnSelected
    }

    fun render() {
        val currentMap = map ?: return
        if (!styleLoaded.get()) return
        currentMap.removeAnnotations()
        val routeCoordinates = route
            .filter { it.latitude.isFinite() && it.longitude.isFinite() }
            .sortedBy { it.sequence }
            .map { LatLng(it.latitude, it.longitude) }
        if (routeCoordinates.size >= 2) {
            currentMap.addPolyline(
                PolylineOptions().addAll(routeCoordinates).color(0xFF3B8F08.toInt()).width(5f),
            )
        }
        if (latitude != null && longitude != null && latitude!!.isFinite() && longitude!!.isFinite()) {
            val point = LatLng(latitude!!, longitude!!)
            currentMap.addMarker(MarkerOptions().position(point).title("Your last GPS fix"))
            if (!hasCentered) {
                currentMap.cameraPosition = CameraPosition.Builder().target(point).zoom(15.0).build()
                hasCentered = true
            }
        } else if (routeCoordinates.isNotEmpty() && !hasCentered) {
            currentMap.cameraPosition = CameraPosition.Builder().target(routeCoordinates.last()).zoom(15.0).build()
            hasCentered = true
        }
        spawns.filter { it.latitude.isFinite() && it.longitude.isFinite() }.forEach { spawn ->
            currentMap.addMarker(
                MarkerOptions()
                    .position(LatLng(spawn.latitude, spawn.longitude))
                    .title(spawn.item.replace('-', ' '))
                    .snippet(spawn.id),
            )
        }
    }

    fun onStart() { mapView?.onStart() }
    fun onResume() { mapView?.onResume() }
    fun onPause() { mapView?.onPause() }
    fun onStop() { mapView?.onStop() }
    fun onDestroy() {
        if (!destroyed.compareAndSet(false, true)) return
        mapView?.onDestroy()
        mapView = null
        map = null
        styleLoaded.set(false)
    }
}

private object StrideMapNetwork {
    @Volatile private var configured = false

    @Synchronized
    fun configure(context: Context) {
        if (configured) return
        MapLibre.getInstance(context.applicationContext)
        val cache = Cache(File(context.cacheDir, "stride_map_http_cache"), 100L * 1024L * 1024L)
        val client = OkHttpClient.Builder()
            .cache(cache)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder()
                    .header("User-Agent", "StrideAndroid/0.1.0 (com.stride.rpg)")
                    .build())
            }
            .build()
        HttpRequestImpl.setOkHttpClient(client)
        configured = true
    }
}
