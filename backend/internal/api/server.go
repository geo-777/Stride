package api

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"math"
	"net/http"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/gin-gonic/gin"
	"golang.org/x/crypto/bcrypt"
	"stride/backend/internal/store"
)

type User struct {
	ID       string `json:"id"`
	Username string `json:"username"`
	XP       int    `json:"xp"`
	Level    int    `json:"level"`
}
type userRecord struct {
	User
	passwordHash []byte
	CombatRating int  `json:"combat_rating"`
	ShareNearby  bool `json:"share_nearby"`
	demo         bool
}
type Activity struct {
	ID                    string       `json:"id"`
	Mode                  string       `json:"mode"`
	Status                string       `json:"status"`
	VerifiedDistanceM     int          `json:"verified_distance_m"`
	MilestonesAwarded     int          `json:"milestones_awarded"`
	MilestoneDistanceM    int          `json:"milestone_distance_m,omitempty"`
	DurationSeconds       int          `json:"duration_seconds"`
	XP                    AwardedXP    `json:"xp_awarded"`
	CharacterXPAwarded    int          `json:"character_xp_awarded"`
	NextSequence          int          `json:"next_sequence"`
	StartedAt             time.Time    `json:"started_at"`
	FinishedAt            time.Time    `json:"finished_at,omitempty"`
	RouteTruncated        bool         `json:"route_truncated"`
	RoutePoints           []RoutePoint `json:"-"`
	StationarySince       time.Time    `json:"-"`
	LastLat               float64      `json:"-"`
	LastLon               float64      `json:"-"`
	LastAt                time.Time    `json:"-"`
	LastAccuracyM         float64      `json:"-"`
	PausedAt              time.Time    `json:"-"`
	pausedDuration        time.Duration
	verifiedDistanceExact float64
}

const (
	activityRetention         = 90 * 24 * time.Hour
	maxActivitiesPerUser      = 500
	maxRoutePointsPerActivity = 20000
	maxRoutePointsPerUser     = 100000
)

type RoutePoint struct {
	Sequence       int       `json:"sequence"`
	Timestamp      time.Time `json:"timestamp"`
	Latitude       float64   `json:"latitude"`
	Longitude      float64   `json:"longitude"`
	AccuracyM      float64   `json:"accuracy_m"`
	Motion         string    `json:"motion,omitempty"`
	SpeedMPS       *float64  `json:"speed_mps,omitempty"`
	StepsDelta     *int      `json:"steps_delta,omitempty"`
	AccelRMS       *float64  `json:"accel_rms,omitempty"`
	GyroRMS        *float64  `json:"gyro_rms,omitempty"`
	ExcludedReason string    `json:"excluded_reason,omitempty"`
}
type AwardedXP int
type Spawn struct {
	ID                string          `json:"id"`
	Lat               float64         `json:"latitude"`
	Lon               float64         `json:"longitude"`
	Item              string          `json:"item"`
	OwnerID           string          `json:"-"`
	ActivityID        string          `json:"activity_id,omitempty"`
	Vetted            bool            `json:"vetted"`
	MinLevel          int             `json:"min_user_level"`
	ExpiresAt         time.Time       `json:"expires_at"`
	RequiredDistanceM int             `json:"required_distance_m"`
	Capacity          int             `json:"capacity"`
	Remaining         int             `json:"remaining"`
	Limited           bool            `json:"limited,omitempty"`
	ClaimedBy         map[string]bool `json:"-"`
	demoOnly          bool
	showcaseOnly      bool
}
type itemDefinition struct {
	Kind     string
	Card     bool
	Attack   int
	Defense  int
	Rarity   string
	MinLevel int
}
type CombatSnapshot struct {
	MaxHP         int      `json:"max_hp"`
	Attack        int      `json:"attack"`
	Defense       int      `json:"defense"`
	Loadout       []string `json:"loadout"`
	CharacterType string   `json:"character_type,omitempty"`
}
type BattleActionLog struct {
	Turn          int    `json:"turn"`
	PlayerID      string `json:"player_id"`
	Action        string `json:"action"`
	Damage        int    `json:"damage"`
	CounterDamage int    `json:"counter_damage,omitempty"`
}
type Battle struct {
	ID              string                    `json:"id"`
	CreatedAt       time.Time                 `json:"created_at"`
	PlayerOne       string                    `json:"player_one_id"`
	PlayerTwo       string                    `json:"player_two_id"`
	PlayerUsernames map[string]string         `json:"player_usernames,omitempty"`
	Status          string                    `json:"status"`
	Turn            int                       `json:"turn"`
	HP              map[string]int            `json:"hp"`
	Energy          map[string]int            `json:"energy"`
	Snapshots       map[string]CombatSnapshot `json:"snapshots"`
	TurnDeadline    time.Time                 `json:"turn_deadline"`
	EndReason       string                    `json:"end_reason,omitempty"`
	Winner          string                    `json:"winner_id,omitempty"`
	Actions         []BattleActionLog         `json:"actions,omitempty"`
	Defending       string                    `json:"-"`
}

type Server struct {
	mu                   sync.Mutex
	requestMu            sync.Mutex
	secret               []byte
	users                map[string]*userRecord
	byName               map[string]string
	activities           map[string]*Activity
	activityOwner        map[string]string
	characters           map[string]string
	characterXP          map[string]int
	userXPRemainder      map[string]int
	characterXPRemainder map[string]int
	milestoneRewardIndex map[string]int
	milestoneRotation    []string
	spawns               map[string]*Spawn
	configuredSpawns     map[string]Spawn
	spawnConfig          SpawnConfig
	claimRadiusM         float64
	inventory            map[string]map[string]int
	claims               map[string]map[string]bool
	items                map[string]itemDefinition
	itemLevels           map[string]map[string]int
	equipment            map[string]map[string]string
	moves                map[string]map[int]string
	battles              map[string]*Battle
	appliedKeys          map[string]map[string]bool
	friends              map[string]map[string]bool
	friendRequests       map[string]map[string]bool
	stateStore           store.Store
	demoUserID           string
	demoFindItem         string
}

func NewServer(secret []byte) *Server {
	s := &Server{secret: append([]byte(nil), secret...), users: map[string]*userRecord{}, byName: map[string]string{}, activities: map[string]*Activity{}, activityOwner: map[string]string{}, characters: map[string]string{}, characterXP: map[string]int{}, userXPRemainder: map[string]int{}, characterXPRemainder: map[string]int{}, milestoneRewardIndex: map[string]int{}, milestoneRotation: []string{"trail-snack", "iron-guard", "quick-strike"}, spawns: map[string]*Spawn{}, configuredSpawns: map[string]Spawn{}, inventory: map[string]map[string]int{}, claims: map[string]map[string]bool{}, items: map[string]itemDefinition{
		"trail-snack":  {Kind: "food", Rarity: "common"},
		"iron-guard":   {Kind: "armour", Card: true, Defense: 8, Rarity: "common"},
		"quick-strike": {Kind: "move", Card: true, Attack: 3, Rarity: "common"},
		"moss-mail":    {Kind: "armour", Card: true, Defense: 10, Rarity: "uncommon", MinLevel: 2},
		"wind-dash":    {Kind: "move", Card: true, Attack: 4, Rarity: "rare", MinLevel: 5},
	}, itemLevels: map[string]map[string]int{}, equipment: map[string]map[string]string{}, moves: map[string]map[int]string{}, battles: map[string]*Battle{}, appliedKeys: map[string]map[string]bool{}, friends: map[string]map[string]bool{}, friendRequests: map[string]map[string]bool{}}
	s.setSpawnConfigLocked(DefaultSpawnConfig())
	return s
}
func (s *Server) SetStore(stateStore store.Store) { s.stateStore = stateStore }
func (s *Server) SetMilestoneRotation(items []string) error {
	if len(items) == 0 {
		return fmt.Errorf("milestone reward rotation cannot be empty")
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	rotation := make([]string, 0, len(items))
	for _, item := range items {
		item = strings.TrimSpace(item)
		def, ok := s.items[item]
		if !ok || def.MinLevel > 0 {
			return fmt.Errorf("milestone reward item %q must be configured and level 0", item)
		}
		rotation = append(rotation, item)
	}
	s.milestoneRotation = rotation
	return nil
}

func (s *Server) Handler() http.Handler {
	r := gin.New()
	r.Use(gin.Recovery())
	r.Use(func(c *gin.Context) { c.Request.Body = http.MaxBytesReader(c.Writer, c.Request.Body, 1<<20); c.Next() })
	r.GET("/healthz", func(c *gin.Context) { c.JSON(200, gin.H{"status": "ok"}) })
	auth := r.Group("/auth")
	auth.Use(s.persistence())
	auth.POST("/register", s.register)
	auth.POST("/login", s.login)
	protected := r.Group("/")
	protected.Use(s.persistence())
	protected.Use(s.authenticate())
	protected.GET("/users/me", s.me)
	protected.POST("/users/nearby-visibility", s.setNearbyVisibility)
	protected.GET("/players/nearby", s.nearbyPlayers)
	protected.GET("/users/:id", s.publicProfile)
	protected.POST("/characters/select", s.selectCharacter)
	protected.GET("/characters/types", s.characterTypes)
	protected.GET("/characters/me", s.character)
	protected.POST("/activities/start", s.startActivity)
	protected.POST("/activities/:id/pause", s.pauseActivity)
	protected.POST("/activities/:id/resume", s.resumeActivity)
	protected.POST("/activities/:id/samples", s.samples)
	protected.POST("/activities/:id/finish", s.finishActivity)
	protected.GET("/activities", s.listActivities)
	protected.GET("/activities/stats/weekly", s.weeklyStats)
	protected.GET("/activities/:id/route", s.activityRoute)
	protected.GET("/users/:id/activities", s.publicActivitySummaries)
	protected.GET("/users/search", s.searchUsers)
	protected.POST("/friends/request", s.friendRequest)
	protected.POST("/friends/:id/accept", s.acceptFriend)
	protected.POST("/friends/:id/reject", s.rejectFriend)
	protected.GET("/friends", s.listFriends)
	protected.GET("/leaderboards", s.leaderboard)
	protected.GET("/spawns/nearby", s.nearby)
	protected.POST("/spawns/:id/claim", s.claim)
	protected.GET("/inventory", s.getInventory)
	protected.POST("/characters/feed", s.feed)
	protected.POST("/inventory/:item/upgrade", s.upgrade)
	protected.POST("/characters/equip", s.equip)
	protected.POST("/characters/moves", s.equipMove)
	protected.POST("/battles", s.createBattle)
	protected.POST("/battles/:id/accept", s.acceptBattle)
	protected.POST("/battles/:id/actions", s.battleAction)
	protected.POST("/battles/:id/surrender", s.surrenderBattle)
	protected.GET("/battles/:id", s.getBattle)
	protected.GET("/battles", s.listBattles)
	return r
}
func (s *Server) Run(addr string) error {
	server := &http.Server{Addr: addr, Handler: s.Handler(), ReadHeaderTimeout: 5 * time.Second, ReadTimeout: 15 * time.Second, WriteTimeout: 30 * time.Second, IdleTimeout: 60 * time.Second, MaxHeaderBytes: 1 << 20}
	return server.ListenAndServe()
}
func writeError(c *gin.Context, status int, message string) { c.JSON(status, gin.H{"error": message}) }
func id(prefix string) string {
	var value [16]byte
	if _, err := rand.Read(value[:]); err != nil {
		panic("cryptographic randomness unavailable: " + err.Error())
	}
	return prefix + "-" + hex.EncodeToString(value[:])
}
func validUsername(v string) bool {
	if len(v) < 3 || len(v) > 24 {
		return false
	}
	for _, r := range v {
		if !(r >= 'a' && r <= 'z' || r >= 'A' && r <= 'Z' || r >= '0' && r <= '9' || r == '_') {
			return false
		}
	}
	return true
}

func (s *Server) register(c *gin.Context) {
	var in struct {
		Username string `json:"username"`
		Password string `json:"password"`
	}
	if err := c.ShouldBindJSON(&in); err != nil || !validUsername(in.Username) || len(in.Password) < 10 || len(in.Password) > 72 {
		writeError(c, 400, "username must be 3-24 letters, numbers or underscores and password must be 10-72 bytes")
		return
	}
	hash, err := bcrypt.GenerateFromPassword([]byte(in.Password), bcrypt.DefaultCost)
	if err != nil {
		writeError(c, 500, "could not create account")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	key := strings.ToLower(in.Username)
	if _, ok := s.byName[key]; ok {
		writeError(c, 409, "username is already taken")
		return
	}
	u := s.createUserLocked(in.Username, hash)
	token, err := s.issue(u.ID)
	if err != nil {
		writeError(c, 500, "could not create session")
		return
	}
	c.JSON(201, gin.H{"user": u.User, "token": token})
}

func (s *Server) createUserLocked(username string, hash []byte) *userRecord {
	u := &userRecord{User: User{ID: id("usr"), Username: username}, passwordHash: hash}
	s.users[u.ID] = u
	s.byName[strings.ToLower(username)] = u.ID
	s.inventory[u.ID] = map[string]int{}
	s.claims[u.ID] = map[string]bool{}
	s.itemLevels[u.ID] = map[string]int{}
	s.equipment[u.ID] = map[string]string{}
	s.moves[u.ID] = map[int]string{}
	s.appliedKeys[u.ID] = map[string]bool{}
	s.friends[u.ID] = map[string]bool{}
	s.friendRequests[u.ID] = map[string]bool{}
	return u
}
func (s *Server) login(c *gin.Context) {
	var in struct {
		Username string `json:"username"`
		Password string `json:"password"`
	}
	if err := c.ShouldBindJSON(&in); err != nil {
		writeError(c, 400, "invalid request")
		return
	}
	s.mu.Lock()
	u := s.users[s.byName[strings.ToLower(in.Username)]]
	var user User
	var passwordHash []byte
	if s.accountEnabledLocked(u) {
		user, passwordHash = u.User, append([]byte(nil), u.passwordHash...)
	}
	s.mu.Unlock()
	if passwordHash == nil || bcrypt.CompareHashAndPassword(passwordHash, []byte(in.Password)) != nil {
		writeError(c, 401, "invalid username or password")
		return
	}
	token, err := s.issue(user.ID)
	if err != nil {
		writeError(c, 500, "could not create session")
		return
	}
	c.JSON(200, gin.H{"user": user, "token": token})
}
func (s *Server) issue(uid string) (string, error) {
	if len(s.secret) < 32 {
		return "", errors.New("JWT signing secret must contain at least 32 bytes")
	}
	header, _ := json.Marshal(map[string]string{"alg": "HS256", "typ": "JWT"})
	payload, _ := json.Marshal(map[string]any{"sub": uid, "exp": time.Now().Add(24 * time.Hour).Unix()})
	unsigned := base64.RawURLEncoding.EncodeToString(header) + "." + base64.RawURLEncoding.EncodeToString(payload)
	mac := hmac.New(sha256.New, s.secret)
	_, _ = mac.Write([]byte(unsigned))
	return unsigned + "." + base64.RawURLEncoding.EncodeToString(mac.Sum(nil)), nil
}
func (s *Server) parseToken(token string) (string, error) {
	if len(s.secret) < 32 {
		return "", errors.New("JWT signing secret must contain at least 32 bytes")
	}
	parts := strings.Split(token, ".")
	if len(parts) != 3 {
		return "", errors.New("malformed token")
	}
	mac := hmac.New(sha256.New, s.secret)
	_, _ = mac.Write([]byte(parts[0] + "." + parts[1]))
	sig, err := base64.RawURLEncoding.DecodeString(parts[2])
	if err != nil || !hmac.Equal(sig, mac.Sum(nil)) {
		return "", errors.New("invalid signature")
	}
	headerJSON, err := base64.RawURLEncoding.DecodeString(parts[0])
	if err != nil {
		return "", errors.New("invalid header")
	}
	var header struct {
		Algorithm string `json:"alg"`
		Type      string `json:"typ"`
	}
	if json.Unmarshal(headerJSON, &header) != nil || header.Algorithm != "HS256" || header.Type != "JWT" {
		return "", errors.New("invalid header")
	}
	payload, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return "", errors.New("invalid claims")
	}
	var claims struct {
		Subject string `json:"sub"`
		Exp     int64  `json:"exp"`
	}
	if json.Unmarshal(payload, &claims) != nil || claims.Subject == "" || time.Now().Unix() >= claims.Exp {
		return "", errors.New("expired token")
	}
	return claims.Subject, nil
}
func (s *Server) authenticate() gin.HandlerFunc {
	return func(c *gin.Context) {
		header := strings.Fields(c.GetHeader("Authorization"))
		if len(header) != 2 || !strings.EqualFold(header[0], "Bearer") {
			writeError(c, 401, "authentication required")
			c.Abort()
			return
		}
		raw := header[1]
		uid, err := s.parseToken(raw)
		if err != nil {
			writeError(c, 401, "authentication required")
			c.Abort()
			return
		}
		s.mu.Lock()
		ok := s.accountEnabledLocked(s.users[uid])
		s.mu.Unlock()
		if !ok {
			writeError(c, 401, "authentication required")
			c.Abort()
			return
		}
		c.Set("uid", uid)
		c.Next()
	}
}
func uid(c *gin.Context) string { v, _ := c.Get("uid"); return v.(string) }
func (s *Server) me(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	user := s.users[uid(c)]
	c.JSON(200, gin.H{"id": user.ID, "username": user.Username, "xp": user.XP, "level": user.Level, "share_nearby": user.ShareNearby})
}
func (s *Server) setNearbyVisibility(c *gin.Context) {
	var in struct {
		Enabled *bool `json:"enabled"`
	}
	if c.ShouldBindJSON(&in) != nil || in.Enabled == nil {
		writeError(c, 400, "enabled is required")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := s.users[uid(c)]
	user.ShareNearby = *in.Enabled
	c.JSON(200, gin.H{"share_nearby": user.ShareNearby})
}

func (s *Server) nearbyPlayers(c *gin.Context) {
	latQuery, hasLat := c.GetQuery("latitude")
	lonQuery, hasLon := c.GetQuery("longitude")
	lat, latErr := strconv.ParseFloat(latQuery, 64)
	lon, lonErr := strconv.ParseFloat(lonQuery, 64)
	if (hasLat || hasLon) && (latErr != nil || lonErr != nil || !validOptionalSignal(&lat, -90, 90) || !validOptionalSignal(&lon, -180, 180)) {
		writeError(c, 400, "valid latitude and longitude are required")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	now := time.Now()
	viewer := s.activeActivityLocked(uid(c))
	if viewer == nil || viewer.LastAt.IsZero() || now.Sub(viewer.LastAt) > 2*time.Minute || viewer.LastAccuracyM > 50 ||
		(hasLat && haversine(lat, lon, viewer.LastLat, viewer.LastLon) > 100) {
		writeError(c, 409, "a fresh accurate location from your active activity is required")
		return
	}
	players := []gin.H{}
	for userID, user := range s.users {
		if userID == uid(c) || !user.ShareNearby || !s.accountEnabledLocked(user) {
			continue
		}
		activity := s.activeActivityLocked(userID)
		if activity == nil || activity.LastAt.IsZero() || now.Sub(activity.LastAt) > 2*time.Minute || activity.LastAccuracyM > 50 {
			continue
		}
		distance := haversine(viewer.LastLat, viewer.LastLon, activity.LastLat, activity.LastLon)
		if distance > 2000 {
			continue
		}
		// Shared map pins use a roughly 200 m grid so route fixes are never exposed.
		players = append(players, gin.H{"id": user.ID, "username": user.Username, "level": user.Level,
			"latitude": math.Round(activity.LastLat*500) / 500, "longitude": math.Round(activity.LastLon*500) / 500,
			"distance_m": int(math.Round(distance/100) * 100)})
	}
	sort.Slice(players, func(i, j int) bool { return players[i]["distance_m"].(int) < players[j]["distance_m"].(int) })
	if len(players) > 30 {
		players = players[:30]
	}
	c.JSON(200, gin.H{"players": players})
}
func (s *Server) publicProfile(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	user := s.users[c.Param("id")]
	if !s.accountEnabledLocked(user) {
		writeError(c, 404, "user not found")
		return
	}
	kind := s.characters[user.ID]
	if kind == "" {
		kind = "unselected"
	}
	// Explicit fields prevent future private account or telemetry fields leaking.
	c.JSON(200, gin.H{"id": user.ID, "username": user.Username, "level": user.Level,
		"xp": user.XP, "character_type": kind, "character_level": levelForXP(s.characterXP[user.ID])})
}
func (s *Server) selectCharacter(c *gin.Context) {
	var in struct {
		Type string `json:"type"`
	}
	if c.ShouldBindJSON(&in) != nil || (in.Type != "wolf" && in.Type != "bear" && in.Type != "fox") {
		writeError(c, 400, "choose wolf, bear or fox")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	if s.characters[user] != "" {
		writeError(c, 409, "starter already selected")
		return
	}
	s.characters[user] = in.Type
	c.JSON(201, gin.H{"type": in.Type, "level": 0, "xp": 0})
}
func (s *Server) character(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	kind := s.characters[user]
	if kind == "" {
		kind = "unselected"
	}
	equipment := map[string]string{}
	for slot, item := range s.equipment[user] {
		equipment[slot] = item
	}
	moves := map[int]string{}
	for slot, item := range s.moves[user] {
		moves[slot] = item
	}
	c.JSON(200, gin.H{"type": kind, "level": levelForXP(s.characterXP[user]), "xp": s.characterXP[user], "equipment": equipment, "moves": moves})
}
func (s *Server) characterTypes(c *gin.Context) {
	c.JSON(200, gin.H{"items": []gin.H{{"id": "wolf", "class": "assassin"}, {"id": "bear", "class": "guardian"}, {"id": "fox", "class": "mage"}}})
}

func (s *Server) startActivity(c *gin.Context) {
	var in struct {
		Mode string `json:"mode"`
	}
	if c.ShouldBindJSON(&in) != nil || (in.Mode != "walking" && in.Mode != "running" && in.Mode != "cycling") {
		writeError(c, 400, "mode must be walking, running or cycling")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	s.pruneActivityHistoryLocked(user, time.Now())
	if s.characters[user] == "" {
		writeError(c, 409, "select a starter before tracking activity")
		return
	}
	for activityID, existing := range s.activities {
		if s.activityOwner[activityID] == user && (existing.Status == "active" || existing.Status == "paused") {
			writeError(c, 409, "finish the active activity before starting another")
			return
		}
	}
	a := &Activity{ID: id("act"), Mode: in.Mode, Status: "active", StartedAt: time.Now(),
		MilestoneDistanceM: s.spawnConfig.milestoneDistance(in.Mode)}
	s.activities[a.ID] = a
	s.activityOwner[a.ID] = user
	c.JSON(201, a)
}
func (s *Server) pauseActivity(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	id := c.Param("id")
	a := s.activities[id]
	if a == nil || s.activityOwner[id] != uid(c) {
		writeError(c, 404, "activity not found")
		return
	}
	if a.Status == "paused" {
		c.JSON(200, a)
		return
	}
	if a.Status != "active" {
		writeError(c, 409, "activity is not active")
		return
	}
	a.Status = "paused"
	a.PausedAt = time.Now()
	c.JSON(200, a)
}
func (s *Server) resumeActivity(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	id := c.Param("id")
	a := s.activities[id]
	if a == nil || s.activityOwner[id] != uid(c) {
		writeError(c, 404, "activity not found")
		return
	}
	if a.Status == "active" {
		c.JSON(200, a)
		return
	}
	if a.Status != "paused" {
		writeError(c, 409, "activity is not paused")
		return
	}
	a.pausedDuration += time.Since(a.PausedAt)
	a.PausedAt = time.Time{}
	a.Status = "active"
	a.LastAt = time.Time{}
	a.StationarySince = time.Time{}
	c.JSON(200, a)
}
func (s *Server) samples(c *gin.Context) {
	var in struct {
		Samples []struct {
			Sequence   int       `json:"sequence"`
			Timestamp  time.Time `json:"timestamp"`
			Latitude   float64   `json:"latitude"`
			Longitude  float64   `json:"longitude"`
			AccuracyM  float64   `json:"accuracy_m"`
			Motion     string    `json:"motion"`
			SpeedMPS   *float64  `json:"speed_mps"`
			StepsDelta *int      `json:"steps_delta"`
			AccelRMS   *float64  `json:"accel_rms"`
			GyroRMS    *float64  `json:"gyro_rms"`
		} `json:"samples"`
	}
	if c.ShouldBindJSON(&in) != nil || len(in.Samples) == 0 || len(in.Samples) > 500 {
		writeError(c, 400, "samples must contain 1-500 points")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	a := s.activities[c.Param("id")]
	if a == nil || s.activityOwner[c.Param("id")] != uid(c) || a.Status != "active" {
		writeError(c, 404, "active activity not found")
		return
	}
	seq, lat, lon, lastAt, accuracy := a.NextSequence, a.LastLat, a.LastLon, a.LastAt, a.LastAccuracyM
	distanceExact := a.verifiedDistanceExact
	routePoints := append([]RoutePoint(nil), a.RoutePoints...)
	excluded := []gin.H{}
	now := time.Now()
	stationarySince := a.StationarySince
	for _, p := range in.Samples {
		if p.Sequence != seq || p.Latitude < -90 || p.Latitude > 90 || p.Longitude < -180 || p.Longitude > 180 || p.AccuracyM < 0 || p.AccuracyM > 100 || p.Timestamp.IsZero() || p.Timestamp.Before(a.StartedAt.Add(-5*time.Second)) || p.Timestamp.After(now.Add(5*time.Second)) || !validMotion(p.Motion) {
			writeError(c, 422, "invalid or out-of-order sample")
			return
		}
		// Optional signals are telemetry, not structural data. Drop out-of-range values
		// instead of rejecting the batch, otherwise one bad reading wedges the outbox.
		if !validOptionalSignal(p.SpeedMPS, 0, 80) {
			p.SpeedMPS = nil
		}
		if !validOptionalSignal(p.AccelRMS, 0, 100) {
			p.AccelRMS = nil
		}
		if !validOptionalSignal(p.GyroRMS, 0, 100) {
			p.GyroRMS = nil
		}
		if p.StepsDelta != nil && (*p.StepsDelta < 0 || *p.StepsDelta > 200) {
			p.StepsDelta = nil
		}
		point := RoutePoint{Sequence: p.Sequence, Timestamp: p.Timestamp, Latitude: p.Latitude, Longitude: p.Longitude, AccuracyM: p.AccuracyM, Motion: p.Motion, SpeedMPS: p.SpeedMPS, StepsDelta: p.StepsDelta, AccelRMS: p.AccelRMS, GyroRMS: p.GyroRMS}
		reason := sampleSignalReason(a.Mode, point)
		if !lastAt.IsZero() {
			if !p.Timestamp.After(lastAt) {
				writeError(c, 422, "sample timestamps must increase")
				return
			}
			segment := haversine(lat, lon, p.Latitude, p.Longitude)
			seconds := p.Timestamp.Sub(lastAt).Seconds()
			gpsSpeed := segment / seconds
			if reason == "" && len(routePoints) > 0 {
				reason = sampleSignalReason(a.Mode, routePoints[len(routePoints)-1])
			}
			if reason == "" && p.AccuracyM > 50 {
				reason = "poor_gps_accuracy"
			}
			if reason == "" && seconds > 30 {
				reason = "tracking_gap"
			}
			if reason == "" && seconds > 0 && gpsSpeed > 12 {
				reason = "implausible_gps_speed"
			}
			if reason == "" && p.SpeedMPS != nil && seconds > 0 && math.Abs(*p.SpeedMPS-gpsSpeed) > math.Max(5, gpsSpeed*0.5) {
				reason = "speed_signal_mismatch"
			}
			// Ignore displacement within the accuracy envelope when independent speed
			// evidence says stopped; GPS drift must not earn distance.
			if reason == "" && segment <= math.Max(accuracy, p.AccuracyM) && ((p.SpeedMPS != nil && *p.SpeedMPS < 0.3) || (p.SpeedMPS == nil && gpsSpeed < 0.3)) {
				reason = "stationary_drift"
			}
			if reason == "" && seconds > 0 && gpsSpeed >= 0 {
				distanceExact += segment
			}
			if stoppedSegment(seconds, segment, gpsSpeed, accuracy, point) {
				if stationarySince.IsZero() {
					stationarySince = lastAt
				}
			} else {
				stationarySince = time.Time{}
			}
		}
		point.ExcludedReason = reason
		if reason != "" {
			excluded = append(excluded, gin.H{"sequence": p.Sequence, "reason": reason})
		}
		routePoints = append(routePoints, point)
		seq++
		lat, lon, lastAt, accuracy = p.Latitude, p.Longitude, p.Timestamp, p.AccuracyM
	}
	threshold := a.milestoneDistance()
	newMilestones := int(distanceExact / float64(threshold))
	earned := newMilestones - a.MilestonesAwarded
	awardedItems := []string{}
	spawnedItems := []string{}
	if earned > 0 {
		// Personal markers are remotely claimable; they are not navigation destinations.
		user := uid(c)
		for earnedIndex := range earned {
			item := s.nextMilestoneItemLocked(user)
			if spawn := s.milestoneSpawnLocked(user, a.ID, item, (a.MilestonesAwarded+earnedIndex+1)*threshold, lat, lon, now, true); spawn != nil {
				spawnedItems = append(spawnedItems, spawn.ID)
			} else {
				s.inventory[user][item]++
				awardedItems = append(awardedItems, item)
			}
			s.milestoneRewardIndex[user]++
		}
		a.MilestonesAwarded = newMilestones
	}
	a.NextSequence, a.LastLat, a.LastLon, a.LastAt, a.verifiedDistanceExact = seq, lat, lon, lastAt, distanceExact
	for i := len(routePoints) - 1; i >= 0; i-- {
		point := routePoints[i]
		reason := sampleSignalReason(a.Mode, point)
		// A stationary fix is enough to discover a marker. Distance and
		// collection still go through their own validation.
		if now.Sub(point.Timestamp) > 2*time.Minute || (reason != "" && reason != "no_steps_detected") {
			continue
		}
		user := uid(c)
		s.milestoneSpawnLocked(user, a.ID, s.nextMilestoneItemLocked(user), (newMilestones+1)*threshold, point.Latitude, point.Longitude, now, false)
		if spawn := s.placeShowcaseBerryLocked(user, a.ID, point.Latitude, point.Longitude, now); spawn != nil {
			spawnedItems = append(spawnedItems, spawn.ID)
		}
		if point.AccuracyM <= 25 {
			if spawn := s.placeDemoFindLocked(user, a.ID, point.Latitude, point.Longitude, now); spawn != nil {
				spawnedItems = append(spawnedItems, spawn.ID)
			}
		}
		break
	}
	a.LastAccuracyM = accuracy
	a.StationarySince = stationarySince
	a.VerifiedDistanceM = int(distanceExact)
	s.retainRoutePointsLocked(uid(c), a, routePoints)
	stationaryReady := activityStationaryReady(a, now)
	c.JSON(200, gin.H{"next_sequence": a.NextSequence, "verified_distance_m": a.VerifiedDistanceM, "milestone_rewards_awarded": earned, "items_awarded": awardedItems, "spawns_created": spawnedItems, "excluded_samples": excluded, "route_truncated": a.RouteTruncated, "stationary_ready": stationaryReady, "next_milestone_distance_m": (newMilestones + 1) * threshold, "distance_remaining_m": (newMilestones+1)*threshold - a.VerifiedDistanceM})
}

func validMotion(motion string) bool {
	return motion == "" || motion == "walking" || motion == "running" || motion == "cycling" || motion == "vehicle" || motion == "unknown"
}
func validOptionalSignal(value *float64, min, max float64) bool {
	return value == nil || (!math.IsNaN(*value) && !math.IsInf(*value, 0) && *value >= min && *value <= max)
}
func sampleSignalReason(mode string, p RoutePoint) string {
	if p.AccuracyM > 50 {
		return "poor_gps_accuracy"
	}
	if p.Motion == "vehicle" {
		return "vehicle_motion"
	}
	if p.Motion != "" && p.Motion != "unknown" && p.Motion != mode && !(footMotion(mode) && footMotion(p.Motion)) {
		return "motion_mode_mismatch"
	}
	if p.SpeedMPS != nil && *p.SpeedMPS > 12 {
		return "implausible_reported_speed"
	}
	if (mode == "walking" || mode == "running") && p.StepsDelta != nil && *p.StepsDelta == 0 && p.SpeedMPS != nil && *p.SpeedMPS < 0.3 {
		return "no_steps_detected"
	}
	return ""
}

func footMotion(mode string) bool {
	return mode == "walking" || mode == "running"
}
func (s *Server) retainRoutePointsLocked(user string, a *Activity, points []RoutePoint) {
	if len(points) > maxRoutePointsPerActivity {
		points = points[len(points)-maxRoutePointsPerActivity:]
		a.RouteTruncated = true
	}
	a.RoutePoints = points
	total := 0
	other := []*Activity{}
	for id, activity := range s.activities {
		if s.activityOwner[id] == user {
			total += len(activity.RoutePoints)
			if activity.ID != a.ID {
				other = append(other, activity)
			}
		}
	}
	if total <= maxRoutePointsPerUser {
		return
	}
	sort.Slice(other, func(i, j int) bool { return other[i].StartedAt.Before(other[j].StartedAt) })
	for _, activity := range other {
		excess := total - maxRoutePointsPerUser
		if excess <= 0 {
			break
		}
		trim := min(excess, len(activity.RoutePoints))
		if trim > 0 {
			activity.RoutePoints = append([]RoutePoint(nil), activity.RoutePoints[trim:]...)
			activity.RouteTruncated = true
			total -= trim
		}
	}
	if total > maxRoutePointsPerUser {
		excess := total - maxRoutePointsPerUser
		trim := min(excess, len(a.RoutePoints))
		a.RoutePoints = append([]RoutePoint(nil), a.RoutePoints[trim:]...)
		a.RouteTruncated = true
	}
}
func haversine(lat1, lon1, lat2, lon2 float64) float64 {
	const r = 6371000
	toRad := func(v float64) float64 { return v * math.Pi / 180 }
	dLat := toRad(lat2 - lat1)
	dLon := toRad(lon2 - lon1)
	a := math.Sin(dLat/2)*math.Sin(dLat/2) + math.Cos(toRad(lat1))*math.Cos(toRad(lat2))*math.Sin(dLon/2)*math.Sin(dLon/2)
	return 2 * r * math.Atan2(math.Sqrt(a), math.Sqrt(1-a))
}
func (s *Server) finishActivity(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	a := s.activities[c.Param("id")]
	if a == nil || s.activityOwner[c.Param("id")] != uid(c) {
		writeError(c, 404, "activity not found")
		return
	}
	if a.Status == "finished" {
		c.JSON(200, gin.H{"activity": a, "xp_awarded": int(a.XP), "character_xp_awarded": a.CharacterXPAwarded, "character_xp": s.characterXP[uid(c)], "user": s.users[uid(c)].User})
		return
	}
	if a.Status != "active" && a.Status != "paused" {
		writeError(c, 409, "activity cannot be finished")
		return
	}
	s.settlePersonalRewardsLocked(uid(c), a.ID)
	previousStatus := a.Status
	end := time.Now()
	if previousStatus == "paused" {
		end = a.PausedAt
	}
	a.DurationSeconds = int((end.Sub(a.StartedAt) - a.pausedDuration).Seconds())
	if a.DurationSeconds < 0 {
		a.DurationSeconds = 0
	}
	a.Status = "finished"
	a.FinishedAt = time.Now()
	rate := map[string]int{"walking": 100, "running": 150, "cycling": 40}[a.Mode]
	gain := 0
	gain, s.userXPRemainder[uid(c)] = awardXP(a.VerifiedDistanceM, rate, s.userXPRemainder[uid(c)])
	a.XP = AwardedXP(gain)
	characterRate := map[string]int{"walking": 50, "running": 75, "cycling": 20}[a.Mode]
	a.CharacterXPAwarded, s.characterXPRemainder[uid(c)] = awardXP(a.VerifiedDistanceM, characterRate, s.characterXPRemainder[uid(c)])
	u := s.users[uid(c)]
	u.XP += gain
	u.Level = levelForXP(u.XP)
	s.characterXP[uid(c)] += a.CharacterXPAwarded
	c.JSON(200, gin.H{"activity": a, "xp_awarded": gain, "character_xp_awarded": a.CharacterXPAwarded, "character_xp": s.characterXP[uid(c)], "user": u.User})
}
func levelForXP(xp int) int {
	level := 0
	for xp >= 200*(level+1) {
		xp -= 200 * (level + 1)
		level++
	}
	return level
}
func awardXP(distanceM, ratePerKM, remainder int) (int, int) {
	total := distanceM*ratePerKM + remainder
	return total / 1000, total % 1000
}
func (s *Server) listActivities(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	s.pruneActivityHistoryLocked(user, time.Now())
	out := []*Activity{}
	for id, a := range s.activities {
		if s.activityOwner[id] == user {
			out = append(out, a)
		}
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].StartedAt.Equal(out[j].StartedAt) {
			return out[i].ID > out[j].ID
		}
		return out[i].StartedAt.After(out[j].StartedAt)
	})
	limit, ok := pageLimit(c, 50, 20)
	if !ok {
		writeError(c, 400, "limit must be between 1 and 50")
		return
	}
	start, ok := cursorOffset(out, c.Query("cursor"), func(a *Activity) string { return a.ID })
	if !ok {
		writeError(c, 404, "activity cursor not found")
		return
	}
	end := min(start+limit, len(out))
	next := ""
	if end < len(out) && end > start {
		next = out[end-1].ID
	}
	c.JSON(200, gin.H{"items": out[start:end], "next_cursor": next})
}

func pageLimit(c *gin.Context, maxLimit, defaultLimit int) (int, bool) {
	raw := c.Query("limit")
	if raw == "" {
		return defaultLimit, true
	}
	parsed, err := strconv.Atoi(raw)
	return parsed, err == nil && parsed >= 1 && parsed <= maxLimit
}
func cursorOffset[T any](items []T, cursor string, idFor func(T) string) (int, bool) {
	if cursor == "" {
		return 0, true
	}
	for i, item := range items {
		if idFor(item) == cursor {
			return i + 1, true
		}
	}
	return 0, false
}
func (s *Server) pruneActivityHistoryLocked(user string, now time.Time) {
	activities := []*Activity{}
	for id, a := range s.activities {
		if s.activityOwner[id] != user {
			continue
		}
		if a.Status == "finished" && !a.FinishedAt.IsZero() && now.Sub(a.FinishedAt) > activityRetention {
			delete(s.activities, id)
			delete(s.activityOwner, id)
			continue
		}
		activities = append(activities, a)
	}
	sort.Slice(activities, func(i, j int) bool { return activities[i].StartedAt.After(activities[j].StartedAt) })
	for index, a := range activities {
		if index < maxActivitiesPerUser {
			continue
		}
		if a.Status != "finished" {
			continue
		}
		delete(s.activities, a.ID)
		delete(s.activityOwner, a.ID)
	}
}

func (s *Server) activityRoute(c *gin.Context) {
	limit, ok := pageLimit(c, 1000, 1000)
	if !ok {
		writeError(c, 400, "limit must be between 1 and 1000")
		return
	}
	after := 0
	if raw := c.Query("after_sequence"); raw != "" {
		parsed, err := strconv.Atoi(raw)
		if err != nil || parsed < -1 {
			writeError(c, 400, "after_sequence must be -1 or greater")
			return
		}
		after = parsed
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	id := c.Param("id")
	user := uid(c)
	s.pruneActivityHistoryLocked(user, time.Now())
	activity := s.activities[id]
	if activity == nil || s.activityOwner[id] != user {
		writeError(c, 404, "activity not found")
		return
	}
	points := []RoutePoint{}
	for _, point := range activity.RoutePoints {
		if point.Sequence > after {
			points = append(points, point)
		}
	}
	end := min(limit, len(points))
	page := points[:end]
	next := after
	hasMore := len(points) > end
	if len(page) > 0 {
		next = page[len(page)-1].Sequence
	}
	truncatedBefore := 0
	if activity.RouteTruncated && len(activity.RoutePoints) > 0 {
		truncatedBefore = activity.RoutePoints[0].Sequence
	}
	c.JSON(200, gin.H{"activity_id": id, "points": page, "next_after_sequence": next, "has_more": hasMore, "truncated_before_sequence": truncatedBefore})
}

func (s *Server) weeklyStats(c *gin.Context) {
	user := uid(c)
	now := time.Now()
	since := now.Add(-7 * 24 * time.Hour)
	totals := map[string]int{"walking": 0, "running": 0, "cycling": 0}
	count, distance, duration, xp := 0, 0, 0, 0
	s.mu.Lock()
	defer s.mu.Unlock()
	for id, a := range s.activities {
		if s.activityOwner[id] != user || a.Status != "finished" || a.FinishedAt.Before(since) {
			continue
		}
		count++
		distance += a.VerifiedDistanceM
		duration += a.DurationSeconds
		xp += int(a.XP)
		totals[a.Mode]++
	}
	c.JSON(200, gin.H{"since": since, "until": now, "activities": count, "verified_distance_m": distance, "duration_seconds": duration, "xp_awarded": xp, "by_mode": totals})
}

func (s *Server) publicActivitySummaries(c *gin.Context) {
	viewer, target := uid(c), c.Param("id")
	limit, ok := pageLimit(c, 50, 20)
	if !ok {
		writeError(c, 400, "limit must be between 1 and 50")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.users[target] == nil {
		writeError(c, 404, "user not found")
		return
	}
	if viewer != target && !s.friends[viewer][target] {
		writeError(c, 403, "activity summaries are available to accepted friends")
		return
	}
	s.pruneActivityHistoryLocked(target, time.Now())
	type summary struct {
		ID                    string `json:"id"`
		Mode                  string `json:"mode"`
		DistanceApproxM       int    `json:"distance_approx_m"`
		DurationApproxSeconds int    `json:"duration_approx_seconds"`
		StartedOn             string `json:"started_on"`
	}
	items := []summary{}
	for id, a := range s.activities {
		if s.activityOwner[id] != target || a.Status != "finished" {
			continue
		}
		items = append(items, summary{ID: id, Mode: a.Mode, DistanceApproxM: int(math.Round(float64(a.VerifiedDistanceM)/500) * 500), DurationApproxSeconds: int(math.Round(float64(a.DurationSeconds)/300) * 300), StartedOn: a.StartedAt.UTC().Format("2006-01-02")})
	}
	sort.Slice(items, func(i, j int) bool {
		if items[i].StartedOn == items[j].StartedOn {
			return items[i].ID > items[j].ID
		}
		return items[i].StartedOn > items[j].StartedOn
	})
	start, ok := cursorOffset(items, c.Query("cursor"), func(a summary) string { return a.ID })
	if !ok {
		writeError(c, 404, "activity cursor not found")
		return
	}
	end := min(start+limit, len(items))
	next := ""
	if end < len(items) && end > start {
		next = items[end-1].ID
	}
	c.JSON(200, gin.H{"items": items[start:end], "next_cursor": next})
}

func (s *Server) searchUsers(c *gin.Context) {
	query := strings.ToLower(strings.TrimSpace(c.Query("q")))
	if len(query) < 2 || len(query) > 24 {
		writeError(c, 400, "q must be 2-24 characters")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	result := []gin.H{}
	for id, user := range s.users {
		if id != uid(c) && s.accountEnabledLocked(user) && strings.Contains(strings.ToLower(user.Username), query) {
			result = append(result, gin.H{"id": user.ID, "username": user.Username, "level": user.Level})
		}
	}
	sort.Slice(result, func(i, j int) bool { return result[i]["username"].(string) < result[j]["username"].(string) })
	if len(result) > 20 {
		result = result[:20]
	}
	c.JSON(200, gin.H{"users": result})
}
func (s *Server) friendRequest(c *gin.Context) {
	var in struct {
		ReceiverID string `json:"receiver_id"`
	}
	if c.ShouldBindJSON(&in) != nil || in.ReceiverID == "" {
		writeError(c, 400, "receiver_id is required")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	requester := uid(c)
	if requester == in.ReceiverID || !s.accountEnabledLocked(s.users[in.ReceiverID]) {
		writeError(c, 404, "user not found")
		return
	}
	if s.friends[requester][in.ReceiverID] || s.friendRequests[in.ReceiverID][requester] || s.friendRequests[requester][in.ReceiverID] {
		writeError(c, 409, "friend request already exists")
		return
	}
	if s.friendRequests[in.ReceiverID] == nil {
		s.friendRequests[in.ReceiverID] = map[string]bool{}
	}
	s.friendRequests[in.ReceiverID][requester] = true
	c.JSON(201, gin.H{"status": "pending", "receiver_id": in.ReceiverID})
}
func (s *Server) acceptFriend(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	receiver, requester := uid(c), c.Param("id")
	if !s.friendRequests[receiver][requester] {
		writeError(c, 404, "pending friend request not found")
		return
	}
	delete(s.friendRequests[receiver], requester)
	if s.friends[receiver] == nil {
		s.friends[receiver] = map[string]bool{}
	}
	if s.friends[requester] == nil {
		s.friends[requester] = map[string]bool{}
	}
	s.friends[receiver][requester] = true
	s.friends[requester][receiver] = true
	c.JSON(200, gin.H{"status": "accepted", "friend_id": requester})
}
func (s *Server) rejectFriend(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	receiver, requester := uid(c), c.Param("id")
	if !s.friendRequests[receiver][requester] {
		writeError(c, 404, "pending friend request not found")
		return
	}
	delete(s.friendRequests[receiver], requester)
	c.JSON(200, gin.H{"status": "rejected"})
}
func (s *Server) listFriends(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	friends := []gin.H{}
	for id := range s.friends[user] {
		if friend := s.users[id]; friend != nil {
			friends = append(friends, gin.H{"id": friend.ID, "username": friend.Username, "level": friend.Level})
		}
	}
	sort.Slice(friends, func(i, j int) bool { return friends[i]["username"].(string) < friends[j]["username"].(string) })
	pending := []gin.H{}
	for id := range s.friendRequests[user] {
		if friend := s.users[id]; friend != nil {
			pending = append(pending, gin.H{"id": friend.ID, "username": friend.Username, "level": friend.Level})
		}
	}
	sort.Slice(pending, func(i, j int) bool { return pending[i]["username"].(string) < pending[j]["username"].(string) })
	sent := []gin.H{}
	for receiverID := range s.friendRequests {
		if s.friendRequests[receiverID][user] {
			if friend := s.users[receiverID]; friend != nil {
				sent = append(sent, gin.H{"id": friend.ID, "username": friend.Username, "level": friend.Level})
			}
		}
	}
	sort.Slice(sent, func(i, j int) bool { return sent[i]["username"].(string) < sent[j]["username"].(string) })
	c.JSON(200, gin.H{"friends": friends, "pending_received": pending, "pending_sent": sent})
}
func (s *Server) leaderboard(c *gin.Context) {
	kind := c.DefaultQuery("type", "fitness")
	scope := c.DefaultQuery("scope", "all")
	if kind != "fitness" && kind != "combat" {
		writeError(c, 400, "type must be fitness or combat")
		return
	}
	if scope != "all" && scope != "friends" {
		writeError(c, 400, "scope must be all or friends")
		return
	}
	limit := 20
	if raw := c.Query("limit"); raw != "" {
		parsed, err := strconv.Atoi(raw)
		if err != nil || parsed < 1 || parsed > 100 {
			writeError(c, 400, "limit must be between 1 and 100")
			return
		}
		limit = parsed
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	rows := []gin.H{}
	for id, record := range s.users {
		if !s.accountEnabledLocked(record) || (scope == "friends" && id != user && !s.friends[user][id]) {
			continue
		}
		score := record.XP
		if kind == "combat" {
			score = record.CombatRating
		}
		rows = append(rows, gin.H{"id": record.ID, "username": record.Username, "level": record.Level, "score": score})
	}
	sort.Slice(rows, func(i, j int) bool {
		a, b := rows[i]["score"].(int), rows[j]["score"].(int)
		if a == b {
			return rows[i]["username"].(string) < rows[j]["username"].(string)
		}
		return a > b
	})
	if len(rows) > limit {
		rows = rows[:limit]
	}
	for i := range rows {
		rows[i]["rank"] = i + 1
	}
	c.JSON(200, gin.H{"type": kind, "scope": scope, "entries": rows})
}

// AddSpawn inserts an operator-configured map marker. It is not a navigation destination.
func (s *Server) AddSpawn(spawn Spawn) error {
	if !validOptionalSignal(&spawn.Lat, -90, 90) || !validOptionalSignal(&spawn.Lon, -180, 180) || spawn.ID == "" || spawn.Item == "" || spawn.Lat < -90 || spawn.Lat > 90 || spawn.Lon < -180 || spawn.Lon > 180 || spawn.Capacity < 1 || spawn.MinLevel < 0 || spawn.RequiredDistanceM < 0 || !spawn.ExpiresAt.After(time.Now()) {
		return fmt.Errorf("invalid spawn")
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if _, ok := s.items[spawn.Item]; !ok {
		return fmt.Errorf("spawn item is not configured")
	}
	if _, exists := s.spawns[spawn.ID]; exists {
		return fmt.Errorf("spawn already exists")
	}
	if _, exists := s.configuredSpawns[spawn.ID]; exists {
		return fmt.Errorf("spawn already exists")
	}
	spawn.Remaining = spawn.Capacity
	spawn.ClaimedBy = map[string]bool{}
	s.configuredSpawns[spawn.ID] = spawn
	copy := spawn
	s.spawns[spawn.ID] = &copy
	return nil
}

func (s *Server) nearby(c *gin.Context) {
	var lat, lon float64
	if parsed, err := strconv.ParseFloat(c.Query("latitude"), 64); err != nil || math.IsNaN(parsed) || math.IsInf(parsed, 0) {
		writeError(c, 400, "valid latitude and longitude are required")
		return
	} else {
		lat = parsed
	}
	if parsed, err := strconv.ParseFloat(c.Query("longitude"), 64); err != nil || math.IsNaN(parsed) || math.IsInf(parsed, 0) || lat < -90 || lat > 90 || parsed < -180 || parsed > 180 {
		writeError(c, 400, "valid latitude and longitude are required")
		return
	} else {
		lon = parsed
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	items := []gin.H{}
	now := time.Now()
	activity := s.activeActivityLocked(user)
	for _, spawn := range s.spawns {
		if !s.spawnEnabledLocked(spawn) || !spawn.ExpiresAt.After(now) || (spawn.Remaining < 1 && (spawn.OwnerID != "" || spawn.Limited)) || spawn.ClaimedBy[user] || (spawn.OwnerID != "" && spawn.OwnerID != user) || haversine(lat, lon, spawn.Lat, spawn.Lon) > s.spawnConfig.NearbyRadiusM {
			continue
		}
		reason, distance := s.collectionAvailabilityLocked(user, spawn, activity, now)
		boundActivity := s.activities[spawn.ActivityID]
		preview := spawn.OwnerID == user && boundActivity != nil && boundActivity.VerifiedDistanceM < spawn.RequiredDistanceM
		definition := s.items[spawn.Item]
		minLevel := max(spawn.MinLevel, definition.MinLevel)
		items = append(items, gin.H{
			"id": spawn.ID, "item": spawn.Item, "item_type": definition.Kind, "rarity": definition.Rarity,
			"latitude": spawn.Lat, "longitude": spawn.Lon, "distance_m": distance,
			"preview": preview, "personal": spawn.OwnerID != "",
			"available": reason == "", "unavailable_reason": reason,
			"min_user_level": minLevel, "required_distance_m": spawn.RequiredDistanceM,
			"remaining": spawn.Remaining, "locked": s.users[user].Level < minLevel, "expires_at": spawn.ExpiresAt,
		})
	}
	verified, next, remaining := 0, 0, 0
	if activity != nil {
		threshold := activity.milestoneDistance()
		verified = activity.VerifiedDistanceM
		next = (activity.MilestonesAwarded + 1) * threshold
		remaining = max(0, next-verified)
	}
	c.JSON(200, gin.H{"items": items, "claim_radius_m": s.claimRadiusM, "stationary_ready": activityStationaryReady(activity, now), "verified_distance_m": verified, "next_milestone_distance_m": next, "distance_remaining_m": remaining})
}

func (s *Server) claim(c *gin.Context) {
	var in struct {
		ActivityID string `json:"activity_id"`
	}
	if c.ShouldBindJSON(&in) != nil || in.ActivityID == "" {
		writeError(c, 400, "activity_id is required")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	spawn := s.spawns[c.Param("id")]
	if spawn == nil || !s.spawnEnabledLocked(spawn) || (spawn.OwnerID != "" && spawn.OwnerID != user) {
		writeError(c, 404, "spawn not found")
		return
	}
	if spawn.ExpiresAt.Before(time.Now()) {
		writeError(c, 409, "spawn expired")
		return
	}
	if spawn.Remaining < 1 && (spawn.OwnerID != "" || spawn.Limited) {
		writeError(c, 409, "spawn has been claimed")
		return
	}
	if spawn.ClaimedBy[user] {
		writeError(c, 409, "spawn already claimed by this user")
		return
	}
	activity := s.activities[in.ActivityID]
	if activity == nil || s.activityOwner[in.ActivityID] != user || activity.Status != "active" || (spawn.ActivityID != "" && spawn.ActivityID != in.ActivityID) {
		writeError(c, 409, "an active eligible activity is required")
		return
	}
	if reason, _ := s.collectionAvailabilityLocked(user, spawn, activity, time.Now()); reason != "" {
		messages := map[string]string{
			"distance_required":       "activity distance requirement not met",
			"fresh_location_required": "a fresh accurate GPS fix is required",
			"outside_radius":          "activity proximity requirement not met",
			"stop_required":           "stationary interaction is required; stop and wait for fresh GPS fixes",
			"level_required":          "user level requirement not met",
			"activity_required":       "an active eligible activity is required",
		}
		status := 409
		if reason == "level_required" {
			status = 403
		}
		c.JSON(status, gin.H{"error": messages[reason], "unavailable_reason": reason})
		return
	}
	if _, exists := s.items[spawn.Item]; !exists {
		writeError(c, 409, "spawn item is not configured")
		return
	}
	if spawn.OwnerID != "" || spawn.Limited {
		spawn.Remaining--
	}
	spawn.ClaimedBy[user] = true
	s.claims[user][spawn.ID] = true
	s.inventory[user][spawn.Item]++
	c.JSON(200, gin.H{"spawn_id": spawn.ID, "item": spawn.Item, "quantity": s.inventory[user][spawn.Item], "remaining": spawn.Remaining})
}

func (s *Server) getInventory(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	items := map[string]gin.H{}
	for item, quantity := range s.inventory[user] {
		items[item] = gin.H{"quantity": quantity, "level": s.itemLevels[user][item], "type": s.items[item].Kind, "rarity": s.items[item].Rarity, "min_user_level": s.items[item].MinLevel}
	}
	c.JSON(200, gin.H{"items": items})
}
func (s *Server) feed(c *gin.Context) {
	var in struct {
		Item string `json:"item"`
	}
	if c.ShouldBindJSON(&in) != nil || in.Item == "" {
		writeError(c, 400, "invalid request")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	key := c.GetHeader("Idempotency-Key")
	if len(key) < 8 || len(key) > 128 {
		writeError(c, 400, "Idempotency-Key of 8-128 characters is required")
		return
	}
	if s.appliedKeys[user]["feed:"+key] {
		writeError(c, 409, "request already applied")
		return
	}
	if s.characters[user] == "" {
		writeError(c, 409, "select a starter before feeding")
		return
	}
	inv := s.inventory[user]
	if s.items[in.Item].Kind != "food" || inv[in.Item] < 1 {
		writeError(c, 409, "food not available")
		return
	}
	inv[in.Item]--
	s.characterXP[user] += 25
	s.appliedKeys[user]["feed:"+key] = true
	c.JSON(200, gin.H{"character_xp_awarded": 25, "character_xp": s.characterXP[user], "remaining": inv[in.Item]})
}

func (s *Server) upgrade(c *gin.Context) {
	var in struct{}
	if c.ShouldBindJSON(&in) != nil {
		writeError(c, 400, "invalid request")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user, item := uid(c), c.Param("item")
	def, ok := s.items[item]
	if !ok || !def.Card {
		writeError(c, 404, "upgradeable item not found")
		return
	}
	if s.users[user].Level < def.MinLevel {
		writeError(c, 403, "item level requirement not met")
		return
	}
	key := c.GetHeader("Idempotency-Key")
	if len(key) < 8 || len(key) > 128 {
		writeError(c, 400, "Idempotency-Key of 8-128 characters is required")
		return
	}
	if s.appliedKeys[user]["upgrade:"+key] {
		writeError(c, 409, "request already applied")
		return
	}
	level := s.itemLevels[user][item]
	cost := 1
	if level > 0 {
		cost = 5 * level
	}
	if s.inventory[user][item] < cost {
		writeError(c, 409, "not enough cards")
		return
	}
	s.inventory[user][item] -= cost
	s.itemLevels[user][item] = level + 1
	s.appliedKeys[user]["upgrade:"+key] = true
	c.JSON(200, gin.H{"item": item, "level": level + 1, "cards_spent": cost, "cards_remaining": s.inventory[user][item]})
}

func (s *Server) equip(c *gin.Context) {
	var in struct {
		Item string `json:"item"`
		Slot string `json:"slot"`
	}
	if c.ShouldBindJSON(&in) != nil {
		writeError(c, 400, "item and slot are required")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	if s.characters[user] == "" {
		writeError(c, 409, "select a starter first")
		return
	}
	if s.items[in.Item].Kind != "armour" || s.itemLevels[user][in.Item] < 1 {
		writeError(c, 409, "armour card must be unlocked first")
		return
	}
	if in.Slot != "head" && in.Slot != "body" && in.Slot != "legs" {
		writeError(c, 400, "slot must be head, body or legs")
		return
	}
	for slot, item := range s.equipment[user] {
		if slot != in.Slot && item == in.Item {
			writeError(c, 409, "armour is already equipped")
			return
		}
	}
	s.equipment[user][in.Slot] = in.Item
	c.JSON(200, gin.H{"slot": in.Slot, "item": in.Item})
}

func (s *Server) equipMove(c *gin.Context) {
	var in struct {
		Item string `json:"item"`
		Slot int    `json:"slot"`
	}
	if c.ShouldBindJSON(&in) != nil {
		writeError(c, 400, "item and slot are required")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	if s.characters[user] == "" {
		writeError(c, 409, "select a starter first")
		return
	}
	if s.items[in.Item].Kind != "move" || s.itemLevels[user][in.Item] < 1 {
		writeError(c, 409, "move card must be unlocked first")
		return
	}
	if in.Slot < 1 || in.Slot > 4 {
		writeError(c, 400, "move slot must be between 1 and 4")
		return
	}
	for slot, item := range s.moves[user] {
		if slot != in.Slot && item == in.Item {
			writeError(c, 409, "move is already equipped")
			return
		}
	}
	s.moves[user][in.Slot] = in.Item
	c.JSON(200, gin.H{"slot": in.Slot, "item": in.Item})
}

func (s *Server) createBattle(c *gin.Context) {
	var in struct {
		OpponentID string `json:"opponent_id"`
	}
	if c.ShouldBindJSON(&in) != nil || in.OpponentID == "" {
		writeError(c, 400, "opponent_id is required")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	opponent := s.users[in.OpponentID]
	if !s.accountEnabledLocked(opponent) || opponent.ID == user {
		writeError(c, 404, "opponent not found")
		return
	}
	if !s.friends[user][opponent.ID] {
		writeError(c, 403, "battles are limited to accepted friends")
		return
	}
	if s.characters[user] == "" || s.characters[opponent.ID] == "" {
		writeError(c, 409, "both players must select a starter")
		return
	}
	b := &Battle{
		ID: id("battle"), CreatedAt: time.Now(), PlayerOne: user, PlayerTwo: opponent.ID,
		PlayerUsernames: s.battleUsernamesLocked(user, opponent.ID),
		Status:          "pending", HP: map[string]int{}, Energy: map[string]int{}, Snapshots: map[string]CombatSnapshot{},
	}
	s.battles[b.ID] = b
	c.JSON(201, b)
}
func (s *Server) acceptBattle(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	b := s.battles[c.Param("id")]
	user := uid(c)
	if b == nil || b.PlayerTwo != user {
		writeError(c, 404, "battle not found")
		return
	}
	if b.Status != "pending" {
		writeError(c, 409, "battle is not pending")
		return
	}
	b.Snapshots = map[string]CombatSnapshot{b.PlayerOne: s.combatSnapshot(b.PlayerOne), b.PlayerTwo: s.combatSnapshot(b.PlayerTwo)}
	b.HP = map[string]int{b.PlayerOne: b.Snapshots[b.PlayerOne].MaxHP, b.PlayerTwo: b.Snapshots[b.PlayerTwo].MaxHP}
	b.Energy = map[string]int{b.PlayerOne: 5, b.PlayerTwo: 5}
	b.Status = "active"
	b.TurnDeadline = time.Now().Add(20 * time.Second)
	c.JSON(200, b)
}
func (s *Server) battleUsernamesLocked(playerOne, playerTwo string) map[string]string {
	names := map[string]string{}
	if u := s.users[playerOne]; u != nil {
		names[playerOne] = u.Username
	}
	if u := s.users[playerTwo]; u != nil {
		names[playerTwo] = u.Username
	}
	return names
}

func (s *Server) combatSnapshot(user string) CombatSnapshot {
	kind := s.characters[user]
	stats := CombatSnapshot{MaxHP: 100, Attack: 15, Loadout: []string{}, CharacterType: kind}
	switch kind {
	case "wolf":
		stats.MaxHP = 90
		stats.Attack = 22
	case "bear":
		stats.MaxHP = 120
		stats.Attack = 15
		stats.Defense = 3
	case "fox":
		stats.MaxHP = 100
		stats.Attack = 18
	}
	level := levelForXP(s.characterXP[user])
	stats.MaxHP += level * 5
	stats.Attack += level * 2
	for _, item := range s.equipment[user] {
		definition := s.items[item]
		stats.Defense += definition.Defense
		stats.Loadout = append(stats.Loadout, item)
	}
	slots := make([]int, 0, len(s.moves[user]))
	for slot := range s.moves[user] {
		slots = append(slots, slot)
	}
	sort.Ints(slots)
	for _, slot := range slots {
		item := s.moves[user][slot]
		stats.Loadout = append(stats.Loadout, item)
		stats.Attack += s.items[item].Attack
	}
	sort.Strings(stats.Loadout)
	return stats
}
func battleActor(b *Battle) string {
	if b.Turn%2 == 0 {
		return b.PlayerOne
	}
	return b.PlayerTwo
}
func (s *Server) finishBattle(b *Battle, winner, reason string) {
	if b.Status == "complete" {
		return
	}
	b.Status = "complete"
	b.Winner = winner
	b.EndReason = reason
	b.TurnDeadline = time.Time{}
	if winner != "" {
		loser := b.PlayerOne
		if winner == b.PlayerOne {
			loser = b.PlayerTwo
		}
		s.users[winner].CombatRating += 25
		if s.users[loser].CombatRating >= 15 {
			s.users[loser].CombatRating -= 15
		} else {
			s.users[loser].CombatRating = 0
		}
	}
}
func (s *Server) resolveBattleTimeout(b *Battle) bool {
	if b.Status != "active" || b.TurnDeadline.IsZero() || time.Now().Before(b.TurnDeadline) {
		return false
	}
	loser := battleActor(b)
	winner := b.PlayerOne
	if winner == loser {
		winner = b.PlayerTwo
	}
	s.finishBattle(b, winner, "timeout")
	return true
}
func (s *Server) battleAction(c *gin.Context) {
	var in struct {
		Action string `json:"action"`
	}
	if c.ShouldBindJSON(&in) != nil {
		writeError(c, 400, "action is required")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	b := s.battles[c.Param("id")]
	user := uid(c)
	if b == nil || (b.PlayerOne != user && b.PlayerTwo != user) {
		writeError(c, 404, "battle not found")
		return
	}
	if b.Status != "active" {
		writeError(c, 409, "battle is not active")
		return
	}
	if s.resolveBattleTimeout(b) {
		c.JSON(200, b)
		return
	}
	expected := battleActor(b)
	if expected != user {
		writeError(c, 409, "wait for the other player")
		return
	}
	key := c.GetHeader("Idempotency-Key")
	if len(key) < 8 || len(key) > 128 {
		writeError(c, 400, "Idempotency-Key of 8-128 characters is required")
		return
	}
	if s.appliedKeys[user]["battle:"+key] {
		writeError(c, 409, "request already applied")
		return
	}
	damage := 0
	cost := 0
	switch in.Action {
	case "strike":
		damage = b.Snapshots[user].Attack
	case "heavy":
		damage = b.Snapshots[user].Attack + 15
		cost = 2
	case "guard":
	default:
		writeError(c, 400, "action must be strike, heavy or guard")
		return
	}
	if b.Energy[user] < cost {
		writeError(c, 409, "not enough energy")
		return
	}
	if in.Action == "guard" {
		b.Defending = user
	}
	target := b.PlayerOne
	if user == b.PlayerOne {
		target = b.PlayerTwo
	}
	counterDamage := 0
	if damage > 0 {
		damage -= b.Snapshots[target].Defense
		if damage < 1 {
			damage = 1
		}
		if b.Defending == target {
			blocked := damage - (damage+1)/2
			counterDamage = blocked / 2
			if counterDamage > 0 {
				b.HP[user] -= counterDamage
				if b.HP[user] < 0 {
					b.HP[user] = 0
				}
			}
			damage = (damage + 1) / 2
			b.Defending = ""
		}
		b.HP[target] -= damage
		if b.HP[target] < 0 {
			b.HP[target] = 0
		}
		if b.HP[target] == 0 {
			s.finishBattle(b, user, "knockout")
		} else if b.HP[user] == 0 {
			s.finishBattle(b, target, "counter")
		}
	}
	b.Energy[user] -= cost
	if b.Energy[user] < 5 {
		b.Energy[user]++
	}
	b.Actions = append(b.Actions, BattleActionLog{Turn: b.Turn, PlayerID: user, Action: in.Action, Damage: damage, CounterDamage: counterDamage})
	b.Turn++
	s.appliedKeys[user]["battle:"+key] = true
	if b.Status == "active" {
		b.TurnDeadline = time.Now().Add(20 * time.Second)
	}
	c.JSON(200, b)
}
func (s *Server) surrenderBattle(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	b := s.battles[c.Param("id")]
	user := uid(c)
	if b == nil || (b.PlayerOne != user && b.PlayerTwo != user) {
		writeError(c, 404, "battle not found")
		return
	}
	if b.Status == "pending" {
		b.Status = "cancelled"
		b.EndReason = "cancelled"
		if b.PlayerTwo == user {
			b.EndReason = "declined"
		}
		c.JSON(200, b)
		return
	}
	if b.Status != "active" {
		c.JSON(200, b)
		return
	}
	winner := b.PlayerOne
	if winner == user {
		winner = b.PlayerTwo
	}
	s.finishBattle(b, winner, "surrender")
	c.JSON(200, b)
}
func (s *Server) getBattle(c *gin.Context) {
	s.mu.Lock()
	defer s.mu.Unlock()
	b := s.battles[c.Param("id")]
	user := uid(c)
	if b == nil || (b.PlayerOne != user && b.PlayerTwo != user) {
		writeError(c, 404, "battle not found")
		return
	}
	s.resolveBattleTimeout(b)
	c.JSON(200, b)
}

func (s *Server) listBattles(c *gin.Context) {
	status := c.DefaultQuery("status", "all")
	if status != "all" && status != "pending" && status != "active" && status != "complete" && status != "cancelled" {
		writeError(c, 400, "invalid battle status")
		return
	}
	limit, ok := pageLimit(c, 50, 20)
	if !ok {
		writeError(c, 400, "limit must be between 1 and 50")
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	user := uid(c)
	items := []*Battle{}
	for _, battle := range s.battles {
		if battle.PlayerOne != user && battle.PlayerTwo != user {
			continue
		}
		s.resolveBattleTimeout(battle)
		if status != "all" && battle.Status != status {
			continue
		}
		items = append(items, battle)
	}
	sort.Slice(items, func(i, j int) bool {
		if items[i].CreatedAt.Equal(items[j].CreatedAt) {
			return items[i].ID > items[j].ID
		}
		return items[i].CreatedAt.After(items[j].CreatedAt)
	})
	start, ok := cursorOffset(items, c.Query("cursor"), func(b *Battle) string { return b.ID })
	if !ok {
		writeError(c, 404, "battle cursor not found")
		return
	}
	end := min(start+limit, len(items))
	next := ""
	if end < len(items) && end > start {
		next = items[end-1].ID
	}
	c.JSON(200, gin.H{"items": items[start:end], "next_cursor": next})
}
