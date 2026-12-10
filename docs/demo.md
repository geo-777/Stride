# Stride demonstration

## Three-minute story

**Problem:** Fitness logs show what people did, but can offer little encouragement for a short, ordinary outing. Stride adds a companion and small rewards to walking, running, and cycling.

**Experience:** Choose a companion, record an activity, collect a distance reward, feed or equip the companion, and challenge a friend. Progress comes from server-verified movement; the game should welcome a gentle pace and rest days.

**Architecture:** Android records location and available motion signals, queues uploads locally, and shows the game. The Go backend validates ordered samples and owns progression, inventory, claims, and combat. PostgreSQL persists game state. Current persistence uses a serialized aggregate and will need normalization for scale.

**Limitations:** Movement classification is a heuristic, not proof of exercise. Physical-device checks remain necessary. Map coverage does not establish pedestrian safety; public spawn locations must be independently vetted. Do not claim that Stride is clinically validated or unique in every mechanic.

## Demonstration sequence

1. Use two dedicated demo accounts; show login and the three starter choices.
2. Show a previously recorded real activity, its verified distance, any excluded segments, and its earned reward. For a live walk, have a teammate demonstrate outdoors safely; do not require movement while watching the screen.
3. Open the inventory, consume food, and equip or upgrade an eligible card. Show the persisted result after refresh.
4. Open a friend challenge on the second device, take turns, and show the final result. Demonstrate reconnect or surrender if time permits.
5. End with the private activity history and the planned next steps: field validation, tuning, and deployment hardening.

## Rehearsal gate

- Complete `docs/device-validation.md` before presenting device behavior as verified.
- Confirm both devices can reach the HTTPS API and map tiles; retain attribution onscreen.
- Use demo-only accounts and avoid displaying home/work route endpoints.
- Keep a recording of a successful real run only if everyone shown has consented.
- If replay data is introduced later, label it **SIMULATED GPS** throughout and keep it disabled in production. No simulated recording is supplied by this repository.

This document is a script, not evidence that the demo has been rehearsed or deployed.
