# Android client

The client is a single Kotlin/Jetpack Compose app module. Screens collect `StrideViewModel` state with lifecycle awareness; the ViewModel calls the `StrideRepository` boundary, and `HttpStrideRepository` owns HTTP/JSON parsing. Session tokens are stored as AES-GCM ciphertext with the key in Android Keystore.

## API configuration

Set the deployed HTTPS API origin at Gradle configuration time:

```sh
STRIDE_API_BASE_URL=https://api.example.com \
STRIDE_MAP_STYLE_URL=asset://stride_osm_style.json \
STRIDE_MAP_ATTRIBUTION="© OpenStreetMap contributors" \
gradle :android:assembleDebug
```

`STRIDE_API_BASE_URL`, `STRIDE_MAP_STYLE_URL`, and `STRIDE_MAP_ATTRIBUTION` are also supported as Gradle properties (`strideApiBaseUrl`, `strideMapStyleUrl`, and `strideMapAttribution`). Map style URLs are packaged into the client; use only provider-approved public client keys with relevant restrictions, never server secrets. The fallback API URL is intentionally non-routable (`https://api.stride.example`); configure a real HTTPS endpoint before sign-in. The backend's default listener is plain HTTP, so expose it through a TLS-terminating reverse proxy for device use. The release client requires HTTPS. See the USB testing instructions below for the debug loopback endpoint.

Auth is wired to `POST /auth/register`, `POST /auth/login`, `GET /users/me`, `GET /characters/me`, `GET /characters/types`, and `POST /characters/select`, using the backend's `{error: string}` error body and bearer token. A rejected token (401) clears the stored session and returns to sign-in; Home and the starter screen also offer SIGN OUT OF THIS ACCOUNT, which stops tracking and keeps the local trail for the same account. Activity tracking starts a backend session, records GPS in a foreground service, persists ordered telemetry in app-private SQLite before upload, retries pending batches, reconciles an uncertain upload through the server sequence cursor, and finishes only after pending points are acknowledged. Implausible optional telemetry and fixes the API structurally rejects are skipped and future points are renumbered from the server cursor so a trail can still finish. Local GPS distance and server-verified distance are shown separately; only server awards change account XP. Pause and resume call the backend so distance across a pause is not credited.

Inventory/feed/upgrade/equipment, nearby spawn lookup/claim, nearby-player presence, friend search/requests, leaderboards, the battle inbox, and turn-based battles call backend APIs. Nearby players appear on the map only while their activity is active and they have opted in; their pins are approximate, and exact routes remain private. Nearby players can be added as friends and challenged after accepting the request. Outgoing friend requests appear as SENT and accept states; locked or out-of-range map finds explain the requirement instead of opening a claim. Activity history and last-seven-day totals come from the server; route points are owner-only. MapLibre Native displays the actual GPS route and backend spawn coordinates, replaying the current lifecycle state so the first Trail visit renders. Its default style uses the OpenStreetMap public raster endpoint with visible attribution, an app-specific User-Agent, HTTP caching, and tile prefetch disabled. No offline tile packs are offered. Set a provider-specific style URL and matching attribution together when changing map providers. OpenStreetMap public tiles are best-effort and have no SLA; high-volume production use should select a suitable provider or self-host.

Local GPS routes and queued samples are scoped to the signed-in account. The current store retains up to 50 finished sessions for 90 days and caps each route/outbox at 20,000 points. Legacy v1 sessions without an owner are hidden after upgrade so they cannot cross account boundaries; an unfinished legacy session may need to be restarted.

Map integration follows the [MapLibre Android quickstart](https://maplibre.org/maplibre-native/android/examples/getting-started/) and the [OpenStreetMap tile usage policy](https://operations.osmfoundation.org/policies/tiles/).

Companion portraits are Twemoji assets, licensed CC BY 4.0; in-app credits link to the source and license. Active battles support server-polled turns, retry-safe actions, a turn-deadline countdown, and confirmed surrender. Challengers still share a battle code for another player to join.

## Device validation still required

- Configure a reachable HTTPS endpoint and a certificate trusted by the test device.
- Verify registration, duplicate-name errors, login, app restart/session restoration, expired-token handling, sign out/account switch, and starter selection on a physical device.
- Verify permission rationale and test fine, approximate, denied, revoked, and notification-denied permission paths.
- Field-test foreground notification behavior, screen-off recording, pause/resume gap handling, cached/stale fixes, GPS accuracy filtering, missing location service, network loss during a batch, response loss after server commit, and retry after reconnect.
- Field-test movement classification for slow cycling, stop-and-go travel, stationary drift, and unsupported/missing sensors.
- Verify safe stationary collection behavior on an actual route, including distance, proximity, level gates, and concurrent claim failures.
- Verify map style configuration, visible provider attribution, OSM tile cache behavior, pan/zoom request volume, route privacy, and safe spawn rendering on a device.
- Validate friend requests and two-device battle invite/code sharing, acceptance, turn ownership, timeouts, reconnect, duplicate action retries, and surrender.
- Review typography scaling, TalkBack labels, keyboard/focus behavior, and contrast on small and large Android displays.
- Verify activity recognition denial and unavailable sensors; GPS recording must continue without inventing movement data.
- Verify account switching does not reveal or upload another account's locally stored route.

For USB testing, start a local API bound to `127.0.0.1:18080` with a disposable database. From the repository root:

```sh
adb -d reverse tcp:18080 tcp:18080
./gradlew -PstrideApiBaseUrl=http://127.0.0.1:18080 :android:assembleDebug :android:assembleDebugAndroidTest :android:testDebugUnitTest :android:lintDebug
adb -d install -r android/build/outputs/apk/debug/android-debug.apk
adb -d install -r android/build/outputs/apk/androidTest/debug/android-debug-androidTest.apk
adb -d shell am instrument -w com.stride.rpg.test/androidx.test.runner.AndroidJUnitRunner
```

Debug builds allow HTTP only to loopback for this workflow. Release clients require HTTPS. To exercise the API smoke test as well, start the local backend with `SPAWN_SEED_FILE=config/spawns.thrissur.json` and the default 200 m radius. Add `-e strideUsbApi true` after `am instrument -w` to opt in. This test creates disposable accounts and uploads explicitly synthetic samples through the API. It does not alter the phone's GPS provider.

The Trail map follows fresh fixes and zooms in automatically. Panning suspends following until you tap **Follow location**. Past trails fit the route, and landscape places details beside the map. Tracking uses Fused Location Provider where available, with platform GPS as a fallback. Activity transitions supplement motion sensors where supported.

While recording, the first usable fix reveals a locked preview of the next distance reward. Tap a collectible to see its rarity and any remaining requirements. The server unlocks the reward at the activity milestone and checks proximity and a confirmed stop before accepting a claim.

Motion readings use the phone's linear acceleration sensor when available. Devices with only a raw accelerometer use gravity removal. GPS supplies distance, and the app uses steps, speed and activity transitions to interpret motion. A shake or tilt alone does not earn distance.
