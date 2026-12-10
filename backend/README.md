# Stride API

Go + Gin backend prototype. The API requires PostgreSQL at startup and persists state through the versioned state store. It does not start in volatile in-memory mode.

## Run

Set a random signing key of at least 32 bytes, then run from `backend/`:

```sh
export JWT_SECRET='replace-with-a-random-secret-at-least-32-bytes'
export DATABASE_URL='postgres://stride:password@localhost:5432/stride?sslmode=disable'
go run ./cmd/api
```

The API listens at `:8080` by default; set `HTTP_ADDR` to change it. `GET /healthz` is public. Protected routes require `Authorization: Bearer <token>`. Tokens are HMAC-SHA256 signed and expire after 24 hours. Configure the Android base URL per build/device; do not hardcode a production secret or emulator-only host.

## Tests

Run backend tests only with `go test ./...`; `go test -race ./...` checks concurrent claims and state access. Set `STRIDE_TEST_DATABASE_URL` to run the optional isolated PostgreSQL integration test. The suite covers authentication, authorization, activity sequencing/reward dedupe, pause/resume, concurrent spawn claims, inventory upgrades, social privacy, battle actions, and state restoration.

## Current API

- `POST /auth/register`, `POST /auth/login`
- `GET /users/me`, `GET /users/search?q=...`, `GET /users/{id}` (public progression only)
- `POST /friends/request`, `POST /friends/{requesterID}/accept`, `POST /friends/{requesterID}/reject`, `GET /friends`
- `GET /leaderboards?type=fitness|combat&scope=all|friends&limit=20`
- `GET /characters/types`, `POST /characters/select`, `GET /characters/me`
- `POST /activities/start`, `POST /activities/{id}/samples`, `POST /activities/{id}/pause`, `POST /activities/{id}/resume`, `POST /activities/{id}/finish`, `GET /activities`, `GET /activities/{id}/route`, `GET /activities/stats/weekly`, `GET /users/{id}/activities`
- `GET /spawns/nearby?latitude=...&longitude=...`, `POST /spawns/{id}/claim`
- `GET /inventory`, `POST /characters/feed`, `POST /inventory/{item}/upgrade`
- `POST /characters/equip`, `POST /characters/moves`
- `POST /battles`, `POST /battles/{id}/accept`, `POST /battles/{id}/actions`, `POST /battles/{id}/surrender`, `GET /battles`, `GET /battles/{id}`

All error responses use `{ "error": "..." }`. Activity sample batches accept up to 500 ordered points with `sequence`, RFC3339 `timestamp`, `latitude`, `longitude`, and `accuracy_m`; optional evidence fields are `motion` (`walking|running|cycling|vehicle|unknown`), `steps_delta`, `speed_mps`, `accel_rms`, and `gyro_rms`. Structural problems (bad sequence, out-of-range coordinates, a future or stale timestamp, `accuracy_m > 100`) reject the batch with `422`. Out-of-range optional telemetry (`steps_delta` outside 0-200, `speed_mps` outside 0-80, sensor RMS outside 0-100) is dropped from the stored point instead of rejecting the batch, so one bad reading cannot wedge a client outbox. The initial point establishes a GPS anchor; subsequent plausible segments (at most 12 m/s and at most 50 m accuracy) contribute distance. Vehicle/mode mismatch and implausible signal samples are excluded and identified in `excluded_samples`. Crossing mode milestones grants one deduplicated entitlement from the configured reward rotation (`MILESTONE_REWARD_ROTATION`), defaulting to snack, armour, and move cards. Pause/resume resets the GPS anchor. Segments spanning more than 30 seconds are excluded as `tracking_gap` rather than inventing a route across missing fixes. Stationary drift within the GPS accuracy envelope is excluded when reported speed is below 0.3 m/s (or inferred speed is below 0.3 m/s when unavailable). A zero-step sensor window alone no longer rejects otherwise plausible walking/running. The API reports `stationary_ready` based on recent accurate fixes at no more than 0.5 m/s, with no positive step evidence; spawn claims require the server-observed stop. Signals are coarse anti-abuse evidence, not proof of human movement. Client telemetry remains spoofable.

## Persistence and feature gaps

At startup, the server requires `DATABASE_URL`, opens PostgreSQL, and applies the idempotent state-store migration. Each auth/protected request loads state and runs inside a PostgreSQL transaction; successful mutations commit, while rejected requests roll back. The current implementation stores application state as a versioned JSONB aggregate in the singleton `stride_state` row, including bcrypt password hashes (never plaintext passwords) and bounded private route history (90 days, 20,000 points per activity, 100,000 per user, 500 activities per user). The row lock serializes requests across API instances and creates a single-writer bottleneck, so this is a prototype persistence layer rather than the final normalized/PostGIS architecture. `migrations/001_initial.sql` remains the planned relational schema and is not applied by the current server; `migrations/002_state_store.sql` is the active migration. The PostgreSQL integration test uses a random isolated schema and drops it on completion; set `STRIDE_TEST_DATABASE_URL` to a dedicated test database to run it. Exact route points are returned only to the owner through the paginated route endpoint; friend summaries round distance/duration and omit coordinates.

`AddSpawn` is an operator-side method for loading map markers; the API process loads a JSON array from `SPAWN_SEED_FILE`. `config/spawns.thrissur.json` provides three public test markers around Swaraj Round. As requested, markers are gameplay coordinates and may be on roads or inaccessible ground: they are remotely claimable, not navigation destinations. The legacy `vetted` metadata is optional and is not an access guarantee. `CLAIM_RADIUS_M` defaults to 200 metres and accepts 25–500; the nearby response includes `claim_radius_m` for matching client gates. There is intentionally no public spawn creation route. Claims enforce active activity ownership, recent stationary GPS, level/distance, proximity, per-user uniqueness, and capacity. Card upgrades, food consumption, and battle actions require `Idempotency-Key` values of 8-128 characters; repeat keys are rejected without repeating the mutation. Battles require an accepted friendship. `GET /friends` returns `friends`, `pending_received`, and `pending_sent` with levels so the client can show outgoing requests without a duplicate 409. `GET /battles` returns only participant records in stable newest-first pages; `GET /battles/{id}` provides the authoritative snapshot for reconnect/polling.

Battles snapshot starter, character progression, equipment, and moves when accepted. Base stats vary by starter, and equipped armour/moves adjust defense/attack. Turns alternate with 100+ starter-based HP, 5 energy, and `strike`/`heavy`/`guard` actions. The current actor has 20 seconds; timeout awards the battle to the other player. Every resolved action is appended to the battle's `actions` log, which is persisted with HP, energy, status, and winner. `GET /battles/{id}` returns the authoritative snapshot for reconnect/polling. Ranked matchmaking and WebSockets remain future work.

`GET /characters/me` derives the character level from character XP using the same curve as combat stats, so food and activity progression are reflected consistently. Milestone rewards create private, one-hour map collectibles randomly placed within half the configured claim radius of the last fix, so a stopped player can collect without approaching the marker. Placement handles the antimeridian and poles and requires no seed file. The samples response separates `spawns_created` (IDs to refresh on the map) from `items_awarded` (direct inventory fallback if randomness is unavailable). Personal claims are tied to the earning activity. Finishing that activity settles any unclaimed or expired personal entitlements into inventory once, so users do not lose earned rewards. Claimed public markers disappear for the claimant while remaining visible to others until shared capacity runs out. Without a seed file there are no initial public markers, but personal milestones still spawn. See `config/thrissur-review.md` for test marker sources and limitations.
