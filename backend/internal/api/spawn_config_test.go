package api

import (
	"math"
	"net/http"
	"testing"
	"time"
)

func TestSpawnConfigRejectsInvalidSettingsWithoutChangingPolicy(t *testing.T) {
	s := newTestServer()
	config := DefaultSpawnConfig()
	for _, tt := range []struct {
		name  string
		alter func(*SpawnConfig)
	}{
		{"zero milestone", func(c *SpawnConfig) { c.WalkingMilestoneM = 0 }},
		{"negative milestone", func(c *SpawnConfig) { c.RunningMilestoneM = -1 }},
		{"oversized milestone", func(c *SpawnConfig) { c.CyclingMilestoneM = 100_001 }},
		{"nonfinite claim radius", func(c *SpawnConfig) { c.ClaimRadiusM = math.NaN() }},
		{"offset exceeds claim radius", func(c *SpawnConfig) { c.PersonalOffsetM = c.ClaimRadiusM + 1 }},
		{"nearby radius smaller than claim radius", func(c *SpawnConfig) { c.NearbyRadiusM = c.ClaimRadiusM - 1 }},
		{"nonfinite nearby radius", func(c *SpawnConfig) { c.NearbyRadiusM = math.Inf(1) }},
		{"no lifetime", func(c *SpawnConfig) { c.PersonalTTL = 0 }},
	} {
		t.Run(tt.name, func(t *testing.T) {
			invalid := config
			tt.alter(&invalid)
			if err := s.SetSpawnConfig(invalid); err == nil {
				t.Fatal("invalid config accepted")
			}
			if s.spawnConfig != config || s.claimRadiusM != config.ClaimRadiusM {
				t.Fatal("rejected config changed policy")
			}
		})
	}
}

func TestSpawnConfigUsesConfiguredOffsetTTLAndNearbyRadius(t *testing.T) {
	s := newTestServer()
	cfg := DefaultSpawnConfig()
	cfg.PersonalOffsetM = 0
	cfg.NearbyRadiusM = 300
	cfg.PersonalTTL = 10 * time.Minute
	if err := s.SetSpawnConfig(cfg); err != nil {
		t.Fatal(err)
	}
	h := s.Handler()
	token := register(t, h, "nearbyconfig")
	starter(t, h, token)
	a := decode[Activity](t, call(t, h, http.MethodPost, "/activities/start", token, map[string]string{"mode": "walking"}))
	now := time.Now()
	user := s.activityOwner[a.ID]
	spawn := s.milestoneSpawnLocked(user, a.ID, "trail-snack", 300, 10, 77, now, false)
	if spawn == nil || spawn.Lat != 10 || spawn.Lon != 77 || !spawn.ExpiresAt.Equal(now.Add(cfg.PersonalTTL)) {
		t.Fatalf("zero offset or lifetime not applied to preview: %+v", spawn)
	}
	if got := decode[collectionListing](t, call(t, h, http.MethodGet, "/spawns/nearby?latitude=10&longitude=77.001", token, nil)); len(got.Items) != 1 || got.Items[0].ID != spawn.ID {
		t.Fatalf("nearby marker omitted: %+v", got)
	}
	if got := decode[collectionListing](t, call(t, h, http.MethodGet, "/spawns/nearby?latitude=10&longitude=77.004", token, nil)); len(got.Items) != 0 {
		t.Fatalf("out-of-range marker visible: %+v", got)
	}
	unlockTime := now.Add(time.Minute)
	if upgraded := s.milestoneSpawnLocked(user, a.ID, "trail-snack", 300, 10, 77, unlockTime, true); upgraded != spawn || !upgraded.ExpiresAt.Equal(unlockTime.Add(cfg.PersonalTTL)) {
		t.Fatalf("unlock didn't retain ID and use configured lifetime: %+v", upgraded)
	}
	cfg.PersonalOffsetM = 15
	if err := s.SetSpawnConfig(cfg); err != nil {
		t.Fatal(err)
	}
	for range 16 {
		marker := s.placePersonalRewardLocked(user, a.ID, "trail-snack", 10, 77, now)
		if marker == nil || haversine(10, 77, marker.Lat, marker.Lon) > 15.001 {
			t.Fatalf("marker outside configured placement area: %+v", marker)
		}
	}
}

func TestSpawnConfigPreservesMilestonesAcrossRestart(t *testing.T) {
	s := newTestServer()
	cfg := DefaultSpawnConfig()
	cfg.RunningMilestoneM = 50
	if err := s.SetSpawnConfig(cfg); err != nil {
		t.Fatal(err)
	}
	h := s.Handler()
	token := register(t, h, "milestoneconfig")
	starter(t, h, token)
	start := func(handler http.Handler) Activity {
		return decode[Activity](t, call(t, handler, http.MethodPost, "/activities/start", token, map[string]string{"mode": "running"}))
	}
	a := start(h)
	base := time.Now().Add(-15 * time.Second)
	s.activities[a.ID].StartedAt = base
	point := func(seq, seconds int, lon float64) map[string]any {
		return map[string]any{"sequence": seq, "timestamp": base.Add(time.Duration(seconds) * time.Second), "latitude": 0, "longitude": lon, "accuracy_m": 5}
	}
	type result struct {
		Earned int      `json:"milestone_rewards_awarded"`
		Next   int      `json:"next_milestone_distance_m"`
		Spawns []string `json:"spawns_created"`
	}
	upload := func(handler http.Handler, samples ...map[string]any) result {
		t.Helper()
		rr := call(t, handler, http.MethodPost, "/activities/"+a.ID+"/samples", token, map[string]any{"samples": samples})
		if rr.Code != http.StatusOK {
			t.Fatalf("sample upload failed: %s", rr.Body)
		}
		return decode[result](t, rr)
	}
	first := upload(h, point(0, 0, 0), point(1, 6, 0.0005))
	if first.Earned != 1 || first.Next != 100 || len(first.Spawns) != 1 {
		t.Fatalf("running config did not apply: %+v", first)
	}
	data, err := s.snapshot()
	if err != nil {
		t.Fatal(err)
	}
	restarted := newTestServer()
	cfg.RunningMilestoneM = 10
	if err := restarted.SetSpawnConfig(cfg); err != nil {
		t.Fatal(err)
	}
	if err := restarted.restore(data); err != nil {
		t.Fatal(err)
	}
	h = restarted.Handler()
	if continued := upload(h, point(2, 10, 0.0007)); continued.Earned != 0 || continued.Next != 100 {
		t.Fatalf("restart reinterpreted the in-flight reward cadence: %+v", continued)
	}
	if claim := restarted.spawns[first.Spawns[0]]; claim == nil || claim.RequiredDistanceM != 50 {
		t.Fatalf("earned marker missing after restore: %+v", claim)
	}
	if rr := call(t, h, http.MethodPost, "/activities/"+a.ID+"/finish", token, map[string]any{}); rr.Code != http.StatusOK {
		t.Fatalf("finish failed: %s", rr.Body)
	}
	if next := start(h); next.MilestoneDistanceM != 10 {
		t.Fatalf("new activity did not adopt new setting: %+v", next)
	}
}

func TestLegacyActivityRetainsOriginalMilestoneDistance(t *testing.T) {
	s := newTestServer()
	if err := s.restore([]byte(`{"activities":{"legacy":{"record":{"mode":"cycling","milestones_awarded":1,"verified_distance_m":1700}}}}`)); err != nil {
		t.Fatal(err)
	}
	cfg := DefaultSpawnConfig()
	cfg.CyclingMilestoneM = 10
	if err := s.SetSpawnConfig(cfg); err != nil {
		t.Fatal(err)
	}
	if distance := s.activities["legacy"].milestoneDistance(); distance != 1500 {
		t.Fatalf("legacy activity milestone distance = %d, want 1500", distance)
	}
}
