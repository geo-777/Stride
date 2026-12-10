package api

import (
	"context"
	"fmt"
	"net/http"
	"testing"
	"time"
)

func demoFixture() DemoConfig {
	return DemoConfig{
		Username: "mvp_fixture", Password: "fixture-only-password",
		Starter: "fox", UserXP: 3000, CharacterXP: 1200, FindItem: "wind-dash",
	}
}

func loginDemoFixture(t *testing.T, h http.Handler, config DemoConfig) string {
	t.Helper()
	response := call(t, h, "POST", "/auth/login", "", map[string]string{
		"username": config.Username, "password": config.Password,
	})
	if response.Code != 200 {
		t.Fatalf("demo login: %d %s", response.Code, response.Body.String())
	}
	return decode[struct{ Token string }](t, response).Token
}

func TestDemoAccountDurabilityAndOptIn(t *testing.T) {
	ctx := context.Background()
	db := &stateHarness{}
	config := demoFixture()
	first := newTestServer()
	first.SetStore(db)
	if err := first.SeedDemo(ctx, config); err != nil {
		t.Fatal(err)
	}
	h := first.Handler()
	token := loginDemoFixture(t, h, config)
	initial := decode[User](t, call(t, h, "GET", "/users/me", token, nil))
	if initial.Level != 5 || initial.XP != 3000 {
		t.Fatalf("demo account: %+v", initial)
	}
	feed := httptestRequest(t, h, "POST", "/characters/feed", token, map[string]string{"item": "trail-snack"}, "fixture-feed-1")
	if feed.Code != 200 {
		t.Fatalf("feed failed: %s", feed.Body.String())
	}
	restarted := newTestServer()
	restarted.SetStore(db)
	next := restarted.Handler()
	if rr := call(t, next, "GET", "/users/me", token, nil); rr.Code != 401 {
		t.Fatalf("disabled demo token allowed: %d", rr.Code)
	}
	if rr := call(t, next, "POST", "/auth/login", "", map[string]string{"username": config.Username, "password": config.Password}); rr.Code != 401 {
		t.Fatalf("disabled demo login allowed: %d", rr.Code)
	}
	if err := restarted.SeedDemo(ctx, config); err != nil {
		t.Fatal(err)
	}
	newToken := loginDemoFixture(t, next, config)
	after := decode[User](t, call(t, next, "GET", "/users/me", newToken, nil))
	if after != initial || restarted.characterXP[after.ID] != 1225 || restarted.characters[after.ID] != "fox" || restarted.inventory[after.ID]["trail-snack"] != 1 {
		t.Fatal("restart reset or duplicated demo progress")
	}
}

func TestDemoSeedDoesNotOverwriteRegularAccount(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	config := demoFixture()
	token := register(t, h, config.Username)
	before := decode[User](t, call(t, h, "GET", "/users/me", token, nil))
	if err := s.SeedDemo(context.Background(), config); err == nil {
		t.Fatal("existing ordinary account was repurposed as demo")
	}
	if after := decode[User](t, call(t, h, "GET", "/users/me", token, nil)); before != after {
		t.Fatal("collision changed the existing account")
	}
}

func TestDemoFindOnePerTrailAndOrdinaryClaimGates(t *testing.T) {
	ctx := context.Background()
	config := demoFixture()
	db := &stateHarness{}
	s := newTestServer()
	s.SetStore(db)
	if err := s.SeedDemo(ctx, config); err != nil {
		t.Fatal(err)
	}
	h := s.Handler()
	token := loginDemoFixture(t, h, config)
	outsider := register(t, h, "fixture_other")
	const latitude, longitude = 20.0, 55.0
	nearby := fmt.Sprintf("/spawns/nearby?latitude=%g&longitude=%g", latitude, longitude)
	start := func(h http.Handler) Activity {
		t.Helper()
		rr := call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"})
		if rr.Code != 201 {
			t.Fatalf("start: %d %s", rr.Code, rr.Body.String())
		}
		return decode[Activity](t, rr)
	}
	sample := func(h http.Handler, a Activity, seq int, at time.Time) {
		t.Helper()
		rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": []map[string]any{{
			"sequence": seq, "timestamp": at, "latitude": latitude, "longitude": longitude, "accuracy_m": 5, "speed_mps": 0,
		}}})
		if rr.Code != 200 {
			t.Fatalf("samples: %d %s", rr.Code, rr.Body.String())
		}
	}
	find := func(h http.Handler, reason string) string {
		t.Helper()
		response := decode[collectionListing](t, call(t, h, "GET", nearby, token, nil))
		findID := ""
		for _, item := range response.Items {
			if item.Preview {
				continue
			}
			if findID != "" || item.Item != config.FindItem || item.Reason != reason || item.Distance == nil || *item.Distance > s.claimRadiusM {
				t.Fatalf("unexpected demo find: %+v", item)
			}
			findID = item.ID
		}
		if findID == "" {
			t.Fatal("missing demo find")
		}
		return findID
	}
	a := start(h)
	base := time.Now()
	sample(h, a, 0, base)
	findID := find(h, "stop_required")
	claim := "/spawns/" + findID + "/claim"
	body := map[string]string{"activity_id": a.ID}
	if rr := call(t, h, "POST", claim, token, body); rr.Code != 409 {
		t.Fatalf("first fix bypassed stationary gate: %d", rr.Code)
	}
	if rr := call(t, h, "POST", claim, outsider, body); rr.Code != 404 {
		t.Fatalf("another account could identify a private find: %d", rr.Code)
	}

	restarted := newTestServer()
	restarted.SetStore(db)
	if err := restarted.SeedDemo(ctx, config); err != nil {
		t.Fatal(err)
	}
	h = restarted.Handler()
	sample(h, a, 1, base.Add(3*time.Second))
	if got := find(h, ""); got != findID {
		t.Fatalf("restart changed find ID: %s != %s", got, findID)
	}
	if rr := call(t, h, "POST", claim, token, body); rr.Code != 200 {
		t.Fatalf("claim: %d %s", rr.Code, rr.Body.String())
	}
	if rr := call(t, h, "POST", claim, token, body); rr.Code != 409 {
		t.Fatalf("duplicate claim: %d", rr.Code)
	}
	finish := func(activity Activity) {
		t.Helper()
		rr := call(t, h, "POST", "/activities/"+activity.ID+"/finish", token, map[string]any{})
		if rr.Code != 200 {
			t.Fatalf("finish: %d %s", rr.Code, rr.Body.String())
		}
	}
	finish(a)
	next := start(h)
	sample(h, next, 0, time.Now())
	find(h, "stop_required")
	finish(next)
	if restarted.inventory[restarted.demoUserID][config.FindItem] != 1 {
		t.Fatal("finish granted a demo find without an explicit claim")
	}
}
