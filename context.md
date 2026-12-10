# Fitness RPG — Project Context

## Vision
A native Android, location-based multiplayer fitness RPG that combines Strava-style activity tracking with Pokémon GO-style exploration and RPG character progression. Real-world cardio powers the game: users move to discover items, develop a persistent companion and compete with friends.

**Core loop:** Choose character → Track activity → Discover and collect items → Upgrade character and equipment → Battle → Repeat.

## Product goals
- Encourage sustainable walking, running and cycling through exploration, progression and social play.
- Make movement rewarding even when no public items are nearby.
- Provide a clean fitness dashboard alongside an engaging game experience.
- Demonstrate a complete end-to-end loop in a hackathon MVP.
- Avoid rewarding unsafe rushing, excessive exercise or vehicle travel.

## Confirmed features
### Onboarding and progression
- Register/login, create a profile and choose one starter animal/character.
- User and character both begin at level 0.
- User XP is earned through verified cardio distance, with activity-specific rates.
- Character XP is earned through cardio and food consumption.
- User levels unlock access to higher-rarity collectibles; character levels improve combat capabilities.

### Activity tracking
- Support walking, running and cycling; user selects activity mode.
- Track GPS route, verified distance, duration, pace/speed, and activity history.
- Start, pause, resume and finish sessions; support screen-off tracking.
- Detect vehicle travel using GPS, accelerometer, gyroscope, step signals and activity recognition. Sensor fusion is probabilistic, not proof of activity.
- Exclude suspicious segments from reward accumulation; preserve a clear explanation and allow recovery from false positives.

### Exploration and collectibles
- Map displays nearby collectibles with rarity, requirements and availability.
- Personal collectibles unlock at verified activity-distance milestones, encouraging meaningful movement between rewards.
- A private preview appears near the user's first usable activity fix, wherever they record. It shows the remaining distance and unlocks at the milestone. Public test markers are separate and optional.
- Public collectibles are shared world spawns visible to eligible nearby players; common drops can be claimed once per player, limited drops have shared capacity.
- Collectible types: food, armour cards and combat move cards.
- Rare/legendary items require minimum user levels; locked items may remain visible with requirements.
- Claim requires eligible activity, distance credit, proximity, sufficient level, unexpired spawn and available capacity.
- Treat markers as areas for discovery. Players can claim while stopped on a safe public footpath anywhere within the collection radius. Provide discovery haptics or audio.

### Inventory and character
- Food grants character XP when consumed.
- Armour improves defensive or other combat attributes; moves provide active abilities.
- Duplicate cards unlock and upgrade the corresponding item or move. Track card balance separately from unlocked/upgrade level.
- Equip armour and a limited move loadout. Derive combat stats from character level, base attributes and equipment.
- Optional evolution stages visually represent progress.

### Social and combat
- Search users, send/accept friend requests, see friend profiles, discover nearby players who opted into coarse location sharing, and challenge friends.
- Separate fitness and combat leaderboards; optionally show personal-goal consistency rankings.
- Server-authoritative turn-based 1v1 combat for MVP; moves consume energy, inflict damage or defend. Snapshot loadouts at battle start.
- Contested spawns: MVP uses atomic limited-capacity claims. Future mode uses activity qualification followed by balanced combat, not fastest arrival.
- Matchmaking should account for combat rating and power; friendly battles need not affect rank.

## Proposed initial game configuration (not validated)
All values are configurable, subject to playtesting, and not equivalent physiological exertion measures.

| Parameter | Walking | Running | Cycling |
|---|---:|---:|---:|
| User XP per verified km | 100 | 150 | 40 |
| Character XP per verified km | 50 | 75 | 20 |
| Personal spawn milestone | 300 m | 500 m | 1,500 m |

- XP required to advance from level L to L+1: `200 * (L + 1)`; cumulative XP to level L: `100 * L * (L + 1)`. Character curve may be tuned separately.
- Collection radius: 200 m by default, configurable on the server.
- Starter characters: 3 (e.g., wolf/assassin, bear/guardian, fox/mage); balance base stats.
- Equipment slots: 3; equipped moves: 4; base HP: 100; max energy: 5; energy gain: 1/turn; turn timeout: 20 seconds.
- Item upgrade from level L to L+1: `5 * L` duplicate cards, starting at item level 1. First card unlocks the item.
- Rarity configuration:

| Rarity | Base weight | Minimum user level |
|---|---:|---:|
| Common | 55 | 0 |
| Uncommon | 25 | 2 |
| Rare | 13 | 5 |
| Epic | 6 | 10 |
| Legendary | 1 | 20 |

For personal drops normalize weights across eligible items. For public drops use world-level weights and enforce level gates at claim. Prevent repeated threshold rewards on retries, pause/resume or reconnect. Use fractional distance/XP accounting or deterministic rounding. Cap competitive reward accumulation sensibly without discarding fitness history; do not penalize rest days.

## Screens
| Screen | Main functionality |
|---|---|
| Login / registration | Authentication and starter selection |
| Home | User level, companion, weekly activity and start button |
| Activity / Explore | Map, route, distance, duration, pace, nearby items |
| Activity summary | Verified activity, XP, loot, history |
| Character | Stats, feeding, equipment, move loadout |
| Inventory | Cards, quantities, upgrade and equip actions |
| Battle | Challenge, turn-based arena, result |
| Social | Friends, profiles, leaderboards |

Suggested bottom navigation: Home, Explore, Character, Battle, Social.

## Proposed technical stack
- Android: Kotlin, Jetpack Compose, Compose Navigation, Retrofit/OkHttp, Room/DataStore; secure token storage using Android Keystore-backed encryption.
- Maps: MapLibre with an appropriate tile provider and attribution.
- Activity: Fused Location Provider, foreground location service, SensorManager, step detector/counter, Google Activity Recognition Transition API where available.
- Backend: Go + Gin modular monolith, PostgreSQL + PostGIS, REST and WebSockets. Redis optional; avoid microservices for MVP.
- Assets: lightweight original or appropriately licensed 2D sprites/icons.

## Architecture and responsibilities
Android records activity and presents game state. Backend owns all durable game state and computes validated distance, XP, claims, upgrades and combat outcomes. Do not trust client-provided totals or combat results. Sensor and GPS telemetry can be spoofed; MVP checks reduce cheating but do not guarantee authenticity.

Modules: auth/users, activity validation, progression, spawn engine, inventory/equipment, combat, friends/leaderboards. Use transactions for all economy changes, idempotency keys for retryable mutations, and sequence numbers for activity samples and battle actions.

### Activity validation and reward flow
1. Start activity on server and obtain session ID.
2. Collect timestamped location and motion samples; filter poor accuracy and impossible jumps; buffer during temporary disconnection.
3. Upload ordered sample batches with unique sequence numbers; validate mode consistency and plausible distance server-side.
4. Accumulate eligible distance and create personal spawn entitlement once per threshold. Place the marker close enough to the qualifying fix that it can be claimed without approaching its exact coordinates. Settle unclaimed milestone items at finish.
5. Validate collection against current activity, proximity, level and spawn rules; atomically update claims and inventory.
6. Finish activity idempotently and commit any remaining XP; return activity summary. Do not award the same distance twice.

Activity recognition and motion signals must be tested on actual devices, including slow cycling, stop-and-go vehicle movement, stationary GPS drift and missing sensor permissions. Do not block fitness logging merely because competitive reward validation is uncertain.

### Combat flow
Invite → Accept → Snapshot stats/loadouts → Submit turn action → Server validates energy and turn → Resolve → Broadcast state → Repeat → Persist result. Use simple deterministic turn order or explicitly seeded randomness. Handle timeout, reconnect and surrender. Friendly battles can be REST-driven first, with WebSocket updates added if time permits.

## Database outline
| Table | Purpose / key fields |
|---|---|
| users | id, username, password_hash, xp, level, combat_rating |
| refresh_tokens | user_id, token_hash, expiry, revoked_at |
| character_types | name, class, base_stats |
| user_characters | user_id, type_id, xp, level, evolution |
| activities | user_id, mode, status, verified_distance_m, duration, timestamps |
| activity_samples | activity_id, sequence, timestamp, position, accuracy, speed, motion/classification |
| xp_transactions | user_id, character_id (optional), source_type, source_id, amount, dedupe_key |
| items | name, type, rarity, min_user_level, stats |
| inventory | user_id, item_id, quantity, upgrade_level |
| equipment | character_id, item_id, slot |
| equipped_moves | character_id, item_id, slot |
| spawns | item_id, geography point, owner_id nullable, expires_at, capacity, remaining_quantity, distance requirement |
| spawn_claims | spawn_id, user_id, activity_id, claimed_at |
| friendships | requester_id, receiver_id, status |
| battles | player IDs, state, current_turn, loadout snapshots, winner_id |
| battle_actions | battle_id, turn, player_id, action, result |

Constraints: unique usernames; one starter per user for MVP; unique activity sample sequence; unique XP deduplication key; unique claim per user/spawn; nonnegative quantities; unique equipment/move slots; no duplicate or self-friendships; no repeated battle action per turn. Use row locking or conditional atomic updates for limited-capacity claims and upgrades. Spatial index on spawn geography. Personal spawns need explicit ownership filtering.

## REST / WebSocket contract outline
| Method | Path | Purpose |
|---|---|---|
| POST | /auth/register | Create account |
| POST | /auth/login | Authenticate |
| GET | /users/me | Current profile |
| GET | /characters/types | Starter choices |
| POST | /characters/select | Select starter once |
| GET | /characters/me | Character and loadout |
| POST | /activities/start | Start session |
| POST | /activities/:id/samples | Upload ordered samples |
| POST | /activities/:id/finish | Finalize activity |
| GET | /activities | Activity history |
| GET | /spawns/nearby | Eligible/locked nearby items |
| GET | /players/nearby | Nearby players who opted into coarse active location sharing |
| POST | /users/nearby-visibility | Enable or disable approximate map presence |
| POST | /spawns/:id/claim | Claim collectible |
| GET | /inventory | Inventory |
| POST | /inventory/:id/upgrade | Spend duplicate cards |
| POST | /characters/feed | Consume food |
| POST | /characters/equip | Set armour slot |
| POST | /characters/moves | Configure move loadout |
| GET | /users/search | Find users |
| POST | /friends/request | Send request |
| POST | /friends/:id/accept | Accept request |
| GET | /friends | Friends list |
| GET | /leaderboards | Fitness/combat ranking |
| POST | /battles | Create challenge |
| POST | /battles/:id/accept | Accept challenge |
| POST | /battles/:id/actions | Submit turn action (REST fallback) |
| GET | /battles/:id | Fetch battle snapshot |
| WS | /ws | Authenticated battle/spawn updates |

Finalize request/response schemas, auth, pagination, error codes, units and idempotency conventions before integration.

## Asset sourcing and reuse
- Prefer existing reliable, mature, battle-tested open-source or free-to-use assets over creating everything from scratch.
- Search itch.io, OpenGameArt, Kenney, and other reputable asset repositories for character sprites, animations, armour, item icons, UI elements, sound effects, and other game assets as needed.
- Verify each asset's license, modification and redistribution permissions, commercial-use restrictions, and attribution requirements before integration. Free to download does not necessarily mean free to redistribute.
- Prioritize assets with a consistent visual style, suitable formats, and compatibility with the Android application. Record source links, licenses, and required credits in an asset manifest.
- Adapt suitable existing assets where the license permits. Resort to manual creation only when no suitable reusable asset is available.

## MVP and stretch scope
**P0:** onboarding, starter, actual GPS tracking, basic movement classification, map, personal distance-based drops, item claim, inventory, user/character XP, feeding, equipment/move upgrade, simple two-player combat.
**P1:** friends, leaderboards, public shared spawns, activity history/dashboard polish, robust reconnection.
**P2:** visual evolution, quests, virtual expeditions, raids, skill trees, trading, guilds, ranked matchmaking, crafting and AR. Do not let P2 block the core loop.

## Privacy, safety and reliability
- Request permissions in context; explain why location and activity recognition are required. Keep exact routes private; show an approximate active location only when the player explicitly opts in, and expire it when the activity or fresh location ends.
- Choose public areas for shared spawns. Markers do not require an exact visit, so players can stop and claim from a footpath. Avoid speed-based races to collectibles.
- Store only necessary telemetry; protect access, define retention/deletion and hide sensitive route endpoints from shared activities.
- Avoid unlimited competitive rewards, punitive streak loss or character deterioration on rest days. Offer personalized goals and alternative activity modes.
- No claim that anti-cheat is foolproof or fitness benefits are clinically proven.

## Demonstration and acceptance
On two devices: register and choose starter; start real activity; cross a milestone; claim food and a move card; feed/upgrade/equip; challenge friend; complete battle; show persisted activity and leaderboard if available. Demonstrate vehicle classification using real tests or clearly labelled replay data. Demo-only simulated GPS must be explicitly labelled and disabled in production.

## Open decisions / assumptions
- Project name, art direction, team size and hackathon duration are not confirmed. Planning assumes four developers and 24 hours.
- Balance values, spawn cadence, GPS accuracy handling and sensor rules need playtesting/field testing.
- Decide map tile provider, hosting, supported Android versions, and exact authentication strategy before implementation.
- Competitor positioning: fitness tracking + persistent companion + geographic loot + multiplayer combat; individual mechanics already exist in products such as Pokémon GO and WalkScape. No claim of market uniqueness.
