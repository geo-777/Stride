-- Durable API state aggregate used by the current prototype.
-- A singleton row lock serializes mutations across API instances.
CREATE TABLE IF NOT EXISTS stride_state (
    id smallint PRIMARY KEY CHECK (id = 1),
    schema_version integer NOT NULL CHECK (schema_version > 0),
    payload jsonb NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

INSERT INTO stride_state (id, schema_version, payload)
VALUES (1, 1, '{}'::jsonb)
ON CONFLICT (id) DO NOTHING;
