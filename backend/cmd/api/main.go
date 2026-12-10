package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"strconv"
	"strings"
	"time"

	"stride/backend/internal/api"
	"stride/backend/internal/store"
)

func main() {
	addr := os.Getenv("HTTP_ADDR")
	if addr == "" {
		addr = ":8080"
	}
	demo, err := demoConfig(addr)
	if err != nil {
		log.Fatal(err)
	}
	spawns, err := spawnConfig()
	if err != nil {
		log.Fatal(err)
	}
	secret := os.Getenv("JWT_SECRET")
	if len(secret) < 32 {
		log.Fatal("JWT_SECRET must contain at least 32 characters")
	}
	databaseURL := os.Getenv("DATABASE_URL")
	if databaseURL == "" {
		log.Fatal("DATABASE_URL is required; the API is not started with volatile in-memory state")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	db, err := store.OpenPostgres(ctx, databaseURL)
	if err != nil {
		log.Fatalf("connect to PostgreSQL: %v", err)
	}
	defer db.Close()
	if err := db.Migrate(ctx); err != nil {
		log.Fatalf("migrate PostgreSQL state store: %v", err)
	}
	server := api.NewServer([]byte(secret))
	server.SetStore(db)
	if err := server.SetSpawnConfig(spawns); err != nil {
		log.Fatal(err)
	}
	if rotation := os.Getenv("MILESTONE_REWARD_ROTATION"); rotation != "" {
		if err := server.SetMilestoneRotation(strings.Split(rotation, ",")); err != nil {
			log.Fatalf("configure milestone rewards: %v", err)
		}
	}
	if seedFile := os.Getenv("SPAWN_SEED_FILE"); seedFile != "" {
		if err := loadSpawnSeeds(server, seedFile); err != nil {
			log.Fatalf("load spawn seed file: %v", err)
		}
	}
	if demo != nil {
		if err := server.SeedDemo(ctx, *demo); err != nil {
			log.Fatalf("set up demo account: %v", err)
		}
		log.Printf("Local demo account %q is ready", demo.Username)
	}
	log.Printf("Stride API listening on %s", addr)
	if err := server.Run(addr); err != nil {
		log.Fatal(err)
	}
}

func spawnConfig() (api.SpawnConfig, error) {
	cfg := api.DefaultSpawnConfig()
	switch os.Getenv("SHOWCASE_ENABLED") {
	case "true":
		cfg = api.ShowcaseSpawnConfig()
	case "", "false":
	default:
		return cfg, fmt.Errorf("SHOWCASE_ENABLED must be true or false")
	}
	for _, setting := range []struct {
		key string
		dst *int
	}{
		{"WALK_MILESTONE_M", &cfg.WalkingMilestoneM},
		{"RUN_MILESTONE_M", &cfg.RunningMilestoneM},
		{"CYCLE_MILESTONE_M", &cfg.CyclingMilestoneM},
	} {
		if err := readInt(setting.key, setting.dst); err != nil {
			return cfg, err
		}
	}
	for _, setting := range []struct {
		key string
		dst *float64
	}{
		{"CLAIM_RADIUS_M", &cfg.ClaimRadiusM},
		{"PERSONAL_SPAWN_OFFSET_M", &cfg.PersonalOffsetM},
		{"NEARBY_RADIUS_M", &cfg.NearbyRadiusM},
	} {
		if value := os.Getenv(setting.key); value != "" {
			parsed, err := strconv.ParseFloat(value, 64)
			if err != nil {
				return cfg, fmt.Errorf("%s must be a number", setting.key)
			}
			*setting.dst = parsed
		}
	}
	if value := os.Getenv("PERSONAL_SPAWN_TTL"); value != "" {
		ttl, err := time.ParseDuration(value)
		if err != nil {
			return cfg, fmt.Errorf("PERSONAL_SPAWN_TTL must be a duration such as 30m")
		}
		cfg.PersonalTTL = ttl
	}
	return cfg, nil
}

func demoConfig(addr string) (*api.DemoConfig, error) {
	switch os.Getenv("DEMO_ENABLED") {
	case "", "false":
		return nil, nil
	case "true":
	default:
		return nil, fmt.Errorf("DEMO_ENABLED must be true or false")
	}
	host, _, err := net.SplitHostPort(addr)
	if err != nil || !net.ParseIP(host).IsLoopback() {
		return nil, fmt.Errorf("demo mode requires HTTP_ADDR to be a literal loopback address")
	}
	password := os.Getenv("DEMO_ACCOUNT_PASSWORD")
	if len(password) < 10 || len(password) > 72 {
		return nil, fmt.Errorf("DEMO_ACCOUNT_PASSWORD must be 10–72 bytes")
	}
	cfg := &api.DemoConfig{
		Username: envOr("DEMO_ACCOUNT_USERNAME", "test"),
		Password: password,
		Starter:  envOr("DEMO_ACCOUNT_STARTER", "fox"),
		FindItem: "trail-snack",
		UserXP:   3000, CharacterXP: 1200,
	}
	if item, ok := os.LookupEnv("DEMO_FIND_ITEM"); ok {
		cfg.FindItem = item
	}
	if err := readInt("DEMO_USER_XP", &cfg.UserXP); err != nil {
		return nil, err
	}
	if err := readInt("DEMO_CHARACTER_XP", &cfg.CharacterXP); err != nil {
		return nil, err
	}
	return cfg, nil
}

func readInt(key string, dst *int) error {
	if value := os.Getenv(key); value != "" {
		parsed, err := strconv.Atoi(value)
		if err != nil {
			return fmt.Errorf("%s must be an integer", key)
		}
		*dst = parsed
	}
	return nil
}

func envOr(key, fallback string) string {
	if value := os.Getenv(key); value != "" {
		return value
	}
	return fallback
}

func loadSpawnSeeds(server *api.Server, path string) error {
	file, err := os.Open(path)
	if err != nil {
		return err
	}
	defer file.Close()
	decoder := json.NewDecoder(io.LimitReader(file, 1<<20))
	decoder.DisallowUnknownFields()
	var spawns []api.Spawn
	if err := decoder.Decode(&spawns); err != nil {
		return err
	}
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		return fmt.Errorf("spawn seed file must contain one JSON array")
	}
	for _, spawn := range spawns {
		if err := server.AddSpawn(spawn); err != nil {
			return fmt.Errorf("spawn %q: %w", spawn.ID, err)
		}
	}
	return nil
}
