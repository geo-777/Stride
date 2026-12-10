package com.stride.rpg.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.io.File
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.stride.rpg.data.ActivitySample
import com.stride.rpg.model.NearbySpawn
import com.stride.rpg.model.NearbyPlayer
import com.stride.rpg.model.itemDisplayName
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.Icon
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.annotations.Polyline
import org.maplibre.android.annotations.PolylineOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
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
    players: List<NearbyPlayer> = emptyList(),
    currentLatitude: Double?,
    currentLongitude: Double?,
    styleUrl: String,
    routeKey: String,
    live: Boolean,
    onSpawnSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val controller = remember(context, lifecycle, styleUrl) { TrailMapController(context, lifecycle, styleUrl, onSpawnSelected) }

    val mapStatus = if (controller.ready) "Trail map ready" else "Loading trail map"
    Box(modifier.clip(RoundedCornerShape(22.dp)).semantics { stateDescription = mapStatus }) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { controller.createView() },
            update = {
                controller.update(route, spawns, players, currentLatitude, currentLongitude, routeKey, live, onSpawnSelected)
                controller.render()
            },
        )
        Button(
            onClick = controller::recenter,
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
            enabled = route.isNotEmpty() || (currentLatitude != null && currentLongitude != null),
        ) { Text(if (live) "Follow location" else "Fit route") }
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
    private val viewContext: Context,
    private val lifecycle: Lifecycle,
    private val styleUrl: String,
    onSpawnSelected: (String) -> Unit,
) {
    private val appContext = viewContext.applicationContext
    var ready by mutableStateOf(false)
        private set
    private var locationSource: GeoJsonSource? = null
    private val collectibleIcons = mutableMapOf<CollectibleMarker, Icon>()
    private var playerIcon: Icon? = null
    private val destroyed = AtomicBoolean(false)
    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var started = false
    private var resumed = false
    private var route: List<ActivitySample> = emptyList()
    private var spawns: List<NearbySpawn> = emptyList()
    private var players: List<NearbyPlayer> = emptyList()
    private var latitude: Double? = null
    private var longitude: Double? = null
    private var onSpawnSelected: (String) -> Unit = onSpawnSelected
    private val camera = MapCameraPolicy()
    private var live = true
    private var renderedRoute: List<ActivitySample>? = null
    private var routeCoordinates = emptyList<LatLng>()
    private var routeLine: Polyline? = null
    private var renderedSpawns = emptyList<SpawnAnnotation>()
    private var renderedPlayers = emptyList<NearbyPlayer>()
    private var collectibleMarkers = emptyList<Marker>()
    private var playerMarkers = emptyList<Marker>()
    private var renderedPoint: MapPoint? = null

    private data class SpawnAnnotation(
        val id: String,
        val item: String,
        val point: MapPoint,
        val appearance: CollectibleMarker,
    )

    fun createView(): MapView {
        StrideMapNetwork.configure(appContext)
        // TextureView avoids SurfaceView blank/clipping failures inside LazyColumn across devices.
        val options = MapLibreMapOptions.createFromAttributes(viewContext).apply {
            textureMode(true)
            prefetchZoomDelta = 0
        }
        return MapView(viewContext, options).also { view ->
            destroyed.set(false)
            mapView = view
            camera.recenter()
            renderedRoute = null
            routeCoordinates = emptyList()
            routeLine = null
            renderedSpawns = emptyList()
            renderedPlayers = emptyList()
            collectibleMarkers = emptyList()
            playerMarkers = emptyList()
            renderedPoint = null
            view.doOnLayout { render() }
            view.onCreate(null)
            // MapLibre only renders between onStart and onStop. Navigating to the
            // Trail happens after ON_RESUME, so replay the current state here.
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) onStart()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onResume()
            view.getMapAsync { readyMap ->
                if (destroyed.get()) return@getMapAsync
                map = readyMap
                readyMap.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) camera.gesture()
                }
                val style = Style.Builder()
                if (styleUrl.startsWith("{")) style.fromJson(styleUrl) else style.fromUri(styleUrl)
                readyMap.setStyle(style) { loadedStyle ->
                    if (destroyed.get()) return@setStyle
                    locationSource = GeoJsonSource("stride-location").also(loadedStyle::addSource)
                    loadedStyle.addLayer(CircleLayer("stride-location-dot", "stride-location").withProperties(
                        circleColor(0xFF1976D2.toInt()),
                        circleRadius(7f),
                        circleStrokeColor(0xFFFFFFFF.toInt()),
                        circleStrokeWidth(2.5f),
                    ))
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
                    ready = true
                    render()
                }
            }
        }
    }

    fun update(route: List<ActivitySample>, spawns: List<NearbySpawn>, players: List<NearbyPlayer>, latitude: Double?, longitude: Double?, routeKey: String, live: Boolean, onSpawnSelected: (String) -> Unit) {
        camera.select(routeKey)
        this.live = live
        this.route = route
        this.spawns = spawns
        this.players = players
        this.latitude = latitude
        this.longitude = longitude
        this.onSpawnSelected = onSpawnSelected
    }

    fun recenter() {
        camera.recenter()
        render()
    }

    fun render() {
        val currentMap = map ?: return
        if (!ready || destroyed.get()) return
        if (renderedRoute != route) {
            routeCoordinates = route
                .filter { MapPoint(it.latitude, it.longitude).isValid }
                .sortedBy { it.sequence }
                .map { LatLng(it.latitude, it.longitude) }
            routeLine?.let(currentMap::removePolyline)
            routeLine = if (routeCoordinates.size >= 2) {
                currentMap.addPolyline(PolylineOptions().addAll(routeCoordinates).color(0xFF3B8F08.toInt()).width(5f))
            } else null
            renderedRoute = route
        }
        val point = latitude?.let { lat -> longitude?.let { MapPoint(lat, it) } }?.takeIf { it.isValid }
        if (renderedPoint != point) {
            val feature = point?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) }
            locationSource?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(feature)))
            renderedPoint = point
        }
        // Readiness changes and GPS updates must not recreate collectible annotations.
        val spawnAnnotations = spawns.mapNotNull { spawn ->
            val coordinate = MapPoint(spawn.latitude, spawn.longitude)
            if (coordinate.isValid) SpawnAnnotation(spawn.id, spawn.item, coordinate, spawn.marker()) else null
        }.sortedBy { it.id }
        if (renderedSpawns != spawnAnnotations) {
            currentMap.removeAnnotations(collectibleMarkers)
            collectibleMarkers = currentMap.addMarkers(spawnAnnotations.map { annotation ->
                val icon = collectibleIcons.getOrPut(annotation.appearance) {
                    IconFactory.getInstance(appContext)
                        .fromBitmap(annotation.appearance.bitmap(appContext.resources.displayMetrics.density))
                }
                MarkerOptions().position(LatLng(annotation.point.latitude, annotation.point.longitude))
                    .icon(icon).title(itemDisplayName(annotation.item)).snippet(annotation.id)
            })
            renderedSpawns = spawnAnnotations
        }
        val playerAnnotations = players.filter { MapPoint(it.latitude, it.longitude).isValid }.sortedBy { it.id }
        if (renderedPlayers != playerAnnotations) {
            currentMap.removeAnnotations(playerMarkers)
            val icon = playerIcon ?: IconFactory.getInstance(appContext)
                .fromBitmap(playerPinBitmap(appContext.resources.displayMetrics.density))
                .also { playerIcon = it }
            playerMarkers = currentMap.addMarkers(playerAnnotations.groupBy { MapPoint(it.latitude, it.longitude) }.map { (point, group) ->
                val title = if (group.size == 1) "${group[0].username} · Level ${group[0].level}" else "${group.size} nearby players"
                MarkerOptions().position(LatLng(point.latitude, point.longitude)).icon(icon).title(title)
            })
            renderedPlayers = playerAnnotations
        }
        val target = if (live) point else routeCoordinates.lastOrNull()?.let { MapPoint(it.latitude, it.longitude) }
        val view = mapView ?: return
        if (view.width > 0 && view.height > 0 && target != null && camera.shouldCenter(target, live)) {
            val distinct = routeCoordinates.distinct()
            if (!live && distinct.size >= 2) {
                val padding = (32 * appContext.resources.displayMetrics.density).toInt().coerceAtMost(minOf(view.width, view.height) / 4)
                val bounds = runCatching { LatLngBounds.Builder().includes(distinct).build() }.getOrNull()
                if (bounds != null) {
                    currentMap.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, padding))
                } else {
                    currentMap.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(target.latitude, target.longitude)).zoom(17.0).build()
                }
            } else {
                currentMap.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(target.latitude, target.longitude)).zoom(17.0).build()
            }
        }
    }

    fun onStart() {
        val view = mapView ?: return
        if (started) return
        view.onStart()
        started = true
    }
    fun onResume() {
        val view = mapView ?: return
        if (resumed) return
        onStart()
        view.onResume()
        resumed = true
    }
    fun onPause() {
        if (!resumed) return
        mapView?.onPause()
        resumed = false
    }
    fun onStop() {
        onPause()
        if (!started) return
        mapView?.onStop()
        started = false
    }
    fun onDestroy() {
        if (!destroyed.compareAndSet(false, true)) return
        onStop()
        mapView?.onDestroy()
        mapView = null
        map = null
        ready = false
        locationSource = null
        collectibleIcons.clear()
        playerIcon = null
    }

    private fun playerPinBitmap(density: Float): Bitmap {
        val size = (28 * density).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(center, center, center * 0.85f, paint)
        paint.color = 0xFF3B8F08.toInt()
        canvas.drawCircle(center, center, center * 0.65f, paint)
        return bitmap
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
