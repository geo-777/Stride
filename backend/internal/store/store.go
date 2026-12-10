// Package store provides durable persistence for the API's versioned state.
package store

import "context"

import "database/sql"

type LoadFunc func(payload []byte) error
type SaveFunc func() ([]byte, error)

// Operation returns whether its in-memory changes should commit. Return false
// for API responses that reject a request. When an error occurs, the
// transaction is rolled back and the error is returned.
type Operation func() (commit bool, err error)

// Store serializes state-changing requests through a database transaction.
// Callers must restore their in-memory state if WithState returns an error or
// Operation declines to commit.
type Store interface {
	WithState(ctx context.Context, load LoadFunc, save SaveFunc, operation Operation) error
}

type Postgres struct {
	db *sql.DB
}

// NewPostgres wraps an existing PostgreSQL database handle.
func NewPostgres(db *sql.DB) *Postgres {
	return &Postgres{db: db}
}
