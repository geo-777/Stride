package api

import (
	"math"
	"time"
)

func stoppedSegment(seconds, displacement, gpsSpeed, previousAccuracy float64, point RoutePoint) bool {
	if seconds < 1 || seconds > 30 || previousAccuracy > 25 || point.AccuracyM > 25 || point.Motion == "vehicle" || (point.StepsDelta != nil && *point.StepsDelta > 0) {
		return false
	}
	// Independently measured low speed can corroborate GPS jitter inside its
	// accuracy envelope. Accelerometer amplitude alone cannot establish a stop.
	if point.SpeedMPS != nil {
		return *point.SpeedMPS <= 0.5 && (gpsSpeed <= 0.5 || displacement <= math.Max(previousAccuracy, point.AccuracyM))
	}
	return gpsSpeed <= 0.5
}

func activityStationaryReady(activity *Activity, now time.Time) bool {
	return activity != nil && activity.Status == "active" && !activity.StationarySince.IsZero() &&
		activity.LastAt.Sub(activity.StationarySince) >= 3*time.Second &&
		!activity.LastAt.After(now.Add(5*time.Second)) && now.Sub(activity.LastAt) <= 30*time.Second && activity.LastAccuracyM <= 25
}

func (s *Server) activeActivityLocked(user string) *Activity {
	for id, activity := range s.activities {
		if s.activityOwner[id] == user && activity.Status == "active" {
			return activity
		}
	}
	return nil
}

func (s *Server) collectionAvailabilityLocked(user string, spawn *Spawn, activity *Activity, now time.Time) (string, *float64) {
	if activity == nil || (spawn.ActivityID != "" && spawn.ActivityID != activity.ID) {
		return "activity_required", nil
	}
	if s.users[user].Level < max(spawn.MinLevel, s.items[spawn.Item].MinLevel) {
		return "level_required", nil
	}
	if activity.LastAt.IsZero() || now.Sub(activity.LastAt) > 30*time.Second || activity.LastAccuracyM > 25 {
		return "fresh_location_required", nil
	}
	distance := haversine(activity.LastLat, activity.LastLon, spawn.Lat, spawn.Lon)
	if activity.VerifiedDistanceM < spawn.RequiredDistanceM {
		return "distance_required", &distance
	}
	if distance > s.claimRadiusM {
		return "outside_radius", &distance
	}
	if !activityStationaryReady(activity, now) {
		return "stop_required", &distance
	}
	return "", &distance
}
