package api

import (
	"crypto/rand"
	"encoding/binary"
	"fmt"
	"math"
	"time"
)

// SetClaimRadius configures remote collection without requiring approach to a marker.
func (s *Server) SetClaimRadius(radius float64) error {
	if !validOptionalSignal(&radius, 25, 500) {
		return fmt.Errorf("CLAIM_RADIUS_M must be between 25 and 500 metres")
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	s.claimRadiusM = radius
	return nil
}

// Markers are gameplay coordinates, never assertions of pedestrian access. Keep
// them inside half the claim radius so a stopped player can collect from their
// existing position without being directed onto a roadway or private property.
func (s *Server) placePersonalRewardLocked(user, activity, item string, lat, lon float64, now time.Time) *Spawn {
	var entropy [16]byte
	if _, err := rand.Read(entropy[:]); err != nil {
		return nil
	}
	unit := func(bytes []byte) float64 { return float64(binary.BigEndian.Uint64(bytes)>>11) / (1 << 53) }
	bearing := unit(entropy[:8]) * 2 * math.Pi
	angularDistance := math.Sqrt(unit(entropy[8:])) * s.claimRadiusM * 0.5 / 6371000
	latitude, longitude := lat*math.Pi/180, lon*math.Pi/180
	sinTargetLat := math.Sin(latitude)*math.Cos(angularDistance) + math.Cos(latitude)*math.Sin(angularDistance)*math.Cos(bearing)
	targetLat := math.Asin(math.Max(-1, math.Min(1, sinTargetLat)))
	targetLon := longitude + math.Atan2(math.Sin(bearing)*math.Sin(angularDistance)*math.Cos(latitude), math.Cos(angularDistance)-math.Sin(latitude)*math.Sin(targetLat))
	markerLon := math.Mod(targetLon*180/math.Pi+540, 360) - 180
	spawn := &Spawn{ID: id("personal"), Lat: targetLat * 180 / math.Pi, Lon: markerLon,
		Item: item, OwnerID: user, ActivityID: activity, MinLevel: s.items[item].MinLevel,
		ExpiresAt: now.Add(time.Hour), Capacity: 1, Remaining: 1, ClaimedBy: map[string]bool{}}
	s.spawns[spawn.ID] = spawn
	return spawn
}

// Ending a workout must not forfeit an earned milestone when its marker was
// inconvenient or expired. Claim and finish both run under the same state lock.
func (s *Server) settlePersonalRewardsLocked(user, activity string) {
	for _, spawn := range s.spawns {
		if spawn.OwnerID == user && spawn.ActivityID == activity && spawn.Remaining > 0 && !spawn.ClaimedBy[user] {
			s.inventory[user][spawn.Item]++
			spawn.Remaining = 0
			spawn.ClaimedBy[user] = true
			s.claims[user][spawn.ID] = true
		}
	}
}
