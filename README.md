# Stride

Stride turns everyday walks, runs, and bike rides into progress for an animal companion. In this Android fitness RPG, players discover collectibles along their route, use what they find to build a companion's abilities, and bring those abilities into turn-based battles with friends.
<br>
[DEMO](https://drive.google.com/file/d/1mZOdtUSqKds8rOAdU78htD_53t1ByaLN/view?usp=drivesdk)

## Why Stride?

A fitness log tells you how far you went. Stride gives you a reason to take the next short walk. Rewards unlock at distance milestones, so a walk at your own pace can still earn something you can use. Personal finds appear near each player's route, which lets people who exercise together make progress independently.

## What players do

1. **Choose a companion.** Create an account and pick Moss the fox, Bramble the bear, or Pip the wolf.
2. **Record a trail.** Start a walk, run, or ride in **Trail**. Follow your route on the map and see both GPS distance and server-verified distance.
3. **Collect and grow.** Verified distance unlocks personal finds. Stop within a marker's claim radius to collect it. Feed your companion a Berry Bun for XP, equip armour and moves, or spend duplicate cards on upgrades.
4. **Play with friends.** Challenge a friend to a turn-based battle or compare progress on the fitness and combat leaderboards. Nearby map sharing is opt-in and shows approximate positions during active trails. Exact routes are visible only to their owners.

## See it in action

Use two phones with separate accounts. Start a walk on each phone and enable **Trail → Players nearby** to see each other's approximate positions. Once a Berry Bun appears, stop within range, claim it, and feed it to your companion. Add each other as friends, then start a battle to see how companion levels, armour, and equipped moves affect play. [Demo script](docs/demo.md)

The showcase preset gives each player a private Berry Bun after their first usable GPS fix. More berries unlock every **20 m walking**, **25 m running**, or **50 m cycling**. Finds appear within 15 m of a usable fix and require no venue-specific marker setup. To enable the preset, deploy the current backend revision with `SHOWCASE_ENABLED=true` and start new trails. [Hosted setup](backend/README.md#hosted-hackathon-showcase)

## How it's built

| Component | What it does |
| --- | --- |
| [Android](android/README.md) | Kotlin, Jetpack Compose, and MapLibre. A foreground service records GPS and motion samples, and a SQLite queue retries uploads after interruptions. |
| [Backend](backend/README.md) | A Go and Gin REST API checks GPS and motion samples for plausible distance and has the final say on rewards, claims, inventory, and battle outcomes. |
| PostgreSQL | Stores accounts, activities, and game state. The current implementation serializes updates to a single versioned record, which limits throughput as usage grows. |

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

## Tests and project status

```sh
make test-backend
make vet-backend
./gradlew :android:testDebugUnitTest :android:lintDebug
```

Set `STRIDE_TEST_DATABASE_URL` to a dedicated test database to include PostgreSQL integration tests. Stride is an MVP. Sensor checks estimate movement quality, and real-world GPS, screen-off tracking, and two-phone flows need field testing. [Device checklist](docs/device-validation.md) · [Product rules](context.md) · [Roadmap](todo.md)

The map uses OpenStreetMap tiles with in-app attribution. Companion portraits are based on Twemoji graphics licensed under CC BY 4.0. [Asset credits](assets/README.md)
