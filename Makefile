.PHONY: test-backend vet-backend

test-backend:
	cd backend && go test -race ./...

vet-backend:
	cd backend && go vet ./...
