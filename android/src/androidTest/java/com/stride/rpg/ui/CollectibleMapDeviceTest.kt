package com.stride.rpg.ui

import android.graphics.PointF
import android.os.SystemClock
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stride.rpg.model.NearbySpawn
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class CollectibleMapDeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun tappingNativeMarkerOpensDetailsButLocationDotDoesNot() {
        val spawn = fixture.copy(longitude = 76.20065)
        var selected by mutableStateOf<String?>(null)
        rule.setContent {
            MaterialTheme {
                TrailMap(
                    route = emptyList(),
                    spawns = listOf(spawn),
                    currentLatitude = spawn.latitude,
                    currentLongitude = 76.2,
                    styleUrl = """{"version":8,"sources":{},"layers":[{"id":"background","type":"background","paint":{"background-color":"#eef0e8"}}]}""",
                    routeKey = "live:test",
                    live = true,
                    onSpawnSelected = { selected = it },
                    modifier = Modifier.fillMaxSize().testTag("trail-map"),
                )
                if (selected == spawn.id) {
                    CollectibleDetails(spawn, "active", 160, false, null, {}, { selected = null })
                }
            }
        }
        val ready = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Trail map ready")
        rule.waitUntil(10_000) { rule.onAllNodes(ready).fetchSemanticsNodes().isNotEmpty() }
        val map = AtomicReference<MapLibreMap>()
        rule.runOnIdle {
            requireNotNull(findMapView(rule.activity.window.decorView)).getMapAsync(map::set)
        }
        rule.waitUntil(10_000) { map.get() != null }
        rule.waitUntil(10_000) {
            rule.runOnIdle { map.get().cameraPosition.zoom >= 16.99 && map.get().markers.size == 1 }
        }
        val location = projectedPoint(map.get(), LatLng(spawn.latitude, 76.2))
        val collectible = projectedPoint(map.get(), LatLng(spawn.latitude, spawn.longitude))
        val markerOffset = 17f * rule.activity.resources.displayMetrics.density
        rule.onNodeWithTag("trail-map").performTouchInput { click(Offset(location.x, location.y)) }
        // MapLibre confirms single taps after Android's double-tap window.
        SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout().toLong() + 50)
        rule.runOnIdle { assertEquals(null, selected) }
        rule.onNodeWithTag("trail-map").performTouchInput { click(Offset(collectible.x, collectible.y - markerOffset)) }
        rule.waitUntil(5_000) { rule.runOnIdle { selected == spawn.id } }
        rule.onNodeWithText("Rare · Personal find").assertIsDisplayed()
        rule.runOnIdle { assertEquals(spawn.id, selected) }
    }

    @Test
    fun detailsChangeFromLockedToClaimableAndKeepFailedClaimVisible() {
        var spawn by mutableStateOf(fixture)
        var claims = 0
        var failure by mutableStateOf<String?>(null)
        var showDetails by mutableStateOf(false)
        rule.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    TextButton(onClick = { showDetails = true }) { Text("Open collectible") }
                    if (showDetails) {
                        CollectibleDetails(spawn, "active", 160, false, failure, {
                            claims++
                            failure = "Find already claimed."
                        }, { showDetails = false })
                    }
                }
            }
        }
        rule.onNodeWithText("Open collectible").performClick()
        rule.onNodeWithText("140 m of verified travel to unlock.").assertIsDisplayed()
        rule.onNodeWithText("Claim find").assertDoesNotExist()
        rule.runOnIdle {
            spawn = spawn.copy(preview = false, unavailableReason = "stop_required")
        }
        rule.onNodeWithText("Stop somewhere safe and wait for GPS to confirm.").assertIsDisplayed()
        rule.onNodeWithText("Claim find").assertDoesNotExist()
        rule.runOnIdle {
            spawn = spawn.copy(available = true, unavailableReason = null)
        }
        rule.onNodeWithText("Claim find").performClick()
        rule.onNodeWithText("Find already claimed.").assertIsDisplayed()
        rule.runOnIdle { assertEquals(1, claims) }
    }

    private fun projectedPoint(map: MapLibreMap, coordinates: LatLng): PointF =
        rule.runOnIdle { map.projection.toScreenLocation(coordinates) }

    private fun findMapView(view: View): MapView? = when (view) {
        is MapView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findMapView(view.getChildAt(it)) }
        else -> null
    }

    private val fixture = NearbySpawn(
        id = "rare-preview",
        item = "wind-dash",
        latitude = 10.5,
        longitude = 76.2,
        minUserLevel = 5,
        requiredDistanceM = 300,
        remaining = 1,
        locked = false,
        rarity = "rare",
        personal = true,
        available = false,
        unavailableReason = "distance_required",
        preview = true,
    )
}
