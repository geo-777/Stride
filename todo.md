# Fitness RPG — Development TODO

Use this as the implementation checklist. P0 = essential demo; P1 = important if time permits; P2 = stretch. Assumption: four developers, 24 hours; adjust after confirming team and event duration. See `context.md` for rules and architecture.

## Implementation status

Backend behavior is covered by automated tests, including race checks and PostgreSQL store integration. Android source is implemented incrementally but has not been built, launched, or tested in this workspace. Device, deployment, sensor validation, and demo acceptance tasks remain open. Runtime persistence currently uses a versioned PostgreSQL JSONB aggregate; the normalized PostGIS schema remains a future migration path.

## 0. Setup and decisions (P0)

- [ ] Confirm team size, event duration and allowed prebuilt dependencies.
- [ ] Finalize project name and art direction.
- [ ] Choose 3 starters, base stats and classes.
- [ ] Agree XP curves, activity multipliers, spawn milestones, rarity gates and upgrade costs.
- [ ] Agree combat turn rules, move definitions, damage formula and timeout behaviour.
- [ ] Choose map tile provider, hosting and supported Android versions.
- [ ] Create repository, branches and environment configuration templates.
- [x] Initialize Kotlin/Compose project and backend Go/Gin project.
- [ ] Set up PostgreSQL/PostGIS and migrations; seed starters/items.
- [ ] Define API payloads, units, error responses, auth and idempotency conventions.
- [ ] Prepare original/licensed character and item assets.

## 1. Authentication and onboarding (P0)

- [ ] Create users and token/session schema.
- [x] Implement register/login and authentication middleware.
- [ ] Implement secure password hashing and token storage/expiry.
- [ ] Build login and registration screens.
- [ ] Build starter character selection.
- [ ] Initialize user and character at level 0 atomically.
- [x] Implement profile and character fetch APIs.
- [ ] Implement navigation and authenticated application state.
- [x] Test duplicate registration and duplicate starter selection.

## 2. Activity tracking (P0)

- [ ] Request runtime location and activity permissions in context.
- [ ] Implement Fused Location Provider updates.
- [ ] Implement foreground location service and persistent activity notification.
- [ ] Support walking, running and cycling mode selection.
- [ ] Implement start/pause/resume/finish and session state persistence.
- [ ] Calculate distance, duration and pace; filter poor GPS accuracy and stationary drift.
- [ ] Build live activity screen with route and statistics.
- [x] Create activity session/sample APIs with ordered sequence numbers.
- [ ] Batch samples and retry without double counting.
- [x] Implement server-side validated distance accumulation.
- [x] Implement idempotent finish and activity summary.
- [ ] Test screen-off tracking, denied permissions and temporary disconnection.

## 3. Activity recognition and anti-cheat (P0)

- [ ] Integrate Android Activity Recognition Transition API where supported.
- [ ] Capture accelerometer and gyroscope signals in bounded windows.
- [ ] Integrate step detector/counter if available.
- [ ] Combine motion classification, GPS speed/accuracy and selected mode.
- [ ] Flag implausible jumps, timestamps, speed and conflicting movement signals.
- [ ] Pause reward accumulation for suspected vehicle/ambiguous segments; show reason.
- [x] Validate sample sequence and eligibility on backend.
- [ ] Test real walking, running, cycling, car/bus travel, stationary drift and mode transitions.
- [ ] Document false positives, unsupported devices and limitations; do not claim perfect verification.

## 4. Map and spawn engine (P0/P1)

- [ ] Integrate MapLibre and licensed/attributed map tiles.
- [ ] Display live position and recorded route.
- [ ] Create PostGIS spawn table and spatial index.
- [ ] Seed safe pedestrian-accessible demo locations.
- [ ] Implement nearby spawns API with ownership, expiry and eligibility filters.
- [ ] Generate personal spawn entitlement at each verified distance threshold, once per milestone.
- [ ] Place personal rewards safely or fall back to non-location activity reward.
- [ ] Render collectible markers, rarity and locked states.
- [ ] Implement claim API: active verified distance, level, proximity, expiry, capacity and ownership.
- [ ] Use transactions and uniqueness constraints to prevent duplicate and concurrent claims.
- [ ] Refresh map and inventory after claims; remove expired items.
- [ ] Add discovery notification/audio or haptics; avoid screen interaction while moving.
- [ ] Test distance thresholds, out-of-range claims and retry safety.
- [ ] (P1) Implement shared public spawns and server-side expiry.
- [ ] (P1) Implement limited-capacity shared drops and test two concurrent claims.

## 5. Inventory and progression (P0)

- [ ] Seed food types, armour cards and move cards with rarity and requirements.
- [ ] Implement user XP and character XP calculation with deduplicated transactions.
- [ ] Implement level threshold evaluation and unlocks.
- [x] Implement inventory fetch and quantity accounting.
- [x] Implement food consumption and character XP grant atomically.
- [x] Implement first-card unlock and duplicate-card upgrades.
- [x] Implement armour slots, move slots and ownership/level checks.
- [x] Implement derived combat stats.
- [ ] Build character dashboard with XP bars and stats.
- [ ] Build inventory, feed, upgrade, equip and move-selection screens.
- [ ] Test insufficient cards/food, invalid slots, simultaneous upgrades and repeated XP awards.

## 6. Combat (P0)

- [ ] Define turn-based rules, HP, energy, actions and effects.
- [x] Implement deterministic server-authoritative battle state machine.
- [x] Implement battle create/accept with loadout snapshots.
- [x] Implement action submission with turn, participant and energy validation.
- [ ] Resolve attack, guard and special moves; regenerate energy.
- [ ] Persist battle state, actions and winner.
- [ ] Implement REST polling fallback and authenticated WebSocket updates if feasible.
- [x] Handle duplicate actions, timeout, surrender and reconnect.
- [ ] Build battle invite, arena, move buttons, HP/energy indicators and result screens.
- [ ] Test two users on two devices, including invalid moves and reconnect.

## 7. Friends and leaderboards (P1)

- [ ] Implement user search and profile viewing.
- [x] Implement send/accept/reject friend requests and friendship constraints.
- [ ] Build friends list and friend challenge flow.
- [x] Implement fitness XP leaderboard and combat leaderboard.
- [ ] Build leaderboard UI and friend-only filtering.
- [ ] Add public activity summaries without exposing exact live locations or home endpoints.
- [ ] Test authorization and privacy boundaries.

## 8. UI, assets and polish (P1)

- [ ] Build reusable Compose components and consistent navigation.
- [ ] Prepare 3 starter sprites, 3 food icons, 4 armour types and 6 moves.
- [ ] Display user level, companion and weekly activity dashboard.
- [ ] Build activity history and route summary.
- [ ] Add lightweight collectible and upgrade animations.
- [ ] Add loading, empty, error and offline states.
- [ ] Verify readability, accessibility and safe stationary interaction.

## 9. Security, testing and deployment (P0)

- [ ] Verify authentication and ownership on all protected routes.
- [ ] Test concurrent claims, XP deduplication, nonnegative inventory and combat actions.
- [ ] Verify location privacy, permission handling and safe spawn placement.
- [ ] Configure HTTPS, secrets, database access and migration execution.
- [ ] Deploy backend and confirm connectivity from both Android devices.
- [ ] Build and install release/demo APK.
- [ ] Perform complete onboarding → activity → collection → upgrade → battle smoke test.
- [ ] Prepare demo seed accounts and deterministic test spawns.
- [ ] Prepare clearly labelled simulated GPS fallback; disable in production.
- [ ] Prepare pitch: problem, gameplay loop, differentiation, technology, safety and limitations.
- [ ] Rehearse end-to-end demo and backup recording if allowed.

## 10. Stretch goals (P2 — only after P0 works)

- [ ] Character visual evolution and branching skill trees.
- [ ] Personalized daily/weekly quests with rest-friendly goals.
- [ ] Virtual expeditions for low-density regions.
- [ ] Contested legendary events: activity qualification then balanced combat.
- [ ] Community boss raids with collective distance goals.
- [ ] Ranked matchmaking with power brackets and rating updates.
- [ ] Crafting, trading, guilds, seasonal events and cosmetics.

## Parallel work distribution

| Owner       | Responsibility  | Deliverable                                                   |
| ----------- | --------------- | ------------------------------------------------------------- |
| Developer 1 | Android UI      | Onboarding, home, character, inventory, arena/social UI       |
| Developer 2 | GPS/map/sensors | Live activity, classification, map and collection interaction |
| Developer 3 | Core backend    | Auth, schema, activity validation, spawn engine, inventory/XP |
| Developer 4 | Multiplayer     | Combat engine, synchronization, friends and leaderboard       |

## Suggested 24-hour milestones

| Hours | Target                                                             |
| ----- | ------------------------------------------------------------------ |
| 0–2   | Rules, schema, API contracts, UI/navigation and setup              |
| 2–6   | Authentication, starter selection, GPS recording, backend skeleton |
| 6–10  | Distance validation, map, spawn claim and inventory                |
| 10–14 | XP, feeding, item upgrades and combat engine                       |
| 14–18 | Two-device combat, public spawn and friends if feasible            |
| 18–21 | Integration, core-loop test, feature freeze                        |
| 21–23 | Bug fixes, field tests, polish and deployment                      |
| 23–24 | Demo rehearsal and pitch                                           |

## Critical path

Setup → Auth/starter + GPS (parallel) → Validated distance → Spawn/claim → Inventory/XP → Upgrade/equip → Two-player battle → End-to-end test.

If behind schedule: defer leaderboards, friends discovery, public spawn complexity and animations; use direct battle invites and a minimal move set. Preserve real movement, collectible claims and progression.

## Definition of done

- [ ] A new user can register and choose a level-0 companion.
- [ ] A real Android activity records distance and distinguishes at least basic valid movement from vehicle/suspicious motion.
- [ ] Crossing a verified distance threshold generates a reward only once.
- [ ] Eligible map items can be claimed; invalid or duplicate claims fail safely.
- [ ] User and character progression persist after restart.
- [ ] Food consumption and duplicate-card upgrades work and affect character/loadout state.
- [ ] Two separate accounts can complete a server-authoritative turn-based battle.
- [ ] Demo communicates limitations and does not misrepresent simulated activity as live tracking.
