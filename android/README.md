# Android client

The client is a single Kotlin/Jetpack Compose app module. Screens collect `StrideViewModel` state with lifecycle awareness; the ViewModel calls the `StrideRepository` boundary, and `HttpStrideRepository` owns HTTP/JSON parsing. Session tokens are stored as AES-GCM ciphertext with the key in Android Keystore.

## API configuration

Set the deployed HTTPS API origin at Gradle configuration time:

```sh
STRIDE_API_BASE_URL=https://api.example.com gradle :android:assembleDebug
```

`STRIDE_API_BASE_URL` is also supported as an environment variable. The fallback URL is intentionally non-routable (`https://api.stride.example`); configure a real HTTPS endpoint before sign-in. The backend's default listener is plain HTTP, so expose it through a TLS-terminating reverse proxy for device use. The Android client rejects non-HTTPS API URLs.

Auth is wired to `POST /auth/register`, `POST /auth/login`, `GET /users/me`, `GET /characters/me`, and `POST /characters/select`, using the backend's `{error: string}` error body and bearer token. Activity tracking starts a backend session, records GPS in a foreground service, persists ordered telemetry in app-private SQLite before upload, retries pending batches, reconciles an uncertain upload through the server sequence cursor, and finishes only after pending points are acknowledged. Local GPS distance and server-verified distance are shown separately; only server awards change account XP. Pause and resume call the backend so distance across a pause is not credited.

The trail map pins, inventory cards, duels, and crew rows remain explicitly marked preview content and are not yet connected to APIs.

## Device validation still required

- Configure a reachable HTTPS endpoint and a certificate trusted by the test device.
- Verify registration, duplicate-name errors, login, app restart/session restoration, expired-token handling, and starter selection on a physical device.
- Verify permission rationale and test fine, approximate, denied, revoked, and notification-denied permission paths.
- Field-test foreground notification behavior, screen-off recording, pause/resume gap handling, cached/stale fixes, GPS accuracy filtering, missing location service, network loss during a batch, response loss after server commit, and retry after reconnect.
- Complete sensor-based movement classification and test slow cycling, stop-and-go travel, stationary drift, and unsupported/missing sensors.
- Verify safe stationary collection behavior on an actual route; spawn and claim APIs are not yet wired in the Android client.
- Review typography scaling, TalkBack labels, keyboard/focus behavior, and contrast on small and large Android displays.
- Replace geometric buddy placeholders with art assets after recording their source, license, and attribution in the asset manifest.

Android build and device validation were intentionally not run in this workspace.
