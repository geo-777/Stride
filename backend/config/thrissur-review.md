# Thrissur Round test-area review

Requested test area: Swaraj Round / Thrissur Round, confirmed by the user as accessible for testing. The user subsequently authorized random map/street markers with remote collection from footpaths within 200 metres. Marker coordinates are not pedestrian destinations, and no exact point is claimed to be field-vetted.

## Evidence reviewed

- [District Tourism Promotion Council, Vadakkumnathan Temple](https://www.dtpcthrissur.com/destination/vadakkumnathan-temple) identifies Thekkinkadu Maidan and Nehru Park as central-city visitor attractions.
- [Kerala State Disaster Management Authority, Thrissur Pooram 2023 plan](https://sdma.kerala.gov.in/wp-content/uploads/2023/04/THRISSUR-POORAM-2023.pdf) distinguishes the temple interior, surrounding grounds and event zones. Public access varies during events.
- [OpenStreetMap](https://www.openstreetmap.org/#map=18/10.5249/76.2144) provides a map for operator review. This map center is a landmark reference, **not an approved spawn coordinate**.

Review date: 2026-12-11. These sources establish area context, not exact point accessibility or current field conditions. The attempted Overpass footway query was denied by its service; no inferred footway coordinates were accepted.

## Activation

`spawns.thrissur.json` contains three example map markers offset around the public landmark reference (10.5249, 76.2144). These are deliberately `vetted:false`: the offsets are game placements, not surveyed safe points. The user authorized this policy on 2026-12-11; the sources establish the area context only. Personal milestones also create random markers within half the claim radius of the current GPS fix, with no site-review prerequisite.

When starting from `backend/`, set `SPAWN_SEED_FILE=config/spawns.thrissur.json` and `CLAIM_RADIUS_M=200`. Each public marker has capacity 100 and expires on 2027-12-31; use new IDs for a new event instead of silently resetting claimed stock. The seed file uses no personal GPS data.

Claims require an active workout and a recent stationary GPS fix within the configured radius (25–500 m; default 200). Stay on a footpath or other accessible location; collecting does not require standing on the marker. No navigation route is generated. Current event closures and physical-device field acceptance remain unverified.
