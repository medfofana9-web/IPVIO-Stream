# T-315 Premium look (Apple-style) without losing speed

Status: IN PROGRESS – plan approved by Med on 24 Dec 2026 ("Yes, start with Home"); phase A+B on branch claude/premium-home
Preview: Design canvas "FOF TV premium redesign preview" (Home, Sports, Player, Title page), approved in direction by Med
on 24 Dec 2026 ("let's do all this, but keep the speed we have now or better").

## Goal

Make the TV app look like the preview: full-screen artwork behind the top bar, a white pill for the selected tab, large
tight titles, white pill buttons, a selected card that grows about 10 % with a deep shadow and a light sheen, one glass
control plate in the player, the Sports page as one large live game over the artwork. Home on the Fire TV 4K and the onn
4K must stay as fast as 1.3.429 or get faster.

## What already exists (re-used, not rebuilt)

- Top navigation: `SidebarPrefs.TOP`, `HeaderBar` (`Header.kt`).
- Glass without live blur: `FofGlass` / `Modifier.glass` (`Glass.kt`). Live blur (`RenderEffect`) needs Android 12 and costs
  GPU time; the Fire TV runs Android 9–11, so "frosted" stays this cheap three-layer glass everywhere.
- Hero (Option B, left-aligned), `Billboard.kt`, `HomeParts.kt` (`RowPosterCard`, `CardRow`), clean look (`FofPrefs.cleanLook`),
  Lite (`LmLook`), cinema player controls (T-314), `DetailScreen.kt`, `SportHub.kt`.

## Speed rules (part of the acceptance criteria)

1. No live blur, no `RenderEffect`, no new `Modifier.shadow` elevation shadows (expensive per frame on these GPUs). The
   focus shadow is one pre-made soft shadow image drawn under the focused card only.
2. Only the focused card gets scale, shadow and sheen; all other cards are one image plus text, no extra layers.
   Scale and sheen run in `graphicsLayer` (no recomposition per frame, see `tools/check_compose_state.py`).
3. No endless animation on Lite and with animations off: the slow drift of the hero picture and the moving sheen exist only
   on TVs with Lite off; on Lite the sheen is a still gradient and the hero does not move.
4. Hero picture loaded at screen size (1920 on 4K output with UI 1920×1080, 1280 on Lite), never larger; one hero picture in
   memory at a time.
5. Fewer layers than today where possible: a full-screen hero replaces the hero plus the separate background fill
   (`AppGlowLayer` stays off under a hero).
6. Gate per phase: `perf-test.yml` on the branch must not be worse than the usual range of the last runs (`gfx_home`
   "50th percentile" and "Number Slow UI thread", `perf_compare.py`), plus `playback-test.yml` and `pr-quality.yml`.
   After release, the early-channel reports (`perf: tab0`, `idle-draw`) are compared with 1.3.428/1.3.429 before
   `promote.yml` moves it to every TV.

## Phases (one release each)

| Phase | Screen | Main files | Notes |
|---|---|---|---|
| A | Shared pieces: focus effect, white pill buttons, type scale, top pill navigation as default for the new look | `Glass.kt`, `Components.kt`, `Header.kt`, `Ui.kt`, `Look.kt` | New look behind a setting (Settings → Look → "Premium"), default off |
| B | Home: full-screen hero, one row visible below it | `HomeScreen.kt`, `HomeParts.kt`, `Billboard.kt`, `HomeLayout.kt` | Perf gate on `gfx_home` |
| C | Title page | `DetailScreen.kt` | |
| D | Sports | `SportHub.kt`, `SportHome.kt` | Only layout and look; matching and starting unchanged |
| E | Player control plate | `PlayerScreen.kt` (controls only) | Protected area: playback logic not touched; playback scenarios must pass |
| F | Website, Mac and iPhone apps to match | `desktop/renderer`, iPhone app | Required by "apps stay in step" |
| G | Premium becomes the default | `Look.kt` | Only after the early-channel reports confirm the speed |

## Not changed

SharedPreferences keys, stored files, backup format, playlist sources, EPG, player logic, phone-remote routes, the German
translation keys (new visible words get translation entries, the old ones stay).

## Risks

- A visible change for every viewer (phase G): the setting lets anyone go back to the current look.
- Lower frame rate from the bigger hero on 4K output: covered by rule 4 and the perf gate.
- `HomeScreen.kt` and `HomeParts.kt` are large; changes stay inside the new-look branches.

## Test steps for Med (each phase)

Fire TV 4K and onn 4K, Lite on and off: Settings → Look → Premium; Home: move through the tabs and the first three rows,
then wait 30 s without a key (no drawing while idle: Settings → Diagnostics → Speed); open a title, start and stop a movie;
Sports: open a live game; switch the look back to Classic.

## Progress

### Phase A + B (branch claude/premium-home)
- `Premium.kt`: `Premium.on`, `cardScale()` (1.1, 1.08 on Lite, none with animations off), `premiumShadow` (four flat
  rounded rectangles under the focused card), `premiumSheen` (still diagonal gradient), thin edge.
- `FofPrefs.premium` (key `premium_look` in `fof_flags`, default off; default on in `-test` builds so `perf-test.yml`
  measures the new look against the earlier runs of the current one). Switch in `SettingsHub.kt` (Design page) and
  `SettingsWeb.kt`.
- Home: `RowPosterCard` and `ResumeCard` focus (zIndex above neighbours), taller hero (660) with a larger title,
  full-pill `WebPill`, top tabs in one pill (`Sidebar.kt` `PillTab`).
- Not done in this step (each changes the layout more and gets its own step): picture running under the top bar, moving
  sheen, drifting hero picture. The last two would draw every frame while idle (`idle-draw` reports), so they stay out.
- Checks: `tools/check_compose_state.py` passed locally. Compile, unit tests, playback and speed tests run in CI.

### Phase C + D (title page, Sports)
- `DetailScreen.kt` `EpisodeCard`, `SportShowcase.kt` `GameTileCard`, `SportHub.kt` `CinemaSportsGridCard`: premium focus
  (scale, `premiumShadow`, `premiumSheen`, edge, zIndex). Title page buttons already use `WebPill` (full pills from step 1).
  Only the look changes; matching, starting and D-pad moves are untouched.

### Phase F (website, Mac, iPhone)
- `desktop/renderer/look.css` `body.premium` rules, switch in the profile menu (`app.js` `profileMenu`, stored as
  `premiumLook` in the renderer's local store). Desktop regression scripts (`node --test desktop/test/*.test.js`) passed.

### Phase E (player plate)
- `PlayerScreen.kt`: the VOD controls column gets a rounded plate when `Premium.on && !cur.live` (modifier only). No playback
  behaviour changed, so no new scenario; `playback-test.yml` runs on the branch before main (test builds have the look on).

### Poster preview on rest (option B, Med 24 Dec 2026)
- `HomeParts.kt` `RowPosterCard`: with `Premium.on` (clean look, not `plain`) the existing wide preview (`PreviewInfo`) opens
  after 1 s, always to the right (the selected card sits in the first slot), no per-card `onGloballyPositioned`, snap on Lite.
- Renderer: `focusPreviewOpen` / `focusPreviewWire` in `app.js`, `.fpv` in `look.css`, data from the card (`data-pvd`, `data-pvg`).

### Phase G (default on), 25 Dec 2026
- Med: "premium look on regardless ... it should be the norm". `FofPrefs.premium` defaults to true (`premium_look`), the
  renderer's `premiumLook` too. An explicit "off" stays off. CI perf runs had measured the look on since step 1
  (34-44 ms median vs 46 ms baseline).

### Step 4 (Med 25 Dec 2026 "do it all")
- Hero under the top bar on Home (`sidebarPad(underBar)`, floating `Sidebar` gradient, header row moved below the bar),
  hero logos (`HeroTitle` in the web branch), Detail artwork tint (`ArtColor`, DstIn mask on the hero layer), player
  `NextCard`. Already in place before: Inter font (General `font_premium`), Watch Next row on Google TV (`HomeRow.kt`;
  Fire TV offers no such row to apps), drawn line icons (`AppIcons.kt`, `PlayerIcons.kt`), round cast photos (`CastRow`).
- Website/Mac: hero under the bar and logos already; the artwork tint on the title page is not done there yet.
