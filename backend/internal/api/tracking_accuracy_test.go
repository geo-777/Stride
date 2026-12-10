package api

import (
	"testing"
	"time"
)

func TestStationaryGPSDriftDoesNotEarnDistance(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "gpsdrift")
	starter(t, h, token)
	a := decode[Activity](t, call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"}))
	base := time.Now().Add(-30 * time.Second)
	s.activities[a.ID].StartedAt = base
	points := []any{}
	for i := 0; i < 6; i++ {
		points = append(points, map[string]any{"sequence": i, "timestamp": base.Add(time.Duration(i*5) * time.Second), "latitude": 12, "longitude": 77 + float64(i%2)*0.00002, "accuracy_m": 8, "speed_mps": 0.1})
	}
	rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": points})
	if rr.Code != 200 {
		t.Fatal(rr.Body.String())
	}
	if s.activities[a.ID].VerifiedDistanceM != 0 {
		t.Fatal("stationary jitter earned distance")
	}
}

func TestIntermittentStepSensorDoesNotRejectMovingSamples(t *testing.T) {
	zero := 0
	speed := 1.2
	point := RoutePoint{AccuracyM: 5, Motion: "walking", StepsDelta: &zero, SpeedMPS: &speed}
	if reason := sampleSignalReason("walking", point); reason != "" {
		t.Fatalf("zero step window rejected walking: %s", reason)
	}
	point.SpeedMPS = nil
	if reason := sampleSignalReason("walking", point); reason != "" {
		t.Fatalf("missing speed with zero steps rejected: %s", reason)
	}
}

func TestWalkingIsNotStationaryForClaims(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "stillwalking")
	starter(t, h, token)
	a := decode[Activity](t, call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"}))
	base := time.Now().Add(-20 * time.Second)
	s.activities[a.ID].StartedAt = base
	points := []any{}
	for i := 0; i < 4; i++ {
		points = append(points, map[string]any{"sequence": i, "timestamp": base.Add(time.Duration(i*5) * time.Second), "latitude": 12, "longitude": 77 + float64(i)*0.00005, "accuracy_m": 5, "speed_mps": 1.1})
	}
	rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": points})
	if rr.Code != 200 {
		t.Fatal(rr.Body.String())
	}
	if !s.activities[a.ID].StationarySince.IsZero() {
		t.Fatal("walking counted as stationary")
	}
}

func TestMissingFixIntervalDoesNotBridgeUnobservedRoute(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	token := register(t, h, "gpsgap")
	starter(t, h, token)
	a := decode[Activity](t, call(t, h, "POST", "/activities/start", token, map[string]string{"mode": "walking"}))
	base := time.Now().Add(-3 * time.Minute)
	s.activities[a.ID].StartedAt = base
	points := []any{
		map[string]any{"sequence": 0, "timestamp": base, "latitude": 12, "longitude": 77, "accuracy_m": 5},
		map[string]any{"sequence": 1, "timestamp": base.Add(2 * time.Minute), "latitude": 12, "longitude": 77.001, "accuracy_m": 5},
		map[string]any{"sequence": 2, "timestamp": base.Add(130 * time.Second), "latitude": 12, "longitude": 77.0011, "accuracy_m": 5},
	}
	rr := call(t, h, "POST", "/activities/"+a.ID+"/samples", token, map[string]any{"samples": points})
	if rr.Code != 200 {
		t.Fatal(rr.Body.String())
	}
	got := s.activities[a.ID]
	if got.VerifiedDistanceM < 10 || got.VerifiedDistanceM > 12 || got.RoutePoints[1].ExcludedReason != "tracking_gap" {
		t.Fatalf("gap was bridged or recovery failed: %+v", got)
	}
}
