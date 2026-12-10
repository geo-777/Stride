package api

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestAuthenticationRequiresBearerScheme(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "bearercheck")
	req := httptest.NewRequest(http.MethodGet, "/users/me", nil)
	req.Header.Set("Authorization", token)
	rr := httptest.NewRecorder()
	h.ServeHTTP(rr, req)
	if rr.Code != http.StatusUnauthorized {
		t.Fatalf("bare token status = %d, want 401", rr.Code)
	}
}

func TestAuthenticationRejectsUnsupportedJWTAlgorithm(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "algorithmcheck")
	parts := strings.Split(token, ".")
	if len(parts) != 3 {
		t.Fatalf("issued token has %d parts", len(parts))
	}
	header, err := json.Marshal(map[string]string{"alg": "none", "typ": "JWT"})
	if err != nil {
		t.Fatal(err)
	}
	parts[0] = base64.RawURLEncoding.EncodeToString(header)
	unsigned := parts[0] + "." + parts[1]
	parts[2] = base64.RawURLEncoding.EncodeToString(hmacForTest(s.secret, unsigned))
	badToken := strings.Join(parts, ".")
	rr := call(t, h, http.MethodGet, "/users/me", badToken, nil)
	if rr.Code != http.StatusUnauthorized {
		t.Fatalf("unsupported JWT algorithm status = %d, want 401", rr.Code)
	}
}

func TestActivityRejectsFutureDatedSamples(t *testing.T) {
	h := newTestServer().Handler()
	token := register(t, h, "futurepoint")
	starter(t, h, token)
	started := call(t, h, http.MethodPost, "/activities/start", token, map[string]string{"mode": "walking"})
	if started.Code != http.StatusCreated {
		t.Fatalf("start status = %d: %s", started.Code, started.Body.String())
	}
	activity := decode[Activity](t, started)
	point := map[string]any{
		"sequence": 0, "timestamp": time.Now().UTC().Add(30 * time.Second),
		"latitude": 12.0, "longitude": 77.0, "accuracy_m": 5.0,
	}
	rr := call(t, h, http.MethodPost, "/activities/"+activity.ID+"/samples", token, map[string]any{"samples": []any{point}})
	if rr.Code != http.StatusUnprocessableEntity {
		t.Fatalf("future sample status = %d, want 422: %s", rr.Code, rr.Body.String())
	}
}

func TestActivityAccumulatesSubmeterSegments(t *testing.T) {
	h := newTestServer().Handler()
	token := register(t, h, "fractionaldistance")
	starter(t, h, token)
	started := call(t, h, http.MethodPost, "/activities/start", token, map[string]string{"mode": "walking"})
	if started.Code != http.StatusCreated {
		t.Fatalf("start status = %d: %s", started.Code, started.Body.String())
	}
	activity := decode[Activity](t, started)
	base := time.Now().UTC()
	longitude := 77.0
	points := make([]any, 0, 11)
	for sequence := 0; sequence < 11; sequence++ {
		if sequence > 0 {
			longitude += 0.6 / 111_320
		}
		points = append(points, map[string]any{
			"sequence": sequence, "timestamp": base.Add(time.Duration(sequence*400) * time.Millisecond),
			"latitude": 12.0, "longitude": longitude, "accuracy_m": 5.0,
		})
	}
	rr := call(t, h, http.MethodPost, "/activities/"+activity.ID+"/samples", token, map[string]any{"samples": points})
	if rr.Code != http.StatusOK {
		t.Fatalf("sample upload status = %d: %s", rr.Code, rr.Body.String())
	}
	result := decode[map[string]any](t, rr)
	distance, ok := result["verified_distance_m"].(float64)
	if !ok || distance < 4 {
		t.Fatalf("verified distance = %v m after roughly 6 m of small segments; fractional distance appears lost", result["verified_distance_m"])
	}
}

func TestActivityRewardsPersistAcrossServerRestart(t *testing.T) {
	persistent := &stateHarness{}
	secret := []byte("test-signing-secret-at-least-32-bytes-long")
	first := NewServer(secret)
	first.SetStore(persistent)
	firstHandler := first.Handler()

	token := register(t, firstHandler, "activityrestart")
	starter(t, firstHandler, token)
	started := call(t, firstHandler, http.MethodPost, "/activities/start", token, map[string]string{"mode": "running"})
	if started.Code != http.StatusCreated {
		t.Fatalf("start status = %d: %s", started.Code, started.Body.String())
	}
	activity := decode[Activity](t, started)
	base := time.Now().UTC().Add(-time.Second)
	points := []any{
		map[string]any{"sequence": 0, "timestamp": base, "latitude": 12.0, "longitude": 77.0, "accuracy_m": 5.0},
		map[string]any{"sequence": 1, "timestamp": base.Add(3 * time.Second), "latitude": 12.0001, "longitude": 77.0, "accuracy_m": 5.0},
	}
	uploaded := call(t, firstHandler, http.MethodPost, "/activities/"+activity.ID+"/samples", token, map[string]any{"samples": points})
	if uploaded.Code != http.StatusOK {
		t.Fatalf("sample status = %d: %s", uploaded.Code, uploaded.Body.String())
	}
	finished := call(t, firstHandler, http.MethodPost, "/activities/"+activity.ID+"/finish", token, map[string]any{})
	if finished.Code != http.StatusOK {
		t.Fatalf("finish status = %d: %s", finished.Code, finished.Body.String())
	}
	firstSummary := decode[map[string]any](t, finished)
	firstUser := firstSummary["user"].(map[string]any)
	firstXP := firstUser["xp"].(float64)
	if firstXP <= 0 {
		t.Fatalf("expected earned XP before restart, got %v", firstXP)
	}

	second := NewServer(secret)
	second.SetStore(persistent)
	secondHandler := second.Handler()
	profile := call(t, secondHandler, http.MethodGet, "/users/me", token, nil)
	if profile.Code != http.StatusOK {
		t.Fatalf("profile after restart status = %d: %s", profile.Code, profile.Body.String())
	}
	restartedUser := decode[User](t, profile)
	if float64(restartedUser.XP) != firstXP {
		t.Fatalf("user XP after restart = %d, want %v", restartedUser.XP, firstXP)
	}
	listed := call(t, secondHandler, http.MethodGet, "/activities", token, nil)
	if listed.Code != http.StatusOK {
		t.Fatalf("history after restart status = %d", listed.Code)
	}
	activities := decode[[]Activity](t, listed)
	if len(activities) != 1 || activities[0].ID != activity.ID || activities[0].Status != "finished" {
		t.Fatalf("activity state after restart = %+v", activities)
	}
	retry := call(t, secondHandler, http.MethodPost, "/activities/"+activity.ID+"/finish", token, map[string]any{})
	if retry.Code != http.StatusOK {
		t.Fatalf("finish retry after restart status = %d: %s", retry.Code, retry.Body.String())
	}
	retrySummary := decode[map[string]any](t, retry)
	retryUser := retrySummary["user"].(map[string]any)
	if retryUser["xp"].(float64) != firstXP {
		t.Fatalf("finish retry changed XP after restart: before=%v after=%v", firstXP, retryUser["xp"])
	}
}

func hmacForTest(secret []byte, value string) []byte {
	mac := hmac.New(sha256.New, secret)
	_, _ = mac.Write([]byte(value))
	return mac.Sum(nil)
}
