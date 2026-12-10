package api

import (
	"bufio"
	"bytes"
	"encoding/json"
	"errors"
	"net"
	"net/http"
	"time"

	"github.com/gin-gonic/gin"
)

type persistedUser struct {
	User         User   `json:"user"`
	PasswordHash []byte `json:"password_hash"`
	CombatRating int    `json:"combat_rating"`
	ShareNearby  bool   `json:"share_nearby,omitempty"`
	Demo         bool   `json:"demo,omitempty"`
}
type persistedActivity struct {
	Record                Activity      `json:"record"`
	Owner                 string        `json:"owner"`
	LastLat               float64       `json:"last_lat"`
	LastLon               float64       `json:"last_lon"`
	LastAt                time.Time     `json:"last_at"`
	LastAccuracyM         float64       `json:"last_accuracy_m"`
	StartedAt             time.Time     `json:"started_at"`
	PausedAt              time.Time     `json:"paused_at"`
	PausedDuration        time.Duration `json:"paused_duration_ns"`
	VerifiedDistanceExact float64       `json:"verified_distance_exact"`
	RoutePoints           []RoutePoint  `json:"route_points"`
	StationarySince       time.Time     `json:"stationary_since"`
}
type persistedSpawn struct {
	Record       Spawn           `json:"record"`
	ClaimedBy    map[string]bool `json:"claimed_by"`
	OwnerID      string          `json:"owner_id"`
	DemoOnly     bool            `json:"demo_only,omitempty"`
	ShowcaseOnly bool            `json:"showcase_only,omitempty"`
}
type persistedBattle struct {
	Record    Battle `json:"record"`
	Defending string `json:"defending"`
}
type persistedState struct {
	Users                map[string]persistedUser     `json:"users"`
	ByName               map[string]string            `json:"by_name"`
	Activities           map[string]persistedActivity `json:"activities"`
	Characters           map[string]string            `json:"characters"`
	CharacterXP          map[string]int               `json:"character_xp"`
	UserXPRemainder      map[string]int               `json:"user_xp_remainder"`
	CharacterXPRemainder map[string]int               `json:"character_xp_remainder"`
	MilestoneRewardIndex map[string]int               `json:"milestone_reward_index"`
	Spawns               map[string]persistedSpawn    `json:"spawns"`
	Inventory            map[string]map[string]int    `json:"inventory"`
	Claims               map[string]map[string]bool   `json:"claims"`
	ItemLevels           map[string]map[string]int    `json:"item_levels"`
	Equipment            map[string]map[string]string `json:"equipment"`
	Moves                map[string]map[int]string    `json:"moves"`
	Battles              map[string]persistedBattle   `json:"battles"`
	AppliedKeys          map[string]map[string]bool   `json:"applied_keys"`
	Friends              map[string]map[string]bool   `json:"friends"`
	FriendRequests       map[string]map[string]bool   `json:"friend_requests"`
}

func (s *Server) snapshot() ([]byte, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	state := persistedState{Users: map[string]persistedUser{}, ByName: s.byName, Activities: map[string]persistedActivity{}, Characters: s.characters, CharacterXP: s.characterXP, UserXPRemainder: s.userXPRemainder, CharacterXPRemainder: s.characterXPRemainder, MilestoneRewardIndex: s.milestoneRewardIndex, Spawns: map[string]persistedSpawn{}, Inventory: s.inventory, Claims: s.claims, ItemLevels: s.itemLevels, Equipment: s.equipment, Moves: s.moves, Battles: map[string]persistedBattle{}, AppliedKeys: s.appliedKeys, Friends: s.friends, FriendRequests: s.friendRequests}
	for id, user := range s.users {
		state.Users[id] = persistedUser{User: user.User, PasswordHash: user.passwordHash, CombatRating: user.CombatRating, ShareNearby: user.ShareNearby, Demo: user.demo}
	}
	for id, a := range s.activities {
		state.Activities[id] = persistedActivity{Record: *a, Owner: s.activityOwner[id], LastLat: a.LastLat, LastLon: a.LastLon, LastAt: a.LastAt, LastAccuracyM: a.LastAccuracyM, StartedAt: a.StartedAt, PausedAt: a.PausedAt, PausedDuration: a.pausedDuration, VerifiedDistanceExact: a.verifiedDistanceExact, RoutePoints: a.RoutePoints, StationarySince: a.StationarySince}
	}
	for id, spawn := range s.spawns {
		claimed := map[string]bool{}
		for user, value := range spawn.ClaimedBy {
			claimed[user] = value
		}
		state.Spawns[id] = persistedSpawn{Record: *spawn, ClaimedBy: claimed, OwnerID: spawn.OwnerID, DemoOnly: spawn.demoOnly, ShowcaseOnly: spawn.showcaseOnly}
	}
	for id, b := range s.battles {
		state.Battles[id] = persistedBattle{Record: *b, Defending: b.Defending}
	}
	return json.Marshal(state)
}

func (s *Server) restore(payload []byte) error {
	var state persistedState
	if len(payload) > 0 {
		if err := json.Unmarshal(payload, &state); err != nil {
			return err
		}
	}
	if state.Users == nil {
		state.Users = map[string]persistedUser{}
	}
	if state.ByName == nil {
		state.ByName = map[string]string{}
	}
	if state.Activities == nil {
		state.Activities = map[string]persistedActivity{}
	}
	if state.Characters == nil {
		state.Characters = map[string]string{}
	}
	if state.CharacterXP == nil {
		state.CharacterXP = map[string]int{}
	}
	if state.UserXPRemainder == nil {
		state.UserXPRemainder = map[string]int{}
	}
	if state.CharacterXPRemainder == nil {
		state.CharacterXPRemainder = map[string]int{}
	}
	if state.MilestoneRewardIndex == nil {
		state.MilestoneRewardIndex = map[string]int{}
	}
	if state.Spawns == nil {
		state.Spawns = map[string]persistedSpawn{}
	}
	if state.Inventory == nil {
		state.Inventory = map[string]map[string]int{}
	}
	if state.Claims == nil {
		state.Claims = map[string]map[string]bool{}
	}
	if state.ItemLevels == nil {
		state.ItemLevels = map[string]map[string]int{}
	}
	if state.Equipment == nil {
		state.Equipment = map[string]map[string]string{}
	}
	if state.Moves == nil {
		state.Moves = map[string]map[int]string{}
	}
	if state.Battles == nil {
		state.Battles = map[string]persistedBattle{}
	}
	if state.AppliedKeys == nil {
		state.AppliedKeys = map[string]map[string]bool{}
	}
	if state.Friends == nil {
		state.Friends = map[string]map[string]bool{}
	}
	if state.FriendRequests == nil {
		state.FriendRequests = map[string]map[string]bool{}
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	s.users = map[string]*userRecord{}
	for id, user := range state.Users {
		s.users[id] = &userRecord{User: user.User, passwordHash: user.PasswordHash, CombatRating: user.CombatRating, ShareNearby: user.ShareNearby, demo: user.Demo}
	}
	s.byName = state.ByName
	s.activities = map[string]*Activity{}
	s.activityOwner = map[string]string{}
	for id, saved := range state.Activities {
		a := saved.Record
		a.LastLat = saved.LastLat
		a.LastLon = saved.LastLon
		a.LastAt = saved.LastAt
		a.LastAccuracyM = saved.LastAccuracyM
		a.StartedAt = saved.StartedAt
		a.PausedAt = saved.PausedAt
		a.pausedDuration = saved.PausedDuration
		a.verifiedDistanceExact = saved.VerifiedDistanceExact
		a.RoutePoints = saved.RoutePoints
		a.StationarySince = saved.StationarySince
		s.activities[id] = &a
		s.activityOwner[id] = saved.Owner
	}
	s.characters = state.Characters
	s.characterXP = state.CharacterXP
	s.userXPRemainder = state.UserXPRemainder
	s.characterXPRemainder = state.CharacterXPRemainder
	s.milestoneRewardIndex = state.MilestoneRewardIndex
	s.spawns = map[string]*Spawn{}
	for id, saved := range state.Spawns {
		spawn := saved.Record
		spawn.OwnerID = saved.OwnerID
		spawn.demoOnly = saved.DemoOnly
		spawn.showcaseOnly = saved.ShowcaseOnly
		spawn.ClaimedBy = saved.ClaimedBy
		if spawn.ClaimedBy == nil {
			spawn.ClaimedBy = map[string]bool{}
		}
		s.spawns[id] = &spawn
	}
	for id, configured := range s.configuredSpawns {
		if _, ok := s.spawns[id]; !ok {
			spawn := configured
			spawn.ClaimedBy = map[string]bool{}
			s.spawns[id] = &spawn
		}
	}
	s.inventory = state.Inventory
	s.claims = state.Claims
	s.itemLevels = state.ItemLevels
	s.equipment = state.Equipment
	s.moves = state.Moves
	s.battles = map[string]*Battle{}
	for id, saved := range state.Battles {
		battle := saved.Record
		battle.Defending = saved.Defending
		if len(battle.PlayerUsernames) == 0 {
			battle.PlayerUsernames = s.battleUsernamesLocked(battle.PlayerOne, battle.PlayerTwo)
		}
		s.battles[id] = &battle
	}
	s.appliedKeys = state.AppliedKeys
	s.friends = state.Friends
	s.friendRequests = state.FriendRequests
	for id := range s.users {
		if s.inventory[id] == nil {
			s.inventory[id] = map[string]int{}
		}
		if s.claims[id] == nil {
			s.claims[id] = map[string]bool{}
		}
		if s.itemLevels[id] == nil {
			s.itemLevels[id] = map[string]int{}
		}
		if s.equipment[id] == nil {
			s.equipment[id] = map[string]string{}
		}
		if s.moves[id] == nil {
			s.moves[id] = map[int]string{}
		}
		if s.appliedKeys[id] == nil {
			s.appliedKeys[id] = map[string]bool{}
		}
		if s.friends[id] == nil {
			s.friends[id] = map[string]bool{}
		}
		if s.friendRequests[id] == nil {
			s.friendRequests[id] = map[string]bool{}
		}
	}
	return nil
}

// persistence stages every response until its state transaction commits. Rejected requests roll back both SQL and process-local changes.
func (s *Server) persistence() gin.HandlerFunc {
	return func(c *gin.Context) {
		if s.stateStore == nil {
			c.Next()
			return
		}
		s.requestMu.Lock()
		original := c.Writer
		buffered := newResponseBuffer(original.Header())
		c.Writer = buffered
		var baseline []byte
		committed := false
		transactionComplete := false
		defer func() {
			c.Writer = original
			if !transactionComplete && len(baseline) > 0 {
				_ = s.restore(baseline)
			}
			s.requestMu.Unlock()
		}()
		err := s.stateStore.WithState(c.Request.Context(), func(payload []byte) error { baseline = append([]byte(nil), payload...); return s.restore(payload) }, s.snapshot, func() (bool, error) {
			before, _ := s.snapshot()
			c.Next()
			if buffered.Status() >= 400 {
				return false, nil
			}
			if c.Request.Method == http.MethodGet || c.Request.Method == http.MethodHead {
				after, err := s.snapshot()
				if err != nil {
					return false, err
				}
				if bytes.Equal(before, after) {
					return false, nil
				}
			}
			committed = true
			return true, nil
		})
		transactionComplete = true
		c.Writer = original
		if err != nil || !committed {
			restore := baseline
			if restore == nil {
				restore, _ = s.snapshot()
			}
			if len(restore) > 0 {
				_ = s.restore(restore)
			}
		}
		if err != nil {
			original.Header().Set("Content-Type", "application/json; charset=utf-8")
			original.WriteHeader(http.StatusServiceUnavailable)
			_, _ = original.Write([]byte(`{"error":"persistent state is temporarily unavailable"}`))
			return
		}
		buffered.copyTo(original)
	}
}

type responseBuffer struct {
	header http.Header
	status int
	size   int
	body   bytes.Buffer
}

func newResponseBuffer(original http.Header) *responseBuffer {
	header := make(http.Header)
	for key, values := range original {
		header[key] = append([]string(nil), values...)
	}
	return &responseBuffer{header: header, status: http.StatusOK, size: -1}
}
func (w *responseBuffer) Header() http.Header { return w.header }
func (w *responseBuffer) WriteHeader(code int) {
	if w.size >= 0 {
		return
	}
	w.status = code
}
func (w *responseBuffer) WriteHeaderNow() {
	if w.size < 0 {
		w.size = 0
	}
}
func (w *responseBuffer) Write(value []byte) (int, error) {
	w.WriteHeaderNow()
	n, err := w.body.Write(value)
	w.size += n
	return n, err
}
func (w *responseBuffer) WriteString(value string) (int, error) { return w.Write([]byte(value)) }
func (w *responseBuffer) Status() int                           { return w.status }
func (w *responseBuffer) Size() int                             { return w.size }
func (w *responseBuffer) Written() bool                         { return w.size >= 0 }
func (w *responseBuffer) Flush()                                { w.WriteHeaderNow() }
func (w *responseBuffer) CloseNotify() <-chan bool              { return make(chan bool) }
func (w *responseBuffer) Hijack() (net.Conn, *bufio.ReadWriter, error) {
	return nil, nil, errors.New("response hijacking unavailable during a state transaction")
}
func (w *responseBuffer) Pusher() http.Pusher { return nil }
func (w *responseBuffer) copyTo(target gin.ResponseWriter) {
	for key := range target.Header() {
		target.Header().Del(key)
	}
	for key, values := range w.header {
		target.Header()[key] = append([]string(nil), values...)
	}
	target.WriteHeader(w.status)
	target.Write(w.body.Bytes())
}

var _ gin.ResponseWriter = (*responseBuffer)(nil)
