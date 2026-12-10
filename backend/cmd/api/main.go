package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"os"
	"strconv"
	"strings"
	"time"

	"stride/backend/internal/api"
	"stride/backend/internal/store"
)

func main() {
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
	addr := os.Getenv("HTTP_ADDR")
	if addr == "" {
		addr = ":8080"
	}
	log.Printf("Stride API listening on %s", addr)
	server := api.NewServer([]byte(secret))
	server.SetStore(db)
	if value := os.Getenv("CLAIM_RADIUS_M"); value != "" {
		radius, err := strconv.ParseFloat(value, 64)
		if err != nil {
			log.Fatalf("parse claim radius: %v", err)
		}
		if err := server.SetClaimRadius(radius); err != nil {
			log.Fatal(err)
		}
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
	if err := server.Run(addr); err != nil {
		log.Fatal(err)
	}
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
