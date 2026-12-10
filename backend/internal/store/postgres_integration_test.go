package store

import (
	"context"
	"crypto/rand"
	"encoding/json"
	"fmt"
	"os"
	"sync"
	"testing"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/stdlib"
)

func TestPostgresStateStoreIntegration(t *testing.T) {
	dsn := os.Getenv("STRIDE_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("set STRIDE_TEST_DATABASE_URL to an isolated PostgreSQL test database")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()

	adminConfig, err := pgx.ParseConfig(dsn)
	if err != nil {
		t.Fatalf("parse test database URL: %v", err)
	}
	adminDB := stdlib.OpenDB(*adminConfig)
	defer adminDB.Close()
	if err := adminDB.PingContext(ctx); err != nil {
		t.Fatalf("connect to test PostgreSQL: %v", err)
	}

	var suffix [8]byte
	if _, err := rand.Read(suffix[:]); err != nil {
		t.Fatal(err)
	}
	schema := fmt.Sprintf("stride_test_%x", suffix)
	if _, err := adminDB.ExecContext(ctx, "CREATE SCHEMA "+pgx.Identifier{schema}.Sanitize()); err != nil {
		t.Fatalf("create isolated test schema: %v", err)
	}
	t.Cleanup(func() {
		cleanupCtx, cleanupCancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cleanupCancel()
		_, _ = adminDB.ExecContext(cleanupCtx, "DROP SCHEMA "+pgx.Identifier{schema}.Sanitize()+" CASCADE")
	})

	testConfig, err := pgx.ParseConfig(dsn)
	if err != nil {
		t.Fatal(err)
	}
	testConfig.RuntimeParams["search_path"] = schema
	db := stdlib.OpenDB(*testConfig)
	defer db.Close()
	db.SetMaxOpenConns(12)
	store := NewPostgres(db)
	if err := store.Migrate(ctx); err != nil {
		t.Fatalf("migrate isolated schema: %v", err)
	}

	loadCount := func(payload []byte) (int64, error) {
		value := map[string]int64{}
		if err := json.Unmarshal(payload, &value); err != nil {
			return 0, err
		}
		return value["count"], nil
	}
	saveCount := func(count int64) ([]byte, error) {
		return json.Marshal(map[string]int64{"count": count})
	}

	var loaded int64
	if err := store.WithState(ctx,
		func(payload []byte) error {
			var err error
			loaded, err = loadCount(payload)
			return err
		},
		func() ([]byte, error) { return saveCount(loaded) },
		func() (bool, error) { loaded = 7; return true, nil },
	); err != nil {
		t.Fatalf("initial state write: %v", err)
	}

	secondStore := NewPostgres(db)
	if err := secondStore.WithState(ctx,
		func(payload []byte) error {
			var err error
			loaded, err = loadCount(payload)
			return err
		},
		func() ([]byte, error) { return saveCount(loaded) },
		func() (bool, error) {
			if loaded != 7 {
				return false, fmt.Errorf("loaded count = %d, want 7", loaded)
			}
			return false, nil
		},
	); err != nil {
		t.Fatalf("state read after restart: %v", err)
	}

	const workers = 12
	var wg sync.WaitGroup
	errors := make(chan error, workers)
	for range workers {
		wg.Add(1)
		go func() {
			defer wg.Done()
			var count int64
			err := store.WithState(ctx,
				func(payload []byte) error {
					var err error
					count, err = loadCount(payload)
					return err
				},
				func() ([]byte, error) { return saveCount(count) },
				func() (bool, error) { count++; return true, nil },
			)
			errors <- err
		}()
	}
	wg.Wait()
	close(errors)
	for err := range errors {
		if err != nil {
			t.Fatalf("concurrent transaction: %v", err)
		}
	}

	if err := store.WithState(ctx,
		func(payload []byte) error {
			var err error
			loaded, err = loadCount(payload)
			return err
		},
		func() ([]byte, error) { return saveCount(loaded) },
		func() (bool, error) {
			if loaded != 7+workers {
				return false, fmt.Errorf("final count = %d, want %d", loaded, 7+workers)
			}
			return false, nil
		},
	); err != nil {
		t.Fatalf("verify serialized updates: %v", err)
	}
}
