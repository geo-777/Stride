package api

import (
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func linkFriends(t *testing.T, h http.Handler, tokenA, tokenB string) {
	t.Helper()
	profileA := decode[User](t, call(t, h, "GET", "/users/me", tokenA, nil))
	profileB := decode[User](t, call(t, h, "GET", "/users/me", tokenB, nil))
	if rr := call(t, h, "POST", "/friends/request", tokenA, map[string]string{"receiver_id": profileB.ID}); rr.Code != 201 {
		t.Fatalf("friend request %d %s", rr.Code, rr.Body.String())
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/friends/%s/accept", profileA.ID), tokenB, map[string]any{}); rr.Code != 200 {
		t.Fatalf("friend accept %d %s", rr.Code, rr.Body.String())
	}
}

func TestBattleInboxIsAuthenticatedParticipantOnlyAndStablePaginated(t *testing.T) {
	h := newTestServer().Handler()
	one, two, outsider := register(t, h, "inboxone"), register(t, h, "inboxtwo"), register(t, h, "inboxout")
	starter(t, h, one)
	starter(t, h, two)
	starter(t, h, outsider)
	linkFriends(t, h, one, two)
	created := []Battle{}
	for range 3 {
		rr := call(t, h, "POST", "/battles", one, map[string]string{"opponent_id": decode[User](t, call(t, h, "GET", "/users/me", two, nil)).ID})
		created = append(created, decode[Battle](t, rr))
	}
	if rr := call(t, h, "GET", "/battles", "", nil); rr.Code != 401 {
		t.Fatalf("unauthenticated inbox status=%d", rr.Code)
	}
	page := call(t, h, "GET", "/battles?limit=1", one, nil)
	if page.Code != 200 {
		t.Fatalf("inbox status=%d %s", page.Code, page.Body.String())
	}
	var first struct {
		Items []Battle `json:"items"`
		Next  string   `json:"next_cursor"`
	}
	first = decode[struct {
		Items []Battle `json:"items"`
		Next  string   `json:"next_cursor"`
	}](t, page)
	if len(first.Items) != 1 || first.Next == "" || first.Items[0].ID != created[2].ID {
		t.Fatalf("unstable first inbox page: %+v", first)
	}
	second := call(t, h, "GET", "/battles?limit=1&cursor="+first.Next, one, nil)
	next := decode[struct {
		Items []Battle `json:"items"`
		Next  string   `json:"next_cursor"`
	}](t, second)
	if len(next.Items) != 1 || next.Items[0].ID == first.Items[0].ID {
		t.Fatalf("bad next page: %+v", next)
	}
	filtered := call(t, h, "GET", "/battles?status=pending", one, nil)
	all := decode[struct {
		Items []Battle `json:"items"`
	}](t, filtered)
	if len(all.Items) != 3 {
		t.Fatalf("pending filter returned %d", len(all.Items))
	}
	private := call(t, h, "GET", "/battles", outsider, nil)
	empty := decode[struct {
		Items []Battle `json:"items"`
	}](t, private)
	if len(empty.Items) != 0 {
		t.Fatalf("unrelated battle leaked: %+v", empty.Items)
	}
}

func TestMotionSignalsExcludeVehicleAndInvalidBatchIsAtomic(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	token := register(t, h, "motiontester")
	starter(t, h, token)
	started := call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"})
	activity := decode[Activity](t, started)
	base := time.Now().UTC().Add(-30 * time.Second)
	server.activities[activity.ID].StartedAt = base
	points := []any{map[string]any{"sequence": 0, "timestamp": base, "latitude": 0.0, "longitude": 77.0, "accuracy_m": 5.0, "motion": "walking"}, map[string]any{"sequence": 1, "timestamp": base.Add(10 * time.Second), "latitude": 0.0, "longitude": 77.0001, "accuracy_m": 5.0, "motion": "vehicle", "speed_mps": 1.1}, map[string]any{"sequence": 2, "timestamp": base.Add(20 * time.Second), "latitude": 0.0, "longitude": 77.0002, "accuracy_m": 5.0, "motion": "walking"}, map[string]any{"sequence": 3, "timestamp": base.Add(30 * time.Second), "latitude": 0.0, "longitude": 77.0003, "accuracy_m": 5.0, "motion": "walking"}}
	upload := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": points})
	if upload.Code != 200 {
		t.Fatalf("sample upload %d %s", upload.Code, upload.Body.String())
	}
	var result struct {
		Distance int `json:"verified_distance_m"`
		Excluded []struct {
			Sequence int    `json:"sequence"`
			Reason   string `json:"reason"`
		} `json:"excluded_samples"`
		Milestones int `json:"milestone_rewards_awarded"`
	}
	result = decode[struct {
		Distance int `json:"verified_distance_m"`
		Excluded []struct {
			Sequence int    `json:"sequence"`
			Reason   string `json:"reason"`
		} `json:"excluded_samples"`
		Milestones int `json:"milestone_rewards_awarded"`
	}](t, upload)
	if result.Distance < 10 || result.Distance > 15 || result.Milestones != 0 || len(result.Excluded) != 2 || result.Excluded[0].Reason != "vehicle_motion" || result.Excluded[1].Reason != "vehicle_motion" {
		t.Fatalf("vehicle distance leaked into rewards: %+v", result)
	}
	bad := map[string]any{"sequence": 4, "timestamp": base.Add(40 * time.Second), "latitude": 0.0, "longitude": 77.0004, "accuracy_m": 5.0, "motion": "driving"}
	rejected := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": []any{map[string]any{"sequence": 4, "timestamp": base.Add(40 * time.Second), "latitude": 0.0, "longitude": 77.0004, "accuracy_m": 5.0}, bad}})
	if rejected.Code != 422 {
		t.Fatalf("invalid signal status=%d", rejected.Code)
	}
	if server.activities[activity.ID].NextSequence != 4 {
		t.Fatal("rejected batch partially advanced sequence")
	}
}

func TestOwnerRouteHistoryPaginationAndSanitizedFriendSummaries(t *testing.T) {
	h := newTestServer().Handler()
	owner, friend, stranger := register(t, h, "routeowner"), register(t, h, "routefriend"), register(t, h, "routestranger")
	starter(t, h, owner)
	starter(t, h, friend)
	starter(t, h, stranger)
	linkFriends(t, h, owner, friend)
	started := call(t, h, "POST", "/activities/start", owner, map[string]string{"mode": "walking"})
	activity := decode[Activity](t, started)
	base := time.Now().UTC().Add(-4 * time.Second)
	points := []any{map[string]any{"sequence": 0, "timestamp": base, "latitude": 12.1, "longitude": 77.1, "accuracy_m": 4.0}, map[string]any{"sequence": 1, "timestamp": base.Add(time.Second), "latitude": 12.10001, "longitude": 77.10001, "accuracy_m": 4.0}, map[string]any{"sequence": 2, "timestamp": base.Add(2 * time.Second), "latitude": 12.10002, "longitude": 77.10002, "accuracy_m": 4.0}}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), owner, map[string]any{"samples": points}); rr.Code != 200 {
		t.Fatalf("route upload %d %s", rr.Code, rr.Body.String())
	}
	route := call(t, h, "GET", fmt.Sprintf("/activities/%s/route?after_sequence=-1&limit=2", activity.ID), owner, nil)
	var routePage struct {
		ActivityID string       `json:"activity_id"`
		Points     []RoutePoint `json:"points"`
		Next       int          `json:"next_after_sequence"`
		More       bool         `json:"has_more"`
	}
	routePage = decode[struct {
		ActivityID string       `json:"activity_id"`
		Points     []RoutePoint `json:"points"`
		Next       int          `json:"next_after_sequence"`
		More       bool         `json:"has_more"`
	}](t, route)
	if len(routePage.Points) != 2 || routePage.Points[0].Sequence != 0 || routePage.Next != 1 || !routePage.More {
		t.Fatalf("route page wrong: %+v", routePage)
	}
	if rr := call(t, h, "GET", fmt.Sprintf("/activities/%s/route", activity.ID), friend, nil); rr.Code != 404 {
		t.Fatalf("friend read private route status=%d", rr.Code)
	}
	if rr := call(t, h, "GET", "/users/"+decode[User](t, call(t, h, "GET", "/users/me", owner, nil)).ID+"/activities", stranger, nil); rr.Code != 403 {
		t.Fatalf("nonfriend public summary status=%d", rr.Code)
	}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/finish", activity.ID), owner, map[string]any{}); rr.Code != 200 {
		t.Fatalf("finish route activity: %d", rr.Code)
	}
	shared := call(t, h, "GET", fmt.Sprintf("/users/%s/activities", decode[User](t, call(t, h, "GET", "/users/me", owner, nil)).ID), friend, nil)
	if shared.Code != 200 || strings.Contains(shared.Body.String(), "latitude") || strings.Contains(shared.Body.String(), "longitude") || strings.Contains(shared.Body.String(), "route_points") {
		t.Fatalf("shared activity was not sanitized: %d %s", shared.Code, shared.Body.String())
	}
	page := call(t, h, "GET", "/activities?limit=1", owner, nil)
	if page.Code != 200 {
		t.Fatalf("activity list status=%d", page.Code)
	}
	var list struct {
		Items []Activity `json:"items"`
	}
	list = decode[struct {
		Items []Activity `json:"items"`
	}](t, page)
	if len(list.Items) != 1 || list.Items[0].ID != activity.ID {
		t.Fatalf("owner list missed activity: %+v", list)
	}
}

func TestStationaryClaimRequiresServerObservedStop(t *testing.T) {
	server := newTestServer()
	h := server.Handler()
	token := register(t, h, "stationarytest")
	starter(t, h, token)
	started := call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"})
	activity := decode[Activity](t, started)
	base := time.Now().UTC().Add(-4 * time.Second)
	move := []any{map[string]any{"sequence": 0, "timestamp": base, "latitude": 12.0, "longitude": 77.0, "accuracy_m": 5.0}, map[string]any{"sequence": 1, "timestamp": base.Add(time.Second), "latitude": 12.0001, "longitude": 77.0, "accuracy_m": 5.0}}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": move}); rr.Code != 200 {
		t.Fatalf("move samples: %d %s", rr.Code, rr.Body.String())
	}
	if err := server.AddSpawn(Spawn{ID: "stationary", Lat: 12.0001, Lon: 77, Item: "trail-snack", Capacity: 1, Vetted: true, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	claim := func() *httptest.ResponseRecorder {
		return call(t, h, "POST", "/spawns/stationary/claim", token, map[string]string{"activity_id": activity.ID})
	}
	if rr := claim(); rr.Code != 409 || !strings.Contains(rr.Body.String(), "stationary") {
		t.Fatalf("moving claim status=%d %s", rr.Code, rr.Body.String())
	}
	stopped := map[string]any{"sequence": 2, "timestamp": base.Add(3 * time.Second), "latitude": 12.0001, "longitude": 77.0, "accuracy_m": 5.0}
	if rr := call(t, h, "POST", fmt.Sprintf("/activities/%s/samples", activity.ID), token, map[string]any{"samples": []any{stopped}}); rr.Code != 200 {
		t.Fatalf("stop sample: %d %s", rr.Code, rr.Body.String())
	}
	if rr := claim(); rr.Code != 200 {
		t.Fatalf("stationary claim status=%d %s", rr.Code, rr.Body.String())
	}
}
