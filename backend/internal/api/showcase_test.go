package api

import (
	"fmt"
	"net/http"
	"sync"
	"testing"
	"time"
)

func TestShowcaseStarterBerriesForConcurrentPlayers(t *testing.T) {
	db := &stateHarness{}
	newInstance := func() http.Handler {
		server := newTestServer()
		if err := server.SetSpawnConfig(ShowcaseSpawnConfig()); err != nil {
			t.Fatal(err)
		}
		server.SetStore(db)
		return server.Handler()
	}
	handler := newInstance()
	replica := newInstance()
	tokens := []string{register(t, handler, "showcaseone"), register(t, handler, "showcasetwo")}
	activities := make([]string, len(tokens))
	for i, token := range tokens {
		starter(t, handler, token)
		start := call(t, handler, "POST", "/activities/start", token, map[string]string{"mode": "walking"})
		if start.Code != http.StatusCreated {
			t.Fatalf("start activity: %d %s", start.Code, start.Body.String())
		}
		activity := decode[Activity](t, start)
		if activity.MilestoneDistanceM != 20 {
			t.Fatalf("walking milestone = %d, want 20 m", activity.MilestoneDistanceM)
		}
		activities[i] = activity.ID
	}

	zero := 0
	stopped := 0.0
	base := time.Now().UTC().Add(-4 * time.Second)
	points := []RoutePoint{
		{Sequence: 0, Timestamp: base, Latitude: 12, Longitude: 77, AccuracyM: 8, SpeedMPS: &stopped, StepsDelta: &zero},
		{Sequence: 1, Timestamp: base.Add(3500 * time.Millisecond), Latitude: 12, Longitude: 77, AccuracyM: 8, SpeedMPS: &stopped, StepsDelta: &zero},
	}
	var uploads sync.WaitGroup
	for i, instance := range []http.Handler{handler, replica} {
		uploads.Go(func() {
			path := fmt.Sprintf("/activities/%s/samples", activities[i])
			if rr := call(t, instance, "POST", path, tokens[i], map[string]any{"samples": points}); rr.Code != http.StatusOK {
				t.Errorf("upload samples: %d %s", rr.Code, rr.Body.String())
			}
		})
	}
	uploads.Wait()

	handler = newInstance()

	const nearby = "/spawns/nearby?latitude=12&longitude=77"
	type visibleSpawn struct {
		Spawn
		Preview bool `json:"preview"`
	}
	berryIDs := make([]string, len(tokens))
	for i, token := range tokens {
		list := call(t, handler, "GET", nearby, token, nil)
		items := decode[struct{ Items []visibleSpawn }](t, list).Items
		if list.Code != http.StatusOK || len(items) != 2 {
			t.Fatalf("expected a starter and milestone preview: %d %s", list.Code, list.Body.String())
		}
		previewCount := 0
		for _, item := range items {
			if item.Item != "trail-snack" || haversine(12, 77, item.Lat, item.Lon) > 15 {
				t.Fatalf("expected a berry within 15 m: %+v", item)
			}
			if item.Preview {
				previewCount++
			} else {
				berryIDs[i] = item.ID
			}
		}
		if previewCount != 1 || berryIDs[i] == "" {
			t.Fatalf("expected one private starter berry: %s", list.Body.String())
		}
	}
	if berryIDs[0] == berryIDs[1] {
		t.Fatal("players share a starter berry")
	}
	otherBerry := "/spawns/" + berryIDs[1] + "/claim"
	if rr := call(t, handler, "POST", otherBerry, tokens[0], map[string]string{"activity_id": activities[0]}); rr.Code != http.StatusNotFound {
		t.Fatalf("another player's berry must remain private: %d %s", rr.Code, rr.Body.String())
	}
	for i, token := range tokens {
		path := "/spawns/" + berryIDs[i] + "/claim"
		if rr := call(t, handler, "POST", path, token, map[string]string{"activity_id": activities[i]}); rr.Code != http.StatusOK {
			t.Fatalf("claim player %d own berry: %d %s", i, rr.Code, rr.Body.String())
		}
	}
}
