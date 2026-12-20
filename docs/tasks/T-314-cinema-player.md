# T-314 — Cinema playback controls

## Goal
Use the approved original FOF TV cinema concept for the player on TV, web, Mac and iPhone. Keep the film prominent, one clear remote-focus surface, a thin monochrome timeline, direct access to sources/subtitles and a concise More menu. Preserve existing playback and account behavior.

## Files and responsibilities
- `app/src/main/java/com/ipvio/stream/PlayerScreen.kt`, `PlayerControls.kt`, `PlayerIcons.kt`: VOD/catch-up title and timeline, focusable control row, More menu (episodes, Watch together, settings, archive), panel return routing. Live channel controls remain available.
- `desktop/renderer/app.js`, `guest.css`: shared direct video layout, existing playback handlers reparented. Subtitles and sources stay immediate; other existing actions move into More. Episode chooser uses the current series metadata. Live mode restores its existing layout.
- `desktop/renderer/web-sources.js`: aligned capable embedded player, keeping provider controls available.
- `mobile/ios/App/App/AppDelegate.swift`: native VLC overlay, title/episode metadata, white timeline, split times, bottom transport, proper caption clearance, focus on movie. OS-native AirPlay playback retains Apple's controls.
- `desktop/test/cinema-player.test.js`: layout transitions, control identity, time display, play/pause, repeat transitions.

## Acceptance
- TV: Play/Pause, Next episode, Audio & Subtitles, Sources, More with one white focus; timeline D-pad seeks, Up returns from controls, Back closes the current menu before leaving; no lost playback features.
- Mac/web/iPhone shared: direct playback has the same hierarchy; More exposes episode selection and existing settings/transport actions; moving between VOD and live restores the correct control layout.
- Supported embedders: preserve commands, source menu and original provider fallback. External providers without the supported API retain their own controls.
- Native iPhone VLC: match monochrome cinema hierarchy without adding unsupported source/episode controls. Direct Watch Together remains TV-only; existing desktop presence/invitations are unchanged.
- No changes to stream providers, authentication, data formats, playback recovery, resume or release gates.

## Validation
- Local: JavaScript syntax checks for both modified renderer scripts; all eleven desktop regression scripts (including the new cinema test) run.
- Pending: Android unit/compile, iOS unsigned compile, and the existing release checks in GitHub Actions; physical onn 4K/Fire TV, Mac, and phone visual/D-pad test. Test sources, captions, a next episode, More, settings return, and playback auto-hide in both paused and playing states.
- Rollout: use existing PR and early-channel gates. Never bypass failing checks or promote without device verification.

Status: implementation prepared on branch; pending CI and hardware review.
