# Stride

An Android fitness RPG: real activity grows a companion, unlocks collectibles, and powers friendly battles. Product rules are in [context.md](context.md); [todo.md](todo.md) tracks the full roadmap.

## Components

- `android/`: Kotlin/Compose application and UI state. Design guidance: `SKILLS/duolingo-DESIGN.md`; architecture guidance: `SKILLS/ANDROID-SKILL.md`.
- `backend/`: Go/Gin API and backend tests. See its README for supported routes and limitations.

The repository is under active implementation. A screen or endpoint scaffold does not imply that its corresponding roadmap feature is complete. Device validation, real movement tracking, and the full game loop require additional work.

## Backend verification

From `backend/`, run `go test -race ./...`. Tests exercise handlers without launching the application. Backend dependencies are pinned in `go.mod` and `go.sum`.

## Android handoff

Open the root Gradle project on the Android development device. Android build tools and SDK dependencies must be supplied there. Android builds, device tests, and application launches have not been performed in this workspace. Never commit `local.properties`, credentials, or signing keys.

## Contribution scope

Keep server-owned rewards and combat calculations out of client UI state. Record unfinished work honestly in the roadmap; do not mark device or deployment checks complete based on source inspection alone.
