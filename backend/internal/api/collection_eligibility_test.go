package api

import (
	"testing"
	"time"
)

type collectionListing struct {
	Items []struct {
		ID        string   `json:"id"`
		Item      string   `json:"item"`
		ItemType  string   `json:"item_type"`
		Rarity    string   `json:"rarity"`
		MinLevel  int      `json:"min_user_level"`
		Locked    bool     `json:"locked"`
		Preview   bool     `json:"preview"`
		Available bool     `json:"available"`
		Reason    string   `json:"unavailable_reason"`
		Distance  *float64 `json:"distance_m"`
	} `json:"items"`
	Next       int  `json:"next_milestone_distance_m"`
	Remaining  int  `json:"distance_remaining_m"`
	Stationary bool `json:"stationary_ready"`
}

func TestUpcomingCollectibleUnlockRelocateAndClaim(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "upcoming")
	starter(t, h, token)
	a := decode[Activity](t, call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"}))
	base := time.Now().Add(-29 * time.Second)
	s.activities[a.ID].StartedAt = base
	point := func(seq int, at time.Time, lon float64, speed *float64) map[string]any {
		p := map[string]any{"sequence": seq, "timestamp": at, "latitude": 0, "longitude": lon, "accuracy_m": 5}
		if speed != nil {
			p["speed_mps"] = *speed
		}
		return p
	}
	upload := func(points ...any) {
		t.Helper()
		if rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": points}); rr.Code != 200 {
			t.Fatal(rr.Body.String())
		}
	}
	upload(point(0, base, 0, nil))
	listing := decode[collectionListing](t, call(t, h, "GET", "/spawns/nearby?latitude=0&longitude=0", token, nil))
	if len(listing.Items) != 1 || listing.Next != 300 || listing.Remaining != 300 || listing.Items[0].Reason != "distance_required" || listing.Items[0].Available || !listing.Items[0].Preview || listing.Items[0].ItemType != "food" || listing.Items[0].Distance == nil {
		t.Fatalf("missing upcoming guidance: %+v", listing)
	}
	spawnID := listing.Items[0].ID
	if rr := call(t, h, "POST", "/spawns/"+spawnID+"/claim", token, map[string]string{"activity_id": a.ID}); rr.Code != 409 {
		t.Fatal("unearned preview claim accepted")
	}
	payload, err := s.snapshot()
	if err != nil {
		t.Fatal(err)
	}
	if err := s.restore(payload); err != nil {
		t.Fatal(err)
	}
	for i := 1; i <= 4; i++ {
		upload(point(i, base.Add(time.Duration(i)*6500*time.Millisecond), float64(i)*0.00068, nil))
	}
	spawn := s.spawns[spawnID]
	if spawn == nil || haversine(0, 0.00272, spawn.Lat, spawn.Lon) > s.claimRadiusM/2+0.001 {
		t.Fatal("preview lost or not relocated on unlock")
	}
	listing = decode[collectionListing](t, call(t, h, "GET", "/spawns/nearby?latitude=0&longitude=0.00272", token, nil))
	if listing.Next != 600 || listing.Remaining < 294 || listing.Remaining > 299 {
		t.Fatalf("next milestone: %+v", listing)
	}
	// Independent low speed corroborates a few metres of jitter while stopped.
	speed := 0.1
	upload(point(5, base.Add(27*time.Second), 0.00274, &speed), point(6, base.Add(29*time.Second), 0.00272, &speed), point(7, base.Add(31*time.Second), 0.00274, &speed))
	listing = decode[collectionListing](t, call(t, h, "GET", "/spawns/nearby?latitude=0&longitude=0.00272", token, nil))
	found := false
	for _, item := range listing.Items {
		if item.ID == spawnID {
			found = true
			if !item.Available || item.Reason != "" || item.Preview {
				t.Fatalf("stopped collectible unavailable: %+v", item)
			}
		}
	}
	if !found || !listing.Stationary {
		t.Fatal("unlocked collectible not available after stop")
	}
	if rr := call(t, h, "POST", "/spawns/"+spawnID+"/claim", token, map[string]string{"activity_id": a.ID}); rr.Code != 200 {
		t.Fatal(rr.Body.String())
	}
	if rr := call(t, h, "POST", "/spawns/"+spawnID+"/claim", token, map[string]string{"activity_id": a.ID}); rr.Code != 409 {
		t.Fatal("duplicate claim accepted")
	}
	for range 2 {
		if rr := call(t, h, "POST", "/activities/"+a.ID+"/finish", token, map[string]any{}); rr.Code != 200 {
			t.Fatal(rr.Body.String())
		}
	}
	user := s.activityOwner[a.ID]
	if s.inventory[user]["trail-snack"] != 1 {
		t.Fatal("finish duplicated earned reward")
	}
	for _, item := range s.spawns {
		if item.ActivityID == a.ID && item.RequiredDistanceM == 600 {
			t.Fatal("unearned preview survived finish")
		}
	}
}

func TestUpcomingCollectibleDoesNotGrantRewardOnEarlyFinish(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "earlyfinish")
	starter(t, h, token)
	a := startAtPoint(t, h, token, "walking", 12, 77)
	if len(s.spawns) != 1 {
		t.Fatal("expected upcoming marker without any seed")
	}
	if rr := call(t, h, "POST", "/activities/"+a+"/finish", token, map[string]any{}); rr.Code != 200 {
		t.Fatal(rr.Body.String())
	}
	if len(s.spawns) != 0 || s.inventory[s.activityOwner[a]]["trail-snack"] != 0 {
		t.Fatal("unearned preview became reward")
	}
}

func TestPreviewUsesLevelFallbackAndCurrentRewardAtUnlock(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "rotationpreview")
	starter(t, h, token)
	a := decode[Activity](t, call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"}))
	base := time.Now().Add(-50 * time.Second)
	s.activities[a.ID].StartedAt = base
	// Defend against a rotation whose item definition gained a level gate.
	s.milestoneRotation = []string{"wind-dash"}
	point := func(seq int) map[string]any {
		return map[string]any{"sequence": seq, "timestamp": base.Add(time.Duration(seq*10) * time.Second), "latitude": 0, "longitude": float64(seq) * 0.0009, "accuracy_m": 5}
	}
	if rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": []any{point(0)}}); rr.Code != 200 {
		t.Fatal(rr.Body.String())
	}
	listing := decode[collectionListing](t, call(t, h, "GET", "/spawns/nearby?latitude=0&longitude=0", token, nil))
	if len(listing.Items) != 1 || !listing.Items[0].Preview || listing.Items[0].Item != "trail-snack" || listing.Items[0].Locked {
		t.Fatalf("level-gated preview did not fall back: %+v", listing)
	}
	id := listing.Items[0].ID
	if err := s.SetMilestoneRotation([]string{"iron-guard"}); err != nil {
		t.Fatal(err)
	}
	result := decode[struct {
		Spawns []string `json:"spawns_created"`
	}](t, call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": []any{point(1), point(2), point(3), point(4)}}))
	if len(result.Spawns) != 1 || result.Spawns[0] != id || s.spawns[id].Item != "iron-guard" {
		t.Fatalf("unlocked reward failed to update preview in place: %+v, %+v", result, s.spawns[id])
	}
	if rr := call(t, h, "POST", "/activities/"+a.ID+"/finish", token, map[string]any{}); rr.Code != 200 {
		t.Fatal(rr.Body.String())
	}
	got := s.inventory[s.activityOwner[a.ID]]
	if got["iron-guard"] != 1 || got["wind-dash"] != 0 || got["trail-snack"] != 0 {
		t.Fatalf("unexpected settlement: %v", got)
	}
}

func TestRarityListingAndClaimHonorEffectiveLevel(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "rarityclaim")
	starter(t, h, token)
	a := startAtPoint(t, h, token, "walking", 12, 77)
	for _, tc := range []struct {
		item, rarity, kind string
		level              int
	}{
		{"moss-mail", "uncommon", "armour", 2},
		{"wind-dash", "rare", "move", 5},
	} {
		t.Run(tc.rarity, func(t *testing.T) {
			if err := s.AddSpawn(Spawn{ID: tc.item, Lat: 12, Lon: 77, Item: tc.item, Capacity: 1, ExpiresAt: time.Now().Add(time.Hour)}); err != nil {
				t.Fatal(err)
			}
			listing := decode[collectionListing](t, call(t, h, "GET", "/spawns/nearby?latitude=12&longitude=77", token, nil))
			found := false
			for _, item := range listing.Items {
				if item.ID == tc.item {
					found = true
					if item.Rarity != tc.rarity || item.ItemType != tc.kind || item.MinLevel != tc.level || !item.Locked || item.Available || item.Reason != "level_required" {
						t.Fatalf("incorrect rarity listing: %+v", item)
					}
				}
			}
			if !found {
				t.Fatal("locked item was hidden from the map")
			}
			if rr := call(t, h, "POST", "/spawns/"+tc.item+"/claim", token, map[string]string{"activity_id": a}); rr.Code != 403 {
				t.Fatalf("low-level claim: %d %s", rr.Code, rr.Body.String())
			}
			s.users[s.activityOwner[a]].Level = tc.level
			if rr := call(t, h, "POST", "/spawns/"+tc.item+"/claim", token, map[string]string{"activity_id": a}); rr.Code != 200 {
				t.Fatalf("eligible claim: %d %s", rr.Code, rr.Body.String())
			}
		})
	}
}

func TestStopRequiresObservedDurationAndFreshContiguousFixes(t *testing.T) {
	now := time.Now()
	a := &Activity{Status: "active", StationarySince: now.Add(-11 * time.Second), LastAt: now.Add(-10 * time.Second), LastAccuracyM: 5}
	if activityStationaryReady(a, now) {
		t.Fatal("wall time substituted for observed stopped duration")
	}
	a.LastAt = now.Add(-7 * time.Second)
	if !activityStationaryReady(a, now) {
		t.Fatal("four observed seconds rejected")
	}
	a.LastAt = now.Add(-31 * time.Second)
	a.StationarySince = now.Add(-40 * time.Second)
	if activityStationaryReady(a, now) {
		t.Fatal("stale GPS allowed claim")
	}
	speed := 0.1
	accel := 9.0
	point := RoutePoint{AccuracyM: 5, SpeedMPS: &speed, AccelRMS: &accel}
	if !stoppedSegment(2, 3, 1.5, 5, point) {
		t.Fatal("bounded GPS jitter with independent stopped speed rejected")
	}
	if stoppedSegment(60, 0, 0, 5, point) {
		t.Fatal("gap counted as continuous stopping")
	}
	steps := 1
	point.StepsDelta = &steps
	if stoppedSegment(2, 0, 0, 5, point) {
		t.Fatal("positive steps counted as stationary")
	}
}
