# T-319 — FOF TV 2.0: quiet rendering on Lite TV devices and Search

Status: IMPLEMENTED, TESTING PENDING — continuation approved by Med on 2 Jan 2027; staged only, no release. Depends on T-318 (draft #375, exact head 8a3f3bac); this separate branch keeps that baseline's automated checks uninterrupted.

## Goal
Make the onn 4K and Fire Stick feel fast rather than spending GPU time on effects. Release only after the performance, playback, stability and physical-device gates of T-318. Other clients retain their current experience.

## Evidence
- #49: 1.3.443 onn 4K Home report 72% slow frames, 25 slow idle frames, 39% GPU component, cold/warmup artwork still loading. Another Lite onn report on 1.3.440 was 83%. Fire TV 1.3.443 reports 39%/58% slow on 2 Jan; some time was on detail pages. This does not prove one root cause. Existing triage specifically recommends avoiding wide previews and larger focus scale on Lite.
- #95: 1.3.439 onn Search 40–47% slow frames, zero idle frames. Code inspection: Search tracks and reads focusItem for a panel permanently disabled by `if (false ...)`, causing composition invalidations for a panel that does not draw.
- Existing Coil cache is bounded, global image crossfade is already disabled. Hero still crossfades large artwork/text on Lite; SkeletonHome creates an infinite animation even on Lite/motion off. These are concrete redundant rendering paths, independent of network or source reliability.

## Changes
- `HomeParts.kt`, `Premium.kt`: keep poster layout, clear bright rim, compact 5% selected-card lift, full details on OK; avoid opening wide scene previews on Lite only, so moving to the next title cannot trigger another large backdrop decode/overlay. Regular mode retains full effects, and the existing Lite switch can restore them.
- `HomeScreen.kt`: use direct artwork/text rendering (no dual-content crossfade) on Lite and motion off; avoid duplicate extended-metadata lookup for trailers when autoplay disabled. Static loading placeholders on Lite/motion off. Hero imagery, actions and layout retained.
- `SearchScreen.kt`: drop unused focused-item snapshot state and disabled panel branch; stop reporting focus to it. Preserve keyboard, ordering, result sources, counts, filters, focus restoration and click handlers. Search visible layout and behavior unchanged.
- `desktop/test/cinema-home-sports.test.js`: narrow source-regression checks to catch reintroduced hidden Search focus invalidation and expensive Lite effects. The existing Android CI and performance workflows are still required; these are source checks, not device measurements.

## Acceptance
Exact-head quality/Android unit and compile, performance, playback and soak gates. Compare T-318, T-319 and main with same scenarios; no regression, ideally materially fewer slow frames. On both physical devices verify remote presses in Home, Movies/Series, Search keyboard and results, Live TV, Sports, details and playback. Hold a focused poster for >1 s in Lite (stays compact, OK opens detail); Lite off opens regular preview as before. Hero rotations show correct artwork/text/Play target; repeat with motion off. Switch Lite setting both directions; no change to source/history/account data. Cold loading placeholder should not animate in Lite. Search filters, results, scroll restoration and exact title ranking must still work. No publishing/promoting/main merge until physical confirmation and explicit release approval.

## Risks
On Lite an artwork-only hero can change abruptly, and the wide hover preview is intentionally sacrificed for speed, with details still a press away. A subtitle/playback issue must be diagnosed separately; do not alter protected player or source matching here. Test actual input and timing—source changes alone do not establish Nuvio/Stremio parity.

## Tests/status
Local candidate-source checks: existing cinema Home/Sports/Provider suite plus new TV Lite/Search guards PASS, renderer JavaScript syntax PASS, compose-state guard on changed-source subset with existing baseline PASS. T-318 exact head Android unit tests/debug compile, shared renderer regression and browser, Mac package, and unsigned iOS compile completed successfully; iOS simulator, performance, playback and soak remaining. T-319 Android full CI and physical-device verification pending; do not infer an actual FPS improvement merely from source checks. No release. 
