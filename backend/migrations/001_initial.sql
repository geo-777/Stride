-- Intended PostgreSQL/PostGIS schema. The current in-memory API does not run migrations.
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE users (
  id text PRIMARY KEY,
  username text NOT NULL,
  username_normalized text NOT NULL UNIQUE,
  password_hash text NOT NULL,
  xp bigint NOT NULL DEFAULT 0 CHECK (xp >= 0),
  level integer NOT NULL DEFAULT 0 CHECK (level >= 0),
  combat_rating integer NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE refresh_tokens (
  id text PRIMARY KEY,
  user_id text NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash text NOT NULL UNIQUE,
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz
);

CREATE TABLE character_types (
  id text PRIMARY KEY,
  name text NOT NULL UNIQUE,
  class text NOT NULL,
  base_stats jsonb NOT NULL
);

CREATE TABLE user_characters (
  id text PRIMARY KEY,
  user_id text NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
  type_id text NOT NULL REFERENCES character_types(id),
  xp bigint NOT NULL DEFAULT 0 CHECK (xp >= 0),
  level integer NOT NULL DEFAULT 0 CHECK (level >= 0),
  evolution text
);

CREATE TABLE activities (
  id text PRIMARY KEY,
  user_id text NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  mode text NOT NULL CHECK (mode IN ('walking','running','cycling')),
  status text NOT NULL CHECK (status IN ('active','paused','finished','cancelled')),
  verified_distance_m bigint NOT NULL DEFAULT 0 CHECK (verified_distance_m >= 0),
  duration_seconds bigint NOT NULL DEFAULT 0 CHECK (duration_seconds >= 0),
  next_sequence bigint NOT NULL DEFAULT 0 CHECK (next_sequence >= 0),
  started_at timestamptz NOT NULL,
  finished_at timestamptz,
  finish_key text,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX activities_user_started_idx ON activities(user_id, started_at DESC);

CREATE TABLE activity_samples (
  activity_id text NOT NULL REFERENCES activities(id) ON DELETE CASCADE,
  sequence bigint NOT NULL CHECK (sequence >= 0),
  sampled_at timestamptz NOT NULL,
  position geography(Point,4326) NOT NULL,
  accuracy_m real NOT NULL CHECK (accuracy_m >= 0),
  speed_mps real,
  motion jsonb,
  PRIMARY KEY (activity_id, sequence)
);

CREATE TABLE xp_transactions (
  id text PRIMARY KEY,
  user_id text NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  character_id text REFERENCES user_characters(id) ON DELETE CASCADE,
  source_type text NOT NULL,
  source_id text NOT NULL,
  amount integer NOT NULL CHECK (amount >= 0),
  dedupe_key text NOT NULL UNIQUE,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE items (
  id text PRIMARY KEY,
  name text NOT NULL,
  type text NOT NULL CHECK (type IN ('food','armour','move')),
  rarity text NOT NULL CHECK (rarity IN ('common','uncommon','rare','epic','legendary')),
  min_user_level integer NOT NULL DEFAULT 0 CHECK (min_user_level >= 0),
  stats jsonb NOT NULL DEFAULT '{}'::jsonb
);

CREATE TABLE inventory (
  user_id text NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  item_id text NOT NULL REFERENCES items(id),
  quantity integer NOT NULL DEFAULT 0 CHECK (quantity >= 0),
  upgrade_level integer NOT NULL DEFAULT 0 CHECK (upgrade_level >= 0),
  PRIMARY KEY (user_id, item_id)
);

CREATE TABLE equipment (
  character_id text NOT NULL REFERENCES user_characters(id) ON DELETE CASCADE,
  slot text NOT NULL,
  item_id text NOT NULL REFERENCES items(id),
  PRIMARY KEY (character_id, slot),
  UNIQUE (character_id, item_id)
);

CREATE TABLE equipped_moves (
  character_id text NOT NULL REFERENCES user_characters(id) ON DELETE CASCADE,
  slot smallint NOT NULL CHECK (slot BETWEEN 1 AND 4),
  item_id text NOT NULL REFERENCES items(id),
  PRIMARY KEY (character_id, slot),
  UNIQUE (character_id, item_id)
);

CREATE TABLE spawns (
  id text PRIMARY KEY,
  item_id text NOT NULL REFERENCES items(id),
  location geography(Point,4326) NOT NULL,
  owner_id text REFERENCES users(id) ON DELETE CASCADE,
  expires_at timestamptz NOT NULL,
  capacity integer NOT NULL CHECK (capacity > 0),
  remaining_quantity integer NOT NULL CHECK (remaining_quantity >= 0 AND remaining_quantity <= capacity),
  required_distance_m integer NOT NULL DEFAULT 0 CHECK (required_distance_m >= 0)
);
CREATE INDEX spawns_location_idx ON spawns USING GIST(location);
CREATE INDEX spawns_expiry_idx ON spawns(expires_at);

CREATE TABLE spawn_claims (
  spawn_id text NOT NULL REFERENCES spawns(id) ON DELETE CASCADE,
  user_id text NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  activity_id text NOT NULL REFERENCES activities(id),
  claimed_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (spawn_id, user_id)
);

CREATE TABLE friendships (
  requester_id text NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  receiver_id text NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  status text NOT NULL CHECK (status IN ('pending','accepted','rejected')),
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (requester_id, receiver_id),
  CHECK (requester_id <> receiver_id)
);

CREATE TABLE battles (
  id text PRIMARY KEY,
  player_one_id text NOT NULL REFERENCES users(id),
  player_two_id text NOT NULL REFERENCES users(id),
  state text NOT NULL,
  current_turn integer NOT NULL DEFAULT 0,
  snapshot jsonb NOT NULL,
  winner_id text REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (player_one_id <> player_two_id)
);

CREATE TABLE battle_actions (
  battle_id text NOT NULL REFERENCES battles(id) ON DELETE CASCADE,
  turn integer NOT NULL CHECK (turn >= 0),
  player_id text NOT NULL REFERENCES users(id),
  action jsonb NOT NULL,
  result jsonb,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (battle_id, turn)
);
