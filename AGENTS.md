# Repository Guidelines

## Session Context & User Constraints

Stride is a native Android fitness RPG. Read `context.md` for product rules and `todo.md` for the roadmap; unchecked tasks may already have partial implementation. Verify source and test evidence before changing task status.

The user requested a main orchestrator with subagents and subsequently asked to **pause after current tasks finish**. Finish only in-flight changes and checks, then stop. Resume new implementation only when requested. An instruction to update documentation does not cancel the pause.

- Build, launch, and validate Android when the required SDK and device/emulator are available.
- Add and run meaningful backend tests; run Android validation when requested and supported by the environment.
- Ask before installing tools or frontend dependencies. Necessary backend dependencies are authorized; sandbox escalation may still require approval.
- Preserve user changes and coordinate file ownership between agents.

## Project Structure & Architecture

- `android/`: Kotlin/Compose app, StateFlow ViewModel, HTTP repository, Keystore token storage, foreground tracking, SQLite sample queue, and map/game screens.
- `backend/`: Go/Gin APIs, tests, PostgreSQL store, and migrations.
- `SKILLS/ANDROID-SKILL.md`: requested Android architecture guidance. Its referenced supplementary files are absent.
- `SKILLS/duolingo-DESIGN.md`: requested playful design reference; no root `design.md` exists.
- `assets/`: licensed companion artwork and attribution manifest.
- `docs/`: device acceptance checklist and demo script.

The server owns distance validation, rewards, inventory, claims, and combat. PostgreSQL currently persists a versioned JSONB aggregate under a row lock; this serializes requests. The normalized PostGIS schema is not the active runtime store. Do not describe the prototype as production-ready.

Latest backend work adds a durable battle action log, lenient optional telemetry (bad sensor readings are dropped, structural problems still 422), explicit `pending_sent` friend requests, derived character level, and completion tests for progression, combat, spawn gates, and friends. Android adds session-expiry sign-out, account sign-out that stops tracking while keeping the local trail, outbox recovery for rejected batches, MapLibre lifecycle replay, gated spawn taps, and a battle deadline countdown. Play Services activity transitions, JWT refresh/revocation, normalized persistence, pagination past the first page, and device acceptance remain open. Consult component READMEs before resuming.

## Development & Verification

From the repository root:

- `make test-backend`: backend suite with Go race detection.
- `make vet-backend`: Go static analysis.
- `STRIDE_TEST_DATABASE_URL`: enables optional PostgreSQL tests using isolated schemas; use a dedicated test database.

Earlier backend suites plus disposable PostgreSQL restart/rollback tests passed. The latest `make vet-backend` and `make test-backend` runs pass; PostgreSQL integration tests remain opt-in through `STRIDE_TEST_DATABASE_URL`. Recheck changed backend code; those results do not validate subsequent edits or Android behavior. Never infer device acceptance from source inspection.

## Style, Configuration & Assets

Use `gofmt` for Go and standard Kotlin formatting. Keep UI state separate from network and sensor effects. Test ownership, retries, concurrency, and failure recovery rather than mirroring implementation.

Android requires a reachable HTTPS API via `STRIDE_API_BASE_URL`. The user selected OpenStreetMap public tiles: retain attribution, app identification, caching, and no bulk/offline tile downloads. Standard OSM tiles require no API key.

Keep credentials, signing keys, and real route data out of Git. Preserve Twemoji attribution and license records when adapting artwork. Use concise imperative commit subjects; PRs should describe behavior, validation, remaining limitations, and relevant TODO items.
