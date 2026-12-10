package api

import (
	"bytes"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func newTestServer() *Server { return NewServer([]byte("test-signing-secret-at-least-32-bytes-long")) }

func call(t *testing.T, h http.Handler, method, path, token string, body any) *httptest.ResponseRecorder {
	t.Helper()
	var raw []byte
	if body != nil {
		var err error
		raw, err = json.Marshal(body)
		if err != nil {
			t.Fatal(err)
		}
	}
	req := httptest.NewRequest(method, path, bytes.NewReader(raw))
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	rr := httptest.NewRecorder()
	h.ServeHTTP(rr, req)
	return rr
}
func httptestRequest(t *testing.T, h http.Handler, method, path, token string, body any, key string) *httptest.ResponseRecorder {
	t.Helper()
	var raw []byte
	if body != nil {
		var err error
		raw, err = json.Marshal(body)
		if err != nil {
			t.Fatal(err)
		}
	}
	req := httptest.NewRequest(method, path, bytes.NewReader(raw))
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	if key != "" {
		req.Header.Set("Idempotency-Key", key)
	}
	rr := httptest.NewRecorder()
	h.ServeHTTP(rr, req)
	return rr
}
func decode[T any](t *testing.T, rr *httptest.ResponseRecorder) T {
	t.Helper()
	var v T
	if err := json.Unmarshal(rr.Body.Bytes(), &v); err != nil {
		t.Fatalf("decode response %q: %v", rr.Body.String(), err)
	}
	return v
}
func register(t *testing.T, h http.Handler, username string) string {
	t.Helper()
	rr := call(t, h, "POST", "/auth/register", "", map[string]string{"username": username, "password": "good-password-123"})
	if rr.Code != 201 {
		t.Fatalf("register status %d: %s", rr.Code, rr.Body.String())
	}
	var result struct {
		Token string `json:"token"`
	}
	result = decode[struct {
		Token string `json:"token"`
	}](t, rr)
	return result.Token
}
func starter(t *testing.T, h http.Handler, token string) {
	t.Helper()
	rr := call(t, h, "POST", "/characters/select", token, map[string]string{"type": "wolf"})
	if rr.Code != 201 {
		t.Fatalf("select starter status %d: %s", rr.Code, rr.Body.String())
	}
}

func TestRegisterLoginAndProtectedProfile(t *testing.T) {
	h := newTestServer().Handler()
	if rr := call(t, h, "GET", "/users/me", "", nil); rr.Code != 401 {
		t.Fatalf("unauthenticated profile status=%d", rr.Code)
	}
	token := register(t, h, "Runner_1")
	if rr := call(t, h, "POST", "/auth/register", "", map[string]string{"username": "runner_1", "password": "good-password-123"}); rr.Code != 409 {
		t.Fatalf("duplicate username status=%d", rr.Code)
	}
	login := call(t, h, "POST", "/auth/login", "", map[string]string{"username": "runner_1", "password": "good-password-123"})
	if login.Code != 200 {
		t.Fatalf("login status %d: %s", login.Code, login.Body.String())
	}
	profile := call(t, h, "GET", "/users/me", token, nil)
	if profile.Code != 200 {
		t.Fatalf("profile status %d", profile.Code)
	}
	got := decode[User](t, profile)
	if got.Username != "Runner_1" || got.Level != 0 {
		t.Fatalf("unexpected profile: %+v", got)
	}
}

func TestStarterIsPersistedAndOneTime(t *testing.T) {
	h := newTestServer().Handler()
	token := register(t, h, "starteruser")
	starter(t, h, token)
	if rr := call(t, h, "POST", "/characters/select", token, map[string]string{"type": "fox"}); rr.Code != 409 {
		t.Fatalf("second starter selection status=%d", rr.Code)
	}
	character := call(t, h, "GET", "/characters/me", token, nil)
	result := decode[map[string]any](t, character)
	if result["type"] != "wolf" {
		t.Fatalf("starter not persisted: %#v", result)
	}
}

func TestActivityOwnershipBatchAtomicityAndIdempotentFinish(t *testing.T) {
	h := newTestServer().Handler()
	token := register(t, h, "walkerone")
	other := register(t, h, "walkertwo")
	starter(t, h, token)
	started := call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"})
	if started.Code != 201 {
		t.Fatalf("start status %d: %s", started.Code, started.Body.String())
	}
	activity := decode[Activity](t, started)
	base := time.Now().UTC().Add(-time.Second).Truncate(time.Millisecond)
	valid := map[string]any{"sequence": 0, "timestamp": base, "latitude": 12.0, "longitude": 77.0, "accuracy_m": 5.0}
	invalid := map[string]any{"sequence": 2, "timestamp": base.Add(20 * time.Second), "latitude": 12.001, "longitude": 77.0, "accuracy_m": 5.0}
	batch := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": []any{valid, invalid}})
	if batch.Code != 422 {
		t.Fatalf("invalid batch status=%d: %s", batch.Code, batch.Body.String())
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), other, map[string]any{"samples": []any{valid}}); rr.Code != 404 {
		t.Fatalf("foreign sample status=%d", rr.Code)
	}
	first := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": []any{valid}})
	if first.Code != 200 {
		t.Fatalf("first sample status=%d: %s", first.Code, first.Body.String())
	}
	secondPoint := map[string]any{"sequence": 1, "timestamp": base.Add(3 * time.Second), "latitude": 12.0002, "longitude": 77.0, "accuracy_m": 5.0}
	second := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": []any{secondPoint}})
	if second.Code != 200 {
		t.Fatalf("second sample status=%d: %s", second.Code, second.Body.String())
	}
	finished := call(t, h, "POST", fmt.Sprintf("/activities/%s/finish", activity.ID), token, map[string]any{})
	if finished.Code != 200 {
		t.Fatalf("finish status=%d: %s", finished.Code, finished.Body.String())
	}
	var summary struct {
		XP       int      `json:"xp_awarded"`
		User     User     `json:"user"`
		Activity Activity `json:"activity"`
	}
	summary = decode[struct {
		XP       int      `json:"xp_awarded"`
		User     User     `json:"user"`
		Activity Activity `json:"activity"`
	}](t, finished)
	if summary.XP <= 0 || summary.Activity.VerifiedDistanceM <= 0 {
		t.Fatalf("distance rewards missing: %+v", summary)
	}
	retry := call(t, h, "POST", fmt.Sprintf("/activities/%s/finish", activity.ID), token, map[string]any{})
	var retrySummary struct {
		XP   int  `json:"xp_awarded"`
		User User `json:"user"`
	}
	retrySummary = decode[struct {
		XP   int  `json:"xp_awarded"`
		User User `json:"user"`
	}](t, retry)
	if retry.Code != 200 || retrySummary.XP != summary.XP || retrySummary.User.XP != summary.User.XP {
		t.Fatalf("finish retry changed rewards: first=%+v retry=%+v", summary, retrySummary)
	}
	list := call(t, h, "GET", "/activities", other, nil)
	var activityPage struct {
		Items      []Activity `json:"items"`
		NextCursor string     `json:"next_cursor"`
	}
	activityPage = decode[struct {
		Items      []Activity `json:"items"`
		NextCursor string     `json:"next_cursor"`
	}](t, list)
	if len(activityPage.Items) != 0 {
		t.Fatalf("foreign activity leaked: %+v", activityPage.Items)
	}
}

func TestRejectedSampleBatchDoesNotAdvanceSequence(t *testing.T) {
	h := newTestServer().Handler()
	token := register(t, h, "sampletester")
	starter(t, h, token)
	rr := call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "running"})
	activity := decode[Activity](t, rr)
	base := time.Now().UTC().Add(-time.Second)
	points := []any{map[string]any{"sequence": 0, "timestamp": base, "latitude": 0.0, "longitude": 0.0, "accuracy_m": 3.0}, map[string]any{"sequence": 1, "timestamp": base.Add(time.Second), "latitude": 91.0, "longitude": 0.0, "accuracy_m": 3.0}}
	bad := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": points})
	if bad.Code != 422 {
		t.Fatalf("invalid point status=%d", bad.Code)
	}
	good := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": points[:1]})
	var result struct {
		Next int `json:"next_sequence"`
	}
	result = decode[struct {
		Next int `json:"next_sequence"`
	}](t, good)
	if good.Code != 200 || result.Next != 1 {
		t.Fatalf("rejected batch mutated session: status=%d sequence=%d", good.Code, result.Next)
	}
}

func TestLevelCurve(t *testing.T) {
	cases := []struct{ xp, want int }{{0, 0}, {199, 0}, {200, 1}, {600, 2}, {1200, 3}}
	for _, tc := range cases {
		if got := levelForXP(tc.xp); got != tc.want {
			t.Errorf("levelForXP(%d)=%d want %d", tc.xp, got, tc.want)
		}
	}
}

func TestDistanceXPRemaindersAccumulateWithoutLoss(t *testing.T) {
	userXP, userRemainder := 0, 0
	characterXP, characterRemainder := 0, 0
	for range 2 {
		earned, remainder := awardXP(500, 100, userRemainder)
		userXP += earned
		userRemainder = remainder
		charEarned, charRemainder := awardXP(500, 50, characterRemainder)
		characterXP += charEarned
		characterRemainder = charRemainder
	}
	if userXP != 100 || userRemainder != 0 || characterXP != 50 || characterRemainder != 0 {
		t.Fatalf("XP remainder accounting lost distance rewards: user=%d/%d character=%d/%d", userXP, userRemainder, characterXP, characterRemainder)
	}
}
