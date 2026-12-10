# Device acceptance checklist

Run this on the Android development device after configuring the HTTPS API and map provider. No Android build, launch, or device test has been performed in the agent workspace. Record device model, Android version, permission state, network conditions, and observed results for each run.

## Two-account core loop

1. Register two accounts and choose different starters. Confirm both start at level 0 and cannot choose a second starter.
2. Record a real walk, cross a reward threshold, pause, resume, and finish. Compare local GPS distance with server-verified distance and read exclusion reasons.
3. Inspect history after restarting the client. Verify inventory, XP, and pending uploads survive interruptions without duplicate rewards.
4. Feed the companion, upgrade an eligible card, and equip armour and moves. Check insufficient-card and duplicate-submit behavior.
5. Send and accept a friend request. Challenge the other account, open the invitation, and complete a battle. Test wrong-turn taps, reconnect, timeout, and surrender.

## Tracking and privacy

- Test screen off, temporary network loss, response loss after an upload, process recreation, and finishing while offline.
- Test precise, approximate, denied, and revoked location permission; notification and activity-recognition permission denial; unavailable sensors.
- Compare walking, running, slow cycling, stationary GPS drift, and vehicle travel. Log false positives and reward-exclusion reasons. Sensor classification is probabilistic and requires tuning.
- Confirm route coordinates are visible only to their owner. Public social summaries must not contain routes or live location.
- Confirm location capture stops after finishing and that the foreground notification accurately reflects recording state.

## Visual and interaction review

- Verify small screens, large font sizes, TalkBack, contrast, tap targets, keyboard navigation, and dark system settings.
- Confirm map provider and artwork attribution are accessible in the app.
- Check loading, empty, offline, expired-session, and server-error states. Do not mistake empty data for a successful action.
- Collect only while stationary. Verify any movement warning and collection guard with actual device fixes.

## Release gate

Do not mark these checks complete from source review or backend tests. Deployment, release signing, installing an APK, and demo rehearsal remain separate actions requiring the intended target environment.
