# T-316 Sources ready before the start

Status: IMPLEMENTED 25 Dec 2026 – device check open

## Goal
Med, 25 Dec 2026: "Even if the game hasn't started yet it should already have the sources ready" (warmups, pregame).

## Rule
`Pregame.kt` (TV) and `pregameOpen` (`desktop/renderer/app.js`): a scheduled game plays like a live one from two hours before
its listed start until one hour after it, unless postponed, delayed or canceled. Only the owner's own channels are used;
the guest and web backup sources are unchanged (live games only).

## Files
`Pregame.kt`, `SportHub.kt`, `SportShowcase.kt`, `SportSplit.kt`, `SportHome.kt`, `SportSession.kt`, `SportHealth.kt`,
`PlayerScreen.kt` (failure memory only), `Billboard.kt` (featured game stays visible), `desktop/renderer/app.js`.

## Tests
`PregameTest.kt` (CI), `desktop/test/sports-feed.test.js` (pregame block).
Device: open Sports within two hours of a game; "Watch pregame" plays; Up shows the whole featured game; the game stays
listed after its start time until it turns live.

## Risks
Event channels that open only at the start show no picture before it; the player tries the next source, then says so.
