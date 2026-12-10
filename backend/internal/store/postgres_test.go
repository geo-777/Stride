package store

import (
	"context"
	"database/sql"
	"database/sql/driver"
	"encoding/json"
	"errors"
	"io"
	"strings"
	"testing"
)

type fakeStateDB struct {
	payload   []byte
	version   int64
	updates   int
	commits   int
	rollbacks int
}

type fakeConnector struct{ state *fakeStateDB }

func (c fakeConnector) Connect(context.Context) (driver.Conn, error) { return fakeConn{c.state}, nil }
func (c fakeConnector) Driver() driver.Driver                        { return fakeDriver{c.state} }

type fakeDriver struct{ state *fakeStateDB }

func (d fakeDriver) Open(string) (driver.Conn, error) { return fakeConn{d.state}, nil }

type fakeConn struct{ state *fakeStateDB }

func (fakeConn) Prepare(string) (driver.Stmt, error) { return nil, errors.New("unexpected Prepare") }
func (fakeConn) Close() error                        { return nil }
func (c fakeConn) Begin() (driver.Tx, error)         { return fakeTx{state: c.state}, nil }
func (c fakeConn) BeginTx(context.Context, driver.TxOptions) (driver.Tx, error) {
	return fakeTx{state: c.state}, nil
}
func (c fakeConn) QueryContext(_ context.Context, query string, _ []driver.NamedValue) (driver.Rows, error) {
	if !strings.Contains(query, "FOR UPDATE") {
		return nil, errors.New("expected row lock query")
	}
	return &fakeRows{columns: []string{"schema_version", "payload"}, values: [][]driver.Value{{c.state.version, c.state.payload}}}, nil
}
func (c fakeConn) ExecContext(_ context.Context, query string, args []driver.NamedValue) (driver.Result, error) {
	if !strings.HasPrefix(strings.TrimSpace(query), "UPDATE stride_state") {
		return nil, errors.New("unexpected SQL execution")
	}
	c.state.updates++
	c.state.payload = append([]byte(nil), args[0].Value.([]byte)...)
	return driver.RowsAffected(1), nil
}

type fakeTx struct{ state *fakeStateDB }

func (tx fakeTx) Commit() error {
	tx.state.commits++
	return nil
}
func (tx fakeTx) Rollback() error {
	tx.state.rollbacks++
	return nil
}

type fakeRows struct {
	columns []string
	values  [][]driver.Value
	index   int
}

func (r *fakeRows) Columns() []string { return r.columns }
func (r *fakeRows) Close() error      { return nil }
func (r *fakeRows) Next(dest []driver.Value) error {
	if r.index >= len(r.values) {
		return io.EOF
	}
	copy(dest, r.values[r.index])
	r.index++
	return nil
}

func fakePostgres(t *testing.T, state *fakeStateDB) *Postgres {
	t.Helper()
	db := sql.OpenDB(fakeConnector{state: state})
	t.Cleanup(func() { _ = db.Close() })
	return NewPostgres(db)
}

func TestWithStateLocksAndCommitsUpdatedPayload(t *testing.T) {
	state := &fakeStateDB{version: currentSchemaVersion, payload: []byte("{\"count\":2}")}
	store := fakePostgres(t, state)
	var loaded map[string]int
	err := store.WithState(context.Background(),
		func(payload []byte) error { return json.Unmarshal(payload, &loaded) },
		func() ([]byte, error) { return json.Marshal(loaded) },
		func() (bool, error) { loaded["count"]++; return true, nil },
	)
	if err != nil {
		t.Fatal(err)
	}
	var persisted map[string]int
	if err := json.Unmarshal(state.payload, &persisted); err != nil {
		t.Fatal(err)
	}
	if persisted["count"] != 3 || state.updates != 1 || state.commits != 1 {
		t.Fatalf("persisted=%v updates=%d commits=%d", persisted, state.updates, state.commits)
	}
}

func TestWithStateRollsBackRejectedOperation(t *testing.T) {
	state := &fakeStateDB{version: currentSchemaVersion, payload: []byte("{}")}
	store := fakePostgres(t, state)
	err := store.WithState(context.Background(),
		func([]byte) error { return nil },
		func() ([]byte, error) { t.Fatal("save called for rejected operation"); return nil, nil },
		func() (bool, error) { return false, nil },
	)
	if err != nil {
		t.Fatal(err)
	}
	if state.updates != 0 || state.commits != 0 || state.rollbacks != 1 {
		t.Fatalf("updates=%d commits=%d rollbacks=%d", state.updates, state.commits, state.rollbacks)
	}
}

func TestWithStateRejectsUnknownSchemaVersion(t *testing.T) {
	state := &fakeStateDB{version: currentSchemaVersion + 1, payload: []byte("{}")}
	store := fakePostgres(t, state)
	err := store.WithState(context.Background(), func([]byte) error { return nil },
		func() ([]byte, error) { return []byte("{}"), nil },
		func() (bool, error) { return true, nil },
	)
	if err == nil || !strings.Contains(err.Error(), "unsupported state schema version") {
		t.Fatalf("error = %v, want unsupported schema version", err)
	}
	if state.updates != 0 {
		t.Fatalf("updated state with unsupported schema version")
	}
}
