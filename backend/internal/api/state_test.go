package api

import (
	"context"
	"encoding/json"
	"net/http"
	"sync"
	"testing"

	"stride/backend/internal/store"
)

type stateHarness struct {
	mu      sync.Mutex
	payload []byte
}

func (h *stateHarness) WithState(_ context.Context, load store.LoadFunc, save store.SaveFunc, operation store.Operation) error {
	h.mu.Lock()
	defer h.mu.Unlock()
	if len(h.payload) == 0 {
		h.payload = []byte("{}")
	}
	if err := load(h.payload); err != nil {
		return err
	}
	commit, err := operation()
	if err != nil || !commit {
		return err
	}
	payload, err := save()
	if err != nil {
		return err
	}
	if !json.Valid(payload) {
		return context.Canceled
	}
	h.payload = append([]byte(nil), payload...)
	return nil
}

func TestPersistentMiddlewareRestoresAuthAndActivityStateAcrossServers(t *testing.T) {
	db := &stateHarness{}
	secret := []byte("test-signing-secret-at-least-32-bytes-long")
	first := NewServer(secret)
	first.SetStore(db)
	firstHandler := first.Handler()
	token := register(t, firstHandler, "durableuser")
	starter(t, firstHandler, token)
	second := NewServer(secret)
	second.SetStore(db)
	secondHandler := second.Handler()
	login := call(t, secondHandler, "POST", "/auth/login", "", map[string]string{"username": "durableuser", "password": "good-password-123"})
	if login.Code != 200 {
		t.Fatalf("login after server recreation: %d %s", login.Code, login.Body.String())
	}
	profile := call(t, secondHandler, "GET", "/users/me", token, nil)
	if profile.Code != 200 {
		t.Fatalf("profile after server recreation: %d %s", profile.Code, profile.Body.String())
	}
	if rr := call(t, secondHandler, "POST", "/characters/select", token, map[string]string{"type": "fox"}); rr.Code != 409 {
		t.Fatalf("starter selection was not persisted: %d", rr.Code)
	}
}

func TestPersistentMiddlewareSerializesDuplicateRegistrationAcrossServers(t *testing.T) {
	db := &stateHarness{}
	secret := []byte("test-signing-secret-at-least-32-bytes-long")
	one, two := NewServer(secret), NewServer(secret)
	one.SetStore(db)
	two.SetStore(db)
	h1, h2 := one.Handler(), two.Handler()
	statuses := make(chan int, 2)
	var wg sync.WaitGroup
	for _, h := range []http.Handler{h1, h2} {
		wg.Add(1)
		go func(handler http.Handler) {
			defer wg.Done()
			rr := call(t, handler, "POST", "/auth/register", "", map[string]string{"username": "raceuser", "password": "good-password-123"})
			statuses <- rr.Code
		}(h)
	}
	wg.Wait()
	close(statuses)
	created, conflict := 0, 0
	for status := range statuses {
		if status == 201 {
			created++
		}
		if status == 409 {
			conflict++
		}
	}
	if created != 1 || conflict != 1 {
		t.Fatalf("expected one create and one conflict, got %d and %d", created, conflict)
	}
}
