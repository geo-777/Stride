# Repository Guidelines

## Project Structure & Module Organization

This repository is currently a planning repository for a native Android fitness RPG. `context.md` is the product and architecture reference; `todo.md` is the phased implementation checklist. Application source, tests, and assets have not been added yet. As implementation begins, keep Android/Kotlin code, backend/Go code, database migrations, tests, and licensed assets in clearly named component directories, and update the context and TODO when decisions change.

## Build, Test, and Development Commands

There are no build or test commands configured yet: the Android and Go projects have not been initialized. Once they exist, document their canonical commands here and in their component READMEs. Typical project commands may include `./gradlew test` for Android and `go test ./...` for Go; use them only after the corresponding project is set up.

## Coding Style & Naming Conventions

Follow the language and framework conventions selected in `context.md`: Kotlin and Jetpack Compose on Android, Go with Gin on the backend, and PostgreSQL/PostGIS for persistence. Keep modules aligned with the documented responsibilities (auth/users, activity validation, progression, spawns, inventory, combat, and social features). Use standard formatters (`ktlint` or the project’s Kotlin formatter, and `gofmt` for Go); add lint rules when each codebase is initialized. Name tests after the behavior they cover and keep API units and error conventions consistent.

## Testing Guidelines

No test framework or coverage threshold is established yet. Add unit and integration tests alongside each implementation, then record the chosen frameworks and commands here. Prioritize reward deduplication, activity sample validation, spawn claim concurrency, inventory constraints, authorization, and server-authoritative battle rules. Test movement classification on real devices and document device-specific limitations.

## Commit & Pull Request Guidelines

The available Git history contains one imperative, sentence-case commit (`Add project context and development TODO for Fitness RPG`); follow that concise imperative style. Pull requests should summarize user-visible behavior, link relevant TODO items or issues, list validation performed, and include screenshots or a short recording for UI changes. Call out schema/API changes and any asset license or attribution updates.

## Security, Privacy & Configuration

Never commit credentials, signing keys, tokens, or production location data. Use local environment configuration and provide sanitized templates for required settings. Treat the server as authoritative for distance rewards, inventory changes, claims, and combat. Protect precise route/location data and verify asset redistribution terms before adding assets; record source, license, and required credit in an asset manifest.
