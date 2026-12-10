package store

import (
	"context"
	"database/sql"
	_ "embed"
	"encoding/json"
	"errors"
	"fmt"
	"time"

	_ "github.com/jackc/pgx/v5/stdlib"
)

const currentSchemaVersion = 1

//go:embed state_schema.sql
var stateSchema string

// OpenPostgres opens a PostgreSQL connection and verifies it is reachable.
func OpenPostgres(ctx context.Context, dsn string) (*Postgres, error) {
	if dsn == "" {
		return nil, errors.New("DATABASE_URL is required")
	}
	db, err := sql.Open("pgx", dsn)
	if err != nil {
		return nil, fmt.Errorf("open PostgreSQL connection: %w", err)
	}
	db.SetMaxOpenConns(12)
	db.SetMaxIdleConns(4)
	db.SetConnMaxLifetime(30 * time.Minute)
	if err := db.PingContext(ctx); err != nil {
		_ = db.Close()
		return nil, fmt.Errorf("connect to PostgreSQL: %w", err)
	}
	return NewPostgres(db), nil
}

// Close releases the underlying database pool.
func (p *Postgres) Close() error {
	return p.db.Close()
}

// Migrate creates the versioned JSONB aggregate table and its initial row.
func (p *Postgres) Migrate(ctx context.Context) error {
	if _, err := p.db.ExecContext(ctx, stateSchema); err != nil {
		return fmt.Errorf("apply state-store schema: %w", err)
	}
	_, err := p.db.ExecContext(ctx,
		"INSERT INTO stride_state (id, schema_version, payload) VALUES (1, $1, '{}'::jsonb) ON CONFLICT (id) DO NOTHING",
		currentSchemaVersion,
	)
	if err != nil {
		return fmt.Errorf("initialize state-store row: %w", err)
	}
	return nil
}

// WithState holds the singleton row lock while loading and applying one API
// operation. The row lock serializes operations across all server instances.
func (p *Postgres) WithState(ctx context.Context, load LoadFunc, save SaveFunc, operation Operation) error {
	if p == nil || p.db == nil {
		return errors.New("PostgreSQL store is not configured")
	}
	if load == nil || save == nil || operation == nil {
		return errors.New("state transaction callbacks are required")
	}
	tx, err := p.db.BeginTx(ctx, &sql.TxOptions{Isolation: sql.LevelReadCommitted})
	if err != nil {
		return fmt.Errorf("begin state transaction: %w", err)
	}
	defer tx.Rollback()

	var version int
	var payload []byte
	if err := tx.QueryRowContext(ctx,
		"SELECT schema_version, payload FROM stride_state WHERE id = 1 FOR UPDATE",
	).Scan(&version, &payload); err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			return errors.New("state-store row missing; run migrations")
		}
		return fmt.Errorf("lock state-store row: %w", err)
	}
	if version != currentSchemaVersion {
		return fmt.Errorf("unsupported state schema version %d (server supports %d)", version, currentSchemaVersion)
	}
	if !json.Valid(payload) {
		return errors.New("stored state payload is not valid JSON")
	}
	if err := load(payload); err != nil {
		return fmt.Errorf("load application state: %w", err)
	}

	commit, err := operation()
	if err != nil {
		return err
	}
	if !commit {
		return nil
	}
	updated, err := save()
	if err != nil {
		return fmt.Errorf("encode application state: %w", err)
	}
	if !json.Valid(updated) {
		return errors.New("encoded application state is not valid JSON")
	}
	if _, err := tx.ExecContext(ctx,
		"UPDATE stride_state SET payload = $1::jsonb, updated_at = now() WHERE id = 1 AND schema_version = $2",
		updated, currentSchemaVersion,
	); err != nil {
		return fmt.Errorf("persist application state: %w", err)
	}
	if err := tx.Commit(); err != nil {
		return fmt.Errorf("commit state transaction: %w", err)
	}
	return nil
}
