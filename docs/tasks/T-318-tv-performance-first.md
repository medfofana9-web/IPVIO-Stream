# T-318 — FOF TV 2.0: performance first on onn 4K and Fire TV

Status: IN PROGRESS — staged upgrade approved by Med, 2 Jan 2027; no live release.
Med's TV footage and reports: web, Mac and phone are smooth, TV is not equally smooth. Target responsiveness is comparable to Nuvio/Stremio on Med's onn 4K and Fire Stick. The four FOF TV concept screens are design direction, not a replacement of the working app.

## Goal and scope
Keep the premium TV appearance while making D-pad navigation, scrolling, screen entry and playback responsive on actual budget TV hardware. Do not add expensive visual layers to get the concept look. Keep other clients, accounts, history, storage, authorized sources, player behavior and settings intact. No deployment, promotion or main merge until Med approves after checks.

Stage A (this branch): native Android TV home/movie/series rows and Sports Arena focus rendering.
- Stop horizontal glide when the containing row loses focus. Re-read target and position after the frame wait, not before it, so fast taps cannot scroll towards an obsolete target.
- On Lite, shorten glide convergence without jumping between cards, snap the small focus lift as other TV controls already do, and use a crisp rim instead of stacked focus shadow and sheen. Preserve the full premium effect when Lite is off; cache its stationary gradient.
- Keep a rested poster preview; cancel its open target as soon as focus leaves. Retain stable card identity, safe margins and selection behavior.
- Scope Sports Arena rail selection to its feature item, rather than invalidating the surrounding game-list construction. Cache the feature/grid brushes by team colors. Merge scale and rounded clip into one layer on premium sports grid cards. No change to scores, match data, selection, source matching, player or actions.

Stage B (follow-up): baseline cold/warm launch, Home/Movies/Series/Live TV/Sports/My List, title detail, search and remote navigation. Fix verified remaining hotspots, including background work on tab changes, image decoding, unnecessary idle rendering, sports startup matching and video start/buffer/seek. Protected player changes require separate reviewed plan; don't rewrite or change source handling here.

Stage C (follow-up): implement the approved visual direction in lightweight pieces only when performance is non-regressing. Use artwork sized for TV, no live blur or background animation on Lite, clear large text and strong focus, predictable back behavior. Keep platform-specific optimizations rather than harming working Mac/web/phone.

## Affected files
HomeParts.kt, Premium.kt, SportHub.kt, TvGlideMath.kt, TvGlideMathTest.kt; CHANGELOG.md; docs/tasks/WORK_STATE.md.

## Release acceptance / measurement
- Exact candidate head passes PR quality, Android compilation/unit tests, performance and playback workflow checks. Compare same test scenario against main baseline (median gfx_home and slow UI frames must not regress; also inspect Sports/Series/Live TV). A successful emulator run is not physical-device certification.
- Physical onn 4K and Fire Stick, TV at 60 Hz if supported, same device/configuration, warm and cold, Lite auto/on/off and motion off/reduced/normal. Measure frame time, delayed/dropped directional focus, complete screen transition, and idle draw. Target 60 fps (16.7 ms per frame) where possible; p95 <= 33.3 ms is an aspirational tuning target, not a claimed result. Repeat at least three times per scenario. Record baseline and candidate with firmware/model/build version.
- D-pad: ten fast and held Left/Right presses, Up/Down across shelves while glide is active, stable first/last cards, return from title/playback, no focus jump, missed key, stale row movement or clipped content. Rest on a poster to open preview then move rapidly away. Compare feel with user's existing reference apps on the same hardware, no integration of their sources.
- Home, Movies, Series, Live TV, Sports filter and side-game selection, first play after cold start and repeated starts, multiview, seek, subtitles/audio, Back/restore focus and saved progress on authorized fixtures. No measurable regression vs current same-device baseline. Confirm website/Mac/phone unchanged.
- No runtime performance claim or release until physical-device test confirmed; no live publication from this branch. Before any future integration, include the pending sports-source cleanup and reconcile concurrent development rather than restoring removed sources.

## Risk and rollback
A faster Lite glide could feel abrupt; clearing an abandoned row may affect focus restore. Test re-entry and key-repeat at edges. A stronger Lite rim replaces the shadow/sheen, to preserve selection contrast without extra fill. Feature selection must still drive the correct Sports watch/rail button immediately. Restore old behavior by reverting this standalone branch if any gate fails. No new dependency, permission, configuration or storage migration.

## Tests/status
- Added deterministic glide-math regression tests (signed directions, bounded step, near-target settling, Lite vs regular convergence, slow-frame cap).
- Local: exact shared renderer passes `node --check` and existing `desktop/test/cinema-home-sports.test.js` using the candidate SportHub. Compose-state guard passes on changed-source subset with real baseline and warm-up file (full repository check still required). A numerical approximation of the glide math for a 300 px displacement settles in 16 vs 28 steps at 16 ms/frame, 8 vs 14 at 33 ms/frame and 6 vs 10 at 50 ms/frame. This is a simulated controller result, not device FPS.
- Android build/unit tests, full PR quality, performance and playback CI, and real-device tests pending. No Android SDK/Gradle available in this workspace. No live publication.
