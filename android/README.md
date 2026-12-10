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

`STRIDE_API_BASE_URL`, `STRIDE_MAP_STYLE_URL`, and `STRIDE_MAP_ATTRIBUTION` are also supported as Gradle properties (`strideApiBaseUrl`, `strideMapStyleUrl`, and `strideMapAttribution`). Map style URLs are packaged into the client; use only provider-approved public client keys with relevant restrictions, never server secrets. The fallback API URL is intentionally non-routable (`https://api.stride.example`); configure a real HTTPS endpoint before sign-in. The backend's default listener is plain HTTP, so expose it through a TLS-terminating reverse proxy for device use. The Android client rejects non-HTTPS API URLs.

Auth is wired to `POST /auth/register`, `POST /auth/login`, `GET /users/me`, `GET /characters/me`, `GET /characters/types`, and `POST /characters/select`, using the backend's `{error: string}` error body and bearer token. A rejected token (401) clears the stored session and returns to sign-in; Home and the starter screen also offer SIGN OUT OF THIS ACCOUNT, which stops tracking and keeps the local trail for the same account. Activity tracking starts a backend session, records GPS in a foreground service, persists ordered telemetry in app-private SQLite before upload, retries pending batches, reconciles an uncertain upload through the server sequence cursor, and finishes only after pending points are acknowledged. Implausible optional telemetry and fixes the API structurally rejects are skipped and future points are renumbered from the server cursor so a trail can still finish. Local GPS distance and server-verified distance are shown separately; only server awards change account XP. Pause and resume call the backend so distance across a pause is not credited.

Inventory/feed/upgrade/equipment, nearby spawn lookup/claim, friend search/requests, leaderboards, the battle inbox, and turn-based battles call backend APIs. Outgoing friend requests appear as SENT and accept states; locked or out-of-range map finds explain the requirement instead of opening a claim. Activity history and last-seven-day totals come from the server; route points are owner-only. MapLibre Native displays the actual GPS route and backend spawn coordinates, replaying the current lifecycle state so the first Trail visit renders. Its default style uses the OpenStreetMap public raster endpoint with visible attribution, an app-specific User-Agent, HTTP caching, and tile prefetch disabled. No offline tile packs are offered. Set a provider-specific style URL and matching attribution together when changing map providers. OpenStreetMap public tiles are best-effort and have no SLA; high-volume production use should select a suitable provider or self-host.

Local GPS routes and queued samples are scoped to the signed-in account. The current store retains up to 50 finished sessions for 90 days and caps each route/outbox at 20,000 points. Legacy v1 sessions without an owner are hidden after upgrade so they cannot cross account boundaries; an unfinished legacy session may need to be restarted.

Map integration follows the [MapLibre Android quickstart](https://maplibre.org/maplibre-native/android/examples/getting-started/) and the [OpenStreetMap tile usage policy](https://operations.osmfoundation.org/policies/tiles/).

Companion portraits are Twemoji assets, licensed CC BY 4.0; in-app credits link to the source and license. Active battles support server-polled turns, retry-safe actions, a turn-deadline countdown, and confirmed surrender. Challengers still share a battle code for another player to join.

## Device validation still required

- Configure a reachable HTTPS endpoint and a certificate trusted by the test device.
- Verify registration, duplicate-name errors, login, app restart/session restoration, expired-token handling, sign out/account switch, and starter selection on a physical device.
- Verify permission rationale and test fine, approximate, denied, revoked, and notification-denied permission paths.
- Field-test foreground notification behavior, screen-off recording, pause/resume gap handling, cached/stale fixes, GPS accuracy filtering, missing location service, network loss during a batch, response loss after server commit, and retry after reconnect.
- Complete sensor-based movement classification and test slow cycling, stop-and-go travel, stationary drift, and unsupported/missing sensors.
- Verify safe stationary collection behavior on an actual route, including distance, proximity, level gates, and concurrent claim failures.
- Verify map style configuration, visible provider attribution, OSM tile cache behavior, pan/zoom request volume, route privacy, and safe spawn rendering on a device.
- Validate friend requests and two-device battle invite/code sharing, acceptance, turn ownership, timeouts, reconnect, duplicate action retries, and surrender.
- Review typography scaling, TalkBack labels, keyboard/focus behavior, and contrast on small and large Android displays.
- Verify activity recognition denial and unavailable sensors; GPS recording must continue without inventing movement data.
- Verify account switching does not reveal or upload another account's locally stored route.

Android build and device validation were intentionally not run in this workspace.
