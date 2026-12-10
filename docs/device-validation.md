# Device acceptance checklist

Run this on the Android development device after configuring the HTTPS API and map provider. Record device model, Android version, permission state, network conditions, and observed results for each run.

The Motorola Edge 50 Fusion (Android 16) passed the USB debug smoke test for registration, starter selection, Trail opening, real GPS sample capture and sync, and finished activity history. Nine on-device instrumentation tests passed. The API flow used synthetic samples to check a claim from about 150 m away, feeding, and a battle between two disposable accounts. The outdoor distance, screen-off, and two-device UI checks below still need field validation.

The collectible and motion update passed 13 USB instrumentation tests on the same phone. They cover native map pin taps, lock and claim states, hardware accelerometer samples, and a running preview beyond the public seed area using synthetic API samples. A short live GPS session also showed a private preview and its 500 m running requirement.

## Two-account core loop

1. Register two accounts and choose different starters. Confirm both start at level 0 and cannot choose a second starter.
2. Record a real walk, cross a reward threshold, pause, resume, and finish. Compare local GPS distance with server-verified distance and read exclusion reasons.
3. Inspect history after restarting the client. Verify inventory, XP, and pending uploads survive interruptions without duplicate rewards.
4. Feed the companion, upgrade an eligible card, and equip armour and moves. Check insufficient-card and duplicate-submit behavior.
5. Send and accept a friend request. Challenge the other account, open the invitation, and complete a battle. Test wrong-turn taps, reconnect, timeout, and surrender.
6. Search for an account you already invited: confirm the button reads SENT, the "Waiting for …" line is shown, and refreshing keeps it. Confirm the receiver sees the request with a level.
7. Tap SIGN OUT OF THIS ACCOUNT on Home, sign back in as the other account, and confirm no first-account trail, inventory, or battle appears. Confirm the first account's unfinished trail returns after signing back in.

## Session recovery

- Let a session expire (or point the client at a server with a cleared state) and confirm a 401 returns to the sign-in screen with a readable message instead of leaving stale screens failing.
- Revoke location permission while a trail records, then reopen the app: confirm it does not crash and the activity is paused with a permission message. Grant permission and resume.
- Walk near a locked or too-distant find and tap its map marker: confirm it explains the requirement instead of opening the claim dialog.

## Tracking and privacy

- Test screen off, temporary network loss, response loss after an upload, process recreation, and finishing while offline.
- Open Trail from Home on a fresh launch and confirm the map renders. Check that the first fresh GPS fix zooms in, panning suspends following, Follow location recenters, landscape uses half-width, and history fits the selected route.
- Record through a tunnel or indoors so a fix accumulates implausible steps/speed, then confirm uploads keep advancing and the activity can finish (bad telemetry is dropped, not rejected).
- Test precise, approximate, denied, and revoked location permission; notification and activity-recognition permission denial; unavailable sensors.
- Compare walking, running, slow cycling, stationary GPS drift, and vehicle travel. Log false positives and reward-exclusion reasons. Sensor classification is probabilistic and requires tuning.
- Confirm route coordinates are visible only to their owner. Public social summaries must not contain routes or live location.
- Confirm location capture stops after finishing and that the foreground notification accurately reflects recording state.

## Visual and interaction review

- Verify small screens, large font sizes, TalkBack, contrast, tap targets, keyboard navigation, and dark system settings.
- Confirm map provider and artwork attribution are accessible in the app.
- Check loading, empty, offline, expired-session, and server-error states. Do not mistake empty data for a successful action.
- Stop on a footpath and collect within the configured claim radius (default 200 m). Verify the movement warning and collection guard with actual device fixes.
- Begin a fresh activity outside the public seed area. After the first fix syncs, tap the locked milestone preview and check the remaining verified distance. Cross the milestone, stop and wait for a fresh fix, then claim once. Verify that the preview unlocks, the claimed marker disappears, and a new locked preview appears.
- Check the blue position dot against the rarity markers and their text labels. Tap a level-locked marker and check its level requirement.

## Release gate

Do not mark these checks complete from source review or backend tests. Deployment, release signing, installing an APK, and demo rehearsal remain separate actions requiring the intended target environment.
