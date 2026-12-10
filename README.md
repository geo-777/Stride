# Stride

Stride is a native Android fitness RPG built for a hackathon. Walk, run, or cycle to discover collectibles, level up an animal companion, and challenge friends to turn-based battles. A short outing gives players a goal beyond logging distance.

## How it works

1. **Choose a companion.** Create an account and pick Moss the fox, Bramble the bear, or Pip the wolf.
2. **Record a trail.** Start a walk, run, or ride in **Trail**. Follow your route on the map and see both GPS distance and server-verified distance.
3. **Collect and progress.** Verified distance unlocks personal finds. Stop within a marker's claim radius to collect it. Feed your companion, equip armour and moves, or spend duplicate cards on upgrades.
4. **Play with friends.** Opt in to appear as an approximate pin to other nearby active players. Add friends, compare fitness and combat leaderboards, and challenge friends to battles. Only you can view your exact routes.

## Build and install Android

Use Android Studio or the Gradle wrapper with JDK 17 or 21 and Android SDK 35. The app runs on Android 8.0 (API 26) or later.

From the repository root, build a debug APK pointing to the Stride API. Replace the URL for a different deployment.

```sh
./gradlew -PstrideApiBaseUrl=https://stride-4cso.onrender.com :android:assembleDebug
adb install -r android/build/outputs/apk/debug/android-debug.apk
```

Connect a phone with USB debugging enabled or start an emulator before running the install command. See the [Android guide](android/README.md) for local API access over USB and device testing.

## Run the backend

The API requires Go 1.26 and a PostgreSQL database. Set `DATABASE_URL` to a database connection string and `JWT_SECRET` to a random secret of at least 32 characters in your environment, then run the following from the repository root.

```sh
cd backend
go run ./cmd/api
```

The API applies its state-store migration at startup. Check it with `curl -fsS http://localhost:8080/healthz`. Keep database credentials and signing secrets outside Git. See the [backend guide](backend/README.md) for configuration and API routes.

## Hackathon showcase

Deploy the current backend revision with `SHOWCASE_ENABLED=true`. Each player gets a private Berry Bun after their first usable GPS fix while recording. More berries unlock after every **20 m walking**, **25 m running**, or **50 m cycling**. The preset puts finds within 15 m of a usable fix and works without a public spawn seed file.

For a two-phone demo, use separate accounts, enable sharing under **Trail → Players nearby** on both phones, and start new trails. Stop to claim a berry, then open the inventory to feed your companion. Players within 2 km can see one another once their recent, accurate fixes sync. [Hosted setup](backend/README.md#hosted-hackathon-showcase) · [Demo script](docs/demo.md)

## Architecture

| Component | What it does |
| --- | --- |
| [Android](android/README.md) | Kotlin, Jetpack Compose, and MapLibre. A foreground service records GPS and motion samples, and an app-private SQLite queue retries uploads after interruptions. |
| [Backend](backend/README.md) | Go and Gin REST API. Validates recorded distance and owns XP, collectibles, inventory, leaderboards, and battle results. |
| PostgreSQL | Persists game state in a versioned JSONB record. A row lock serializes updates across API instances. This design suits the MVP and limits throughput as usage grows. |

## Tests and project status

```sh
make test-backend
make vet-backend
./gradlew :android:testDebugUnitTest :android:lintDebug
```

Set `STRIDE_TEST_DATABASE_URL` to a dedicated test database to include PostgreSQL integration tests. Stride is an MVP. Sensor checks estimate movement quality, and real-world GPS, screen-off tracking, and two-phone flows need field testing. [Device checklist](docs/device-validation.md) · [Product rules](context.md) · [Roadmap](todo.md)

The map uses OpenStreetMap tiles with in-app attribution. Companion portraits are based on Twemoji graphics licensed under CC BY 4.0. [Asset credits](assets/README.md)
