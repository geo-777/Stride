package api

import (
	"fmt"
	"time"
)

// SpawnConfig controls how far an activity travels between personal finds, where
// finds appear, and when players can see or collect them.
type SpawnConfig struct {
	Showcase          bool
	WalkingMilestoneM int
	RunningMilestoneM int
	CyclingMilestoneM int
	ClaimRadiusM      float64
	PersonalOffsetM   float64 // -1 selects half the claim radius; 0 keeps the marker on the activity route.
	NearbyRadiusM     float64
	PersonalTTL       time.Duration
}

// ShowcaseSpawnConfig enables short, berry-only trails for the event.
func ShowcaseSpawnConfig() SpawnConfig {
	config := DefaultSpawnConfig()
	config.Showcase = true
	config.WalkingMilestoneM = 20
	config.RunningMilestoneM = 25
	config.CyclingMilestoneM = 50
	config.PersonalOffsetM = 15
	config.PersonalTTL = 30 * time.Minute
	return config
}

func DefaultSpawnConfig() SpawnConfig {
	return SpawnConfig{
		WalkingMilestoneM: 300, RunningMilestoneM: 500, CyclingMilestoneM: 1500,
		ClaimRadiusM: 200, PersonalOffsetM: 0, NearbyRadiusM: 5000, PersonalTTL: time.Hour,
	}
}

func (c SpawnConfig) milestoneDistance(mode string) int {
	switch mode {
	case "running":
		return c.RunningMilestoneM
	case "cycling":
		return c.CyclingMilestoneM
	default:
		return c.WalkingMilestoneM
	}
}

func (c SpawnConfig) validate() error {
	for _, mode := range []string{"walking", "running", "cycling"} {
		if distance := c.milestoneDistance(mode); distance < 1 || distance > 100_000 {
			return fmt.Errorf("%s milestone distance must be between 1 and 100000 metres", mode)
		}
	}
	if !validOptionalSignal(&c.ClaimRadiusM, 25, 500) {
		return fmt.Errorf("CLAIM_RADIUS_M must be between 25 and 500 metres")
	}
	if c.PersonalOffsetM != -1 && !validOptionalSignal(&c.PersonalOffsetM, 0, c.ClaimRadiusM) {
		return fmt.Errorf("personal spawn offset must be -1 for automatic placement or between 0 and the claim radius")
	}
	if !validOptionalSignal(&c.NearbyRadiusM, c.ClaimRadiusM, 50_000) {
		return fmt.Errorf("nearby radius must be between the claim radius and 50000 metres")
	}
	if c.PersonalTTL < time.Second || c.PersonalTTL > 24*time.Hour {
		return fmt.Errorf("personal spawn lifetime must be between 1 second and 24 hours")
	}
	return nil
}

// SetSpawnConfig applies server geometry and timing settings. A session keeps
// the milestone distance it started with, including through a server restart.
func (s *Server) SetSpawnConfig(config SpawnConfig) error {
	if err := config.validate(); err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	s.setSpawnConfigLocked(config)
	return nil
}

func (s *Server) setSpawnConfigLocked(config SpawnConfig) {
	s.spawnConfig = config
	s.claimRadiusM = config.ClaimRadiusM
}

// SetClaimRadius configures remote collection without requiring approach to a marker.
func (s *Server) SetClaimRadius(radius float64) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	config := s.spawnConfig
	config.ClaimRadiusM = radius
	if err := config.validate(); err != nil {
		return err
	}
	s.setSpawnConfigLocked(config)
	return nil
}

func (a *Activity) milestoneDistance() int {
	if a.MilestoneDistanceM > 0 {
		return a.MilestoneDistanceM
	}
	// Older sessions already used these thresholds. The fallback preserves earned
	// markers when a legacy session resumes under a different server setting.
	return DefaultSpawnConfig().milestoneDistance(a.Mode)
}
