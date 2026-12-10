package api

import (
	"crypto/rand"
	"encoding/binary"
	"math"
	"time"
)

func (s *Server) nextMilestoneItemLocked(user string) string {
	if s.spawnConfig.Showcase {
		return "trail-snack"
	}
	index := s.milestoneRewardIndex[user]
	item := s.milestoneRotation[index%len(s.milestoneRotation)]
	if definition, ok := s.items[item]; ok && definition.MinLevel <= s.users[user].Level {
		return item
	}
	return "trail-snack"
}

// Markers stay within the claim radius of the fix so a stopped player can
// collect from their existing position.
func (s *Server) personalRewardLocation(lat, lon float64) (float64, float64, bool) {
	offset := s.spawnConfig.PersonalOffsetM
	if offset == -1 {
		offset = s.claimRadiusM / 2
	}
	if offset > 0 {
		var entropy [16]byte
		if _, err := rand.Read(entropy[:]); err != nil {
			return 0, 0, false
		}
		unit := func(bytes []byte) float64 { return float64(binary.BigEndian.Uint64(bytes)>>11) / (1 << 53) }
		bearing := unit(entropy[:8]) * 2 * math.Pi
		angularDistance := math.Sqrt(unit(entropy[8:])) * offset / 6371000
		latitude, longitude := lat*math.Pi/180, lon*math.Pi/180
		sinTargetLat := math.Sin(latitude)*math.Cos(angularDistance) + math.Cos(latitude)*math.Sin(angularDistance)*math.Cos(bearing)
		targetLat := math.Asin(math.Max(-1, math.Min(1, sinTargetLat)))
		targetLon := longitude + math.Atan2(math.Sin(bearing)*math.Sin(angularDistance)*math.Cos(latitude), math.Cos(angularDistance)-math.Sin(latitude)*math.Sin(targetLat))
		lat = targetLat * 180 / math.Pi
		lon = math.Mod(targetLon*180/math.Pi+540, 360) - 180
	}
	return lat, lon, true
}

func (s *Server) placePersonalRewardLocked(user, activity, item string, lat, lon float64, now time.Time) *Spawn {
	lat, lon, ok := s.personalRewardLocation(lat, lon)
	if !ok {
		return nil
	}
	spawn := &Spawn{ID: id("personal"), Lat: lat, Lon: lon,
		Item: item, OwnerID: user, ActivityID: activity, MinLevel: s.items[item].MinLevel,
		ExpiresAt: now.Add(s.spawnConfig.PersonalTTL), Capacity: 1, Remaining: 1, ClaimedBy: map[string]bool{}}
	s.spawns[spawn.ID] = spawn
	return spawn
}

func (s *Server) placeShowcaseBerryLocked(user, activity string, lat, lon float64, now time.Time) *Spawn {
	if !s.spawnConfig.Showcase {
		return nil
	}
	for _, spawn := range s.spawns {
		if spawn.showcaseOnly && spawn.OwnerID == user && spawn.ActivityID == activity {
			if spawn.Remaining > 0 {
				s.keepPersonalRewardNearbyLocked(spawn, lat, lon)
				spawn.ExpiresAt = now.Add(s.spawnConfig.PersonalTTL)
			}
			return nil
		}
	}
	spawn := s.placePersonalRewardLocked(user, activity, "trail-snack", lat, lon, now)
	if spawn != nil {
		spawn.showcaseOnly = true
	}
	return spawn
}

func (s *Server) keepPersonalRewardNearbyLocked(spawn *Spawn, lat, lon float64) {
	if haversine(lat, lon, spawn.Lat, spawn.Lon) > s.claimRadiusM {
		if newLat, newLon, ok := s.personalRewardLocation(lat, lon); ok {
			spawn.Lat, spawn.Lon = newLat, newLon
		}
	}
}

// The upcoming milestone is visible before it is earned. Keep its identity on
// refresh/retry and relocate it if the player has walked out of range.
func (s *Server) milestoneSpawnLocked(user, activity, item string, distance int, lat, lon float64, now time.Time, earned bool) *Spawn {
	for _, spawn := range s.spawns {
		if spawn.OwnerID == user && spawn.ActivityID == activity && spawn.RequiredDistanceM == distance {
			if earned {
				// Rotation can change between discovery and unlock. Reapply the
				// current reward and level rule without replacing the marker ID.
				spawn.Item = item
				spawn.MinLevel = s.items[item].MinLevel
			}
			s.keepPersonalRewardNearbyLocked(spawn, lat, lon)
			spawn.ExpiresAt = now.Add(s.spawnConfig.PersonalTTL)
			return spawn
		}
	}
	spawn := s.placePersonalRewardLocked(user, activity, item, lat, lon, now)
	if spawn != nil {
		spawn.RequiredDistanceM = distance
	}
	return spawn
}

// Ending a workout must not forfeit an earned milestone when its marker was
// inconvenient or expired. Claim and finish both run under the same state lock.
func (s *Server) settlePersonalRewardsLocked(user, activity string) {
	for _, spawn := range s.spawns {
		if (spawn.demoOnly || spawn.showcaseOnly) && spawn.OwnerID == user && spawn.ActivityID == activity {
			delete(s.claims[user], spawn.ID)
			delete(s.spawns, spawn.ID)
			continue
		}
		if spawn.OwnerID == user && spawn.ActivityID == activity && spawn.Remaining > 0 && !spawn.ClaimedBy[user] {
			if s.activities[activity].VerifiedDistanceM < spawn.RequiredDistanceM {
				delete(s.spawns, spawn.ID)
				continue
			}
			s.inventory[user][spawn.Item]++
			spawn.Remaining = 0
			spawn.ClaimedBy[user] = true
			s.claims[user][spawn.ID] = true
		}
	}
}
