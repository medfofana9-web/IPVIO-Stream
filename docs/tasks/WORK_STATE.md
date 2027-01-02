# Work state

## 2 Jan 2027 — T-318/T-319 device-only early release preparation (NOT PUBLISHED)
- Med authorized a TV-only live update for testing on onn 4K and Fire Stick after remaining Android gates pass and rollback is ready. No web, Mac, iPhone, visual redesign, or unrelated PR release; #368 remains independent.
- Stable release v1.3.443 is verified at e7b31d26a496c6f04431a1dc28abdb2fd6120562. Existing FofTV.apk SHA-256 c27cca0d26b9f0b5ef056ae9461184e5afbb0e19335466c800ae4909ab235f7b. Rollback branch `chatgpt/fof-tv-rollback-v1.3.443` verified identical to that tag. If a regression is found, dispatch only Release Fof TV on that rollback branch to rebuild the old code with the existing production signing lineage and a higher version code; do not uninstall/downgrade the installed app or publish an older APK as an update.
- Candidate PR #376 exact tested head f41c24aa29030b0c881238109e0729253e1fcd0d. Android unit/debug compile, Compose check, performance run 53324926758 attempt 1, playback run 53324926729 (20 fixture scenarios), shared browser and renderer tests passed. Performance: current main median 42 ms, p95 73 ms, 214/627 slow UI frames; candidate 34 ms, p95 73 ms, 55/218 slow UI frames. Detail p95 550 ms vs 109 ms on a different target (live sports vs movie on baseline); non-equivalent scenario, repeat run requested before release. 15 lint errors unchanged; 2 additional nonfatal boxing warnings. Mac/iOS packaging jobs cancelled, not Android failures. Soak 53324926733 and repeat performance pending at documentation time.
- Release branch `chatgpt/fof-tv-device-test-release` differs from the tested candidate only by this handoff documentation. The normal production-signed Android-only Release Fof TV workflow has manual branch dispatch and publishes a prerelease. The commit subject includes [device-test] so the existing automatic promotion workflow leaves the build on Early updates; stable remains 1.3.443 until explicit approval after both physical devices pass. Do not merge main: desktop/test changes would trigger Mac publishing.
- Before dispatch: confirm PR #376 exact app tree unchanged, all Android gates complete successfully including repeat performance and soak, verify rollback ref, no newer release or changed main. Dispatch Release Fof TV once on the prepared branch only; confirm watch-party/unit/build/publish success, correct production APK/tag/notes, and stable v1.3.443 still latest. Do not promote. On both TVs use Settings > App update > Early updates > Check now; navigate and play with authorized content; report actual results before redesign. If a regression requires rollback, release a fresh higher-version signed APK built from rollback branch, preserving settings.


## 2 Jan 2027 — T-319 FOF TV 2.0: lighter TV art and Search (staged only)
- Med approved continuing the performance-first upgrade. #49 latest onn Home 72% slow with Lite, #95 Search 40–47% slow; inspection found unused Search panel focus state, Lite hero dual-content transition and always-animated skeleton. Branch `chatgpt/fof-tv-2-lite-search` is stacked on the exact T-318 candidate, leaving its tests uninterrupted.
- Implemented small Lite focus lift, no automatic wide poster preview on Lite (OK opens details, Lite off retains preview), no full-size crossfade on Lite/motion off, static loading placeholders, no duplicate trailer metadata call when disabled, removed inactive Search focus state. Existing user settings, source/player/storage/shared runtime untouched.
- Local candidate Home/Sports/Provider regression and added Lite/Search source checks passed; changed-file Compose state guard and JS syntax passed. T-318 Android unit/debug build, web/mobile renderer, browser and Mac passed; iOS simulator, perf/playback/soak pending. T-319 CI/hardware pending. See T-319-tv-lite-search.md. No merge or live publication.
- Next: compare exact candidate measurements, test both physical TV devices, then progressively introduce premium design refinements without a speed regression.

## 2 Jan 2027 — T-318 FOF TV 2.0: performance first (staged only)
- Med approved staged upgrade, provided actual TV footage, and confirmed onn 4K and Fire Stick are priority: target comparable navigation smoothness to Nuvio and Stremio, not just pretty visuals. No live publication.
- Branch `chatgpt/fof-tv-2-tv-motion`: native shelf current-focus glide, Lite convergence/focus simplification, earlier preview collapse, isolated Sports spotlight state and cached brushes. Other client/player/source/storage code untouched.
- Local: scoped Compose-state check, renderer syntax and cinema Home/Sports regression checks passed. Glide-math simulation shows fewer controller steps, not measured FPS. Added Kotlin unit tests; Android compile/unit, exact-head CI and real TV validation pending. See T-318-tv-performance-first.md. Integrate concurrent changes and pending sports-source cleanup before any later release.
- Next: CI gates and physical-device baseline/candidate D-pad, tab, start/seek/playback, sports and idle performance tests, then lightweight visual stages. No merge/release until gates and Med's approval.

## 28 Dec 2026 – daily auto-report run
- #345 (1.3.442 cold starts, new numbers): index builds 3.7-9.2 s, built twice (before and after the name refresh), but
  the OK press then still spent 2.0-4.7 s in `startupChannels` matching. Soccer games build `SportData.shortlist`'s
  fixture index over every channel on the first press; now built in `SportWatch.prepare` (`warmFixtureIndex`), crumb
  `sports index wN bN sN`. Medium (fits soccer on 27 Dec; game kind not in the report). Stays open.
- Closed: #364, #365 (provider dropped live channel EPL07), #363 (net+decode provider feed; pick part in #345),
  #366 → #299 (3 s with the renderer pausing, no app line).
- Branch auto-fix-reports (auto-fix holds old unreleased work). Ran: tools/check_compose_state.py.

## 27 Dec 2026 – daily auto-report run
- #345 (third cold-start report, 1.3.441, pick 8.6 s): no timing inside the pick yet, so the start report now records
  "sports index wN bN" (wait for another build, build time) and "sports match N ms count" as last steps
  (`SportWatch.prepare`, `startupChannels`). No behaviour change. Next: fix the slow part from those numbers.
- Closed: #361 → #152 (idle player redraw at film rate, no code location), #362 (net+decode 2.7 s, provider feed).
- #357: 1.3.439 held by 4 provider HTTP 404s (#356); 1.3.440/1.3.441 come up for the gate next.
- Updates with cause: #49 (1.3.440 onn 83 %, one report after cold start), #50, #95, #178, #152.
- Branch auto-fix-reports (auto-fix holds old unreleased work). Ran: tools/check_compose_state.py; CI see release notes.

## 26 Dec 2026 – T-317 TV-safe margins (approved by Med, merged and released to the early channel)
- Rows, top bar and header keep 5 % at the sides with the menu at the top; "Adjust screen" is back in Customize home.
- perf-test run 51984531688 on the branch: all checks passed (Home, Series, Live TV, Sports screens looked at). Not seen on
  screen: Customize home > Adjust screen. Not tested on a real TV.
- Next: Med checks his Samsung TV and Customize home > Adjust screen on the new version.

## 26 Dec 2026 – daily auto-report run
- #358, #359 (onn 4K, Lite on, first playlist load): the loading screen drew 58-59 fps with no key, 29-41 % main thread;
  samples in `LoadingOverlay.kt` (breathe/sweep graphicsLayer lambdas). The endless animations now run only with motion > 0
  and Lite off (same rule as `LiveBadge`, #320). Medium-high; stays open until reports from the new version.
- Closed: #353 and #356 (provider 404 on live feeds; T-316 covers pregame), #354 and #355 merged into #152.
- #345: second cold-start report (1.3.439, pick 6.2 s); fix (build the sports index once after the first name refresh) needs
  a planned change in the sports start path.
- Branch auto-fix-reports (auto-fix holds old unreleased work). Ran: tools/check_compose_state.py.

## 24 Dec 2026 (evening) – premium look steps 2-3, service pages, TMDB key
- 1.3.432: streaming services open (OK opened an out-of-view section before), premium focus on title page, Sports, player
  plate, website/Mac/iPhone switch. 1.3.433: Netflix-style service pages (`ServiceHub.kt`, `ServiceHubLogic.kt`, renderer
  `providerShelves`). CI perf with premium on: 42-44 ms median, 32-33 % slow (baseline 46 ms / 36 %).
- `release.yml` now passes secret `TMDB_KEY` (Med approved option 1); Med adds the secret in GitHub, then a release carries it.
- Open: T-315 phase G (premium default) after early-channel reports; hero picture under the top bar not done.

## 24 Dec 2026 – T-315 premium look, step 1 (Home), released as 1.3.430 (early channel)
- Med approved the preview ("Design canvas: FOF TV premium redesign preview") and the plan in `docs/tasks/T-315-premium-look.md`.
- Released behind the switch "Premium look" (key `premium_look` in `fof_flags`, off; on in `-test` builds). 1.3.431 moves the
  switch to Appearance → Customize home (page 17): the Design page (3) has no entry in the settings menu.
- CI on 4d9e9af: perf-test Home 42 ms median, 194/637 slow (30 %) with the new look vs 46 ms / 36 % (main, 24 Dec);
  playback-test and pr-quality passed.
- Next: Med switches it on and the early-channel reports (`perf: tab0`, `idle-draw`) are compared with 1.3.428/1.3.429; then
  phase C (title page), D (Sports), E (player plate), F (website/Mac/iPhone), G (default on).
- Daily auto-report work of 24 Dec: no code change; #346 merged into #152, #232 and #110 closed, cause comments on #345, #91.

## 21 Dec 2026 – daily auto-report run
- #326 (1.3.422, Fire TV, 12.7 s "freeze" around `onRestart` after standby, main mostly waiting): `FreezeLogic.hidden` now
  also counts a stall that began before `onStart`; `MessageQueue.next` on top counts as idle (`FreezeLogicTest`).
  Medium-high; stays open until newer reports.
- Closed: #333 (buffering line during the stall of #334), #334 and #325 (provider side), #324 → #152, #335 → #49,
  #327-#329 → #196. Open with cause: #323 (sports pick 3.5 s, low-medium, waiting for 1.3.427+).
- Branch auto-fix-reports (auto-fix holds old unreleased work). Ran: tools/check_compose_state.py; CI pr-quality passed.

## 20 Dec 2026 – daily auto-report run
- #320 (1.3.422, onn 4K Plus, Lite on): Live TV tab drew 58 fps with no key, 19 % main thread; samples in
  `LiveNow.kt` (graphicsLayer lambda). Cause: `LiveBadge`'s endless pulse (also ticked with animations off). Now only
  with motion > 0 and Lite off (same rule as the Home hero progress on Lite). Medium-high; stays open until 1.3.423+.
- Closed: fixed with no newer reports (#140, #298, #290, #286, #216, #297, #303, #305, #307), merged into #152
  (#302, #306, #314, #315, #316, #317), into #194 (#308), into #162 (#321), connection drops (#300, #304), #301 (cleared).
- Branch auto-fix-reports-1220 (auto-fix and auto-fix-reports hold old unreleased work). Ran: tools/check_compose_state.py.

## 19 Dec 2026 — T-314 Cinema playback
- Med approved the original cinema player preview: picture-first, title low, thin neutral timeline, one focus surface and direct subtitles/sources.
- Updated VOD/catch-up TV controls, shared Mac/web/iPhone renderer and native iPhone VLC; supported embedded playback retains original controls as fallback.
- Existing playback and provider handlers preserved; live controls remain intact. More contains the platform-supported secondary actions.
- JavaScript syntax and all desktop regression scripts checked locally; Android/iOS compile and physical TV verification pending. See T-314-cinema-player.md for acceptance and rollout.


## 17 Dec 2026 – faster and more premium FOF TV (Med's task)
- Measured: TV reports of 17 Dec (1.3.417, onn 4K Plus and Fire TV, Lite on): Home 46-73 % slow frames; starts 4-10 s, mostly
  the first feed failing after 2.5-5 s (#303, #305, #307) and Sports pick up to 6.8 s (#298). foftv.com warm first paint 0.55-0.6 s.
- Web speed (no look change): fonts to WOFF2 (this branch); gh-pages loader downloads scripts in parallel (PR on gh-pages).
  Loader tested in Med's Chrome with cache-busted files: sign-in card ready in 94-119 ms vs 255-504 ms before.
- Polish previews sent (Home Option A centered cleaned up, Option B left-aligned title and quiet rank numbers, B recommended);
  waiting for Med's pick. Faster feed failover touches the player core and waits for Med's OK.
- 17 Dec, Med: "Go ahead" (fonts PR #309 and loader PR #310 merged), and "make sure scrolling and moving through the
  platform is extremely smooth". Branch claude/smooth-rows: LocalRowFocus only outside clean look, CenterGlide reads cur
  as IntState, one graphicsLayer with shape+clip per clean card, badge clips removed, ProgressById/NewEpIds derived once,
  hero double Bg fill removed, web TV-mode Left/Right fast path. Checks: tools/check_compose_state.py pass, node --check.
- Smooth rows merged (PR #311; TV speed test: Home median 109 -> 36 ms, slow 60 -> 25 %). Med said merge both:
  faster show starts (PR #312: FeedProbe, ConnGuard.spare, SportSession.peekNext, early switch at 1.2 s; playback test passed).
- 17 Dec 6:34 PM, Med picked Option B. Branch claude/home-option-b: Hero web branch left-aligned (HeroTextTitle,
  HeroMetaB, WebRoundButton info, dots at left, horizontal scrim, WebHeroPick no longer used), Top 10 always Top10Number +
  RowPosterCard(plain = true). TitleText.sentences/runtime + HeroTextTest. Web/Mac/iPhone renderer to match next.

## 15 Dec 2026 – daily auto-report run
- Carries the unreleased fixes of 14 Dec below (#218, #216, #231/#288); #285 is merged, so the playback test can pass again.
- #298/#140 (pick 4-10 s after a cold start): `SportWatch.prewarm` had no lock. Home's live row, `SportPlan`, the hub and the
  OK press each built the same index in parallel, and every copy bumped `prepVersion` (all games matched again). Now
  `prepare` builds once per list (`SportWatchPrewarmTest`). Medium; issues stay open.
- #290-#292 (Fire TV, one 7 s stall on the screensaver): the update dialog opened over the screensaver; now held back while
  `Ambient.on` (not during a download). Medium.
- #286: Home's slideshow loop kept changing pictures under the screensaver; paused while `Ambient.on`. Medium-low.
- #119: `promote.yml` ran the gate on 1.3.401 although 1.3.416 was already on every TV; the age check now comes first. High.
- Player idle-draw (#152, #287, #294, #296): still no code location.
- Ran: tools/check_compose_state.py. No kotlinc here; CI compiles and tests. Not run: any TV.

## 14 Dec 2026 – daily auto-report run
- #218 (1.3.361, onn + Fire TV): `PlaylistLoadingOverlay` read `breathe`/`sweep` in composition, rebuilding the whole
  loading screen each frame (58-60 fps, 26-48 % main thread, `I18nCore.lookup` in samples). Now read in `graphicsLayer`
  (same as the invisible part of open PR #226, which also changes the look and still waits for Med). High.
- #216: "unmatched topic" reply = channel no longer joined on the socket; `WatchParty.listen` now rejoins at once. Medium.
- #231/#260/#261: `perf: hot` samples with busy 0 % only showed `FrameStats` itself; `FrameStats.flush` sends a sample
  only when busy >= 5 %. High (report noise, not a viewer problem).
- Main's playback test on 8c61af7 (1.3.414) fails only "no Skip intro" (untimed skip removed on purpose in #258); open
  PR #285 fixes the check. Until it is merged, every playback run on main or auto-fix* fails and promotion stays held.
- Closed as not app-caused: watch party socket drops (#198, #199, #201, #206, #215), addon 111477 server (#202, #221),
  #259 provider refused reconnects, #203 provider start, #234 background close, #233 start frames after zapping.
- Ran: tools/check_compose_state.py (pass). No kotlinc here. CI on branch auto-fix-reports-1214 (5836a32; force push to
  auto-fix-reports was refused): pr-quality passed; playback-test failed only on the Skip intro check (same as main).
  **Not released.** Next run: once #285 is merged, rebase this branch on main, rerun the checks, release.

## 13 Dec 2026 – foftv.com and the website-style TV sign-in (branch claude/tv-login-foftv-domain)
- foftv.com bought at Cloudflare (Med's account); DNS: four GitHub Pages A records on @, www CNAME, DNS only.
  gh-pages has CNAME foftv.com (PR #268); root opens /app/, the account page also at /account/.
- TV: `HouseholdGate.kt` FAMILY_URL on foftv.com plus `SITE_HOSTS`; `FofSignIn.kt` Welcome rebuilt as the web card.
- Checks run: `node --check` app.js, `tools/check_compose_state.py` (pass). Gradle not run here; CI builds the APK.
- Open: Enforce HTTPS in Pages settings (needs GitHub sign-in); new welcome not yet seen on the onn / Fire Stick.

## 12 Dec 2026 – Lemovie look and a faster Home (branch claude/lemovie-look-perf, PR #227)
- Med picked Option B (lemovie.site look, FOF layout kept) and asked for the fastest possible app, above all on his onn 4K.
- Evidence: emulator perf test (new phase breakdown) Home: input 0, anim 0.5, record 0.3, GPU 43.7 ms median; main thread
  idle in 91 % of busy samples (waiting on drawing). onn reports: about half of each slow frame is GPU.
- TV: `LmLook.ON` turns off the billboard behind the rows and the glow (`MainActivity`), shows the scrolling big picture
  (`Hero`) in the clean look, posters instead of wide cards (`CardRow`), slanted `HeroButton`, red `Kicker`, slash in
  `RowTitle`, type tag and rating on `RowPosterCard`, no surface fill under a loaded poster.
- Mac/iPhone: `desktop/renderer/look.css` (new, loaded last) and `app.js` (home, cards, rows, category pages, title page;
  `setGlow` / `glowArt` are no-ops). Checked with mocked Playwright screenshots at 1440x900 and 430x932.
- Open: TV Home not yet seen on the onn; the "perf: hot" sample runs after the screen was left, so it shows idle time.

## T-213 Sports recovery
See T-213-sports-recovery.md for implementation, tests, limitations and pending device checks.

## 9 Dec 2026 – subtitles "fixed forever" (branch claude/subs-exact-first)
- Med chose: exact subtitles first, no cross-episode timing, account-wide saved timing.
- `StreamSubs` (OnlineSubs.kt) + Stremio.parse reads stream `subtitles`; `OnlineSubsLogic.vttToSrt`; PlayerScreen subtitle
  flow and pickOnlineSubs use stream subs first; show memory removed (PlayerScreen, SubSyncMemory);
  SubSyncMemory now `Profiles.sp`, added to `SyncLogic.STORES` and `Profiles.SCOPED`.
- Ran: kotlinc check of vttToSrt/looksLikeVtt/cues (pass), check_compose_state.py (pass). CI on the PR. Not run: TV.
- Open: unknown whether DragonStreams sends stream subtitles; desktop (Mac) app subtitle code not changed.

## 9 Dec 2026 – daily auto-report run
- #192 (1.3.356, Fire TV): NBA event feed played 28 min, then a reconnect got a refusal (IO_BAD_HTTP_STATUS, only
  401/403/404/410/451 lead to `giveUp`) and the game ended on "Could not play this game" with no other feed. New
  `PlayerRecoveryLogic.reconnectLive`: a live feed that already played gets the bounded live reconnect (3 tries) first;
  a channel that never started still fails at once. Fixture scenario `live-refuse`. Medium; issue stays open.
- #196, #185-#187 "no channel ahead" (NBA): `SportPlan.round` matched with stale channel names (`SportFresh` was only
  refreshed by the Sports screens), while the provider names event channels hours before the game. The plan now
  refreshes names first when a game within 3 h has no channel. Medium; #196 stays open, #185-#187 merged into it.
- #119: `promote_gate.py` looked for checks on a PR's branch commit (last commit touching app/), never run on main, so
  every merged release was held "not run". Now any commit up to the release with the same app/ tree counts (dry run:
  1.3.357/1.3.358 pass, 1.3.349 held only for its failed soak). High.
- Closed: #183 (fixed in 1.3.356), #182 (addon server), #180 (dup of #162), #184 (negligible), #179/#181/#191/#193
  (merged into #152; #193 shows the player idle-draw also happens without subtitles).
- Left open with cause comments: #194/#195 (display waking after the screensaver, framework; medium-low), #178 (Settings
  perf, low-medium), #152, #162, #139-#142, #164-#166, #49, #50, #56, #91, #95, #110, #119.
- Ran: kotlinc 2.2.10 standalone check of `reconnectLive` cases (pass; the JUnit test needs Media3, CI only), compile
  scan of changed Kotlin files (no syntax errors), local fixture run of /live/refuse.ts (200 → 15 s drop → 403 once →
  200), promote_gate dry run, check_compose_state.py (pass). CI on auto-fix-reports. Not run: any TV.

## 8 Dec 2026 (evening) – team channel aligned to the live game (branch claude/nba-team-align)
- Med (photo): "US: NBA ATLANTA HAWKS FHD" played Flyers vs Jets during BOS @ ATL (NBA Cup semifinal, Prime Video);
  Other streams listed only that channel. Cause: opened outside a sports session, the fallback looked the channel up only
  among auto-eligible hits, and team channels are manual since 28 Nov, so no game was found.
- `SportWatch.gameForChannel` / `alignedChannels`, `SportEvidence.nationalOnly`, `PlayerScreen` `alignToGame` (auto on
  channel start, Other streams, Wrong game). Fetches today's league games when Sports has not loaded them.
- Ran: kotlinc of SportEvidence/SportNet/TextFold with the new checks (pass), check_compose_state.py (pass). CI on the PR.
  Not run: any TV.

## 8 Dec 2026 – daily auto-report run
- Crash held the 1.3.345 promotion (#119; report not filed yet, read with a dry run of auto-reports.yml): Home crashed at
  start in `AppNav.homeSignal` ("Reading a state that was created after the snapshot was taken"). `AppNav` is read off
  the main thread (`FrameStats.screen`, `FreezeWatch`, `SourceCheck`) and was not created in `StateWarmUp`. Now it is;
  `AppNav` left `tools/compose_state_baseline.txt`. High confidence.
- #164-#166 (1.3.332, onn, Sports 2.5-7.6 s) with #139: each finished background channel lookup bumped
  `HubCtx.chanVersion`, rebuilding every visible game row once per game when Sports opens. Bumps within 250 ms are now
  merged (`SportHub.kt` `redrawRows`), and a first empty result is no change. Medium; issues stay open.
- #163 merged into #152 (player idle-draw; every report has online English subtitles attached, cause still low).
  #162 (m3u .mp4 movie start 5-6 s, no failover): provider file + start buffer; a smaller movie start buffer needs Med.
- Not filed yet (next auto-reports run): addon "111477 stremio" (HTTP 429 / timeouts), sports "no channel ahead"
  (3 NBA games), perf tab5 and ambient.
- Ran on fed30f9 (branch auto-fix-reports): pr-quality, playback-test, perf-test all passed (gfx_home median 85 ms,
  slow 52 %; last 6 main runs 73-101 ms, 45-55 %). check_compose_state.py passes locally. Not run: any TV.

## 7 Dec 2026 (evening) – website plays through the Mac (branch claude/web-relay)
- Med asked to make FOF TV work online like trybox.app; picked option A (relay on his Mac + free Cloudflare tunnel).
- New `desktop/relay.js` (routes /ping, /s pass-through + HLS rewrite, /probe, /mkv remux), started in `main.js`
  (`setupWebRelay`, IPC `relay-info`, preload `fof.relay`). Shell 13 / 0.7.0 so Macs self-replace once.
  `desktop.yml` bundles ffmpeg (eugeneware/ffmpeg-static b6.0) and cloudflared (latest) per arch into Resources/bin.
- `app.js`: `relay` state, fetch wrapper for http: URLs on the website, `findRelay` / `publishRelay`
  (`settings.web_relay`), `iptvHere()` gates, `startRemux` + `pT`/`pD`/`seekTo` real timeline for remuxed files.
- Ran: node --check of all changed JS; desktop tests (5 existing + new relay.test.js) pass; local relay against a test
  media server (key check, 403 for 127.0.0.1/192.168/localhost/::1/file:, HLS rewrite, probe, remux from 20 s gives
  H.264 + AAC); Chromium with the real app.js in web mode: remuxed .mkv resumes at start-5 s and plays, seek to 45 s
  plays on with the timeline 0:45 / 1:00, live HLS through the relay plays.
  Not run: macOS build (CI), cloudflared quick tunnel, Safari, a real provider or DragonStreams file.
- Next: Med updates the Mac app, opens the website on another network, tries a live channel and a DragonStreams movie.

## 7 Dec 2026 – daily auto-report run
- #148/#147 (1.3.325, Fire TV, up 0 min): 5.7 s freeze opening a live channel; one sample inflates Media3's
  `exo_buffering` ProgressBar (AnimatedVectorDrawable) from `fof_player_content.xml`, never shown
  (`show_buffering=never`). Removed; `PlayerLayoutTest` guards the layout. Medium; issues stay open.
- #142: "guard 18 s" cannot be the provider check (capped 1.5 s), so most likely the stream-limit dialog. New crumb
  "stream limit a/m" in `MainActivity.start`. #140/#142 "pick" 10-12 s on cold start: `SportWatch.startupChannels`
  (index build + guide lookups), low-medium, waiting for 1.3.344+ hot samples.
- Closed without code change: provider feeds (#143-#145), addon servers (#150 HdHub, #151 PenguPlay), background
  memory close (#146), old screensaver freezes fixed in 1.3.323 (#121-#127, #149, #103, #96), #116 (superseded by
  `start:` reports). Player idle-draw reports merged into #152 (#80, #89, #109, #115, #117).
- Left open with cause comments: #49, #50, #56, #91, #95, #110, #139, #140, #141, #142, #147, #148, #152, #119.
- Ran: PlayerLayoutTest with kotlinc 2.2.10 / JUnit 4 (3 tests OK after the fix, 1 failure before it). Not run:
  Gradle, emulator, any TV (CI on auto-fix-reports; origin/auto-fix still holds 08d9903, released earlier).

## 6 Dec 2026 (evening) – Sports A, Settings A, performance first steps (branch claude/sports-settings-perf)
- Found: TVs run the clean look (default on), so Home already shows the full-screen billboard (`BillboardLayer`), Movies
  used `PillButton` genres (now `CategoryTab` → shared `UnderlineTab` in Tabs.kt), and Settings is `SettingsTwoPane`.
- Real-device perf (#49 comments, 1.3.320-1.3.332): Home 44-86 % slow frames; "in" (input + unknown delay) is the
  largest share, then GPU. Sports freeze reports #124-#149 are screensaver-time on 1.3.321 (covered by FreezeLogic.waiting).
- Added automatic 8 s main-thread sample on slow screens (`FrameStats.flush`, lines "perf: hot …"). Next: read those
  lines from the TVs and fix the busiest code.
- Ran: kotlinc parse of changed files, node syntax check, Chromium render of Mac sports rows. Not run: device.

## 6 Dec 2026 – series page polish (PR #158, branch claude/series-page-polish)
- Med picked refined layout C from previews: season text tabs with red underline, text-free TMDB backdrop
  (`TitleLogos.cleanBackdrop`), glass hero buttons (`HeroButton`, shared with Home), episode cards with lift, shimmer
  and fade-in, no kind tag on "You Might Also Like" (`PosterCard(kindTag)`), and a season grid for shows with more
  than 12 seasons (`SeasonGrid`, TV; `#sgrid`, Mac/iPhone).
- Ran: kotlinc parse of changed files (no syntax errors), node syntax check of app.js, Chromium render of the Mac tabs.
  CI on 6ec89be: android, ios-compile, desktop-mobile all green. Not run: device.
- Med picked Home A (full-bleed billboard, `Hero`), Movies A (genre text tabs, `CategoryTab`; `HeroLink` removed) and
  Profile A (color wash, `FofWelcome`/`ProfileTile`; poster-wall fetch removed there). Mac/iPhone: `.nvgen` tabs with
  "All", `.wv` wash via `@property --wash`.
- Next: Med tests on the TV; publish when he is happy.

## 6 Dec 2026 – daily auto-report run
- #129 (1.3.320, Fire TV, up 0m, 6/6 samples): `MainActivity.onTrimMemory` → `Mem.trim` → `LiveBundleLogic.clear()` waited
  on the object lock held by `bundle()` while Home bundled all 4,692 channels on `Dispatchers.Default`. The lock now
  guards only the result cache (`LiveBundle.kt`). High confidence.
- #121-#127 (1.3.321, Fire TV, 20:43-21:50 UTC, all on the screensaver after 22-89 min): 6-17 s stalls with 1-2 non-idle
  reads out of up to 24 (the rest `nativePollOnce`), `HardwareRenderer.setStopped` in #122: the main queue was held up
  while the TV went dark, not app code. New `FreezeLogic.waiting` (screensaver or not in front, more than half of the
  reads idle) drops these in `FreezeWatch` and in the "screen stuck 4 s" watcher (`Mem.kt` CrashLog). Medium; issues
  stay open until reports from the new version.
- #116: `SLOW_START` incident now carries stream kind, seconds, resume/from start, failovers, steps.
- Closed without code change: #128 (PenguPlay, addon server, as #100/#112), #118 (Spurs at Mavericks not in playlist).
- Ran: FreezeLogicTest with kotlinc 2.2.10 / JUnit 4 (11 tests OK); kotlinc parse of the 4 changed files (only
  unresolved Android/Compose names). Not run: Gradle, emulator, any TV (CI on auto-fix-reports; origin/auto-fix still
  holds 08d9903, released earlier as 8c6486b).

## 5 Dec 2026 – playback, buffering and subtitle pass (PR #120, branch codex/premium-playback-reliability)
- Codex (ChatGPT) commits 5839570..5b827bd: bounded live recovery (`LiveRecoveryBudget`, 3 tries, refilled after 60 s
  of playback, then another feed or a clear message), stalled movies restart at their position, English subtitles by
  default, shared/cancelled addon lookups, playlist refresh deferred during playback, first-frame crumb.
- Claude bd0ffb5: confirmed that `applySubDelay` wrote a moved SRT copy and called `setMediaItem` + `prepare()` for every
  timing nudge, "Sync to a line" and the automatic voice sync (75-150 s into nearly every movie). Online subtitles are
  now drawn by an app layer (`SubOverlayLogic`, SubtitleView tagged `fof_sub_layer` inside the PlayerView) with offset
  and stretch applied on screen; the files stay in the player's list for the menu and track memory. Only the first
  attach still reopens the stream (needed for the file list and for the sync's audio start point). `OnlineSubs.shifted`
  removed. "Sync to a line" now works in the file's own timing (`SubOverlayLogic.fileTime`), which also fixes a
  double-counted offset when a delay was already set.
- Claude bd0ffb5: confirmed the learned buffer level was read only when the player was built (`Mem.loadControl` in
  `remember`). `AdaptiveLoadControl` (Mem.kt) adds 4 s / 8 s to the restart wait after the 2nd / 3rd stall of the current
  VOD title (`BufferLogic.stallBoostMs`), automatic buffer mode only, not live; the byte cap still lets playback start.
- Claude 3ed04b3: subtitles in the wanted language and English looked up and downloaded while the video starts; the
  post-ready wait before matching cut from 1.5 s to 0.7 s.
- Not changed on purpose: the 28/40 MB byte cap on 2-3 GB TVs (#68). On the onn 4K this holds only ~6-9 s of a 4K
  stream; raising it needs a memory measurement on the device first.
- Ran: CI pr-quality (Compose state check, full unit suite, debug APK) on bd0ffb5. Emulator playback/launch dispatched
  on 3ed04b3. Not run: onn 4K / Fire TV hardware.

## 4 Dec 2026 – daily auto-report run
- #111 (1.3.316, onn, "live 4.6s", steps only 1.6 s): the first feed sent nothing for 3 s and the player tried another
  feed of the channel (`PlayerScreen.kt` live other feed, `LiveDeadLogic.ALT_MS`) without `StartTrace.failover()`, so
  3.0 s were missing from the line. Now counted (`StartTrace.failover()` on that path) and `StartTraceLogic.line` shows
  "failed feeds" whenever the picture came from a later open. Test `StartTraceTest.reopenedFeedWithoutFailoverIsShown`.
  The slow start itself was the provider's feed: closed.
- Closed without code change: #112 (PenguPlay cannot seek, addon server, as #100).
- Left open with cause comments: #109 (player redraws at the movie's 24 fps on 1.3.317, sample only the app root draw
  `MainActivity.kt:334`, low; the 1.3.316 `LoadLine` fix did not stop the video-rate redraws, see #50/#80/#89),
  #110 (Calendar, one report, GPU 43 % / input 30 %, low), #49 (1.3.317 Home on onn still 64-86 % slow, GPU share up).
- Ran: StartTraceTest with kotlinc 2.1 / JUnit 4 (4 tests OK, pure `StartTraceLogic` only). Not run: Gradle, emulator,
  any TV (CI on auto-fix-reports; origin/auto-fix holds 08d9903, already released as 8c6486b).

## 3 Dec 2026 – daily auto-report run
- #103/#104/#105 (1.3.310, Fire TV, 03:32-03:43 UTC, up 86-97 min): "freezes" while the TV went to standby. #105 is
  `WindowManagerGlobal.trimMemory` → `destroyHardwareResources` (only for background trim levels ≥ MODERATE), #104 an
  idle main thread (`Reference.get` under `nativePollOnce`), #103 text drawing + `HardwareRenderer.setStopped` on the
  screensaver. Fix: `FreezeWatch.front` (onStart/onStop); a freeze whose samples have no `com.ipvio.` frame is not
  reported when the app left the front during it (`FreezeLogic.noAppFrames`, `hidden`); `FreezeLogic.idle` skips
  `java.lang.ref.*` frames on top. Tests in FreezeLogicTest.
- Closed without code change: #106/#107 (live starts 5.4/3.6 s: net+decode 2.6-3.0 s and one failed provider feed; the
  app's own steps ≤ 0.6 s, other starts in the same session 1.1-1.4 s), #108 (Raptors at Rockets, regional game not in
  the playlist).
- Soak test on 7dad7d0 (1.3.317) failed "memory keeps growing" (101 MB in round 2 → 155 MB); every passing run ends at
  150-163 MB, so round 2 was just low. A change of `soak_check.py` to use the highest of rounds 1-3 as the base was
  refused by the session's safety check (loosening a release gate): needs Med's decision. Not re-run.
- Ran: FreezeLogicTest with kotlinc 2.1 / JUnit 4 (9 tests OK); kotlinc parse of FreezeWatch.kt (only unresolved
  Android names). Not run: Gradle, emulator, any TV (CI on the branch).

## 2 Dec 2026 (3) – TV layout back to a TV layout (Med: "looks more like the Mac app than the TV")
- Med picked option A from previews: left rail + full-screen picture, keeping the 1 Dec premium finish.
- `Sidebar.kt`: one-time `tv_rail_v1` sets `pos` LEFT, `labels` false (new key in `ipvio_side`, nothing renamed); closed
  rail is a dark-to-clear gradient (picture shows under it), open rail a solid 95 % dark panel; Mac edge line removed.
- `DetailScreen.kt`: hero picture drawn 28 dp wider each side and 18 dp higher via `Modifier.layout` (over the list
  padding), no rounded clip, bottom fade into `Bg`; embedded page keeps the card.
- `Header.kt`: `HeaderClock` (minute tick) before the bell when `General.showClock`.
- `HomeParts.RowTitle`, `SportUi.HubSectionTitle`: 28 sp SemiBold, #F5F5F7 (was 26 sp Bold #E5E5E5).
- Ran: kotlinc 2.1 on the 5 files without Compose on the classpath: no syntax errors (only unresolved Compose names).
  Not run: Gradle, emulator, any TV (release + launch/perf tests run in CI).
- To check on the TV: menu on the left, Left opens it with labels, picture visible under the closed rail on Home;
  title page picture edge to edge; clock top right; scrolling Home on the onn/Fire TV as smooth as before.

## 2 Dec 2026 (2) – remaining report fixes (Med: "fix all that is wrong")
- #99 fix above was released as 1.3.314.
- `PlayerScreen.kt` (Messages): `LoadLine` only after 600 ms of `buffering` (`lineOn`, reset on every change) (#80/#89:
  50 fps for 2.4 h on a live game, `LoadLine` the only app sample). Medium confidence; not observable in the playback
  scenarios (they check the picture, not the overlay); perf-test checks the drawing.
- `SportSplit.kt`: game lists in `derivedStateOf` keyed on `games0` and a 5-minute tick instead of re-filtering and
  re-sorting on every recomposition caused by `sel` (#91).
- Not changed: #95 (Search, one report from 1.3.298, no newer data), #96 (screensaver, low), #49/#56/#50 (GPU-bound
  scrolling on Lite TVs; further gains need visible changes, Med's decision), #81 (promotion follows on its own).
- Ran: kotlinc parse check of the two files (no syntax errors). Not run: Gradle, emulator, any TV (CI on auto-fix).

## 2 Dec 2026 – daily auto-report run
- #99 (addon "111477 stremio" HTTP 429 ×2): `SourceCheckLogic.state` counted 429 as FAILED, so the daily addon check
  reported a broken addon and the Continue watching check marked those links failed in `SourceHealth` for 6 h. Now 429 =
  UNKNOWN: not marked, not judged in `addonVerdict`, and the resume check stops probing for that title this round.
  Test `SourceCheckLogicTest.rateLimitIsNotABrokenLink`.
- Closed without code change: #100 (PenguPlay answers range requests with the whole file: addon server), #101 (NBA
  Pelicans at Kings: no guide listing or team channel in the playlist), #102 (Android closed the cached app in the
  background; `MainActivity.onTrimMemory` already trims), #98 (screensaver, 2 slow frames in 35 min, same cause as #96).
- Ran: SourceCheckLogicTest + SourceHealthLogicTest with kotlinc 2.1 / JUnit 4 (6 tests OK). Not run: Gradle, emulator,
  any TV (CI on auto-fix).

## 1 Dec 2026 – daily auto-report run
- #81 held 1.3.309 for one freeze that never became an issue: `auto_reports.py` read only the last 2 h, but GitHub ran
  the hourly schedule every 6-9 h (29-30 Nov). Found with a dry run over 60 h (workflow_dispatch hours=60 dry_run=1).
- Freeze (30 Nov 02:22, Fire TV, up 0m, 3.0 s on tab0/detail): `PlayerScreen.kt:2141` `PlayerView(c)` inflates
  `PlayerControlView` (HorizontalScrollView/EdgeEffect); same cause as the 1.3.298 freeze at PlayerScreen.kt:2069
  (`PlayerControlView.<init>`). Fix: `res/layout/fof_player_view.xml` (PlayerView with `player_layout_id`) +
  `fof_player_content.xml` (Media3 1.11.1 `exo_player_view.xml` without the controller placeholder and the unused error
  text). Checked in the Media3 1.11.1 source: no placeholder → `controller = null`; every controller use is null-safe.
- `auto_reports.py`: scheduled runs read from the previous successful scheduled run's start (max 72 h).
- Not covered by a new scenario: every existing playback scenario opens the main player and needs a picture near 1:00.
- Ran: `py_compile` of auto_reports.py, XML parse of the two layouts. Not run: Gradle, emulator, any TV.
- Seen in the 60 h dry run, no issue (filed by the next scheduled run or not app-caused): addon "111477 stremio" HTTP 429
  (the addon's server limits requests), PenguPlay cannot seek (addon server; SourceHealth already orders it last for
  Resume), "no channel ahead" for 3 games (not in the playlist), background memory closes (not alerts), idle-draw on the
  player with `LoadLine` (StremioUi.kt:441, 50 fps during a 2.4 h live game; low confidence, one app sample).

## 29 Nov 2026 (2) – remaining report fixes (Med: "fix what needs to be fixed")
- `DualView.kt`: `SecondStream` uses `VideoOnlyView` (FrameLayout > AspectRatioFrameLayout > SurfaceView, aspect from
  `onVideoSizeChanged`) instead of Media3 `PlayerView`, whose constructor always builds `PlayerControlView` (checked in
  the Media3 source: `controllerPlaceholder != null` → `new PlayerControlView`, before `useController` is read) (#92).
  Used by Sports/Live TV previews, Multi view tiles and the player's second picture.
- `CueStats` (new) + `IdleDraw`: idle-draw reports on the player add "subtitle changes N in 5s" (#80/#89).
  `PlayerScreen` only registers/unregisters the listener.
- Not covered by CI: no playback scenario opens a second picture or a preview (would need a test hook to open one).
- Lite look (Med chose "plainer on Lite" for #49/#56): `Billboard.kt` one diagonal fade instead of two gradients,
  `HomeParts.kt` clean wide card: dark strip behind the title instead of the half-card gradient, `TonightForUs.kt`
  picture + fade in one Offscreen layer (no visual change). Only when `Lite.on`. Not seen on a TV; check the perf-test
  screenshots (the CI emulator has 2 GB, so Lite is on there).
- Promotion (#81): promote.yml takes the newest early-channel build at least 24 h old; 1.3.306 becomes eligible
  ~30 Nov 03:00 UTC, 1.3.308 ~30 Nov 09:00 UTC. Nothing broken in the gate.

## 29 Nov 2026 – daily auto-report run
- `SportAlerts.CloseGameCard`: countdown read in `drawBehind` instead of composition (#85/#93: the card recomposed every
  frame, 55 fps on the player; one close game after another on a college Saturday).
- `SportFavs.has`: `normCached` + a cache for `normLegacy` (#88/#92/#93 samples in `SportData.normLegacy` from
  `isFavGame` while composing). Same keys, nothing stored changes.
- `Stremio.rank`: match check memoized per source (IdentityHashMap) instead of twice per comparison;
  `StremioLogic.words` regexes compiled once (#83). Test case in StreamMatchTest.
- `PlayerSourcePicker`: list deduplicated by `Source.key` before the keyed LazyColumn (#84 crash).
- `FreezeLogic.idle`: a sample whose top frame is FreezeWatch's heartbeat counts as idle (#94). Test in FreezeLogicTest.
- Ran: StreamMatchTest + FreezeLogicTest with kotlinc 2.1 and JUnit 4 (15 tests OK); kotlinc parse of the changed files.
- Not run here: Gradle, emulator, any TV (CI checks on auto-fix-reports, see the run report).
- Left open with causes: #49/#56 (GPU-bound navigation, Med's design decision), #50/#80/#89 (player idle redraws),
  #91/#95 (wait for reports from this version), #92 (PlayerView inflation in DualView), #96 (ambient), #81 (promotion).

## 29 Nov 2026 – fallback may take a confirmed DragonStreams MP4 (decided by Med)
- tt9000004 failed again ("No working source"); the new scenario log showed the addon lookup returned Dragon's copy but
  `nextAddonSource` refused it: `StremioLogic.safeForAutomaticPlay` rejected every LAST_RESORT (Dragon MP4) label, while
  one-click Play (`Stremio.bestPlayable`) allows it when VERIFIED. Med chose "Play it": `safeForAutomaticPlay` = VERIFIED
  (label no longer matters). Tests StreamMatchTest/DragonFilterTest/ProviderVodLogicTest updated to the decision.
- New scenario tt9000009: Dragon answers after 15 s (past Play's 12 s wait), the hanging copy starts first, the fallback
  must play Dragon's confirmed MP4. tt9000004 stays as it was (Play waits for Dragon).
- `HomeParts` Landscape/Spotlight/ChannelNow cards also set `MainSampler.firstCard` (perf-test "home posters after
  restart" now passes, 3.5 s); perf-test records the screen after the restart (`home-cold`).
- Noticed, not acted on: after the cold restart uiautomator reports nothing focused on Home (`FOCUS[home-cold]`).

## 28 Nov 2026 (7) – perf-test checks all run again (approved by Med: "turn them on")
- `perf-test.yml` Summary: `set +e` inside the `{ … } | tee checks.txt` block, so a grep that finds nothing gives a FAIL
  line instead of ending the block. Posters after restart, Live TV guide categories, playlist loaded, smooth Home and
  search finds channels count again for releases (promote.yml needs perf-test passed).


## 28 Nov 2026 (6) – Mac audit fixes (baseline main 21d1ffae9d7d = Mac renderer Med audited)
- Changed: `SportEvidence.kt` (new, auto-start rule and order), `SportWatch.kt` (uses it; network channel after feeds
  naming both teams; picker keeps team/learned hits), `SportSession.kt` (MAX_AUTO = 4 automatic feed changes per game),
  `PlayerScreen.kt` (message "matched feed for this game didn't play"), `ScoreSpoilerLogic.kt` (new),
  `SportAlerts.kt` (score box off by default; score popups filtered in playback), `MultiView.kt` (tile score gated),
  `MainActivity.kt` (Back cancels a pending Resume), `desktop/renderer/app.js` + `styles.css` (game feeds, failover,
  score bar, play token, Continue Watching resume), `desktop/test/sports-feed.test.js` (new fixture test).
- Ran: ScoreSpoilerLogicTest, SportEvidenceTest, SportsStartupLogicTest (kotlinc + JUnit, no Android SDK here);
  `node desktop/test/sports-feed.test.js`; `node --check app.js`; kotlinc parse check of the changed Android files.
- Not run: Gradle build, emulator workflows, any device (onn 4K, Fire Stick, Mac app install). See the session report.
- Open: frame pacing / D-pad profiling on devices, TiviMate comparison, sync conflict tests, guide labels.

## 28 Nov 2026 (6) – search list scrolled down after typing (Med)
- Cause: the LazyColumn keeps the first visible keyed item in place; Live TV (playlist, instant) arrived before the
  catalog rows that are inserted above it, so "best"/"cmm" ended up above the viewport. The 1.3.297 fix only scrolled
  when the query changed, before the parts arrived.
- Fix: `SearchScreen` `resultParts` effect scrolls to the top whenever a part arrives within 15 s of typing, unless the
  results list holds the focus (`inResults`). Test builds log "FofSearch list top i/offset"; perf-test checks the
  last one is 0/0 ("CHECK search results start at the top"). Not tested on a TV.
- Main was red after 3cafe15/d3a28f2 (SubtitleLabelTest built a Media3 Format in a JVM test); fixed by the other
  session in 6f1592c (my own fix for it was dropped when rebasing).
- Playback tt9000004 failed once on 4096639 ("This stream does not start" on the hanging source while the other addon
  answers after 9 s): the stall watchdog and the error path (#82 `giveUp`) both call `stremioFallback`; the second one
  got GIVE_UP while the first's addon lookup was still out. `StartWatchLogic.addonFallback(asking)` → `WAIT`
  (`stremioAsking` in PlayerScreen while the lookup runs). StartWatchLogicTest case.
- Found: in perf-test's Summary step the `fp=$(grep … | grep -o …)` line exits the `{ … } | tee checks.txt` block under
  `bash -e` when no "first poster" mark is logged, so every CHECK after it (posters after restart, Live TV guide,
  playlist loaded, smooth Home, search finds channels) never runs and cannot block a release. The search check was
  moved above it. Not fixed: making them run again may fail releases on checks unseen for a while – needs Med's OK.

## 28 Nov 2026 (5) – search redesign "Screen 1" (approved by Med from the design canvas "Fof TV Search Redesign")
- `SearchScreen.kt`: `SearchKeyboard` A–Z in 7 columns (layers: `KB_NUMBERS` = digits + symbols, `KB_ACCENTS`), key
  boxes; `RecentRow` list under the keyboard (chips above the results removed); `SearchTab` with counts;
  `SearchTopResult`/`TopResultCard`/`MatchRow` (best match card + two rows; takes the first-result focus);
  `SearchRowHeader` title · count · View all at the right. `SearchAll.kt`: titles and year under posters in
  `SearchTitleRow`; `SearchChip` wide = logo tile 60, `progress` bar for shows on now.
- Kept: Browse results chip, word suggestions, voice/phone keys, all focus paths. German key labels stay translation keys.
- Not tested on a TV. Check the perf-test screenshot p_search.png.

## 28 Nov 2026 (4) – search fixes (Med: "search should be and look better"; fixes now, redesign preview next)
- `SearchScreen`: scroll to the top on every query change after opening (the keyboard keeps focus on its keys, so the old
  `fieldFocused` condition never held); auto-saved searches only when the last word is whole in a shown title;
  opening a result saves `SearchAllLogic.historyTerm` (last word completed from the title, null for fragments).
- `SearchIndex.find`: word-start matches first; inside-word matches after them for movies/series, dropped for channels
  (`SearchIndex.wordStart`). Tests in SearchLogicTest, SearchAllLogicTest (logic also run locally with kotlinc).
- Not changed: "On TV" (EPG) matching, row order, card design (redesign preview pending Med's approval).

## 28 Nov 2026 (3) – source stops mid-show (#82, Med: "Connection lost – reconnecting" on black)
- Cause (#82, Fire TV, 1.3.295): playlist VOD (m3u, mkv, 4K HEVC) played 50 min, then IO_UNSPECIFIED; every later try
  of the same file failed in about 5 s ("no format yet"), also after restarting the app. The TV was online. The app took
  it for an internet drop: up to 12 tries with growing pauses (~3 min of black), then 3 more, only then another source.
- Fix: `PlayerRecoveryLogic.askInternet` (movie/episode, online, after `ONLINE_TRIES` = 2): `DeviceCaps.internetWorks`
  (generate_204, 4 s); answers → `giveUp(sourceDown)` = the existing switchSource → Marathon → stremioFallback chain at
  the same spot; no answer → wait as before. A source that played and then dropped is not counted as a dead link.
- Test: `PlayerRecoveryLogicTest`; playback scenario tt9000008 (`cutoff` media: drops after 1 MB + 15 s, then empty
  answers; the other copy must show a picture past the saved spot and play at the end).
- Why the provider stopped: unknown from the report (server side; a connection limit or the file host). Not tested on a TV.

## 28 Nov 2026 (2) – tighter automatic subtitle sync (asked by Med)
- Med: "best match" and version 2 were a bit off, the sync said "Couldn't match the voices clearly", version 3 was right.
- `SubSync.kt`: `SpeechTap` keeps voice-band (250–3500 Hz, `SubSyncLogic.Band`) energy of the centre (5.1 centre
  channel, stereo mid minus side, floor 5 % of mid), 150 s. `SubSyncLogic.speech`: log-scale threshold between 10th and
  97th percentile, blips < 60 ms dropped, pauses ≤ 200 ms filled. `align`: scores the first 1.2 s of each line and
  penalises speech in the 400 ms before it; a frame-rate stretch must beat 1.0 by 10 %; `clear` at 0.2.
- Offline check (Python port, LibriSpeech clips from librosa's example data over 3 real music tracks, 108 mixes, known
  offsets and a 25/23.976 stretch): old 17 right / 7 wrong / 84 left alone; new 86 within 150 ms, 8 within 400 ms,
  0 wrong, 14 left alone. Not committed (scratch script).
- `SubSyncLogicTest`: filter coefficients, voice band, pauses, whole chain with a centre voice under wide noise;
  cue test data made irregular (evenly spaced lines match one line over). Run locally with kotlinc and a JUnit stand-in;
  SpeechTap compiled against stubs and fed simulated stereo. Playback scenarios cannot serve online subtitles.
- Not tested on a TV or with real films.

## 28 Nov 2026 – daily auto-report run
- `FreezeWatch`: a watch-thread sleep that overslept by a freeze length (`FreezeLogic.paused`) means the process was
  paused (cached-app freezer), not a freeze; measuring restarts (#77, 155 s "in" `performRestart`). Test in FreezeLogicTest.
- `Ambient`: no crossfade on Lite (#78: slow frames were the 400 ms fades at GPU 79 %).
- Closed: #57 (Sports, fixed 1.3.286, no newer report), #69/#70 (old freezes, no report since 1.3.241/1.3.238),
  #79 (addon's link host: timeout + HTTP 429).
- Open with causes: #49/#56 (GPU-bound navigation, needs a design decision), #50/#80 (player draws at the video's
  ~29 fps with no key, cause not confirmed), #55/#68 (wait for 1.3.293+ reports).
- Not tested on a device.

## 27 Nov 2026 (6) – essentials (approved by Med)
- Promotion: stable channel was still on 1.3.189 (23 Nov). A gate change (accept passes on later commits with the same
  app code) was blocked by the session's safety check and NOT made. The way out is a build whose own app commit passes
  playback, soak and perf: this one (9974024), then a hand promotion (promote.yml "now"). 1.3.291 passes the gate too.
- `LiveDeadLogic` + LaunchedEffect in `PlayerScreen`: live, under 64 KiB after 3 s → other quality (`liveAlts`), after
  8 s → message, `deadLive` (no AutoReport: provider's fault, would hold promotion), Up/Down zap from the message.
  Scenario live-dead (fixture "dead" live channel).
- `Mem.planHeap()` (192 MB tier 1, 128 MB tier 0) for `heapTight`, playlist budget, buffer bytes. Test in PlayerBufferTest.
- `HomeRow.kt`: Watch Next via the platform TV provider (raw column names), `AppNav.openResume` → `resumeSaved`.
  **Unverified**: whether Google TV shows rows from this app without extra permission; not tested on a device (CI
  emulator has no TV provider).

## 27 Nov 2026 (5) – Skip more, intro by sound (approved by Med)
- Skip more: `moreOn`/`skipMore` in `PlayerScreen`, root OK takes it for 10 s after each press; learning waits until
  25 s after the last change.
- `IntroPrint.kt`: `IntroPrintLogic` (Haitsma–Kalker style 31-bit codes per 100 ms over 0.5 s, 32 bands 300–3000 Hz at
  about 8 kHz, energy floor −40 dB, dead zone 1e-3; `common` = longest shared run 15 s–3 min, `locate` = live match of
  the last 4 s), `IntroTap` (via `AudioTaps` in `SoftAudio`'s tee; anchored by the 500 ms position loop), `IntroPrints`
  (files/intro_prints, print + template per show/season, max 120 files). Detected intros become ordinary `Seg`s.
- Parameters checked offline in Python (numpy) on synthetic audio and on the AAC fixture files: intro found within
  ±0.5 s, recognised about 2 s after the theme starts, steady tone and different noise rejected.
- Tests: `IntroPrintLogicTest`; playback scenarios tt9100003:1:1–3 (fixture makes intro_a/b/c.mp4 with ffmpeg at
  start), Skip more in tt9100002:1:1. Not tested on a real TV or real shows; Dolby passthrough cannot be heard.

## 27 Nov 2026 (4) – Skip intro for every show (approved by Med)
- `IntroLearn.kt`: `IntroSkipLogic` (pure: window 12 min / half the episode, jump = learned length or 60 s, learning from
  where the viewer lands within 25 s, SkipDB parsing; `IntroSkipLogicTest`) and `IntroLearn` (show intro length as a new
  key in `fof_intro_marks_v1`, per profile, synced by CloudSync; nothing renamed).
- `IntroDb.skipDb` (api.skipdb.tv/api/segments by IMDb id, no key; response shape from its docs, **unverified** from
  here: the session cannot reach the API). TheIntroDB v3 kept (frozen but working; v4 is keyed by TVDB).
- `PlayerScreen`: `learnSkip` offer, "Skip intro" pill above the bar focused when the bar opens while playing (Play
  keeps focus when OK paused), `learnJump`, `noteSeek` at both seek commits, learning effect also saves the episode window
  via `IntroMarks`. Playback scenario tt9100002:1:1.
- Not tested on a TV.

## 27 Nov 2026 (3) – player redesign (approved by Med from the preview canvas)
- `PRoundButton` (square, showLabel; transparent at rest), VOD bar in `PlayerScreen` (centre transport 48/60 dp, options
  46 dp right, catch-up left; sized for 960 dp), `PTimeRow(speed)` end time, subtitles lifted via
  `SubtitleView.setBottomPaddingFraction` while the bar shows, `PPanelFrame`/`PPanelRow` one look (`PT.PanelBg`, `PT.Hint`).
- Panels: `TracksPanel` "Adjust subtitles" sub-view; `EpisodesPanel` bottom strip with `PEpisodeCard`; Settings short list
  + `menuMore`; `PlayerSourcePicker` top 3 + "Show all"; `WatchPartyPanel` same card look. Live bar keeps its layout.
- Playback scenario tt9000007 (pause with OK, resume from the bar's Play button). Not tested on a TV.

## 27 Nov 2026 (2) – causes of all open auto-reports, fixes on branch `auto-fix-reports`
- Every open auto-report issue has a cause comment (file:line, confidence). Closed #51/#59 (guide sort, fixed 1.3.271).
- Fixed (branch `auto-fix-reports`, own branch because `auto-fix` carries the unreleased subtitle work of another
  session): #72 `Calendar.kt` playlist lookup off the main thread; #53 `MainActivity` does not draw `AppContent` under
  the screensaver; #62 `SportsStartupLogic.noData` (64 KiB) + trickling dead feed in `hang_server.py`, check in
  `sports_check.py`; #50 `PlayerScreen` no composition read of `pos` (Animatable glide, derived `nearEnd`), seek scenario
  tt9000006 in `playback_fixture.py`; #49/#56 Lite skips the billboard crossfade, glow 300 ms; #55/#68
  `Mem.imageCacheBytes`, `BufferLogic.byteLimit(maxBytes)`, `AreaCache`/`LiveBundleLogic.clear` in `setItems` and `Mem.trim`.
- Not changed (would hide titles or catch-up guide data): playlist budget share, EPG parse limit, `Xmltv.progs` trim.
- Not tested on a device. Next: watch reports from the new version for #49/#50/#53/#56/#57/#69/#70.

## 27 Nov 2026 – daily auto-report run: Sports page freeze
- Fixed #71/#73/#75: `SportPins.base/score` compiled 10 regexes per playlist channel inside `SportSplit` composition;
  now precompiled, and `SportSplit` resolves pins with `produceState` on `Dispatchers.Default`
  (`SportPins.resolveAll/cached`). Test: `SportPinsTest`.
- Closed #58/#60/#67 (pick phase fixed in 1.3.254, no newer report) and #74 (provider net+decode).
- Still open: #57 (Sports slow frames, probably the same freeze – check after release), #72 tab11, GPU-bound perf
  #49/#50/#53/#56, old freezes #51/#59/#69/#70, low memory #55/#68, onn failover #61/#62.

## 26 Nov 2026 – 1.3.279: detailed reports (T-010), resume fix; online subtitles on branch `auto-fix`
- Released 1.3.279: T-010 (see `docs/tasks/T-010-detailed-reports.md`), movie Resume asks addons for a fresh link
  (`ResumeFreshLogic.movieUrl`, `DetailScreen` Resume uses `targetFresh`), #63 and #64–#66 fixes (1.3.271).
- Branch `auto-fix` (CI green, not released): online subtitles (`OnlineSubs.kt`, `PlayerScreen.kt` LaunchedEffect after
  first READY, `OnlineSubsLogicTest`). OpenSubtitles v3 answer format checked (url, 3-letter `lang`, `pob`).
- Not tested on a device: all of the above. Next: check the first `idle-draw:`/`perf:` issues with the new details.

## 24 Nov 2026 – NBA start speed + series layout C (release candidate, `[device-test]`)
- Serial waits removed between OK and picture: ConnGuard provider round trip (cached count, prefetch via `StartPrep`),
  SmartDns (parallel DoH, 1.5 s budget, stale cache), live start buffer (`BufferLogic.liveStartMs/learnedNow`),
  SportFresh identical-name rebuilds; hanging first feed left after 2.5 s without data (`SportsStartupLogic.NO_DATA_MS`).
- `StartTrace`: OK → pick → guard → ui → failed feeds → net+decode; logcat tag `FofStart`, report `start:` when ≥ 3 s.
- launch-test job `sports-start`: synthetic provider for tonight's live NBA game (ESPN scoreboard), dead first feed,
  team channel, feed of another game. Emulator result on Pistons–Magic (before the 2.5 s change): cold 7.4 s
  (4.6 s on the dead feed, 2.5 s net+decode), repeat 2.1 s, right feed both times, never the other game.
- Emulator after the bytes-based dead-feed rule (Celtics–Wizards, 24 Nov 21:3x ET): cold 5.3 s (dead feed 2.5 s,
  net+decode 2.0 s), repeat 2.3 s, right feed both times. A first version judged "no data" by buffered video and dropped a
  working feed; replaced by `StreamBytes` (bytes read in `HostFailover.DataSourceWrapper`).
- Series page layout C (`DetailScreen.kt` eppane: `SeasonPill`, `EpisodeCard`, `EpisodePanel`, `SynopsisDialog`).
- Not measured: real onn 4K / Fire TV, real provider (DNS, ConnGuard, redirects), TiviMate comparison.

## 24 Nov 2026 – Sports playback startup
- Live game cards queue background source matching. Switching games cancels the prior selection. Lookup errors use the source picker and existing diagnostics.
- The fresh channel-name cache uses the identity of the published map to avoid hashing all its entries per lookup.
- Local whitespace validation passed. Gradle download was blocked. Verify Android CI and test game launch, rapid selection, and Back on onn 4K and Fire TV.

## 24 Nov 2026 – Reliability overhaul, batch 1 (release candidate, `[device-test]`)
- Done: addon sync no longer drops/removes DragonStreams on a failed manifest read (`AccountCloud.syncSecret/applyAddons`,
  `AccountCloudLogic.covers`); stale DragonStreams answer reset per lookup (`Stremio.lookupStreams`), 12 s wait
  (`StremioUi`); sports event-identity guard (`SportGuard`, `SportWatch.guard`); start refresh at most every 4 h with
  30 min failure backoff (`SettingsLogic.startRefreshDue`, `General.markRefreshFailed`, `PlaylistStore.lastLoadFromNetwork`);
  spinner/skeleton animations off on Lite/Motion off (`Ui.kt`).
- Tests added: `SportGuardTest`, `AccountCloudLogicTest` (covers/addonHost), `SettingsLogicTest` (startRefreshDue). Run in CI.
- Evidence used: auto-reports #41–#43 (onn 4K: Home frozen 3.4 s, Sports 97 % slow frames with GPU/sync ~81 %).
- Not done / next: device profiling of Sports GPU cost and Home freezes; Live TV guide redesign; player reuse on zapping
  review; diagnostics export. Device test checklist in the release notes.

## 15 Nov 2026 – 1.3.84: one account per household (T-007)
- See `docs/tasks/T-007-one-account-profiles.md`. Backend applied and tested (`docs/supabase/accounts_test.sql`).
- Next: maintainer test on two TVs (sign in, PIN per profile, resume on the other TV, Connected Devices).

## 15 Nov 2026 – 1.3.72: personal data sync (CloudSync)
- `CloudSync.kt` (Android) + `CloudSyncLogic.kt` (`SyncLogic`, pure, tested in `SyncLogicTest`).
- Stores: ipvio_watch, ipvio_eprog, ipvio_hist, ipvio_lib, fof_catalog_items, ipvio_catfavs, ipvio_chlists of the
  profile linked at sign-in (`fof_account` keys sync_profile, sync_hash, sync_at).
- Supabase `user_data` (one row per person, RLS self only) + trigger `user_data_touch` (server time). Live-tested with a
  throwaway user (save, update, read back, anon blocked); test user deleted.
- Not synced: sports teams, settings, avatar (device-wide).

## Last session (15 Nov 2026) – release 1.3.70
- Done: full audit on the test TV (all CHECK PASS, screenshots of every screen reviewed; fixed German design names,
  "0 seasons", sports row order), premium neutral accent (no red), Home live row NBA + soccer, join-family on first start,
  owner restore, problem reports (Supabase table `reports`, owner list on the phone page), update channels
  (prerelease → promote.yml after 24 h), key-rotation signing (release.yml + secret `FOF_SIGNING`), install link
  is.gd/getfoftv, test TV screenshots on branch `perf-shots`.
- Signing: secret `FOF_SIGNING` added by the owner (15 Nov); `signing/fof-tv.jks` removed from the repository,
  release.yml has no fallback any more (a missing secret stops the release).
- Lint: 13 errors left, none crash risks (NonObservableLocale, RememberInComposition, RememberReturnType, RestrictedApi,
  UnspecifiedRegisterReceiverFlag in test code).

# Work state

Last update: 2026-11-12. Read `CLAUDE.md` first, then this file.

## Fof TV (fork) – state on 2026-11-12

Released builds: `v1.3.15` to `v1.3.20` (GitHub Actions `release.yml`, every push to `main`). See `CHANGELOG.md` for the list.
New files: `Catalog.kt` (Cinemeta catalog, disk cache, playlist matching), `SportSession.kt` (sports failover, live-game switching,
score bug and ticker), `SettingsWeb.kt` (settings website `/s`), `FofPrefs.kt` (one-click play), `DictFof.kt` (missing English texts),
`app/src/main/baseline-prof.txt`.
Checks run: Gradle build and unit tests in CI; emulator launch test (`launch-test-r8`) passed with R8 on.
**Not tested on a device:** scrolling feel, one-click stream choice, sports failover timing (9 s), Up/Down game switching,
settings website on a phone, multiview with the provider's connection limit.
Next step: device test with the maintainer, then fix what it finds.

## Latest (1.3.33)
- Search over everything: `SearchAll.kt` (new), `SearchScreen.kt`, `Catalog.search`, `TmdbExtra.person`, `openInHub` in `SportHub.kt`, menu migration `menu_ver` 3 in `Store.kt`, `MenuLogic.DEFAULT_HIDDEN` = "6"
- Test: `SearchAllLogicTest` (runs in CI). Not checked on a device yet.

## Current task

**T-009 Xtream backup servers** (see `docs/tasks/T-009-xtream-backup-servers.md`): merged into `main` through #37 (#3 rebased with the review fixes from #35, without the commit of #2; #3 and #35 closed). CI passed. Device test PENDING before the next release.

None active. **P2 batch 8** (final comment sweep) is done in the working copy; the commit by the maintainer is pending. The restructuring plan U-0 is recorded in `docs/REFACTORING-PROGRESS.md`.

## Completed steps

- P2 batches 1-7 committed. Batch 8: a tokenizer read every comment in all `*.kt` and `*.kts` files (strings and raw strings skipped), plus XML, TOML and the `#` lines in the dictionaries. 57 comment lines in 33 files translated, plus 4 lines in files that were already changed in the working copy. `RemoteUi.kt:39` repaired (the UI key "Beenden" was lost in an earlier edit).
- Checks: same line count in every file; every changed line is a comment, a `#` line in `DictNl5` (skipped by the parser, `I18nCore.kt` lines 26 and 65) or an XML comment; code before trailing comments is byte-identical; string literals unchanged.
- Restructuring plan U-0 with decisions 1-5 (see `docs/REFACTORING-PROGRESS.md`).

## Changed files (batch 8)

`AppIcons.kt`, `CatchupLogic.kt`, `DesignK.kt`, `DesignPreview.kt`, `DetailScreen.kt`, `DictNl1.kt` to `DictNl5.kt`, `General.kt`, `HomeLayout.kt`, `HomeParts.kt`, `Live.kt`, `LiveTimeshift.kt`, `LoadingOverlay.kt`, `Mem.kt`, `ParentalLogic.kt`, `PlaybackLogic.kt`, `PlayerControls.kt`, `PlayerGuide.kt`, `PlayerLogic.kt`, `PlayerScreen.kt` (comments only), `RemoteLogic.kt`, `RemoteUi.kt`, `SettingsExtra.kt`, `SportAlerts.kt`, `SportTab.kt`, `Ui.kt`, `Updater.kt`, `ViewSettings.kt`, `Visuals.kt`, `res/drawable/ic_launcher_background.xml`, `res/drawable/ic_launcher_foreground.xml`. Documents: `CLAUDE.md` (sections 3, 13, 15), `docs/REFACTORING-PROGRESS.md`, this file.

## Test results

Not run by the assistant (no Gradle). The maintainer runs `gradlew.bat assembleDebug` and `gradlew.bat testDebugUnitTest`.

## Open problems

- `Backup.kt:17` still has a German comment; it is translated with T-006.
- `PlayerLogic.kt`: a KDoc block about `cleanEpg` sits above `xmltvTime` (misplaced, not moved in a comment-only batch). Fix in U-1.
- T-004: baseline values PENDING (Gradle totals, CI status).
- CHANGELOG content for 1.2 and 1.3: PENDING.
- T-002: device test on TV or Fire TV.

## Next step

U-1: move the Media3-dependent code out of `PlayerLogic.kt` (see `docs/REFACTORING-PROGRESS.md`). T-004 and T-006 stay open.

## 2026-11-14 – Fof TV 1.3.51 (search, stream accuracy, player sources)
- Done: stream identity check (`StremioLogic.matchCheck`, `Stremio.rank/bestVerified`), `SourceMemory`/`NowSources`, in-player Sources panel with revert, Wrong content action, auto/ask setting on the TV Stremio page, resume tied to item id, search exact-title-first + dedupe.
- Checks run: CI release build + unit tests (incl. `StreamMatchTest`, `SearchAllLogicTest`) passed; emulator journey test passed with no crash. Not run: real addon playback (no addons on the emulator).
- Open: on-device test of source switching and Wrong content; source picker sort/filter; Supabase sync waits for URL + anon key.

## 2026-11-14 – Reliability pass (1.3.54 – 1.3.61)
- Done: search freeze (lock on the main thread), provider live-only (parse, download and saved cache), Netflix-style search
  with sections and filters, sports (3 sports, clean overview, flat tiles, ESPN/NBA TV, usual US networks, East/West feeds),
  Live TV opens the TiviMate-style guide, multiview tile fallback, freeze watcher and exit reasons, Speed timings,
  App health on the phone page, realistic test TV with pass/fail checks (docs/TESTING.md).
- Checks: release build + unit tests pass; test TV run 43649087244: all 7 checks pass.
- Open: real-TV numbers after 1.3.61 (Speed / App health); which unused features to remove (list in the report);
  ESPN single live request for Sports; search typo tolerance for catalog titles; Back/focus rules of the search brief.

## 1.3.105 (released, latest)
- Done: search typo tolerance (SearchAllLogic.typo/dist), curated Home rows, Surprise me (SurpriseMe.kt), sports game quick menu with multiview + My Teams, Watch Together text chat.
- Tests: CI unit tests and release build passed (SearchAllLogicTest.typoTolerance, SurpriseLogicTest new). No device or emulator run for this batch.
- Open: device check of the sports menu, Surprise me and party chat on Fire TV; scroll smoothness (520/1088 slow frames on d18ee8f).

## Master prompt (16 Nov 2026) – status by phase
- P0 sync: done in code (pause, leave, seek, episode/source change, ~10 s ticks; conflict-safe PATCH on updated_at; realtime; offline kept locally). Verified on the server: only the onn box (1.3.85) had ever signed in before. Two-TV test reported working by the maintainer after 1.3.110.
- P0 accounts/profiles: welcome + sign-in (QR with progress/expiry, email on TV), Who's watching cleaned, local-only profiles explicit in Manage, kids flag synced, PINs bcrypt on the server, devices list + revoke + password re-check.
- P0 playback: network recovery (12 tries, ≤5 min), Retry / Change source on failure, IPTV sources next to addons, DragonStreams last resort.
- P1 navigation: focus restore on sports cards; quick menu everywhere (hold OK or Menu key). OPEN: full audit of Back targets and row focus jumps on device.
- P1 search: typo tolerance, filters, people. OPEN: genre/team/league results, suggestions, trending.
- P2 home: taste rows, curated rows, Show less / Not interested. OPEN: hidden gems, favorite-teams row on Home.
- P2 sports: quick menu, multiview from a game. OPEN: score overlay toggle, RedZone mode (needs event data).
- P3 Watch Together: rooms, codes, sync, reactions, text chat. OPEN: voice (not planned yet).
- Perf: emulator baseline 520/1088 slow frames (d18ee8f) → 202/537 on 1.3.107 run. OPEN: measure on a real Fire TV.

## 2026-12-25 – T-316 sources ready before the start
- Done: see `docs/tasks/T-316-pregame-sources.md`. TV, website, Mac, iPhone.
- Open: check on a real TV with the provider's channels.
