package api

import (
	"fmt"
	"net/http"
	"testing"
	"time"
)

// TestCharacterLevelRisesWithFoodXP protects the level reported to the client:
// combat already derives level from character XP, so the character endpoint must
// agree with it.
func TestCharacterLevelRisesWithFoodXP(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	token := register(t, h, "levelfood")
	starter(t, h, token)
	user := decode[User](t, call(t, h, http.MethodGet, "/users/me", token, nil))

	server.mu.Lock()
	server.inventory[user.ID]["trail-snack"] = 8
	server.mu.Unlock()

	for i := 0; i < 8; i++ {
		rr := httptestRequest(t, h, http.MethodPost, "/characters/feed", token,
			map[string]string{"item": "trail-snack"}, fmt.Sprintf("feed-key-%04d", i))
		if rr.Code != http.StatusOK {
			t.Fatalf("feed %d status = %d: %s", i, rr.Code, rr.Body.String())
		}
	}
	character := decode[map[string]any](t, call(t, h, http.MethodGet, "/characters/me", token, nil))
	if character["xp"].(float64) != 200 || character["level"].(float64) != 1 {
		t.Fatalf("character progression = %#v, want 200 XP and level 1", character)
	}

	replay := httptestRequest(t, h, http.MethodPost, "/characters/feed", token,
		map[string]string{"item": "trail-snack"}, "feed-key-0007")
	if replay.Code != http.StatusConflict {
		t.Fatalf("replayed feed status = %d, want 409", replay.Code)
	}
	notFood := httptestRequest(t, h, http.MethodPost, "/characters/feed", token,
		map[string]string{"item": "iron-guard"}, "feed-key-nope")
	if notFood.Code != http.StatusConflict {
		t.Fatalf("non-food feed status = %d, want 409", notFood.Code)
	}
	after := decode[map[string]any](t, call(t, h, http.MethodGet, "/characters/me", token, nil))
	if after["xp"].(float64) != 200 {
		t.Fatalf("rejected feeds changed character XP to %v", after["xp"])
	}
}

// TestBattleGuardHeavyEnergyAndActionHistory verifies the documented combat
// rules and that the server keeps a durable action log for each battle.
func TestBattleGuardHeavyEnergyAndActionHistory(t *testing.T) {
	store := &stateHarness{}
	secret := []byte("test-signing-secret-at-least-32-bytes-long")
	server := NewServer(secret)
	server.SetStore(store)
	h := server.Handler()

	one, two := register(t, h, "duelone"), register(t, h, "dueltwo")
	starter(t, h, one)
	starter(t, h, two)
	linkFriends(t, h, one, two)
	first := decode[User](t, call(t, h, http.MethodGet, "/users/me", one, nil))
	second := decode[User](t, call(t, h, http.MethodGet, "/users/me", two, nil))

	battle := decode[Battle](t, call(t, h, http.MethodPost, "/battles", one, map[string]string{"opponent_id": second.ID}))
	if rr := call(t, h, http.MethodPost, "/battles/"+battle.ID+"/accept", two, map[string]any{}); rr.Code != http.StatusOK {
		t.Fatalf("accept status = %d: %s", rr.Code, rr.Body.String())
	}

	heavy := decode[Battle](t, httptestRequest(t, h, http.MethodPost, "/battles/"+battle.ID+"/actions", one, map[string]string{"action": "heavy"}, "duel-key-0001"))
	if heavy.Energy[first.ID] != 4 {
		t.Fatalf("energy after heavy = %d, want 4", heavy.Energy[first.ID])
	}
	if len(heavy.Actions) != 1 || heavy.Actions[0].Action != "heavy" || heavy.Actions[0].PlayerID != first.ID {
		t.Fatalf("heavy action not logged: %+v", heavy.Actions)
	}

	guarded := decode[Battle](t, httptestRequest(t, h, http.MethodPost, "/battles/"+battle.ID+"/actions", two, map[string]string{"action": "guard"}, "duel-key-0002"))
	if len(guarded.Actions) != 2 || guarded.Actions[1].Action != "guard" || guarded.Actions[1].PlayerID != second.ID {
		t.Fatalf("guard action not logged: %+v", guarded.Actions)
	}

	hpBefore := guarded.HP[second.ID]
	attackerHPBefore := guarded.HP[first.ID]
	attack := guarded.Snapshots[first.ID].Attack
	defense := guarded.Snapshots[second.ID].Defense
	wantDamage := attack - defense
	if wantDamage < 1 {
		wantDamage = 1
	}
	blocked := wantDamage - (wantDamage+1)/2
	wantCounterDamage := blocked / 2
	wantDamage = (wantDamage + 1) / 2
	struck := decode[Battle](t, httptestRequest(t, h, http.MethodPost, "/battles/"+battle.ID+"/actions", one, map[string]string{"action": "strike"}, "duel-key-0003"))
	if hpBefore-struck.HP[second.ID] != wantDamage {
		t.Fatalf("guarded strike dealt %d, want %d", hpBefore-struck.HP[second.ID], wantDamage)
	}
	if len(struck.Actions) != 3 || struck.Actions[2].Damage != wantDamage {
		t.Fatalf("strike action not logged with damage: %+v", struck.Actions)
	}
	if struck.HP[first.ID] != attackerHPBefore-wantCounterDamage || struck.Actions[2].CounterDamage != wantCounterDamage {
		t.Fatalf("guard did not counter for %d: HP=%d action=%+v", wantCounterDamage, struck.HP[first.ID], struck.Actions[2])
	}

	restarted := NewServer(secret)
	restarted.SetStore(store)
	persisted := decode[Battle](t, call(t, restarted.Handler(), http.MethodGet, "/battles/"+battle.ID, one, nil))
	if len(persisted.Actions) != 3 || persisted.Actions[0].Action != "heavy" || persisted.Actions[2].Damage != wantDamage || persisted.Actions[2].CounterDamage != wantCounterDamage {
		t.Fatalf("battle actions did not survive restart: %+v", persisted.Actions)
	}
}

func TestSpawnLevelDistanceAndExpiryGates(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	token := register(t, h, "spawngates")
	starter(t, h, token)
	activity := startAtPoint(t, h, token, "walking", 12, 77)

	if err := server.AddSpawn(Spawn{ID: "level-gated", Lat: 12, Lon: 77, Item: "trail-snack", Capacity: 1, MinLevel: 5, Vetted: true, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	if rr := call(t, h, http.MethodPost, "/spawns/level-gated/claim", token, map[string]string{"activity_id": activity}); rr.Code != http.StatusForbidden {
		t.Fatalf("level-gated claim status = %d, want 403: %s", rr.Code, rr.Body.String())
	}

	if err := server.AddSpawn(Spawn{ID: "too-far", Lat: 12, Lon: 77, Item: "trail-snack", Capacity: 1, RequiredDistanceM: 10_000, Vetted: true, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	if rr := call(t, h, http.MethodPost, "/spawns/too-far/claim", token, map[string]string{"activity_id": activity}); rr.Code != http.StatusConflict {
		t.Fatalf("distance-gated claim status = %d, want 409", rr.Code)
	}

	if err := server.AddSpawn(Spawn{ID: "expiring", Lat: 12, Lon: 77, Item: "trail-snack", Capacity: 1, Vetted: true, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	server.mu.Lock()
	server.spawns["expiring"].ExpiresAt = time.Now().Add(-time.Second)
	server.mu.Unlock()
	if rr := call(t, h, http.MethodPost, "/spawns/expiring/claim", token, map[string]string{"activity_id": activity}); rr.Code != http.StatusConflict {
		t.Fatalf("expired claim status = %d, want 409", rr.Code)
	}
}

func TestUpgradeNeverDrivesInventoryNegative(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	token := register(t, h, "cardlimits")
	starter(t, h, token)
	activity := startAtPoint(t, h, token, "running", 5, 5)
	if err := server.AddSpawn(Spawn{ID: "one-card", Lat: 5, Lon: 5, Item: "iron-guard", Capacity: 1, Vetted: true, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	if rr := call(t, h, http.MethodPost, "/spawns/one-card/claim", token, map[string]string{"activity_id": activity}); rr.Code != http.StatusOK {
		t.Fatalf("claim status = %d: %s", rr.Code, rr.Body.String())
	}
	if rr := httptestRequest(t, h, http.MethodPost, "/inventory/iron-guard/upgrade", token, map[string]any{}, "card-key-0001"); rr.Code != http.StatusOK {
		t.Fatalf("unlock status = %d: %s", rr.Code, rr.Body.String())
	}
	if rr := httptestRequest(t, h, http.MethodPost, "/inventory/iron-guard/upgrade", token, map[string]any{}, "card-key-0002"); rr.Code != http.StatusConflict {
		t.Fatalf("upgrade without cards status = %d, want 409", rr.Code)
	}
	inventory := decode[map[string]map[string]map[string]any](t, call(t, h, http.MethodGet, "/inventory", token, nil))
	if quantity := inventory["items"]["iron-guard"]["quantity"].(float64); quantity != 0 {
		t.Fatalf("failed upgrade changed inventory to %v cards", quantity)
	}
}

func TestFriendRejectAllowsNewRequestAndWeeklyStatsCountsFinished(t *testing.T) {
	h := newTestServer().Handler()
	one, two := register(t, h, "rejectone"), register(t, h, "rejecttwo")
	starter(t, h, one)
	twoUser := decode[User](t, call(t, h, http.MethodGet, "/users/me", two, nil))
	oneUser := decode[User](t, call(t, h, http.MethodGet, "/users/me", one, nil))

	if rr := call(t, h, http.MethodPost, "/friends/request", one, map[string]string{"receiver_id": twoUser.ID}); rr.Code != http.StatusCreated {
		t.Fatalf("first request status = %d", rr.Code)
	}
	if rr := call(t, h, http.MethodPost, "/friends/request", one, map[string]string{"receiver_id": twoUser.ID}); rr.Code != http.StatusConflict {
		t.Fatalf("duplicate request status = %d, want 409", rr.Code)
	}
	if rr := call(t, h, http.MethodPost, "/friends/"+oneUser.ID+"/reject", two, map[string]any{}); rr.Code != http.StatusOK {
		t.Fatalf("reject status = %d", rr.Code)
	}
	if rr := call(t, h, http.MethodPost, "/friends/request", one, map[string]string{"receiver_id": twoUser.ID}); rr.Code != http.StatusCreated {
		t.Fatalf("request after reject status = %d, want 201", rr.Code)
	}

	activate := startAtPoint(t, h, one, "walking", 12, 77)
	if rr := call(t, h, http.MethodPost, "/activities/"+activate+"/finish", one, map[string]any{}); rr.Code != http.StatusOK {
		t.Fatalf("finish status = %d: %s", rr.Code, rr.Body.String())
	}
	startAtPoint(t, h, one, "walking", 12, 77) // started but unfinished, must not count
	stats := decode[map[string]any](t, call(t, h, http.MethodGet, "/activities/stats/weekly", one, nil))
	if stats["activities"].(float64) != 1 {
		t.Fatalf("weekly activities = %v, want 1", stats["activities"])
	}
	byMode := stats["by_mode"].(map[string]any)
	if byMode["walking"].(float64) != 1 || byMode["running"].(float64) != 0 {
		t.Fatalf("weekly by_mode = %#v", byMode)
	}
}

// TestOutOfRangeTelemetryIsDroppedNotRejected protects the upload outbox: an
// implausible steps/speed/sensor reading used to reject the whole batch with
// 422, so the client retried it forever and the activity never finished.
func TestOutOfRangeTelemetryIsDroppedNotRejected(t *testing.T) {
	h := newTestServer().Handler()
	token := register(t, h, "telemetrydrop")
	starter(t, h, token)
	activity := decode[Activity](t, call(t, h, http.MethodPost, "/activities/start", token, map[string]string{"mode": "walking"}))
	base := time.Now().UTC().Add(-4 * time.Second)
	samples := []any{
		map[string]any{"sequence": 0, "timestamp": base, "latitude": 12.0, "longitude": 77.0, "accuracy_m": 5.0, "motion": "walking", "steps_delta": 12, "speed_mps": 1.2},
		map[string]any{"sequence": 1, "timestamp": base.Add(8 * time.Second), "latitude": 12.0002, "longitude": 77.0, "accuracy_m": 5.0, "motion": "walking", "steps_delta": 1000, "speed_mps": 200.0, "accel_rms": 500.0, "gyro_rms": 500.0},
	}
	rr := call(t, h, http.MethodPost, "/activities/"+activity.ID+"/samples", token, map[string]any{"samples": samples})
	if rr.Code != http.StatusOK {
		t.Fatalf("out-of-range telemetry status = %d, want 200: %s", rr.Code, rr.Body.String())
	}
	synced := decode[map[string]any](t, rr)
	if synced["next_sequence"].(float64) != 2 {
		t.Fatalf("next_sequence = %v, want 2", synced["next_sequence"])
	}
	if synced["verified_distance_m"].(float64) <= 0 {
		t.Fatalf("valid GPS distance was dropped with the bad telemetry: %v", synced["verified_distance_m"])
	}
	route := decode[struct {
		Points []RoutePoint `json:"points"`
	}](t, call(t, h, http.MethodGet, "/activities/"+activity.ID+"/route?after_sequence=-1", token, nil))
	if len(route.Points) != 2 {
		t.Fatalf("stored points = %d, want 2", len(route.Points))
	}
	point := route.Points[1]
	if point.StepsDelta != nil || point.SpeedMPS != nil || point.AccelRMS != nil || point.GyroRMS != nil {
		t.Fatalf("out-of-range telemetry was persisted: %+v", point)
	}
	if point.ExcludedReason != "" {
		t.Fatalf("a valid GPS point was excluded because of telemetry: %q", point.ExcludedReason)
	}
}

// TestFriendRequestsExposeSentDirection keeps the requester's UI honest: without
// this the ADD button reappears and the retry answers 409.
func TestFriendRequestsExposeSentDirection(t *testing.T) {
	h := newTestServer().Handler()
	one, two := register(t, h, "sentone"), register(t, h, "senttwo")
	oneUser := decode[User](t, call(t, h, http.MethodGet, "/users/me", one, nil))
	twoUser := decode[User](t, call(t, h, http.MethodGet, "/users/me", two, nil))

	if rr := call(t, h, http.MethodPost, "/friends/request", one, map[string]string{"receiver_id": twoUser.ID}); rr.Code != http.StatusCreated {
		t.Fatalf("request status = %d", rr.Code)
	}
	sender := decode[struct {
		PendingSent []map[string]any `json:"pending_sent"`
	}](t, call(t, h, http.MethodGet, "/friends", one, nil))
	if len(sender.PendingSent) != 1 || sender.PendingSent[0]["id"] != twoUser.ID {
		t.Fatalf("requester pending_sent = %#v", sender.PendingSent)
	}
	if _, ok := sender.PendingSent[0]["level"]; !ok {
		t.Fatalf("pending_sent is missing level: %#v", sender.PendingSent[0])
	}
	receiver := decode[struct {
		PendingReceived []map[string]any `json:"pending_received"`
	}](t, call(t, h, http.MethodGet, "/friends", two, nil))
	if len(receiver.PendingReceived) != 1 || receiver.PendingReceived[0]["id"] != oneUser.ID {
		t.Fatalf("receiver pending_received = %#v", receiver.PendingReceived)
	}
	if _, ok := receiver.PendingReceived[0]["level"]; !ok {
		t.Fatalf("pending_received is missing level: %#v", receiver.PendingReceived[0])
	}

	if rr := call(t, h, http.MethodPost, "/friends/"+oneUser.ID+"/accept", two, map[string]any{}); rr.Code != http.StatusOK {
		t.Fatalf("accept status = %d: %s", rr.Code, rr.Body.String())
	}
	after := decode[struct {
		PendingSent     []map[string]any `json:"pending_sent"`
		PendingReceived []map[string]any `json:"pending_received"`
	}](t, call(t, h, http.MethodGet, "/friends", one, nil))
	if len(after.PendingSent) != 0 || len(after.PendingReceived) != 0 {
		t.Fatalf("accepted request still pending: %#v %#v", after.PendingSent, after.PendingReceived)
	}
}

func TestBattleMetadataPendingDeclineAndDemoIsolation(t *testing.T) {
	store := &stateHarness{}
	secret := []byte("test-signing-secret-at-least-32-bytes-long")
	server := NewServer(secret)
	server.SetStore(store)
	if err := server.SeedDemo(t.Context(), DemoConfig{Username: "hidden_demo", Password: "good-password-123", Starter: "fox"}); err != nil {
		t.Fatal(err)
	}
	h := server.Handler()

	one, two := register(t, h, "metaone"), register(t, h, "metatwo")
	starter(t, h, one)
	if rr := call(t, h, http.MethodPost, "/characters/select", two, map[string]string{"type": "bear"}); rr.Code != 201 {
		t.Fatal(rr.Body.String())
	}
	linkFriends(t, h, one, two)
	u1 := decode[User](t, call(t, h, http.MethodGet, "/users/me", one, nil))
	u2 := decode[User](t, call(t, h, http.MethodGet, "/users/me", two, nil))

	created := decode[Battle](t, call(t, h, http.MethodPost, "/battles", one, map[string]string{"opponent_id": u2.ID}))
	if created.PlayerUsernames[u1.ID] != "metaone" || created.PlayerUsernames[u2.ID] != "metatwo" {
		t.Fatalf("missing player usernames: %+v", created.PlayerUsernames)
	}
	declined := decode[Battle](t, call(t, h, http.MethodPost, "/battles/"+created.ID+"/surrender", two, map[string]any{}))
	if declined.Status != "cancelled" || declined.EndReason != "declined" {
		t.Fatalf("invitee decline = %+v", declined)
	}

	second := decode[Battle](t, call(t, h, http.MethodPost, "/battles", one, map[string]string{"opponent_id": u2.ID}))
	accepted := decode[Battle](t, call(t, h, http.MethodPost, "/battles/"+second.ID+"/accept", two, map[string]any{}))
	if accepted.Snapshots[u1.ID].CharacterType != "wolf" || accepted.Snapshots[u2.ID].CharacterType != "bear" {
		t.Fatalf("snapshot character types missing: %+v", accepted.Snapshots)
	}

	restarted := NewServer(secret)
	restarted.SetStore(store)
	rh := restarted.Handler()
	search := decode[map[string][]map[string]any](t, call(t, rh, http.MethodGet, "/users/search?q=hidden_demo", one, nil))
	if len(search["users"]) != 0 {
		t.Fatalf("disabled demo account leaked in search: %+v", search)
	}
	board := decode[map[string]any](t, call(t, rh, http.MethodGet, "/leaderboards?scope=all", one, nil))
	for _, row := range board["entries"].([]any) {
		if row.(map[string]any)["username"] == "hidden_demo" {
			t.Fatalf("disabled demo account leaked in leaderboard: %+v", board)
		}
	}
}
