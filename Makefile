.PHONY: test-backend vet-backend run-demo

test-backend:
	cd backend && go test -race ./...

vet-backend:
	cd backend && go vet ./...

run-demo:
	cd backend && test -r .env.demo.local && set -a && . ./config/mvp.env && . ./.env.demo.local && exec go run ./cmd/api
