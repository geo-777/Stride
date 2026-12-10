package api

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"sync"
	"testing"
	"time"
)

func startAtPoint(t *testing.T, h http.Handler, token, mode string, lat, lon float64) string {
	t.Helper()
	started := call(t, h, "POST", "/activities/start", token, map[string]string{"mode": mode})
	if started.Code != 201 {
		t.Fatalf("start activity: %d %s", started.Code, started.Body.String())
	}
	activity := decode[Activity](t, started)
	base := time.Now().UTC().Add(-4 * time.Second)
	points := []any{map[string]any{"sequence": 0, "timestamp": base, "latitude": lat, "longitude": lon, "accuracy_m": 5.0}, map[string]any{"sequence": 1, "timestamp": base.Add(3 * time.Second), "latitude": lat, "longitude": lon, "accuracy_m": 5.0}}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": points}); rr.Code != 200 {
		t.Fatalf("upload activity point: %d %s", rr.Code, rr.Body.String())
	}
	return activity.ID
}

func TestSpawnClaimIsAtomicAndRequiresOwnedActiveActivity(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	one, two := register(t, h, "claimone"), register(t, h, "claimtwo")
	starter(t, h, one)
	starter(t, h, two)
	oneActivity := startAtPoint(t, h, one, "walking", 12, 77)
	twoActivity := startAtPoint(t, h, two, "walking", 12, 77)
	spawn := Spawn{ID: "one-capacity", Lat: 12, Lon: 77, Item: "trail-snack", Capacity: 1, Limited: true, Vetted: true, ExpiresAt: time.Now().Add(time.Hour)}
	if err := server.AddSpawn(spawn); err != nil {
		t.Fatal(err)
	}
	// A valid activity belonging to another account cannot authorize a claim.
	foreign := call(t, h, "POST", "/spawns/one-capacity/claim", one, map[string]string{"activity_id": twoActivity})
	if foreign.Code != 409 {
		t.Fatalf("foreign activity claim status=%d", foreign.Code)
	}
	responses := make(chan int, 2)
	var wg sync.WaitGroup
	for _, request := range []struct{ token, activity string }{{one, oneActivity}, {two, twoActivity}} {
		wg.Add(1)
		go func(token, activity string) {
			defer wg.Done()
			rr := call(t, h, "POST", "/spawns/one-capacity/claim", token, map[string]string{"activity_id": activity})
			responses <- rr.Code
		}(request.token, request.activity)
	}
	wg.Wait()
	close(responses)
	successes, conflicts := 0, 0
	for status := range responses {
		if status == 200 {
			successes++
		}
		if status == 409 {
			conflicts++
		}
	}
	if successes != 1 || conflicts != 1 {
		t.Fatalf("expected one claim winner, got success=%d conflict=%d", successes, conflicts)
	}
}

func TestCardUnlockUpgradeAndEquipValidation(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	token := register(t, h, "cardtester")
	starter(t, h, token)
	activity := startAtPoint(t, h, token, "running", 5, 5)
	if err := server.AddSpawn(Spawn{ID: "card", Lat: 5, Lon: 5, Item: "iron-guard", Capacity: 2, Vetted: true, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	claimed := call(t, h, "POST", "/spawns/card/claim", token, map[string]string{"activity_id": activity})
	if claimed.Code != 200 {
		t.Fatalf("claim card: %d %s", claimed.Code, claimed.Body.String())
	}
	upgrade := call(t, h, "POST", "/inventory/iron-guard/upgrade", token, map[string]string{})
	if upgrade.Code != 400 {
		t.Fatalf("missing idempotency key status=%d", upgrade.Code)
	}
	req := httptestRequest(t, h, "POST", "/inventory/iron-guard/upgrade", token, map[string]string{}, "upgrade-key-0001")
	if req.Code != 200 {
		t.Fatalf("unlock card: %d %s", req.Code, req.Body.String())
	}
	var result struct {
		Level     int `json:"level"`
		Remaining int `json:"cards_remaining"`
	}
	result = decode[struct {
		Level     int `json:"level"`
		Remaining int `json:"cards_remaining"`
	}](t, req)
	if result.Level != 1 || result.Remaining != 0 {
		t.Fatalf("unexpected upgrade: %+v", result)
	}
	duplicate := httptestRequest(t, h, "POST", "/inventory/iron-guard/upgrade", token, map[string]string{}, "upgrade-key-0001")
	if duplicate.Code != 409 {
		t.Fatalf("duplicate mutation status=%d", duplicate.Code)
	}
	equipped := call(t, h, "POST", "/characters/equip", token, map[string]string{"item": "iron-guard", "slot": "body"})
	if equipped.Code != 200 {
		t.Fatalf("equip unlocked armour: %d %s", equipped.Code, equipped.Body.String())
	}
	if rr := call(t, h, "POST", "/characters/equip", token, map[string]string{"item": "iron-guard", "slot": "invalid"}); rr.Code != 400 {
		t.Fatalf("invalid slot status=%d", rr.Code)
	}
}

func TestBattleTurnOrderAndServerResolvedWinner(t *testing.T) {
	h := newTestServer().Handler()
	firstToken, secondToken := register(t, h, "battleone"), register(t, h, "battletwo")
	starter(t, h, firstToken)
	starter(t, h, secondToken)
	secondProfile := call(t, h, "GET", "/users/me", secondToken, nil)
	second := decode[User](t, secondProfile)
	firstProfile := call(t, h, "GET", "/users/me", firstToken, nil)
	first := decode[User](t, firstProfile)
	if rr := call(t, h, "POST", "/friends/request", firstToken, map[string]string{"receiver_id": second.ID}); rr.Code != 201 {
		t.Fatalf("friend request: %d %s", rr.Code, rr.Body.String())
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/friends/%s/accept", first.ID), secondToken, map[string]any{}); rr.Code != 200 {
		t.Fatalf("friend accept: %d %s", rr.Code, rr.Body.String())
	}
	created := call(t, h, "POST", "/battles", firstToken, map[string]string{"opponent_id": second.ID})
	if created.Code != 201 {
		t.Fatalf("create battle: %d %s", created.Code, created.Body.String())
	}
	battle := decode[Battle](t, created)
	if rr := call(t, h, "POST", fmt.Sprintf("/battles/%s/accept", battle.ID), firstToken, map[string]any{}); rr.Code != 404 {
		t.Fatalf("non-invitee accept status=%d", rr.Code)
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/battles/%s/accept", battle.ID), secondToken, map[string]any{}); rr.Code != 200 {
		t.Fatalf("accept battle status=%d", rr.Code)
	}
	if rr := httptestRequest(t, h, "POST", fmt.Sprintf("/battles/%s/actions", battle.ID), firstToken, map[string]string{"action": "strike"}, "battle-action-000"); rr.Code != 200 {
		t.Fatalf("first turn: %d %s", rr.Code, rr.Body.String())
	}
	if rr := httptestRequest(t, h, "POST", fmt.Sprintf("/battles/%s/actions", battle.ID), firstToken, map[string]string{"action": "strike"}, "battle-action-001"); rr.Code != 409 {
		t.Fatalf("out-of-turn action status=%d", rr.Code)
	}
	for turn := 1; turn < 14; turn++ {
		token := firstToken
		if turn%2 == 1 {
			token = secondToken
		}
		rr := httptestRequest(t, h, "POST", fmt.Sprintf("/battles/%s/actions", battle.ID), token, map[string]string{"action": "strike"}, fmt.Sprintf("battle-action-%03d", turn))
		if rr.Code != 200 {
			t.Fatalf("turn %d status %d: %s", turn, rr.Code, rr.Body.String())
		}
		battle = decode[Battle](t, rr)
		if battle.Status == "complete" {
			break
		}
	}
	if battle.Status != "complete" || battle.Winner != battle.PlayerOne || battle.HP[battle.PlayerTwo] != 0 {
		t.Fatalf("server did not resolve battle: %+v", battle)
	}
	if rr := call(t, h, "GET", fmt.Sprintf("/battles/%s", battle.ID), secondToken, nil); rr.Code != 200 {
		t.Fatalf("participant could not retrieve battle: %d", rr.Code)
	}
}

func TestBattleSnapshotsDerivedStatsTimeoutSurrenderAndReconnect(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	firstToken, secondToken := register(t, h, "snapshotone"), register(t, h, "snapshottwo")
	starter(t, h, firstToken)
	starter(t, h, secondToken)
	first := decode[User](t, call(t, h, "GET", "/users/me", firstToken, nil))
	second := decode[User](t, call(t, h, "GET", "/users/me", secondToken, nil))
	if rr := call(t, h, "POST", "/friends/request", firstToken, map[string]string{"receiver_id": second.ID}); rr.Code != 201 {
		t.Fatalf("friend request: %d", rr.Code)
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/friends/%s/accept", first.ID), secondToken, map[string]any{}); rr.Code != 200 {
		t.Fatalf("friend accept: %d", rr.Code)
	}
	server.mu.Lock()
	server.itemLevels[first.ID]["iron-guard"] = 1
	server.equipment[first.ID]["body"] = "iron-guard"
	server.itemLevels[first.ID]["quick-strike"] = 1
	server.moves[first.ID][1] = "quick-strike"
	server.mu.Unlock()
	created := call(t, h, "POST", "/battles", firstToken, map[string]string{"opponent_id": second.ID})
	battle := decode[Battle](t, created)
	if rr := call(t, h, "POST", fmt.Sprintf("/battles/%s/accept", battle.ID), secondToken, map[string]any{}); rr.Code != 200 {
		t.Fatalf("accept battle: %d", rr.Code)
	}
	battle = decode[Battle](t, call(t, h, "GET", fmt.Sprintf("/battles/%s", battle.ID), firstToken, nil))
	stats := battle.Snapshots[first.ID]
	if stats.MaxHP != 90 || stats.Attack != 25 || stats.Defense != 8 || len(stats.Loadout) != 2 {
		t.Fatalf("loadout stats not snapshotted: %+v", stats)
	}
	server.mu.Lock()
	server.battles[battle.ID].TurnDeadline = time.Now().Add(-time.Second)
	server.mu.Unlock()
	reconnected := call(t, h, "GET", fmt.Sprintf("/battles/%s", battle.ID), firstToken, nil)
	battle = decode[Battle](t, reconnected)
	if battle.Status != "complete" || battle.EndReason != "timeout" || battle.Winner != second.ID {
		t.Fatalf("timeout state not resolved on reconnect: %+v", battle)
	}
	secondBattle := decode[Battle](t, call(t, h, "POST", "/battles", firstToken, map[string]string{"opponent_id": second.ID}))
	if rr := call(t, h, "POST", fmt.Sprintf("/battles/%s/accept", secondBattle.ID), secondToken, map[string]any{}); rr.Code != 200 {
		t.Fatalf("accept second battle: %d", rr.Code)
	}
	surrendered := call(t, h, "POST", fmt.Sprintf("/battles/%s/surrender", secondBattle.ID), firstToken, map[string]any{})
	battle = decode[Battle](t, surrendered)
	if battle.Status != "complete" || battle.EndReason != "surrender" || battle.Winner != second.ID {
		t.Fatalf("surrender did not resolve: %+v", battle)
	}
}

func TestPauseResumeResetsDistanceAnchor(t *testing.T) {
	h := newTestServer().Handler()
	token := register(t, h, "pausetester")
	starter(t, h, token)
	started := call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"})
	activity := decode[Activity](t, started)
	base := time.Now().UTC().Add(-time.Second)
	first := map[string]any{"sequence": 0, "timestamp": base, "latitude": 20.0, "longitude": 78.0, "accuracy_m": 5.0}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": []any{first}}); rr.Code != 200 {
		t.Fatalf("first sample: %d %s", rr.Code, rr.Body.String())
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/pause", activity.ID), token, map[string]any{}); rr.Code != 200 {
		t.Fatalf("pause: %d %s", rr.Code, rr.Body.String())
	}
	blocked := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": []any{map[string]any{"sequence": 1, "timestamp": base.Add(time.Second), "latitude": 20.00001, "longitude": 78.0, "accuracy_m": 5.0}}})
	if blocked.Code != 404 {
		t.Fatalf("paused upload status=%d", blocked.Code)
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/resume", activity.ID), token, map[string]any{}); rr.Code != 200 {
		t.Fatalf("resume: %d %s", rr.Code, rr.Body.String())
	}
	second := map[string]any{"sequence": 1, "timestamp": time.Now().UTC(), "latitude": 20.00001, "longitude": 78.0, "accuracy_m": 5.0}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": []any{second}}); rr.Code != 200 {
		t.Fatalf("resumed sample: %d %s", rr.Code, rr.Body.String())
	}
	finished := call(t, h, "POST", fmt.Sprintf("/activities/%s/finish", activity.ID), token, map[string]any{})
	var result struct {
		Activity Activity `json:"activity"`
	}
	result = decode[struct {
		Activity Activity `json:"activity"`
	}](t, finished)
	if result.Activity.VerifiedDistanceM != 0 {
		t.Fatalf("distance bridged paused gap: %+v", result.Activity)
	}
}

func TestPersonalDistanceMilestoneRewardIsDedupeSafe(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	token := register(t, h, "milestonetest")
	starter(t, h, token)
	started := call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"})
	activity := decode[Activity](t, started)
	base := time.Now().UTC().Add(-60 * time.Second)
	server.mu.Lock()
	server.activities[activity.ID].StartedAt = base
	server.mu.Unlock()
	points := make([]any, 0, 5)
	for i := 0; i < 5; i++ {
		points = append(points, map[string]any{"sequence": i, "timestamp": base.Add(time.Duration(i*10) * time.Second), "latitude": 0.0, "longitude": 77 + float64(i)*0.0009, "accuracy_m": 5.0})
	}
	upload := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": points})
	if upload.Code != 200 {
		t.Fatalf("samples: %d %s", upload.Code, upload.Body.String())
	}
	var awards struct {
		Count    int `json:"milestone_rewards_awarded"`
		Distance int `json:"verified_distance_m"`
	}
	awards = decode[struct {
		Count    int `json:"milestone_rewards_awarded"`
		Distance int `json:"verified_distance_m"`
	}](t, upload)
	if awards.Count != 1 || awards.Distance < 300 {
		t.Fatalf("expected one reward at milestone, got %+v", awards)
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": points}); rr.Code != 422 {
		t.Fatalf("replayed sequence status=%d", rr.Code)
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/finish", activity.ID), token, map[string]any{}); rr.Code != 200 {
		t.Fatalf("finish: %d", rr.Code)
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/finish", activity.ID), token, map[string]any{}); rr.Code != 200 {
		t.Fatalf("finish retry: %d", rr.Code)
	}
	inventory := call(t, h, "GET", "/inventory", token, nil)
	data := decode[map[string]map[string]map[string]any](t, inventory)
	if quantity := data["items"]["trail-snack"]["quantity"]; quantity != float64(1) {
		t.Fatalf("milestone reward duplicated or missing: inventory=%#v", data)
	}
}

func TestFriendSearchAndLeaderboardArePrivacySafe(t *testing.T) {
	h := newTestServer().Handler()
	one, two := register(t, h, "privacyone"), register(t, h, "privacytwo")
	if rr := call(t, h, "GET", "/users/search?q=privacy", one, nil); rr.Code != 200 {
		t.Fatalf("search status=%d", rr.Code)
	}
	profile := call(t, h, "GET", "/users/me", two, nil)
	user := decode[User](t, profile)
	if rr := call(t, h, "POST", "/friends/request", one, map[string]string{"receiver_id": user.ID}); rr.Code != 201 {
		t.Fatalf("request status=%d: %s", rr.Code, rr.Body.String())
	}
	requester := call(t, h, "GET", "/users/me", one, nil)
	sender := decode[User](t, requester)
	if rr := call(t, h, "POST", fmt.Sprintf("/friends/%s/accept", sender.ID), two, map[string]any{}); rr.Code != 200 {
		t.Fatalf("accept status=%d", rr.Code)
	}
	friends := call(t, h, "GET", "/friends", one, nil)
	if !strings.Contains(friends.Body.String(), "privacytwo") || strings.Contains(friends.Body.String(), "latitude") {
		t.Fatalf("friend response contains bad data: %s", friends.Body.String())
	}
	board := call(t, h, "GET", "/leaderboards?scope=friends", one, nil)
	if !strings.Contains(board.Body.String(), "privacytwo") || strings.Contains(board.Body.String(), "latitude") {
		t.Fatalf("leaderboard privacy/visibility incorrect: %s", board.Body.String())
	}
}

func TestNearbyPlayersAreOptInFreshAndApproximate(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	viewer, runner := register(t, h, "nearviewer"), register(t, h, "nearrunner")
	starter(t, h, viewer)
	starter(t, h, runner)
	startAtPoint(t, h, viewer, "walking", 12.0014, 77.0014)
	startAtPoint(t, h, runner, "walking", 12.0014, 77.0014)
	query := "/players/nearby"
	if rr := call(t, h, "GET", "/players/nearby?latitude=13&longitude=77", viewer, nil); rr.Code != 409 {
		t.Fatalf("presence query outside caller location status=%d", rr.Code)
	}
	if rr := call(t, h, "GET", query, viewer, nil); rr.Code != 200 || strings.Contains(rr.Body.String(), "nearrunner") {
		t.Fatalf("non-opted-in runner visible: %d %s", rr.Code, rr.Body.String())
	}
	if rr := call(t, h, "POST", "/users/nearby-visibility", runner, map[string]bool{"enabled": true}); rr.Code != 200 {
		t.Fatalf("enable presence status=%d: %s", rr.Code, rr.Body.String())
	}
	persisted, err := server.snapshot()
	if err != nil {
		t.Fatal(err)
	}
	if err := server.restore(persisted); err != nil {
		t.Fatal(err)
	}
	listing := call(t, h, "GET", query, viewer, nil)
	var response struct {
		Players []struct {
			Username  string  `json:"username"`
			Latitude  float64 `json:"latitude"`
			Longitude float64 `json:"longitude"`
		} `json:"players"`
	}
	if err := json.Unmarshal(listing.Body.Bytes(), &response); err != nil || len(response.Players) != 1 {
		t.Fatalf("opted-in runner missing: %s (%v)", listing.Body.String(), err)
	}
	player := response.Players[0]
	if player.Username != "nearrunner" || player.Latitude != 12.002 || player.Longitude != 77.002 || (player.Latitude == 12.0014 && player.Longitude == 77.0014) {
		t.Fatalf("presence was not coarsened: %+v", player)
	}
	if rr := call(t, h, "POST", "/users/nearby-visibility", viewer, map[string]bool{"enabled": true}); rr.Code != 200 {
		t.Fatalf("enable viewer presence: %d %s", rr.Code, rr.Body.String())
	}
	if rr := call(t, h, "GET", query, runner, nil); rr.Code != 200 || !strings.Contains(rr.Body.String(), "nearviewer") || strings.Contains(rr.Body.String(), "nearrunner") {
		t.Fatalf("players should see one another and never see themselves: %d %s", rr.Code, rr.Body.String())
	}
	if rr := call(t, h, "POST", "/users/nearby-visibility", runner, map[string]bool{"enabled": false}); rr.Code != 200 {
		t.Fatalf("disable presence status=%d", rr.Code)
	}
	if rr := call(t, h, "GET", query, viewer, nil); strings.Contains(rr.Body.String(), "nearrunner") {
		t.Fatalf("disabled runner remained visible: %s", rr.Body.String())
	}
}
