package api

import (
	"fmt"
	"math"
	"testing"
	"time"
)

func TestMilestoneSpawnsArePrivateNearbyDurableAndSettledOnce(t *testing.T) {
	for _, claimFirst := range []bool{false, true} {
		t.Run(fmt.Sprint(claimFirst), func(t *testing.T) {
			s := newTestServer()
			h := s.Handler()
			token := register(t, h, "personalowner")
			other := register(t, h, "personalother")
			starter(t, h, token)
			a := decode[Activity](t, call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"}))
			base := time.Now().Add(-60 * time.Second)
			s.activities[a.ID].StartedAt = base
			if err := s.AddSpawn(Spawn{ID: "reviewed", Lat: 0, Lon: 77.0036, Item: "trail-snack", Vetted: true, Capacity: 10, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
				t.Fatal(err)
			}
			points := []any{}
			for i := 0; i < 5; i++ {
				points = append(points, map[string]any{"sequence": i, "timestamp": base.Add(time.Duration(i*10) * time.Second), "latitude": 0, "longitude": 77 + float64(i)*0.0009, "accuracy_m": 5})
			}
			rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": points})
			if rr.Code != 200 {
				t.Fatal(rr.Body.String())
			}
			result := decode[struct {
				Spawns []string `json:"spawns_created"`
				Items  []string `json:"items_awarded"`
			}](t, rr)
			if len(result.Spawns) != 1 || len(result.Items) != 0 {
				t.Fatalf("unexpected reward delivery: %+v", result)
			}
			spawnID := result.Spawns[0]
			if rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": points}); rr.Code != 422 {
				t.Fatalf("retry: %d", rr.Code)
			}
			payload, err := s.snapshot()
			if err != nil {
				t.Fatal(err)
			}
			if err := s.restore(payload); err != nil {
				t.Fatal(err)
			}
			spawn := s.spawns[spawnID]
			if haversine(0, 77.0036, spawn.Lat, spawn.Lon) > s.claimRadiusM/2 || spawn.ActivityID != a.ID {
				t.Fatalf("placement/restore: %+v", spawn)
			}
			nearby := decode[struct {
				Items []Spawn `json:"items"`
			}](t, call(t, h, "GET", "/spawns/nearby?latitude=0&longitude=77.0036", other, nil))
			if len(nearby.Items) != 1 || nearby.Items[0].ID != "reviewed" {
				t.Fatalf("private spawn leaked: %+v", nearby)
			}
			if rr := call(t, h, "POST", "/spawns/"+spawnID+"/claim", other, map[string]string{"activity_id": a.ID}); rr.Code != 404 {
				t.Fatalf("foreign claim: %d", rr.Code)
			}
			if claimFirst {
				points = []any{}
				for i := 0; i < 2; i++ {
					points = append(points, map[string]any{"sequence": 5 + i, "timestamp": time.Now().Add(time.Duration(-5+i*4) * time.Second), "latitude": 0, "longitude": 77.0036, "accuracy_m": 5})
				}
				if rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": points}); rr.Code != 200 {
					t.Fatal(rr.Body.String())
				}
				if rr := call(t, h, "POST", "/spawns/"+spawnID+"/claim", token, map[string]string{"activity_id": a.ID}); rr.Code != 200 {
					t.Fatal(rr.Body.String())
				}
			} else {
				spawn.ExpiresAt = time.Now().Add(-time.Second)
			}
			for range 2 {
				if rr := call(t, h, "POST", "/activities/"+a.ID+"/finish", token, map[string]any{}); rr.Code != 200 {
					t.Fatal(rr.Body.String())
				}
			}
			user := s.activityOwner[a.ID]
			if s.inventory[user]["trail-snack"] != 1 || s.spawns[spawnID].Remaining != 0 {
				t.Fatal("reward lost or duplicated")
			}
		})
	}
}

func TestPersonalPlacementWorksWithoutSeedsAndStaysInsideClaimRadius(t *testing.T) {
	s := newTestServer()
	if got := s.placePersonalRewardLocked("route-owner", "route", "trail-snack", 12.3, 77.4, time.Now()); got == nil || got.Lat != 12.3 || got.Lon != 77.4 {
		t.Fatalf("default marker should stay on the validated activity route: %+v", got)
	}
	for _, radius := range []float64{25, 200, 500} {
		if err := s.SetClaimRadius(radius); err != nil {
			t.Fatal(err)
		}
		for _, point := range [][2]float64{{0, 0}, {10.5249, 76.2144}, {89.999, 179.999}, {-89.999, -179.999}, {90, 180}, {-90, -180}} {
			for range 20 {
				spawn := s.placePersonalRewardLocked("owner", "activity", "trail-snack", point[0], point[1], time.Now())
				if spawn == nil || haversine(point[0], point[1], spawn.Lat, spawn.Lon) > radius/2+0.001 || spawn.Lat < -90 || spawn.Lat > 90 || spawn.Lon < -180 || spawn.Lon > 180 {
					t.Fatalf("invalid placement: %+v", spawn)
				}
			}
		}
	}
	for _, radius := range []float64{0, 24, 501, math.NaN(), math.Inf(1)} {
		if s.SetClaimRadius(radius) == nil {
			t.Fatalf("accepted invalid radius %v", radius)
		}
	}
}

func TestClaimedPublicSpawnDisappearsOnlyForClaimant(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	one, two := register(t, h, "claimant"), register(t, h, "observer")
	starter(t, h, one)
	a := startAtPoint(t, h, one, "walking", 12, 77)
	if err := s.AddSpawn(Spawn{ID: "shared", Lat: 12, Lon: 77, Item: "trail-snack", Vetted: true, Capacity: 2, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	if rr := call(t, h, "POST", "/spawns/shared/claim", one, map[string]string{"activity_id": a}); rr.Code != 200 {
		t.Fatal(rr.Body.String())
	}
	for token, want := range map[string]int{one: 0, two: 1} {
		result := decode[struct {
			Items []Spawn `json:"items"`
		}](t, call(t, h, "GET", "/spawns/nearby?latitude=12&longitude=77", token, nil))
		count := 0
		for _, item := range result.Items {
			if item.ID == "shared" {
				count++
			}
		}
		if count != want {
			t.Fatalf("shared nearby count %d want %d", count, want)
		}
	}
}

func TestCommonPublicSpawnCanBeClaimedByEachNearbyPlayer(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	one, two := register(t, h, "commonone"), register(t, h, "commontwo")
	starter(t, h, one)
	starter(t, h, two)
	oneActivity := startAtPoint(t, h, one, "walking", 12, 77)
	twoActivity := startAtPoint(t, h, two, "walking", 12, 77)
	if err := s.AddSpawn(Spawn{ID: "common", Lat: 12, Lon: 77, Item: "trail-snack", Vetted: true, Capacity: 1, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	for _, claim := range []struct{ token, activity string }{{one, oneActivity}, {two, twoActivity}} {
		if rr := call(t, h, "POST", "/spawns/common/claim", claim.token, map[string]string{"activity_id": claim.activity}); rr.Code != 200 {
			t.Fatalf("common spawn claim status=%d: %s", rr.Code, rr.Body.String())
		}
	}
	for _, token := range []string{one, two} {
		if rr := call(t, h, "POST", "/spawns/common/claim", token, map[string]string{"activity_id": map[string]string{one: oneActivity, two: twoActivity}[token]}); rr.Code != 409 {
			t.Fatalf("duplicate common spawn claim status=%d", rr.Code)
		}
	}
}

func TestConfigurableRemoteClaimRadius(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "remoteclaim")
	starter(t, h, token)
	a := startAtPoint(t, h, token, "walking", 0, 0)
	// Approximately 150 metres away: inside the default radius, outside 50 m.
	if err := s.AddSpawn(Spawn{ID: "remote", Lat: 0, Lon: 0.00135, Item: "trail-snack", Capacity: 1, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
		t.Fatal(err)
	}
	if err := s.SetClaimRadius(50); err != nil {
		t.Fatal(err)
	}
	if rr := call(t, h, "POST", "/spawns/remote/claim", token, map[string]string{"activity_id": a}); rr.Code != 409 {
		t.Fatalf("outside radius: %d", rr.Code)
	}
	if err := s.SetClaimRadius(200); err != nil {
		t.Fatal(err)
	}
	nearby := decode[struct {
		Radius float64 `json:"claim_radius_m"`
	}](t, call(t, h, "GET", "/spawns/nearby?latitude=0&longitude=0", token, nil))
	if nearby.Radius != 200 {
		t.Fatalf("missing configured radius: %+v", nearby)
	}
	if rr := call(t, h, "POST", "/spawns/remote/claim", token, map[string]string{"activity_id": a}); rr.Code != 200 {
		t.Fatalf("inside radius: %d %s", rr.Code, rr.Body.String())
	}
}
