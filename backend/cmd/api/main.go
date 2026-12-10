package main

import (
	"context"
	"log"
	"os"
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
	if err := server.Run(addr); err != nil {
		log.Fatal(err)
	}
}
