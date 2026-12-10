package api

import (
	"context"
	"fmt"
	"strings"
	"time"

	"golang.org/x/crypto/bcrypt"
)

// DemoConfig initializes an explicitly enabled local demo account.
// UserXP and CharacterXP are minimum starting totals, so restarts keep progress.
type DemoConfig struct {
	Username    string
	Password    string
	Starter     string
	FindItem    string
	UserXP      int
	CharacterXP int
}

// SeedDemo restores or creates the dedicated account before serving traffic.
// A persisted demo account can authenticate only on a server that enables it.
func (s *Server) SeedDemo(ctx context.Context, config DemoConfig) error {
	if !validUsername(config.Username) || len(config.Password) < 10 || len(config.Password) > 72 {
		return fmt.Errorf("demo username must be 3-24 letters, numbers or underscores and password must be 10-72 bytes")
	}
	switch config.Starter {
	case "wolf", "bear", "fox":
	default:
		return fmt.Errorf("demo starter must be wolf, bear or fox")
	}
	const maxDemoXP = 10_000_000
	if config.UserXP < 0 || config.UserXP > maxDemoXP || config.CharacterXP < 0 || config.CharacterXP > maxDemoXP {
		return fmt.Errorf("demo XP must be between 0 and %d", maxDemoXP)
	}

	s.requestMu.Lock()
	defer s.requestMu.Unlock()
	var userID string
	seed := func() (bool, error) {
		s.mu.Lock()
		defer s.mu.Unlock()
		u := s.users[s.byName[strings.ToLower(config.Username)]]
		if u != nil && !u.demo {
			return false, fmt.Errorf("demo username %q belongs to an existing account", config.Username)
		}
		userXP := config.UserXP
		if u != nil {
			userXP = max(userXP, u.XP)
		}
		level := levelForXP(userXP)
		if config.FindItem != "" {
			item, exists := s.items[config.FindItem]
			if !exists || item.MinLevel > level {
				return false, fmt.Errorf("demo find %q must exist and be available at demo user level %d", config.FindItem, level)
			}
		}

		changed := false
		if u == nil || bcrypt.CompareHashAndPassword(u.passwordHash, []byte(config.Password)) != nil {
			hash, err := bcrypt.GenerateFromPassword([]byte(config.Password), bcrypt.DefaultCost)
			if err != nil {
				return false, fmt.Errorf("hash demo password: %w", err)
			}
			if u == nil {
				u = s.createUserLocked(config.Username, hash)
				u.demo = true
				s.inventory[u.ID]["trail-snack"] = 2
				s.inventory[u.ID]["iron-guard"] = 6
				s.inventory[u.ID]["quick-strike"] = 1
			} else {
				u.passwordHash = hash
			}
			changed = true
		}

		characterXP := max(config.CharacterXP, s.characterXP[u.ID])
		if u.XP != userXP || u.Level != level || s.characters[u.ID] != config.Starter || s.characterXP[u.ID] != characterXP {
			u.XP, u.Level = userXP, level
			s.characters[u.ID], s.characterXP[u.ID] = config.Starter, characterXP
			changed = true
		}
		userID = u.ID
		return changed, nil
	}
	if s.stateStore == nil {
		if _, err := seed(); err != nil {
			return err
		}
	} else {
		var baseline []byte
		err := s.stateStore.WithState(ctx, func(payload []byte) error {
			baseline = append([]byte(nil), payload...)
			return s.restore(payload)
		}, s.snapshot, seed)
		if err != nil {
			if len(baseline) > 0 {
				_ = s.restore(baseline)
			}
			return err
		}
	}
	s.mu.Lock()
	s.demoUserID, s.demoFindItem = userID, config.FindItem
	s.mu.Unlock()
	return nil
}

func (s *Server) accountEnabledLocked(user *userRecord) bool {
	return user != nil && (!user.demo || user.ID == s.demoUserID)
}

func (s *Server) spawnEnabledLocked(spawn *Spawn) bool {
	return (!spawn.showcaseOnly || s.spawnConfig.Showcase) &&
		(!spawn.demoOnly || (spawn.OwnerID == s.demoUserID && s.demoFindItem != ""))
}

func (s *Server) placeDemoFindLocked(user, activity string, lat, lon float64, now time.Time) *Spawn {
	if user != s.demoUserID || s.demoFindItem == "" {
		return nil
	}
	for _, spawn := range s.spawns {
		if spawn.demoOnly && spawn.OwnerID == user && spawn.ActivityID == activity {
			return nil
		}
	}
	spawn := s.placePersonalRewardLocked(user, activity, s.demoFindItem, lat, lon, now)
	if spawn != nil {
		spawn.demoOnly = true
	}
	return spawn
}
