# Android client

The client is a single Kotlin/Jetpack Compose app module. Screens collect `StrideViewModel` state with lifecycle awareness; the ViewModel calls the `StrideRepository` boundary, and `HttpStrideRepository` owns HTTP/JSON parsing. Session tokens are stored as AES-GCM ciphertext with the key in Android Keystore.

## API configuration

Set the deployed HTTPS API origin at Gradle configuration time:

```sh
STRIDE_API_BASE_URL=https://api.example.com gradle :android:assembleDebug
```

`STRIDE_API_BASE_URL` is also supported as an environment variable. The fallback URL is intentionally non-routable (`https://api.stride.example`); configure a real HTTPS endpoint before sign-in. The backend's default listener is plain HTTP, so expose it through a TLS-terminating reverse proxy for device use. The Android client rejects non-HTTPS API URLs.

Auth is wired to `POST /auth/register`, `POST /auth/login`, `GET /users/me`, `GET /characters/me`, `GET /characters/types`, and `POST /characters/select`, using the backend's `{error: string}` error body and bearer token. Activity tracking starts a backend session, records GPS in a foreground service, persists ordered telemetry in app-private SQLite before upload, retries pending batches, reconciles an uncertain upload through the server sequence cursor, and finishes only after pending points are acknowledged. Local GPS distance and server-verified distance are shown separately; only server awards change account XP. Pause and resume call the backend so distance across a pause is not credited.

Inventory/feed/upgrade/equipment, nearby spawn lookup/claim, friend search/requests, leaderboards, and turn-based battles now call backend APIs. The in-app map canvas still uses illustrative roads and pins; location, spawn, and claims come from device GPS and server responses rather than those drawing pins. Active battles support server-polled turns, action retries, and confirmed surrender. The opponent must open a shared battle code manually because there is no incoming battle list endpoint.

## Device validation still required

- Configure a reachable HTTPS endpoint and a certificate trusted by the test device.
- Verify registration, duplicate-name errors, login, app restart/session restoration, expired-token handling, and starter selection on a physical device.
- Verify permission rationale and test fine, approximate, denied, revoked, and notification-denied permission paths.
- Field-test foreground notification behavior, screen-off recording, pause/resume gap handling, cached/stale fixes, GPS accuracy filtering, missing location service, network loss during a batch, response loss after server commit, and retry after reconnect.
- Complete sensor-based movement classification and test slow cycling, stop-and-go travel, stationary drift, and unsupported/missing sensors.
- Verify safe stationary collection behavior on an actual route, including distance, proximity, level gates, and concurrent claim failures.
- Replace the illustrative map with the selected pedestrian-safe map provider and verify attribution, route placement, and safe spawn rendering.
- Validate friend requests and two-device battle invite/code sharing, acceptance, turn ownership, timeouts, reconnect, duplicate action retries, and surrender.
- Review typography scaling, TalkBack labels, keyboard/focus behavior, and contrast on small and large Android displays.
- Replace geometric buddy placeholders with art assets after recording their source, license, and attribution in the asset manifest.
- Add an incoming battle inbox when the backend offers a list endpoint; currently the challenger shares a code and the other player enters it manually.

Android build and device validation were intentionally not run in this workspace.
