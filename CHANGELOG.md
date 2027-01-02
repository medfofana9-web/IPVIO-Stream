# Changelog

## Staged, not released — TV test reliability (T-320 follow-up)
- Controlled test uses the existing native sample-library fixture URL; verify the profile screen and collect focus evidence before measuring navigation. Preference setup test now verifies each current step and returns to Home with failure diagnostics. No production runtime changes or release.

## Staged, not released — Controlled TV frame pacing (T-320)
- Home and Sports no longer scan the entire live-channel list for provider prefetch on the UI thread. Leaving the last shelf poster for See all clears its old glide target.
- Added a repeatable baseline/candidate emulator comparison with a fixed catalog and explicit detail-to-poster focus restoration. Android Early Updates remains gated; no change to stable, other platforms, or playback engines.

## Staged, not released — Quieter Lite Home and Search (T-319)
- Lite mode retains compact posters and a bright 5% focus lift; no automatic wide scene preview or dual hero artwork/text transition. OK still opens details, and regular mode retains the original preview and fade. Loading placeholders stay static on Lite or motion off. No duplicate trailer metadata request when trailers are off.
- Search no longer writes screen-wide preview focus state for the inactive panel. Search results, filters and click actions are unchanged.
- This candidate builds on T-318, with no change to desktop/web/phone runtime, sources or player. Tests and real-device confirmation required before release.

## Staged, not released — TV responsiveness (T-318)
- onn 4K / Fire TV: abandoned shelves stop gliding; fast directional presses use the current focus, not last frame's target. Lite glides settle more quickly and the focus lift snaps with a clear bright rim instead of stacked shadow/sheen. Rested previews remain available.
- Sports Arena: selecting a game in the live rail updates only its spotlight item, with cached gradients and a single clipped scale layer for grid cards. Existing sports data and watch/multiview actions remain unchanged.
- Web, Mac, phone, accounts, history, source and player code unchanged. Live release held pending exact-head tests and real TV validation.

## Unreleased – Daily TV reports, 28 Dec 2026
- Sports: the soccer match finder's index of all channel names is now built in the background with the other sports
  lookups, not on the first OK press of a soccer game. After a cold start that press spent 2-4.7 s matching on the onn 4K
  and Fire TV 4K (#345). The start report also shows how long that index took. Nothing changes on screen.

## Unreleased – Nothing cut off at the TV's edges (T-317)
- TV, menu at the top: Home, Movies, Series, Sports rows, the menu bar and the clock keep a 5 % side margin (rows had 1.4 %,
  the bar 2.2 %), and the bar sits a little lower. TVs that crop the picture's edges cut the title, "Play" and the row
  titles (Med, 26 Dec, Samsung TV). The big picture still fills the screen. A side bar layout is unchanged.
- Settings > Customize home shows "Adjust screen" again (its page had lost its menu entry).

## Unreleased – Daily TV reports, 26 Dec 2026
- Playlist loading screen: with Lite on, the logo no longer breathes and the progress streak no longer glides. They redrew
  the screen about 59 times a second for the whole load and kept the main thread 29-41 % busy on the onn 4K box while
  the playlist was read (#358, #359). With Lite off nothing changes.

## Unreleased – Games can be watched before they start (T-316)
- Sports: from two hours before the listed start the big game shows "Watch pregame" (then "Watch live") with its sources
  ready, and OK on its card plays it, so the warmups can be watched. Before, the app waited until ESPN called the game live,
  often ten minutes after the listed time (Med, 25 Dec: Spurs at Knicks, listed 12:00). Same on the website, Mac and iPhone.
- A game no longer leaves "Coming Up" five minutes after its listed start while the score feed still says "scheduled".
- Website, Mac, iPhone: before the start, channels are matched by the TV guide entry at the start (network and team
  channels were left out); the big game turns live by itself while the page is open.
- A channel without a picture before the start is no longer remembered as broken.
- TV: the featured game stays fully visible when its button is selected (its upper half was behind the tabs).

## Unreleased – Premium look, step 4 (T-315)
- Home: the big picture now starts at the very top of the screen and the menu floats over it on a soft dark fade, like the
  Apple TV app (it sat on its own dark band before). The rows start where they did.
- Home: the big picture shows the title's official logo (TMDB) instead of typed text, when there is one.
- Title page: the page takes a soft tint from the title's own artwork; the picture melts into it (read once per picture,
  nothing animates).
- Player: at the end of an episode a "Next Episode" card with the next episode's picture, name and countdown replaces the
  small pill (same timing and auto-play).

## Unreleased – Premium look is the norm
- The premium look is now on for everyone on the TV, website, Mac and iPhone, without switching it on (Med, 25 Dec). The
  switch stays (TV: Settings → Appearance → Customize home; website/Mac: profile menu) for anyone who wants the old look;
  someone who already switched it off keeps it off.

## Unreleased – Poster preview on rest (Premium look, option B)
- With "Premium look" on, resting on a poster for a second opens it into a wide preview over its neighbours: the title's
  picture, title, rating, year, seasons or length, quality, genres and three lines of story. Moving on closes it. On Lite
  it opens at once instead of widening (no animation); Top 10 covers keep their plain look. Website and Mac: the same
  preview beside a hovered or focused poster (not on touch screens).

## Unreleased – TMDB on every TV without setup
- Release builds carry the TMDB key from the repository secret `TMDB_KEY`, so title details, ratings and the streaming
  service pages work on every TV without entering a key. A key typed on a TV still wins. No change until the secret is set.

## Unreleased – Streaming service pages, Netflix-style
- Home → Streaming services → Netflix, Prime Video, Disney+, Apple TV+, HBO Max, Hulu, Paramount+, Peacock, STARZ: each
  opens its own page with rows: Trending Now, Top 10 Movies and Top 10 Series today (with the rank on each cover), New on
  the service, Popular Movies, Popular Series, Critically Acclaimed, and genre rows (Action & Adventure, Comedies, Dramas,
  Crime, Sci-Fi & Fantasy, Thrillers & Mysteries, Documentaries, Animation, Kids & Family). Same on the website, Mac and
  iPhone. Rows load as they come into view and are left out when the catalog has nothing for them (TMDB / JustWatch, US).

## Unreleased – Streaming services open again
- Home → Streaming services: OK on Netflix, Prime Video, Disney+ … now opens the service's page with its popular movies and
  series. Before, OK only added a section below the row, out of view on the TV, so nothing seemed to happen (Med, 24 Dec).
  The tile shows "Loading…" while the list loads; without a TMDB key or with no titles, a line under the row says why.

## Unreleased – Premium look, step 2 (T-315)
- Website, Mac and iPhone (shared renderer): the same "Premium look" switch in the profile menu (off by default, per
  device). With it on, cards grow with a soft shadow, a still sheen and a thin edge; the menu tabs sit in one pill with the
  current tab white; buttons are full pills.
- With "Premium look" on, the title page's episode cards and the Sports game cards (tiles and the grid) get the same focus
  as Home: the card grows above its neighbours with a soft shadow, a still sheen and a thin edge. Nothing changes with it off.
- Player (movies and episodes, Premium look on): title, timeline and buttons sit on one rounded plate (flat translucent fill,
  thin edge, no blur). Live TV controls and all playback behaviour are unchanged.

## Unreleased – Premium look, step 1 (T-315)
- New switch Settings → Appearance → Customize home → "Premium look" (off by default; also on the phone settings page). With it on: the selected
  card on Home grows about 10 % above its neighbours with a soft shadow, a still sheen and a thin light edge instead of the
  white frame; the big picture on Home is taller with a larger title; the hero buttons are full pills; the menu tabs sit
  together in one pill, the selected tab white.
- Speed rules: no blur, no elevation shadows, no endless animation; only the focused card draws the extra layers.
  Test builds start with the switch on, so the CI speed test compares the new look with the current one's earlier runs.
- Nothing changes with the switch off. No stored data changes (new key `premium_look` in the existing flags file).

## Unreleased – TV reports of 20-21 Dec
- Problem reports: a TV waking from standby no longer reports a "freeze" while it was only waiting for the screen to come
  back (TV report #326, Fire TV, 12.7 s around coming back to the app). Real freezes while the app is in use are still
  reported. Nothing changes on screen.

## Unreleased – TV reports of 17-20 Dec
- Live TV tab: the red LIVE badge's dot no longer pulses on Lite TVs or with animations off, so a still Live TV screen
  stops redrawing the whole window about 58 times a second (TV report #320, onn 4K Plus). With animations on and Lite off
  it pulses as before.

## Unreleased – Cinema playback
- Movie and episode controls now sit over a quieter bottom gradient with larger title typography, a white timeline, a single focus surface, and no idle button tray.
- Play, next episode, audio/subtitles and sources remain immediate on TV; Episodes, Watch together and settings live under More. The shared web/Mac/iPhone player retains its supported controls and adds a real episode chooser in More.
- The capable embedded player and native iPhone VLC adopt the same monochrome cinema direction; original provider and system controls remain available where needed.
- Playback handlers, live-channel navigation, resume and source recovery are unchanged.


## Unreleased – Home Option B (calmer hero, quiet Top 10)
- TV Home's big picture: title, details and description sit at the left over a soft dark shade, with Play, My List and a
  round details button. The side cards on the right are gone. The description ends on a whole sentence where it can, and the
  line under the title reads like "2026 · Documentary · 2 h 55 min · ★ 7.9".
- Top 10 row: big quiet outlined rank numbers next to plain posters, with no badges or chips on the posters.
- foftv.com, Mac and iPhone: the same Home. Title in clean type at the left, the same detail line and whole-sentence
  description, a round details button, no side cards, and the Top 10 row with quiet rank numbers in place of the side list.

## Unreleased – Faster sports starts
- A sports feed that hangs is left after about 1.2 s instead of 2.5-5 s, when the next feed of the game already answered a
  short check meanwhile (TV reports #303, #305, #307). The check reads only a few KB, skips playlist links, and runs only when
  the shared login has at least two streams free, so the family stream limit is never touched. Without a working backup
  the old 2.5 s and 4.5 s rules apply unchanged.

## Unreleased – Smoother rows of cards

- TV: Up/Down no longer rebuilds every card in the row you leave and the row you enter (the row-focus dimming only exists outside the clean look), and Left/Right no longer rebuilds the whole row. Looks the same.
- TV: each card in the clean look is one drawing layer instead of two; the Top 10 tag, red strip and progress line draw without their own layers; watch progress and new episodes are looked up once per change instead of per card. Home's big picture no longer fills its area black twice per frame. Looks the same.
- Guest screens on the TV (web view): Left/Right inside a row moves to the next card without measuring every element on the page. Looks the same.

## Unreleased – Faster foftv.com, Mac and iPhone start

- The Inter fonts ship as WOFF2 (about 455 KB for all five weights instead of 1.7 MB), with the old files kept as a fallback. Looks the same.
- foftv.com (gh-pages loader, separate PR): the app's scripts download at the same time instead of one after another, and still run in the same order. Looks the same.

## Unreleased – TV reports of 11-15 Dec

- Live games right after starting the app: the sports channel index is built once instead of several times at the same moment, so the channel is found sooner (#140, #298).
- The update message waits until the screensaver ends instead of opening on top of it (#290, #291, #292), and Home's big picture stops changing underneath the screensaver (#286).
- Release gate: a build older than the one every TV has is no longer reported as "promotion held" (#119).
- Playlist loading screen: the breathing logo and the gliding line animate in the drawing step only, so the screen no longer rebuilds and re-translates every text 60 times a second while a playlist loads (#218). Looks the same.
- Watch party: when the server says our channel is no longer joined ("unmatched topic"), the TV joins again at once instead of waiting 15 s for the watchdog (#216).
- Slow-screen reports no longer send an empty "busy code" sample when the main thread was idle (#231, #260, #261).

## Unreleased – Polished app icon

- Same FOF icon with a red bar, refined: graphite gradient with a soft sheen, heavier pearl-white lettering, a glowing red bar and a small "TV" under it, on the TV launcher, Fire TV banner, Mac and iPhone. Source drawing in docs/brand/fof-tv-icon.svg.

## Unreleased – Movies and TV Shows top section

- Movies and TV Shows use Home's centered top section (title, info line, white Play pill, picks on the right) instead of the slanted one.

## Unreleased – Player, Sports and Library redesign

- Player: calm bottom bar – white timeline and one row of text pills (Pause, Audio & Subtitles, Episodes, Next episode, Sources, Settings).
- Sports: "Sports" title with pills (All, today's sports, Your channels, Live, Schedule, Leagues) and Live Now / Coming Up / Final as grids of the website's game cards, five per row.
- Library (My List tab): one page of rows – Continue Watching, My List, Favorite channels, Recently watched.

## Unreleased – smooth moving everywhere

- The quarter-second glide and pre-built rows now apply across the app: details, Sports, Live TV, browse and category lists, and left/right in every row.

## Unreleased – smoother up/down

- Home, Movies and TV Shows build the rows just above and below the screen ahead of time (no hitch when a row slides in).
- Up/Down now glide for about a quarter second instead of snapping.

## Unreleased – foftv.com and the website's sign-in on the TV (13 Dec 2026)

- The screens now live at foftv.com (GitHub Pages custom domain; the old github.io address forwards there).
- TV Guest opens https://foftv.com/app/#guest and allows foftv.com, www.foftv.com and the old github.io host. Before this,
  the forward from github.io to foftv.com was blocked inside the TV's guest screen.
- TV welcome is the website's sign-in card: red FOF TV wordmark, Sign In (email, password), Guest; "Sign in with your
  phone instead" opens the QR panel. The emulator test build keeps the earlier two-button welcome for the UI test jobs.
- Mac/iPhone: Guests › Copy website link copies https://foftv.com/app/.

## Unreleased – First-time setup for guests (13 Dec 2026)

- On a guest's first sign-in: six quick screens (who they watch with, moods, favorite shows and movies with search,
  sports, teams, subtitles and autoplay). Saved with their guest profile (`fof_onboard`), so it follows them everywhere.
- Their Home gets rows from the answers: Family movie night or Date night, "Because you love …" for two favorites, and a
  row per mood. Their teams are followed; one chosen sport opens Sports on it; subtitles and autoplay follow their choice.
- The guest's profile button opens Edit my picks and Sign out.

## Unreleased – Guests on the TV with the remote (13 Dec 2026)

- TV guest screens: the remote's arrows move between cards and buttons with a clear focus ring, OK opens, Back closes the
  top panel, the player or the title page (on Home it returns to sign-in). The web view's user agent ends in "FOFTV".
- Web players and SportsBite games open in the TV's full-screen web player (`window.FofTV.play`, only the five player
  sites), where OK pauses and plays and Left/Right jump 10 s. The bar above the guest screens is gone (full screen).

## Unreleased – Guest profiles, Picked by Med, faster starts (13 Dec 2026)

- One passcode per guest (`docs/supabase/guest_profiles.sql`): the passcode says who the guest is, and their Continue
  Watching and followed teams follow them on every device. The shared passcode became the guest "Family". Owners manage
  guests under Who's watching › Guests (Library › Your devices on phones); removing a guest signs them out everywhere.
- Share with guests on the owner's title pages; guests see those titles as "Picked by Med" on Home.
- Web players: CineSrc first (fastest to start), then reliability and last start time per device; connections to the
  players open when the app loads; a player that does not answer in 25 s hands over to the next. Sources opens over a
  playing title instead of closing it. Guests get "not available right now" instead of the settings panel.
- Sports: upcoming games within 6 hours show "Starts in 2h 15m".
- Website: Install FOF TV on the Guest screen where the browser offers it; an Add to Home Screen tip on iPhone.

## Unreleased – Web players for everyone (13 Dec 2026)

- Owner accounts now get Vidora, CineSrc, VidLink and VidFast after DragonStreams on every device, with the players'
  own English subtitles. They are on by default; Playback sources turns one off (saved choices are kept).
- TV: the sources panel has a Web players row; when DragonStreams, the other addons and your IPTV have nothing, Play
  starts Vidora by itself. Web players run full screen (`WebPlayers.kt`); OK pauses and plays, Left/Right jump 10 s,
  Back closes. Ad pages that try to take over the screen are refused. Progress inside a web player is not saved yet.
- Guest Sports: the SportsBite player runs without a sandbox (it refuses sandboxed frames).

## Unreleased – One FOF TV with a guest passcode (13 Dec 2026)

- Sign-in now offers Owner (email and password) or Guest (one shared passcode). Guests get the same screens as the
  owner (Home, TV Shows, Movies, Sports, Search, title pages) and play through the external players. They do not see
  My List, profiles, Calendar, Library, DragonStreams, settings, casting or Watch Together, and they never load
  account data. Their Continue Watching stays on their own device.
- Guest Sports: the same Sports screen; a game is matched by both teams to the SportsBite schedule API
  (sportsbite.org/api, no key) and plays inside FOF TV, with Next server. Your Channels and the boxing feed setting stay
  owner-only. Owners still watch through their IPTV.
- The passcode is checked by the database (`docs/supabase/guest_passcode.sql`): 20 wrong tries in 10 minutes lock guest
  sign-in for 10 minutes. The owner sets or changes it in Library › Your devices › Guest passcode. A change signs
  every guest out.
- The separate ChatGPT-hosted guest site is retired. The Mac guest window is removed; the TV's Guest button opens the
  FOF TV screens on the guest passcode.
- Mac: the external players and their styles (`guest.css`) load with the screens. The Mac's own look is unchanged.

## Unreleased – title page, Option A (12 Dec 2026)

- TV title page (Med chose Option A): the poster stands beside the title with a red SERIES / MOVIE tag, the header is
  lower (540 instead of 640), and a tab row under it (Episodes, Cast, Reviews, More like this) jumps to that section and
  puts the focus in it. Episode cards are bigger (420 x 236) and carry an episode tag. Not moved: the Director line
  (still under the buttons).
## Unreleased – Verified household and guest access

- Mac and Android TV check the confirmed account before opening saved profiles. Guests use the private family site with separate invitations.
- Apply docs/supabase/guest_access.sql after the account and household schemas to restrict legacy playlist reads and private account functions.

## Unreleased – FOF TV Web

- Added a standalone browser build with centered artwork, a preview selector, search and per-profile playback settings.
- Added optional sandboxed players, event-based progress and prepared captions. See web/WATCH.md.

## Unreleased – Home rows ready before you reach them (12 Dec 2026)

- TV: catalog rows further down Home are fetched one at a time shortly after Home is up (only lists not cached yet), so
  moving down does not meet a placeholder and a network wait on the same press.
- A catalog row that is still loading keeps the height of a poster row (it was 300 px, so the rows below moved).

## Unreleased – Back returns to the same row and card (12 Dec 2026)

- Fixed: after Back from a title, Home showed other rows where the opened one had been. The "Because you like …" rows
  (and the year of "Timeless Classics") were picked at random each time Home was built; they are now picked once per
  app start and profile (`SessionPicks`).
- Fixed: the card you opened gets the focus back even when its row loads late (tries for 3 s instead of 350 ms), and only
  the card in the row you opened it from (`LastFocus.pendingRow`, `LocalRowId`), not the same title in another row.
- A row that is still loading keeps the height of a poster row, so nothing below it moves when it arrives.

## Unreleased – smaller posters on the TV (12 Dec 2026)

- TV, Lemovie look: 10 / 9 / 8 posters per row (small / medium / large view) instead of 9 / 7 / 5. On the onn 4K five
  posters across were half the screen high. The selected row now settles at 30 % of the height, so a poster row always
  fits the pivot rule (rows taller than 45 % fell back to another scroll rule, which made Down presses land unevenly).

## Unreleased – Lemovie look and a faster Home (12 Dec 2026)

- New look on TV, Mac and iPhone (Med chose Option B, modelled on lemovie.site): pure black, one Fof red, heavy titles,
  slanted buttons, red type tags, row titles with a red slash, posters with a FILM/SERIES tag and the rating.
- TV: the big picture sits at the top of Home, Movies and TV Shows and scrolls away; the rows run on plain black. The clean
  look's full-screen billboard behind the rows and the glow behind every screen are gone (`LmLook.ON`). Rows use posters
  again, and a loaded poster no longer has a filled surface under it. Reason: the emulator perf test showed Home spending
  over 90 % of its time drawing (GPU phase 44 ms median, main thread nearly idle), and the onn reports put about half of
  each slow frame in the graphics chip (#49).
- Mac and iPhone: top bar on the Mac, big picture with slides (opens on what you are watching), Continue Watching, a Live
  Now row of games in progress, Top 10 panel beside the rows on wide windows (a row elsewhere), quick save on posters, and a
  new title page (poster, tabs, About card, cast). No artwork glow and no backdrop blur behind the bar (both repainted the
  window). Rows off screen are skipped by the browser (`content-visibility`).
- Auto reports: the main-thread samples a TV sends after a slow screen ("perf: hot …") were dropped by the report script;
  they now get their own issue ("perf: hot code <screen>").
- Perf test: prints each frame phase (input, animation, layout, record, sync, GPU) and the Home and title page main-thread
  samples.

## Unreleased – sports recovery

- Rank matched sports feeds using recent league playback history. Try a same-game backup sooner after a freeze on Mac and iPhone. Count TV retries only when switching.

## Unreleased – subtitles: exact first, nothing guessed across episodes (9 Dec 2026)

- New: subtitles an addon sends with a stream (Stremio `subtitles` on the stream) are used first, as they are, with no
  syncing (they are made for that file). WebVTT files are converted to SRT.
- Order is now: the stream's own tracks, then subtitles sent with the stream, then online subtitles "made for this
  video" (file fingerprint), and only then other online subtitles checked against the voices.
- Removed: the per-show timing memory (6 Dec 2026). Each episode starts from its own timing; a borrowed timing left
  lines seconds late (8 Dec 2026).
- Timing saved for a video (automatic sync, "Sync to a line" or by hand) is now per profile and synced with the account
  (`fof_subsync_v2` in `SyncLogic.STORES`), so it is right on every TV of the profile. Profile 0 keeps its saved timings.

## Unreleased – daily auto-report fixes (9 Dec 2026)

- Fixed: a live game or channel that had been playing ended on "Could not play this game" when the provider refused one
  reconnect (HTTP 403/404 after 28 min of an NBA event feed, #192). A feed that already played now gets the same few
  reconnect tries as any other dropped connection before the next feed or the message; a channel that never started still
  fails at once. New playback scenario `live-refuse`.
- Fixed: the background game plan reported NBA games as "no channel ahead" while the playlist had their event channels
  (#196, #185-#187): it matched yesterday's channel names unless Sports was open. It now loads today's names first when a
  game within 3 hours has no channel.
- Release gate: builds merged from a pull request were held with "tests not run" because the gate looked for the checks on
  the branch commit instead of main's merge commit with the same app (#119). No visible change.

## Unreleased – subtitles no longer stuck behind (8 Dec 2026)

- Fixed: when the automatic sync couldn't match the voices, an episode kept the subtitle timing borrowed from the show's
  last episode, so every line could come seconds late. Unconfirmed show timing is now dropped and the subtitles fall
  back to their own timing; "Sync to a line" still sets it exactly.

## Unreleased – NBA team channels tied to the real game (8 Dec 2026)

- Fixed: opening a team channel from the provider's team section (e.g. "US: NBA ATLANTA HAWKS FHD") during that team's
  live game left the player with only that one channel under "Other streams", even when the channel was showing another
  broadcast (Flyers hockey during the Celtics at Hawks NBA Cup semifinal on Prime Video). The player now ties the channel
  to the team's live game (`SportWatch.gameForChannel`): the picker shows the game's name and every stream of the game,
  sure matches first, and "Wrong game?" works.
- When the channel's own name or guide says it carries something else, or the game airs only on national networks
  (`SportEvidence.nationalOnly`: Prime Video, NBC, ESPN/ABC, TNT; not NBA TV), the player moves to a feed sure to show the
  game by itself and says so. Team channels alone still never auto-play a game.

## Unreleased – start crash fix, smoother Sports opening (8 Dec 2026)

- Fixed: the app could close right at start on Home ("Reading a state that was created after the snapshot was taken" in
  `AppNav.homeSignal`, auto-report on 1.3.345 that held the early-channel promotion). `AppNav` is now created on the
  main thread at start (`StateWarmUp`), before the frame-metrics thread, freeze watch or source check read
  `AppNav.playing`.
- Sports: the game rows redraw once for all channel lookups that finish within 250 ms instead of once per game (opening
  Sports rebuilt every visible row once per game; freezes #139, #164-#166). No visible change.

## Unreleased – Watch Together made solid (8 Dec 2026)

- One flow: no hidden party opens with every playback any more. A party exists only when someone invites. Join on Home's
  "is watching now" banner joins their party, or – when they have none – asks them: their player shows "Naya wants to
  watch with you · Let Naya join", and their invitation is joined on the asking TV without another question
  (marker "ask:<time>:<profile id>" in fof_presence.avatar, 3 minutes). "Watch from start" became "Watch on my own".
- Same versions: every TV signed in to the account or household is on Early updates by default (a choice made in
  Settings stays). In a party the TVs say hello with their version; an older TV checks for its update and the sheet
  says whose TV is older.
- Sync chip over the picture: "In sync", "Catching up", "Paused together", "Reconnecting …" with a green, yellow or red
  dot. Invitations and asks are checked every 10 s, also in the player.
- Problem reports (AutoReport "watch party: …"): join failures, a guest more than 2 s off, reconnects and why, the
  channel refusing a join, a party with an older version.
- Release check: .github/scripts/watch_party_check.py runs Watch Together end to end against the account service with
  two signed-in sessions (presence and targeted invitation, start, join, realtime join, host pause / skip / play, guest
  control broadcast, version hello, still-loading, chat, renewed sign-in pass, end). release.yml publishes only when it
  passes; watch-party-test.yml runs it for pull requests that touch Watch Together.

## Unreleased – Watch together: invite people who are not online, sheet inside the TV's edges (8 Dec 2026)

- TV: a profile that is not online says why it may look offline ("Fof TV closed or not updated yet") and has Invite too:
  the invitation waits on the host's party and shows when that profile opens Fof TV (on a TV with this version).
- TV: the sheet keeps 72 dp from the right edge (it ran off TVs that crop the picture's edges).

## Unreleased – Watch together sheet: see who is online, invite one person (8 Dec 2026)

- TV: Watch together is a sheet on the right (the picture stays visible) that lists the other profiles on the account:
  online (with the TV they are on), watching something, invited, watching with you, or offline. Each has its own Invite;
  Invite starts the party when needed and invites only that person (marker "invite:<time>:<profile ids>"; "*" for
  everyone, used by Continue with …). An invitation to you shows Join in the same row.
- TV: online without playing – every 30 s outside the player the TV keeps this profile's presence row (no title), so
  people on Home show as online. Home's "is watching now" banner and the Join list use only rows with a title.
- TV: party controls in one quiet row (Ready check, 3 · 2 · 1, Back 10 s, Chat, Leave / End for all); reactions and the
  message field only with Chat; the code only behind "Invite another account". Calmer type, one bright focused button.

## Unreleased – Watch Together: every TV controls, real sync, no code (7 Dec 2026)

- TV: any TV in the party can pause, play or skip and every TV does it too (realtime broadcast to the host, which
  applies it and shares the new state). The host can turn this off ("Everyone can pause and skip").
- TV: guests stay within about a quarter of a second of the host: gaps over 2 s are a seek, smaller gaps are closed by
  playing up to 8 % faster or slower for a few seconds (no jump, same pitch). Before, gaps under 2.5 s were never fixed.
- TV: wait for everyone – when a TV is loading, the others pause ("Waiting for Naya …") and all start again together
  after a 3-2-1 countdown. A TV still loading after 25 s is no longer waited for. The host can also start a 3-2-1 by hand.
- TV: next episode together – when the host's episode changes, the party moves with it and the guests' players switch.
- TV: no code on the same account – the player panel says everyone on the account joins from Home; Home checks every
  15 s (was 30 s) and the party shows up right after it starts; Join a watch party lists the account's parties as
  one-press buttons above the code pad (codes stay for other accounts). Join works even when the title is not in the
  guest's playlist.
- TV: hand off host – when the host leaves and another TV of the same account is in the party, that TV becomes the
  host and the party goes on ("End for everyone" ends it).
- TV: stay in after a restart – a TV that was in a party with its player open in the last 10 minutes rejoins it when
  Home opens; a guest's title opens again at the host's spot.
- TV: live – guests keep the host's distance from the live edge where the stream can seek.
- TV: Send invite – a party started from the player (or "Send invite" in its panel) invites the other profiles on the
  account: their TV shows "Med invited you" with Join on any screen within about 10 s (in the player: a short note, and
  Join in Watch together). "Not now" closes it; a new invite shows again. The quiet party every playback opens does not
  invite. (Marker in the unused fof_presence.avatar field, no database change.)
- TV: Ready check – the host asks, every TV pauses and shows "Ready?"; when everyone pressed I'm ready, 3-2-1 and play.
  The host can start without waiting.
- TV: Back 10 s for everyone ("Did you see that?") in the Watch together panel.
- TV: Continue with … – the title last watched in a party (last 14 days, not finished) shows on Home; Watch together
  opens it at that spot and invites the others again.
- Phone remote: pause, play and skips from the phone go through this TV's player, so in a party every TV follows.

## Unreleased – subtitles that fix themselves (6 Dec 2026)

- Subtitle timing is remembered per show: once an episode's timing is set (automatic sync or "Sync to a line"), the
  next episode from the same stream host with subtitles of the same release starts with that timing. The automatic
  sync still checks it, and a quick check after 40 s confirms it when the voices agree (within 0.5 s).
- Foreign-language lines (Spanish, Italian … in an English show) are lined up with the full subtitles in use and get
  the same timing correction; before, they were drawn untimed and came early by the whole correction.
- More "foreign dialogue only" files are accepted: besides exact and same-release files, the best other English ones
  are tried and used only when at least four lines (and 80 %) line up with the full subtitles at one clear shift.

## Unreleased – Watch Together stays connected (7 Dec 2026)

- TV: a guest's TV no longer stops following the host partway through a movie. The party's live connection used the
  sign-in pass from when it opened and was closed by the server once that pass expired (within an hour), with no
  error, so pauses and seeks stopped arriving. The TV now hands the connection its renewed pass, rejoins when the
  server closes the channel, and as a safety net reads the party again when a playing host has sent nothing for 15 s
  (60 s while paused). A state read again is followed at its real age, so the guest does not jump back a few seconds.
  Reconnects are limited to one every 5 s.

## Unreleased – HdHub and Pengu removed (7 Dec 2026)

- TV, Mac, iPhone and website: the HdHub and Pengu addons are removed for good. Each TV drops them from its addon list
  on start and the account's list follows; a list from another TV or the account cannot add them back, and their
  streams (also when another addon passes them on under those names) are never offered. Movies and shows now come only
  from DragonStreams, then your IPTV.

## Unreleased – Fof TV website plays through the Mac (7 Dec 2026)

- Mac app (shell 13, 0.7.0): a web relay (`desktop/relay.js`) runs while the app is open. It passes IPTV and addon
  streams through with CORS, rewrites HLS playlists so every segment follows, and remuxes .mkv/.avi with ffmpeg (video
  copied, Dolby/DTS sound to AAC) from any start second. A Cloudflare quick tunnel (no account) gives it a public https
  address; the address and a random key are saved in the account settings (`fof_account_config.settings.web_relay`)
  and refreshed when they change. Requests need the key; home-network and loopback addresses are refused. The Mac
  stays awake while the website is playing through it. ffmpeg and cloudflared are bundled per architecture
  (`desktop.yml`).
- Website (the web app): finds the Mac's relay at sign-in and when the tab comes back. With it, Live TV, Sports
  channels and your IPTV's movies and shows work, and addon files the browser cannot play are remuxed by the Mac. The
  player keeps the real timeline for remuxed files (length from the Mac, a seek restarts from that second); resume,
  subtitles and source failover use the real position. Without the Mac, the website works as before and Live TV says
  to open Fof TV on the Mac.
- Mac app, iPhone and TV: no change in how they play.

## Unreleased – daily auto-report fixes (7 Dec 2026)

- TV: the player no longer builds Media3's loading spinner, which it never shows; loading it froze the screen for
  part of a 5.7 s stall when a Fire TV opened a channel right after start (#148, #147). No visible change.
- TV: start reports now note when the "All streams are in use" message was open, so a slow start caused by the
  family stream limit can be told apart (#142).

## Unreleased – Sports and Settings polish, performance (6 Dec 2026)

- TV: Movies / TV Shows genre buttons in the clean look (the default) are now the red-underline text tabs; the earlier
  change only reached the classic look.
- TV, Mac and iPhone: Sports tabs and the sport filter are text tabs with the red underline. Game rows are calm dark rows
  with team logos, scores right-aligned and a quiet red dot for live games; the focused row turns white and lifts. The
  big picture's scoreboard shows the scores. Pinned channels match.
- TV: Settings (two-pane) has calmer type, sentence-case section names, and iPhone-style green switches whose knob
  slides.
- TV performance: title cards no longer run a position callback on every frame while Home scrolls up or down
  (`billboardFocus` uses `onPlaced`). When a screen was mostly slow, the TV now samples the main thread for 8 s and
  sends the busiest code with the report (at most once per screen every 30 min), so slow Home frames on the onn and
  Fire TV can be traced to their cause.

## Unreleased – series page polish, layout C refined (6 Dec 2026)

- TV, Mac and iPhone: seasons are a single row of text tabs with a red underline under the season shown, instead of
  filled pills (on the Mac, 50+ seasons wrapped into several rows). The remote focus adds a soft glass capsule.
- TV: the page uses TMDB's text-free backdrop when there is one, so a show's wordmark painted into the default backdrop
  no longer appears next to the title logo. The backdrop fades in.
- TV: hero buttons are soft glass with a hairline edge instead of flat grey; Play/Resume is a little brighter. Only the
  focused button turns white (Home buttons share this look).
- TV, Mac and iPhone: episode cards have rounder corners, lift smoothly on focus, shimmer while episode info or the still
  loads instead of showing a grey box, and stills fade in. Progress bars use the same red as the season underline.
- TV: "You Might Also Like" posters no longer carry a SERIES/MOVIE tag.
- TV: Home's big picture runs edge to edge and melts into the page instead of sitting in an inset card; the slide
  indicator is a row of thin white lines.
- TV, Mac and iPhone: Movies and TV Shows show genres as text tabs with the red underline ("All" first; on the TV the
  area's lists follow after a thin rule), replacing the "Genres" menu and the outlined buttons.
- TV, Mac and iPhone: "Who's watching?" has a soft wash of the focused profile's color instead of the poster wall,
  a small FOF TV kicker over the title, and a white ring with a gap around the focused circle.
- TV, Mac and iPhone: shows with more than 12 seasons get an "All N seasons" button that opens a grid of every season
  (episode count, watched share, red line on the season shown), so any season is two clicks away.

## Unreleased – problem reports from 5-6 Dec 2026 (#121-#129, #116)

- TV: a memory trim at start could freeze Home for 6 s while the channel list was being grouped by quality in the
  background (`LiveBundleLogic`, 4,692 channels on a Fire TV, #129). The trim no longer waits for that work.
- TV: the screensaver no longer reports "freezes" while the TV goes dark: a stall on the screensaver or in the
  background in which the main thread was mostly waiting for work is not reported (#121-#127). Stalls while someone
  uses the app, and stalls busy in the app's code, are still reported.
- TV: "slow playback start" reports now say the kind of stream, how long it took, whether it was a Resume, and the
  last steps (#116 had only the label).

## Unreleased – Android TV playback and subtitles

- Live playback limits automatic reconnects and can move to another feed for the same channel or game. A feed that plays again for 10 s after a reconnect gets its full budget back, so channels whose provider drops the connection regularly keep playing. Movie and episode recovery resumes at the current position.
- Movies and episodes default to English subtitles. Saved preferences still apply. The player checks embedded tracks before searching OpenSubtitles.
- Concurrent requests for the same addon lookup share the in-progress work. Addon stream requests have a 30 s deadline (long enough for DragonStreams' slow answers) and are canceled when their owning lookup closes.
- Playback reports include first-frame timing and more context for repeated buffering. Playback test logs omit stream addresses.
- Automatic playlist refresh waits for playback to finish. Startup and recurring activity tasks are canceled when the activity closes.
- Online subtitles are drawn by the app with their timing applied on screen. Timing changes, "Sync to a line" and the automatic voice sync no longer reopen the video, so the mid-movie rebuffer when the auto-sync finished is gone. Remembered timings still apply.
- Online subtitles in the wanted language (and English) are looked up while the video starts, so when the stream has none built in they can be switched on about a second after the picture instead of after a separate download.
- After a second stall in a movie or episode, the player waits for more picture before playing on (4 s, then 8 s) during that same playback instead of only from the next one. The memory cap per device is unchanged; live channels are unaffected.

## Unreleased – DragonStreams is the main source for every movie and show (5 Dec 2026)

- TV: DragonStreams MP4 links were held back as "verify content" and never started by themselves, so Play went to Your
  IPTV whenever DragonStreams only had MP4 copies. They now start like any other DragonStreams link; Your IPTV is the
  fallback when DragonStreams has nothing (other addons after that). A copy of another title still never starts by
  itself, and "Wrong video? Report it" still sets a bad copy aside.
- TV: the player's Sources panel asks the addons again when it opens and adds what they find. Play can start before
  DragonStreams answers, and the panel then showed only Your IPTV ("1 source", Power S3 E4).
- Mac, iPhone and web: Play waits up to 12 s for DragonStreams (was 8 s), as on the TV.

## Unreleased – Mac, iPhone and web: DragonStreams found by its name again (4 Dec 2026)

- Play waited for DragonStreams only when its link contained "dragon". DragonStreams now answers from a link without
  that word, so Play started Your IPTV first (Power S3 E4 opened a provider MKV with no sound on the Mac) while
  DragonStreams had 2 copies ready. Addons are now recognised by the name in their manifest too, so DragonStreams is
  first again. The TV app already used the manifest name.

## Unreleased – Start reports count the switch to another live feed (4 Dec 2026)

- Problem reports: when a live channel's first feed sends nothing for 3 s and the player switches to another feed of
  the same channel, the start report now shows that time as "failed feeds" instead of leaving it out (#111). Nothing
  changes on screen or in playback.

## Unreleased – No false freeze reports when the TV goes to standby (3 Dec 2026)

- Problem reports: a "freeze" is no longer reported when only Android's own work blocked the app while it was going to
  the background (TV standby, another app): 7–12 s of `trimMemory` / `destroyHardwareResources` or an idle main
  thread were filed as freezes on the Sports page and held early-channel builds (#103, #104, #105). Freezes that show
  the app's own code are still reported, in front or not. Nothing changes on screen.

## Unreleased – TV layout made for the TV again, premium finish kept (2 Dec 2026)

- Menu: back to the slim rail on the left (one time), as on Netflix and Google TV. Press Left and it opens with labels
  on a dark panel; closed, it is a soft fade so the picture runs under it. Top or right stay in Settings. Decided by Med:
  the centered top bar was the Mac app's layout.
- Title pages: the big picture runs edge to edge and fades into the page instead of sitting in the Mac's rounded card.
- The time is back at the top right next to the bell (Settings switch "Show clock" still turns it off).
- Row and section titles are larger and brighter for reading from the couch.
- Unchanged: the Mac, iPhone and web look; yesterday's quieter mark, honest title info, no text symbols, the soft
  focus spring, and every smoothness fix (one cached picture layer, Lite mode, the player changes).

## Unreleased – Smoother Sports page, no endless loading line on live TV (2 Dec 2026)

- Player: the red loading line appears only after the picture has waited 600 ms. Live channels pause for a moment
  again and again, and the line's animation then kept the TV drawing every frame for hours during a live game (#80, #89).
- Sports page: the game lists are sorted once when the games change, not again on every move of the highlight (#91).

## Unreleased – Addon check: "too many requests" is not a broken link (2 Dec 2026)

- The daily addon check and the Continue watching check no longer count an addon server's "too many requests" answer
  (HTTP 429) as a link that does not open: it was reported as a broken addon (#99, 111477 stremio) and put those links
  last for Resume for 6 hours. Such a link is now left unjudged and the check asks that server nothing more this round.

## Unreleased – Premium look on Mac, iPhone and web (1 Dec 2026)

- Apple-style finish: system font, pill buttons, frosted-glass bars, sheets, toasts and player controls.
- Menu: a centered top bar on the Mac; a floating glass tab bar on phones with five tabs (Home, Sports, Live TV,
  Library, Search). Library holds Movies, TV Shows, My List, Calendar, Downloads, sharing and profile switching.
- One drawn icon set replaces text symbols and emoji.
- Only real information on titles: the made-up "% Match" score and the fixed "HD" tag are gone; Play says
  "Resume S1 E4" when a show is started. "Continue Watching for <name>" is now "Up Next".
- TV: the menu moves to the centered bar at the top (one time; left or right stay in Settings), just the FOF mark
  beside it; no "% Match"; no star or note symbols in Sports, Multiview and Dual view.
- Sign in (Mac, phone, web): glass card, soft fields, white pill button.

## Unreleased – Player opens without the hidden control bar (1 Dec 2026)

- The player no longer builds Media3's hidden control bar when it opens; it shows the video and subtitles as before.
  Opening a title froze for 2.7-3.0 s on the Fire TV right after a restart (1.3.298 and 1.3.309; this freeze held
  1.3.309 on the early channel, #81).
- Problem reports: the hourly report job now reads every report since its previous run instead of only the last 2 hours
  (GitHub ran it only every 6-9 hours, so reports were lost, among them the freeze above).

## Unreleased – Lighter preview pictures, caption count in reports (29 Nov 2026)

- Sports and Live TV previews, Multi view tiles and the second picture no longer build a hidden control bar for every
  picture; they show only the video (#92: the Sports page froze 2.9 s while one was built).
- Reports of a player that keeps drawing with no key pressed now say how often the subtitles changed, to tell live
  captions apart from other causes (#80, #89).
- Lite TVs (3 GB or less): plainer Home and TV Shows for smoother scrolling (decided by Med): one fade over the big
  title picture instead of two, wide cards with a dark strip behind the title instead of a gradient, and the
  "Our pick for tonight" picture painted once instead of on every frame (#49, #56). Other TVs look the same.

## Unreleased – Fixes from the TV reports (29 Nov 2026)

- Player: the close-game card no longer rebuilds itself on every frame while its countdown runs (#85, #93).
- Sports: favourite-team checks no longer run text patterns on every redraw of a game card (#88, #91, #92).
- Title page: sorting the sources checks each source once, not on every comparison (#83 froze for 3.7 s).
- Player source list: a stream listed twice no longer closes the app (#84).
- Freeze reports: a sample that only shows the watch's own heartbeat is no longer reported as a freeze (#94).

## Unreleased – A confirmed DragonStreams copy takes over when the first copy fails

- When a movie or episode's first copy does not start, the next copy can now be a DragonStreams MP4 link whose file name
  confirms the title, as Play already allowed. Before, such a copy was skipped and the app said "No working source" (decided
  by Med, 29 Nov 2026). Unconfirmed DragonStreams MP4 links still need your choice in Sources.
- Release checks: every speed-test check counts again (five had been skipped), Home's first card after a restart is
  measured on any card, and a failed playback scenario shows its whole log.

## Unreleased – Right game, no score spoilers, one-press Resume (Med's Mac audit, 28 Nov 2026)

- Sports (TV and Mac): only feeds that name both teams (and the game's day when dated), a guide entry naming the game,
  a hand pick, or the network ESPN lists for the game start by themselves. A team channel or a learned team pick alone
  no longer plays automatically; it stays in "Other streams" / the game's source list, labeled.
- Sports (TV and Mac): feeds naming both teams are tried before the network channel. A feed that does not start or
  freezes moves to the next feed of the same game, at most 4 on the TV and 3 on the Mac, never to another game.
- Mac: when every feed fails, the player says "The matched feed for this game did not play" with Retry and
  Choose a channel. The source sheet tells "playlist not loaded" apart from "no reliable match". An older player engine's
  error can no longer act on a newer start.
- Score spoilers (TV and Mac): the in-player score is off by default. When it is on, it shows only the game playing
  now and stops on Back, a new channel, an episode or a movie; late answers cannot bring an old game back. TV: score,
  final and close-game popups are hidden inside playback unless they are about the game on screen and the score box
  is on; Multiview tiles show the matchup without the score unless it is on. Mac: the switch is "Score in player" on the
  game's sheet.
- Mac: a Continue Watching card resumes at once (same episode, saved spot, fresh sources); Details sits on the card.
- TV: Back while Resume is finding a fresh stream cancels it (a late answer no longer starts playback).

## Unreleased – Search results really start at the top; no early "does not start"

- A movie whose first source hangs no longer shows "This stream does not start" while the app is still asking the
  addons for another copy; it waits for their answer and plays the next copy.

- While you type, the results stay at the top as they come in. Playlist channels arrive at once and movies and shows from
  the internet a moment later, above them; the list used to keep the channels in view, so the best matches were above
  the screen and had to be scrolled to. Moving into the results with the remote still scrolls as usual.

## Unreleased – Subtitles in time without touching anything

- Subtitles inside the stream (also ones named only "SDH" or "CC") are used first and turned on by themselves;
  online subtitles are loaded only when the stream has none in the wanted language.
- Online subtitle timing is no longer carried from one episode to the next (each episode's file has its own delay; a
  26 s delay from one episode put the next one half a minute off). It is kept per episode and source.
- Automatic sync works with Dolby sound: while online subtitles are lined up, the app decodes the sound itself
  (FFmpeg) instead of passing it to the TV, so it can hear the voices. Back to passthrough with the next video.
- First sync try after 75 s, used when the match is already clear; otherwise after 150 s as before.
- Shorter notice when online subtitles are turned on ("English subtitles on").
- Subtitle rows show their language: "English (SDH)", "Spanish (SDH)" instead of two rows called "SDH"; rows never
  repeat the same name.
- The picture stays on screen while subtitles are added or re-timed (no black screen).
- "Ends at 8:02 PM" in English (it showed the German "Endet um").
- Detail pages without a TMDB key show Cinemeta's description instead of the "add a TMDB API key" tip.
- "Your IPTV" sources show their quality (or "IPTV") instead of "—".
- A movie or episode copy whose picture freezes for 10 s while the sound runs on is left for the next fitting copy.

## Unreleased – New search look

- Keyboard: A–Z in order in a compact block, with clear key boxes; numbers and symbols behind "123", special letters
  behind "äöü"; Space, phone, voice and Clear in the last row.
- Recent searches sit as a short list under the keyboard (with an x to remove each) instead of above the results.
- Tabs show how much each holds ("Movies 12 · TV Shows 8 · Live TV 3"); the open one is underlined in red.
- The best match is a large picture card (kind, title, year, genres, length) with the next two matches beside it.
- Every poster in the results has its title and year under it; each row shows its name and count first and
  "View all" at the right.
- On TV: larger channel logos on a light tile, "until 7:30" for what is on now, and a bar showing how far it has got.

## Unreleased – Search: results from the top, fitting channels, clean recent searches

- Every new search shows its results from the top. Typing on the on-screen keyboard used to leave the first row half
  hidden under the filter buttons.
- Words are matched from their start: "law" finds Lawless, Family Law and Law & Crime first. Live TV no longer fills
  with channels that only contain the letters inside a word (a game channel with "Delaware" in its name).
- Recent searches keep whole words: opening Inside Man after typing "inside m" keeps "inside man", and half-typed
  fragments such as "dipl" are no longer saved. Fragments already in the list stay until removed with the small x.

## Unreleased – A source that stops mid-show no longer leaves a black "reconnecting" screen

- When a movie or episode's source stops sending in the middle (a provider that drops a 4K file, #82) while the TV's
  internet works, the app now tries that source twice, checks that the internet itself answers, and then continues
  with another copy (another quality in the playlist, or your Stremio addons) at the same spot, within seconds.
  Before, it kept showing "Connection lost – reconnecting …" on black for minutes as if the internet were down.
  A real internet outage still waits for the connection and resumes the same source, as before.

## Unreleased – Subtitles from the internet line up with the voices more often

- The automatic subtitle sync now listens for voices the way films are mixed: only the voice range of the centre of
  the sound (the centre speaker of 5.1, or what both stereo sides share), so music and effects no longer count as
  speech. It lines up the starts of the lines with the starts of the voices, listens for 2½ minutes instead of 75 s and
  picks the version that fits best. In an offline test with real speech over music it found the right timing (within
  0.15 s) about five times as often as before, and it never applied a wrong timing. When it is not sure, it still
  leaves the timing alone and says so ("use Sync to a line").

## Unreleased – Screensaver on budget TVs, no false freeze reports after standby

- Screensaver on Lite TVs (onn 4K Plus, Fire TV): the picture changes with a cut instead of a fade, which those boxes
  drew at a few frames a second (#78).
- Problem reports: when Android pauses the app in the background (TV standby), the pause is no longer reported as a
  freeze of whatever the app runs first when it comes back (#77).

## Unreleased – Dead code removed (no visible change)

- Removed code nothing in the app calls anymore: old screen pieces replaced by the redesign (SectionHeader, EpisodeRow,
  SeasonEntry, PickerBackdrop, ClockPill, SearchPill, SpotlightKicker, WideCard, PEndsAt, LiveGameCard, FeaturedPanel,
  HubNewsRow, MatchCard, MBtn, PosterGrid, the old Stremio home rows), the unused SportNews loader, unused helpers
  (AppUpdate.autoCheck, IgnoredGroups.setMany/groupKey, LiveTimeshift.spanMs, PlaylistStore.bySource, SportHome.setBugOff,
  Stremio.allCatalogs, TmdbRows.trendingOf) and unused values. The title page no longer works out an artwork color it never
  showed. Mac/phone: unused gameHtml removed.
- Kept on purpose: test-only helpers, the manifest receiver, account sync calls, test hooks, design tokens,
  PlayerScreen (protected core).

## Unreleased – Dead channels known at once, fewer forced closes, Continue watching on the home screen

- Live TV: a channel the provider does not send no longer spins and reconnects for ever. After 3 s without a picture
  another quality of the channel is tried; after 8 s the app says the channel is not sending a picture right now, and
  Up/Down still change channels.
- TVs with 3 GB or less (Fire TV, onn 4K): memory limits now match what Android lets the app keep, so it is no longer
  closed in the middle of watching. A very large playlist asks for fewer languages on those TVs.
- Google TV / Android TV: your Continue watching titles also appear on the TV's home screen; choosing one resumes it.

## Unreleased – Skip intro that hears the theme

- The app now recognises a show's intro by its sound: after two episodes of a season (or one, when an intro database
  knows its times) the next episodes show "Skip intro" by themselves as soon as the theme starts, and OK lands where
  the theme ends. Only a small sound fingerprint of the first minutes is kept on the TV, never the sound itself; it
  does not work when the TV sends Dolby sound straight to a soundbar or receiver.
- Right after a Skip intro jump, "Skip more +10 s" takes OK for a few seconds, for intros longer than the jump; the app
  remembers how far you went.

## Unreleased – Skip intro on every show

- Early in an episode whose intro times are unknown, the controls open on "Skip intro" (press Down, then OK). It jumps
  60 s the first time; nudge with Left/Right if needed, and the app remembers the show's intro length, so later
  episodes land right after the intro with one press. Remembered per profile and synced to your other TVs.
- More episodes get exact intro times automatically: SkipDB is asked when TheIntroDB has none, and a known intro on one
  episode sets the jump for the whole show.

## Unreleased – New player controls and panels

- Cleaner control bar: plain white icons without circles; the button you are on turns white and shows its name right
  under it. Play controls in the middle, options (Audio & Subtitles, Episodes, Sources, Watch together, Settings) on the
  right. The times and when the episode ends sit on the progress bar's line.
- Subtitles move up while the controls show, so they no longer run into the buttons.
- Every panel has the same look (dark, opaque, white focus).
- Audio & Subtitles: Timing, Sync to a line and the subtitle style are under "Adjust subtitles".
- Sources: the three best first, "Show all" for the rest.
- Episodes: a row of episode cards along the bottom, with the season above; the picture stays visible.
- Settings: the six things you change while watching, the rest under "More settings".

## Unreleased – Smoother Calendar, screensaver, player and Home; faster switch from a dead sports feed; less memory

- Calendar opens without freezing: finding your followed shows and movies in the playlist runs in the background (#72).
- The screensaver no longer draws the whole Home screen underneath every frame (#53).
- A dead sports feed that sends a few bytes and then nothing is left after 2.5 s, not after up to 7.5 s (#62).
- The player no longer redraws the whole screen on every position update while you watch (#50).
- Lite (TVs with 3 GB or less): the big picture changes without a crossfade, as Lite promised; the background colour
  change takes 300 ms instead of 900 ms on every TV (#49, #56).
- Less memory on TVs with 3 GB or less: picture cache 40 MB (24 MB on 1.5 GB boxes), video buffer at most 40 MB, and old
  playlist copies are let go after a playlist reload or when Android asks for memory (#55, #68).

## Unreleased – Subtitles that line up by themselves

- Subtitles made for exactly the file you play are found by its fingerprint (OpenSubtitles' video hash: the file's size
  and its first and last 64 KB, read with two small requests) and come first, marked "made for this video".
- Otherwise the app listens to the first 75 s after the subtitles are added and lines every version up with the voices
  (delay and frame-rate stretch) and switches to the one that fits best: "In sync with the voices" in Audio & Subtitles.
  Sound sent straight to the TV (Dolby bitstream) cannot be heard by the app; then Sync to a line remains.
- The timing found for an episode (automatic or by hand) is used for the show's next episodes from the same source.

## Unreleased – Sports page no longer freezes

- The Sports page found your pinned channels (ESPN, NBA TV …) by checking every channel of the playlist on the screen's
  own thread, with the name patterns built anew for each channel. On big playlists that froze the page for seconds
  (auto-reports #71, #73, #75). The patterns are built once, and the lookup runs in the background.

## Unreleased – New Audio & Subtitles panel, subtitles in sync

- Audio & Subtitles is a panel along the right edge (design A): audio on top, subtitles below with plain names
  ("English · best match", "English · version 2"), More languages, Timing right on its row (Left earlier, Right later)
  and the subtitle style. It never runs off the screen, and the control bar is hidden behind it.
- "Sync to a line": the next line of the subtitles is shown; press OK when the voice says it and the timing is set
  exactly, also when the subtitles are many seconds off.
- Subtitles made for another frame rate are stretched to the video's (they no longer drift further off every minute).

## Unreleased – Subtitles in step with the voices

- Online subtitles made for the same release as the playing video come first: same frame rate (a subtitle for 25 fps
  drifts further off a 23.976 fps video every minute), same source (Blu-ray, WEB, HDTV, DVD), same release group and
  resolution.
- English subtitles for every movie and episode that OpenSubtitles has them for: when the stream has none, they are
  found and downloaded in the background after the start and offered as "English · online" in Audio & Subtitles (one
  press). They turn on by themselves only when the subtitle settings want them.
- Audio & Subtitles → "Subtitle timing" (with online subtitles): earlier or later by 0.5 s or 0.1 s until the words
  match the voices; the picture pauses for a moment when it changes.

## Unreleased – Find subtitles online

- Audio & Subtitles → "Find subtitles online" (movies and episodes): every language OpenSubtitles has for what is
  playing, with how many each; your subtitle language first. Pick one and it loads at once (up to three versions, in case
  one is out of sync); languages added before stay in the list, and the choice is remembered for the next episode.

## Unreleased – Faster Home with the background glow

- The background glow is painted as one small picture stretched over the screen when its colors change, instead of the
  background plus two full-screen gradients on every frame; the screen behind the app is no longer filled as well. Home on
  the test emulator: 150 ms per frame before, 109 ms now (the glow itself stays as it was).
- Speed test baseline set to today's Home (109 ms) so later changes cannot make it slower; Home is still slower than
  before the wide cards of 25 Nov (44 ms) and is the next thing to work on, with the reports from the TVs.

## Unreleased – More checks before an update reaches every TV (T-012)

- Closed by Android for memory while Fof TV was in the background (the TV's own screensaver or another app in front)
  is normal and no longer shows "Fof TV closed unexpectedly"; it is still recorded for the memory test.
- Emulator tests now also cover episodes, live channels (a dropping connection, quick zapping) and an hour of use with
  memory measured; a build reaches every TV only after these, the playback test and the speed test passed.
- One-tap rollback of the TV app (GitHub Actions), and instant alerts for crashes, freezes and streams that do not start.
- Found by the new speed test: Sports froze for over 10 s and the app closed, because every game row matched the whole TV
  guide while it was drawn. Rows now show the last result at once and refresh it in the background; guide matches are
  remembered between the minute-by-minute refreshes.
- Resuming an episode no longer stops at "Could not load episodes" when the episode list cannot be loaded: the sources
  of the saved episode are looked up anyway.

## Unreleased – Playback safety net (T-011)

- A source that did not start (or, when resuming, cannot jump to the spot) is tried after the others for 6 hours; Play
  no longer starts it first just because it played before.
- In the background (only while nothing plays) the TV checks the sources of Continue watching every 15 minutes, so
  Resume starts one that works and starts at once, and checks every addon once a day ("addon: …" report when an addon
  finds nothing, its links do not open, or it cannot seek). Only addon links are opened, never the provider or debrid.
- New emulator test of misbehaving sources on every change; a build reaches every TV only after that test passed and the
  early-channel TVs reported no crash, freeze or stream that did not start.

## Unreleased – A movie whose first source does not start keeps trying the addons

- Resume (and Play) with one-click starts the source that played before at once, often the provider's own copy, before
  the addons have answered. When that copy did not start, the list of other sources was still empty and playback gave
  up with "This stream does not start" (Inside Man, report from 1.3.280). The addons are now asked again and the next
  fitting source starts at the same spot.
- A source that is still downloading (bytes arriving) gets up to 30 s instead of 6 s before the next one is tried: a
  resume far into a file on a server that cannot jump to the spot has to read up to it first (DragonStreams played
  Inside Man from the start but not on Resume).

## Unreleased – Subtitles from the internet

- Movies and episodes whose stream has no subtitles in your subtitle language get them from OpenSubtitles (free
  Stremio addon, no account) shortly after playback starts, following Settings > Subtitles (always on, or only for a
  foreign audio track; nothing when off or turned off by hand for the title). Up to three are added as "Online 1–3" in
  Audio & Subtitles, so another one can be picked when the first is out of sync. Only the IMDb id, season and episode
  are sent; the files are kept in the app's cache. The stream reopens at the same spot once (a moment of buffering).

## Unreleased – Resume a movie from an addon source

- "Resume" on a movie's page (and Continue watching for provider movies) played the addon link saved last time. Those
  links expire, so it showed "Connection interrupted – retrying (1/3)…(3/3)", "Trying another copy" and fell back to the
  title page. Resume now asks the addons for a fresh link (the source picker starts the best verified one) and continues
  at the saved spot; a movie saved from the playlist still uses the playlist's current address.

## Unreleased – More detailed automatic problem reports (T-010)

- Freezes and crashes carry the raw code location; the hourly report job turns it back into source lines with the
  release's mapping file. Freezes are followed until they end (length, where the time went, most common place).
- Slow-screen reports say how many frames were drawn while nobody pressed a key, where in the screen the slow frames
  were (title page, settings, search), the display mode, Lite/Motion/clean look and memory. A still screen that keeps
  drawing is measured once and reported as "idle-draw" with the code that keeps it busy.
- Playback errors name the error code, HTTP status, kind of stream (e.g. "live xtream ts", never the address), format
  and failovers; low-memory closes include memory and screen from just before; all problem reports list the last steps.
- Issues are grouped without line numbers and keep a "Versions seen" line, so a fix shows as versions that stop reporting.

## Unreleased – Welcome screen crash and Sports freeze from the auto-reports

- Fixed a crash on the welcome (profile) screen on the onn 4K (auto-report #63): the account sync could create the
  profile-picture state on a background thread while the screen was drawn. That state is now created at app start.
- Sports no longer sorts the whole TV guide on the main thread once a minute (Fire TV freezes in Sports, auto-reports
  #64–#66); the guide shows are sorted in the background.

## Unreleased – Freeze and screensaver fixes from the onn 4K reports

- Backup fonts (Turkish, Greek, Cyrillic, Arabic letters, flag emoji) load in the background at start: the first draw
  of such a name froze Sports for over 2 s on an onn 4K (freeze report inside text drawing).
- Screensaver: a short fade and a still picture on every TV (the onn 4K Plus reported 99–100 % slow frames, 76–81 % GPU,
  for as long as it sat idle).

## Unreleased – Sports overview: no row jumps, no repeated games, full team names, dimmed page behind the menu

- The same game in Top 10, My teams and Coming Up shared one focus key, so restoring focus could land on its copy in
  another row (the page jumped between rows). Each row now has its own keys; Back still returns to the card you played.
- The page scrolls with the focused row settling at the same height each time (one row per press).
- My teams no longer repeats games already in Top 10.
- Long team names on game tiles get a smaller size instead of being cut ("BARCELONA", not "BARCELO…").
- The open side menu dims the whole page behind it.

## Unreleased – Sports: "Your channels" (provider sections, layout B) (release candidate, device test pending)

- New Sports tab "Your channels", right after Overview: the provider's NBA, WNBA, NFL, college and soccer folders as they
  are ("NBA Teams", "UEFA Champions League" …) plus ESPN and NBA TV, one tile per channel with its logo, name and the
  state from the provider's guide ("● Live · NBA: Pistons at Magic", "In 3 h · DAL @ DEN", "Tomorrow", "No game today").
  Live tiles first. OK plays the channel at once (no game matching); Back returns to the same tile.

## Unreleased – Provider team channels as the sports directory (release candidate, device test pending)

- The provider's own guide codes count as proof of a matchup: "Live in 3 hours: DET @ ORL", "NBA: ORL vs DET",
  "GSW @ NYK" (NBA, WNBA, NFL, NHL, MLB; both team codes needed; a text naming another league never counts).
- A team's own channel ("NBA DETROIT PISTONS") whose guide names tonight's game is now treated like an exact match and
  tried together with the event feeds, not after them.
- Team directory: sports channel titles are indexed by word once per playlist, so a game card finds its team channels
  without scanning every sports channel on each press.

## Unreleased – Profile screen crash fix

- Fixed a crash on the profile screen while the account sync updated a profile picture in the background
  (auto-report #54). Avatar changes from the sync are now applied on the main thread, like profile names.

## Unreleased – Faster live sports startup

- Open matched channels immediately from Home and Sports. When a game has no match, check provider names and add-ons in parallel for up to three seconds before opening the source picker.
- Reuse one channel-name scan per game and prioritize exact matches in the provider’s NBA and soccer competition categories.

## Unreleased – Sports playback startup

- Start live-game channel matching off the remote-input thread and open the source picker if startup fails.
- Prefer usable IPTV matches over add-ons and place source diagnostics on a separate line.

## Unreleased – NBA start speed and series page layout C (release candidate, device test pending)

- Sports start: no provider round trip before the picture when the last stream count (prefetched while Sports or the
  Home live row is on screen) shows two free streams; secure DNS asked in parallel with a 1.5 s budget and known names
  answered from the cache; live start buffer no longer grows by 2–4 s for good after one stuttering evening; identical
  provider names no longer rebuild every channel lookup every 10 minutes. A second game picked on Home replaces the first.
- Start trace: OK → source → stream allowed → open → first frame (and failovers) in diagnostics; starts of 3 s or more
  are reported as "start: …" with step times only.
- Series page, layout C: "Season N" pills above one row of wide episode cards (title on the still, progress line,
  watched check), a fixed panel with the focused episode's synopsis, runtime, air date and progress, and "Full synopsis"
  when the text is cut. Card sizes never change; resting on a season shows it, Down enters its episodes (resume episode
  first); Up goes episodes → seasons → Play.
- launch-test: sports-start job (synthetic provider for tonight's live NBA game, dead first feed, feed of another game).

## Unreleased – Reliability overhaul, batch 2 (release candidate, device test pending)

- Freeze watch (release builds): when the main thread is stuck for 2 s, its stack (class, method, line only) goes to the
  problem list as "freeze: …", so Home or Sports freezes on the onn 4K point at the code that blocked (`FreezeWatch`).
- Screensaver: on budget boxes and with Motion off the idle artwork no longer drifts and crossfades for 2 s (two
  full-screen pictures redrawn every frame for as long as the TV sat idle); smaller artwork on budget boxes. Its frames
  are now measured as "ambient" instead of being counted against the tab underneath – that is what made Sports look
  97 % slow and GPU-bound in the reports.
- Sports player: the game-switch ticker names the games without scores (no spoilers over the picture).

## Unreleased – Reliability overhaul, batch 1 (release candidate, device test pending)

- DragonStreams across TVs: when a TV took over the account's addons while an addon's manifest could not be read
  (network change, slow server), the account list was marked as applied without that addon. DragonStreams then stayed
  missing on that TV, and the next local addon change uploaded the shorter list and removed it from every TV. The sync
  now retries until every account addon is on the TV (an addon unreachable for 24 h no longer blocks the sync).
- One-click Play: DragonStreams' answer from an earlier attempt (often a timeout) no longer counts for a new attempt, so
  Play waits for DragonStreams again instead of starting the IPTV copy first. The wait is 12 s (was 8 s).
- Sports, event identity before reliability: network, team and learned channels whose own name or guide entry at
  kickoff says "No Game Today", "No Event", "Signing Off", "Off Air", "Data Not Available", "Live in X Hours", or names
  another matchup, never play automatically. They stay on Watch Live, labeled unconfirmed (`SportGuard`).
- Playlist: "refresh at every start" (the default) downloaded and re-parsed the whole playlist on every cold start,
  20 s after opening, competing with navigation. It now refreshes at start at most every 4 hours, waits for a pause in
  remote presses, skips when offline, and a failed attempt waits 30 minutes. A failed download that kept the saved list
  was recorded as a successful refresh; it no longer is.
- Loading spinners and skeletons no longer run an animation on budget boxes or with Motion off (they requested a frame
  on every vsync); the spinner turns in its own layer instead of recomposing its screen.

## Unreleased – TV soccer: today's channel names, competition sections first

- Sports matching uses today's channel names from the provider (Xtream get_live_streams, live only, refreshed every
  10 minutes while Sports is open and before Watch live / Other streams), like the Mac app. The TV kept the names of its
  last cold start, so event channels showed old matches ("Porto - Napoli @ 4 Nov").
- Soccer: channels in the provider's section for the competition ("Live | UEFA Champions League", "Live | EPL") come first,
  then the listed network (Paramount+), then other sources.
- Channels of another country ("AU | Paramount+") never count as the US network of the same name.
- TV guide: a running game also matches a guide entry naming both teams that the guide starts up to 90 minutes late.

## Unreleased – TV soccer matches the Mac app

- Soccer on TV no longer lists other matches as sources: a Champions League channel that names only one of the two clubs
  ("Porto - Napoli", "AEK - Real Madrid", "RB Leipzig - Manchester") is no longer a "team channel"; city words like
  Manchester never count; dated event channels ("@ 4 Nov") only count on their day.
- The network on the game card (Paramount+) is tried first: its event feed for the game, then the network channel.
  Numbered network feeds ("Paramount+ 03") are offered in Other streams right after the sure matches.
- Soccer: a channel picked by hand for another game on the same network no longer auto-plays for this one.
- Match page: Watch live shows at once for a live game and the channel count updates when the index is ready.

## Unreleased – Faster one-click Play, Your IPTV second on the Mac, sports names everywhere

- Play starts the moment DragonStreams answers; when it has nothing, Your IPTV is next, then other addons (TV and Mac).
- TV: DragonStreams MP4 links play by themselves when their file name confirms the title; IPTV movie/series list loads when a title page opens.
- Mac: Your IPTV (Xtream) is now a source for movies and shows, ranked right after DragonStreams.
- Sports and channel search fold letters like ø, æ, ß on TV and Mac (Bodø/Glimt), and shortened club names (LASK) match event channels.

## Unreleased – DragonStreams first again

- Fof TV (TV and Mac): DragonStreams is always the first source for movies and shows, then Your IPTV, then other addons; another title or episode still goes last. Play waits up to 8 s for DragonStreams to answer instead of starting whichever addon answered first, and a remembered source from another addon no longer jumps ahead of DragonStreams.

## Unreleased – TV: trailer stops when nobody is watching

- Fof TV: the trailer in the big picture on Home and on title pages stops after 3 minutes without a remote press and starts again with the next press. Left playing on an idle TV it kept the box's graphics busy the whole time (70 % slow frames, 95 % of it GPU, on an onn 4K box).

## Unreleased – TV: providers with an incomplete certificate chain

- Fof TV completes a server's certificate chain the way browsers do: when a provider sends its certificate without the intermediate, the missing link is downloaded from the address in the certificate and the full chain is checked again by the device's normal check. The playlist loaded on the Mac (Chrome does this) but failed on Android TV with "Secure connection failed (certificate)".

## Unreleased – TV: Settings without a playlist

- Fof TV: Settings opens even when no playlist is loaded (it showed "No channels yet"), so updates and the account can always be reached.

## Unreleased – TV: works on networks that block IPTV addresses

- Fof TV looks addresses up over a secure DNS service (Cloudflare, then Google; the device's own lookup as fallback) for the playlist, logins and the player. Home networks that block a provider's address (certificate error over https, a web page instead of the playlist over http) no longer stop the app.

## Unreleased – TV: signing in goes straight into the app

- Fof TV: signed in to an account, the TV no longer stops at "Add playlist"; it opens the app and loads the account's playlist in the background.
- An account playlist that failed to load (provider unreachable) is tried again on every sync instead of being counted as done.

## Unreleased – TV: playlist from the account on older boxes

- Fof TV trusts the current list of root certificates (Mozilla's, as browsers use) in addition to the device's own: on older or never-updated TV boxes a provider's https address failed with "Secure connection failed (certificate)", so signing in to an account did not bring its playlist. Nothing is trusted that browsers do not trust; user-added certificates are still not trusted; http stays allowed as before.
- A device clock before 2026 now gives "check this device's date and time" instead of the certificate message.

## Unreleased – TV: lighter Sports page and player

- Sports: a league update that changes nothing (same games, scores and clocks) no longer redraws the page; updates wait for a pause in remote presses (at most 3 s). The page was redrawn several times a minute (97 % slow frames on an onn box).
- Sports in light mode: game tiles are one flat color under the team colors, without the sheen layer; a white border only on focus.
- Player: the position is read twice a second only while the controls show (every 2 s otherwise), so the player is redrawn far less.
- Background work (TV-guide matching for games, addon warm-ups, genre updates on Home) waits until the remote is idle for a moment.
- Light mode: banner and title-page pictures load at 780 px instead of 1280 px.

## Unreleased – TV: games start on the listed broadcaster

- Fof TV: a game starts on the network ESPN lists for it (the one on the card, e.g. USA Network) before channels whose TV guide merely names the game. beIN Sports EN 1 listed Liverpool vs Man Utd but showed another match.

## Unreleased – TV: dead sources skipped fast, smoother transitions

- Fof TV: an addon source that shows no picture is replaced after about 6–8 s (was up to 15 s), quietly ("Trying another copy" instead of the addon's web address).
- From Play until the first picture the title's picture stays up (no black player, spinner or full red progress bar), then fades into the video.
- The player fades in and out of black instead of cutting; screens fade in a little longer; the banner pictures crossfade in light mode too; rows glide a little softer. Loading in the player is a thin red line instead of the spinner.

## Unreleased – TV: Play starts sooner

- Fof TV: Play no longer waits for a file name that confirms the title. The source that played before or a confirmed one starts at once; otherwise the best source that is not another title starts 1.5 s after the first addon answers (slow addons are not waited for). The list opens only when every source looks like another title.

## Unreleased – TV: Play starts at once

- Fof TV: Play and episodes start the best confirmed source by themselves (turned on once per profile; Settings › Stremio addons › "Ask me every time" still exists). While it starts: the title's picture with a thin red line instead of the source popup. The list opens only when no source confirms the title (after 8 s at most), Real-Debrid fails or nothing was found.
- "Sources" on the title page opens as a panel at the right edge: quality as plain text, no colored badges, a word only where something needs attention.

## Unreleased – TV: Other streams opens at once

- Fof TV: "Other streams" in the player opens immediately with the channels already known for the game; the full search over the playlist runs behind it ("finding more…") and adds the rest. It used to wait for that search first, which took minutes on budget boxes.

## Unreleased – Mac/phone: Play starts at once

- Play goes straight into the player: the title's picture while the best source starts, no source list. Another copy is tried by itself if one does not start (after 14 s instead of 20 s).
- Faster: the source that worked last time starts at once; otherwise a good copy after about 1.5 s instead of waiting for the slowest addon (up to 15 s). Hovering a movie looks its sources up ahead.
- Sources (from the player) and a game's channels open as a side panel; loading shows a thin red line instead of a spinner.

## Unreleased – Mac hero Play

- Fof TV for Mac: Play on the Home, Movies and TV Shows banner starts playback (it only opened the title page).

## Game channels – the TV lists them all, the Mac only real ones

- TV: "Other streams" in the player now lists every channel carrying the game – the sure matches first, then team channels and the networks (it only listed the sure matches and was often empty).
- Mac: a game's channel list no longer shows old or unrelated events – an event channel must name both teams and, when it has a date, the game's day; soccer team channels must be just the team. Event channels for this game are marked "This game".

## Fof TV – smaller picture cache

- Saved pictures are capped at 60 MB on budget boxes (150 MB on others) instead of growing to 250 MB. The playlist copy that makes Live TV open instantly stays.

## Fof TV – light mode for budget boxes

- Light mode (automatic on boxes with up to 3 GB, like the onn 4K and Fire TV sticks; Settings > View > Light mode switches it): the big picture changes without a crossfade, the slideshow dot does not animate, focus grows less, Live TV cards skip the logo color.
- Everywhere: the slideshow dot's fill no longer redraws the screen while the big picture is out of view (it kept the graphics chip busy all the time while scrolling the rows).

## Fof TV – scrolling fix, score window on, fewer noisy reports; Mac – Instant Play, new episodes, game day; phone web app

- TV: scrolling down no longer stops on a row's "Show all" (a focus request that went nowhere was taken as done – newer Compose returns false instead of throwing). The same check fixed in the TV guide, Live TV, Search and Home.
- TV: the live score window for your teams is on by default (it shows only while one of your teams is playing).
- TV: "no channel ahead" reports only for your teams' games and the big US leagues.
- Mac: Instant Play – a title page looks up the sources of what Play starts (10-minute cache); the source that played for a minute goes first next time; a source that has not started after 20 s moves on to the next one.
- Mac: New Episodes This Week on Home and a Mac notification for each new episode of a show you watch.
- Mac: follow teams from a game (Your Teams first in Sports), a live score bar in the player, a notification when their game starts, Add to Calendar for later games, and a second game in the corner of the player (click to swap).
- Phone: the Mac app's screens run as a web app at medfofana9-web.github.io/IPVIO-Stream/app (Add to Home Screen); a phone layout (mobile.css) with a bottom tab bar. Live TV only where the provider allows https.

## Fof TV for Mac 0.4 – updates itself completely

- The app now replaces itself when the app shell changes: it downloads the new version from GitHub, unpacks it, and restarts into it (signed for this Mac like the install command, never quarantined). If something is playing it waits until you quit. Screens and features already updated on their own; with this, no update needs a new download again.
- Falls back to the download page only when the app cannot write to its own folder.

## Fof TV – profile tiles like the Mac, snappier on Fire TV

- Who's watching: the same tiles as the Mac app – a flat color square with the profile's big white letter (1st profile red, 2nd blue …), the name below, and "PIN" with a lock under locked profiles. The same letter avatar shows everywhere in the app.
- Faster response to the remote: lists, rows and pages settle about twice as fast after each press (stiffer scroll spring).
- The Home slideshow pauses while you are in the rows below it (swapping a full-size picture mid-scroll made it stutter).
- Trailers in the banner are now off by default on Fire TV and boxes under 4 GB (Settings > View turns them on).

## Fof TV – kids content, calmer Keep watching card, channel names without logos

- Kids profiles show only family and animation titles: every row keeps just those titles (a row with none is left out), the big picture picks from them, and Home starts with Animated Movies, Cartoons & Animated Shows, Family Movie Night and Family Shows.
- Keep watching card: only takes the focus when it rests on the big picture; Up, Down or Left closes it, and a card that closes by itself never moves the focus.
- Channels without a logo show their name ("TNT East") instead of two letters ("US"), on the TV and the Mac.

## Fof TV – kids look, Top 10 games, keep watching, Live TV like the Mac

- Live TV opens the channel cards (like the Mac app) instead of the full TV guide; the guide is the "TV-Guide" entry at the top of the categories.
- Guide / Live TV key on the remote (where the remote has one): opens Sports with the games on now.
- Kids profiles: their own brighter look – deep blue background, yellow and sky-blue highlights – plus the kids menu (no Live TV or Sports).
- Sports: "Top 10 Games Today" in team colors above Live Now (live games first).
- Home: a "Keep watching" card in the corner when something played in the last hour (on this TV, the Mac or another TV); Resume continues at the saved spot, Back closes it. Once per start.

## Fof TV – trailers, More Like This, score alerts, new episodes

- Trailers: after 4 seconds on the big picture (Home, Movies, TV Shows, title page) the trailer fades in over it, muted, and loops; the slideshow waits while it runs. It never takes the remote focus. On by default except on low-memory sticks; Settings > View > "Trailers in the banner" switches it.
- More Like This: at the end of a movie or the last episode, five recommendations show over the last frame; OK opens a title's page, Back closes the player. Without recommendations the player closes after a few seconds.
- Sports alerts for your teams: also a pop-up for every score (soccer, hockey, football, baseball) and the final result, held back by the alert delay so a lagging stream is not spoiled. In the player OK switches to the game. The pop-up has the Mac look (red tag, dark card).
- Home: "New Episodes This Week" row (shows you watch that got new episodes) after My List.
- Live TV cards take the channel's own color from its logo.
- Kids profiles: no Live TV and no Sports in the menu.

## Fof TV for Mac 0.3 – trailers, downloads, keep watching

- Trailers fade in over the big picture (Home and title page), muted.
- Next episode: an 8-second countdown card at the end of an episode; at the end of a movie or show, More Like This.
- Keep watching on this Mac: a card at the bottom when something was watched on the TV in the last hour, Resume starts it at the same spot.
- Live TV: channel cards take the logo's color; resting the mouse on a card plays a muted preview.
- Downloads: a download arrow next to each source saves it to Movies › Fof TV, with a Downloads page (progress, play offline, show in Finder, delete).
- "Check for Updates" no longer says "up to date" while newer screens wait to load.
- New app shell (shell 3): one reinstall.

## Fof TV – same look as the Mac app

- Side rail like the Mac app: plain black, 84 wide, red active item, white focus. Menu order Search, Home, TV Shows, Movies, Sports, Live TV, My List; Settings and phone search sit at the bottom. TV guide, Favorites and History are hidden once (Settings > Menu shows them again). The rail is put back on the left once on every profile.
- Colors set once to Fof red on black.
- No search field or clock at the top; only the bell and the profile stay. The big picture starts right at the top as a rounded card (no glow behind it, no "05 / 06" counter, Mac-size dots).
- Movies / TV Shows: Categories, Top rated, Recently added and All sit as outlined buttons next to Genres in the big picture.
- Row titles: light grey, "Show all" right after the title, no red marker. "Continue Watching for <profile>" in English.
- Home order (once): Continue Watching, Top 10, My List, then the addon and genre rows. Live sports moved off Home (it stays in Sports; Customize home screen can show it again).
- Live TV: categories on the left with a thin edge line, channels as cards (LIVE tag, logo, name, now playing with a red progress line, next show). No picture behind the page. Channel search keeps the keyboard and the now-playing panel.
- Sports: a plain "Sports" title, then Live Now, Coming Up and Final as grids of Mac game cards (LIVE tag and clock, network, one line per team with logo, name and score; the losing side in grey). My teams stays under Live Now. The big featured game and the per-sport rows moved off the overview (Schedule and Live still have every game). Section titles without the side marker.
- TV guide: black page, #1C1C1C program blocks, white focus, red "now" line and time marker (was grey-blue).
- Title page: the picture is a rounded card at the top that scrolls with the page, like the Mac app (no full-screen picture or glow behind the page).

## Fof TV – daily game plan

- New `SportPlan`: while the app is on (any screen), today's and tomorrow's games of the switched-on leagues are matched to channels ahead of time, right when the channels are loaded, again each time the app comes back in front (from another app or sleep), and every 15 minutes. Watch Live is ready before the game starts, and the Sports hub shows "Today: N of M games ready to watch".
- Schedule and Live rows show the channel each game is on.
- TV guide reloads once it is 12 hours old, and guide shows are matched for the next 30 hours (was 3 hours, only while Sports was open). Guide slots are sorted and looked up by time window, so the longer guide stays fast.
- Addons are asked ahead of time for games within 3 hours that have no channel yet; a game starting within 2 hours with still no channel goes to the problem list, so it can be fixed before kick-off.

## Fof TV – sports games find their channels again

- "No matching channel found" no longer shows for games on your channels: team channels (e.g. "NBA INDIANA PACERS"), the networks ESPN lists for the game (ESPN, NBA TV …) and your own earlier picks count as a match again and play with one click. Only guesses from the usual rights holders stay on the manual Watch Live list.

## Fof TV – automatic problem reports, smoother title page

- New `AutoReport`: a live game with no matching channel, a stream that finally does not play, and a Continue Watching card with no picture are sent to the account's problem list (`fof_reports`) next to the existing crash, freeze and slow-screen (FrameStats) reports. Short text only (title, league, reason), never links; the same problem once a day, at most 30 a day per TV.
- Title page: reviews and "You Might Also Like" load just after the page has opened, so the opening is smooth.

## Fof TV – speed and Continue Watching pictures

- Speed (measured on the emulator perf test, Home scrolling, median frame): 150 ms with the Netflix preview mode → 48 ms now (before today: 61–77 ms). The fast focus is back on every profile (no changing background, no dimming, no growing previews); covers show without text under them, like Netflix. All the Netflix styling stays.
- Continue Watching never shows an empty grey tile: each card tries the episode still, scene picture, Cinemeta's picture by IMDb id, poster and logo in turn, and finally shows a title card. Progress line is red.

## Fof TV – Netflix Search, Live TV and Sports

- Search like Netflix: no headline, the query sits on a plain line with a magnifier, the on-screen keyboard has no key boxes (grey letters, the selected key white).
- Live TV like Netflix's Live section: flat dark channel tiles with a red LIVE tag (white dot), white frame on focus, red progress of the show on now; rows "Continue Watching Live" and "My Channels".
- Sports keeps its own layout (scores, channels, Game Day) with Netflix tiles: dark cards, white frame on focus, the same red LIVE tag.

## Fof TV – Netflix "Who's watching?" and finishing touches

- "Who's watching?" like Netflix: plain dark screen, red FOF TV word mark top left, square avatars with grey names (white frame and white name on focus), grey "+" Add Profile, grey outlined MANAGE PROFILES / SIGN IN buttons. No backdrop, no clock.
- Buttons on the big picture and title pages: translucent grey, the focused one white (Netflix TV).
- The "FOF TV / section" pills are gone outside Sports; titles show a red "F" with the type in spaced letters (like Netflix's "N SERIES"). Sports keeps its own mix.
- Remaining violet tints (taste setup) are red.

## Fof TV – Netflix seasons, Movies / TV Shows pages, speed

- Speed: the hero card's glow, halo and picture are one cached layer again (no shadow, no inner parallax) – this afternoon's card repainted the whole top area on every scroll frame. Weak sticks keep the calm look instead of the Netflix preview.
- Seasons and episodes look like Netflix: plain season list (shown season bold with its episode count in red), "Episodes / Season N" heading, flat episode rows with the big episode number, 16:9 still with a red progress line, title with the length on the right and three lines of description; the selected row gets a soft light surface and a round play button.
- Movies and TV Shows pages: big "Movies" / "TV Shows" title with a Genres menu on the picture; Continue Watching, Top 10 of that kind, My List and a spotlight row come before the genre rows.

## Fof TV – Netflix look, parts 2 and 3: title page, player, launch

- Title page: green "% Match" with year, genre, length, quality and the TOP 10 tag in one line; new Rate button (Liked / Not for me; liked titles feed "Because you like …"); Trailer moved into the main button row.
- Player: "Are you still watching?" after about 90 minutes of autoplay without a key press (Continue Watching / Back to Browse). Seek bar, Skip Intro and the Next Episode countdown were already there and are now red.
- Launch: a short animated Fof TV logo on a cold start (skipped when animation is Off).
- Kids profiles show a red KIDS tag on "Who's watching?".

## Fof TV – Netflix look, part 1: home and menu

- Menu: back to the slim icon rail on the left that opens with labels (Netflix on TV); the top pill stays under Settings → menu position.
- Netflix behavior switched on once per profile: the background follows the selected title, the other cards dim, and resting on a card opens it into a wide scene preview (title logo, green "% Match", rating, year, length, genres, description). Can be switched back in View.
- Home order (applied once): Continue Watching, My List, Top 10, then the discovery rows; rows renamed Netflix-style.
- Badges on every cover: red TOP 10 corner tag, red "New Episodes" / "New" strip, red progress line on anything started.

## Fof TV 1.3.144 (November 2026)

- TryBox-style menu: a floating glass pill at the top center (text tabs, active tab in a dark capsule, phone search at the end) with "FOF TV" in red on the left. New default for profiles that never picked a menu position; left/right stay available in Settings.
- Spotlight cards: "We think you'll love this" (from the taste setup) and "Because you watched …" show wide scene cards with the title logo and Play / More info.
- Title page: takes on the artwork's color, new "Reviews" row (TMDB user reviews; OK opens the whole review), and "You Might Also Like" adds TMDB recommendations to the library matches.

## Fof TV 1.3.127 (November 2026)

- TryBox-style look: red is the new default accent ("Fof Red" replaces the white "Fof Premium" preset in the same slot, so saved choices keep their place); the brand mark and the old violet highlights are red.
- "Who's watching?": one black-and-white cinematic still of a popular title (its logo bottom left) instead of the poster wall, square avatar tiles with a white frame on focus, outlined "Manage Profiles" button with a pencil.
- Home hero is a rounded card inset under the header with the artwork's color glowing behind it; buttons read "Play" / "More Info".
- Today's Top 10 shows large outlined rank numbers with each cover tucked against its number.

## Fof TV 1.3.126 (November 2026)

- Settings hub has fewer tiles: "View" now lives inside "Design and color" (below the design options), and "Menu" lives inside "Customize home" (below the home rows). Nothing was removed; the reset button also shows on Customize home. Returning from the live View preview opens Design and color.

## Fof TV 1.3.125 (November 2026)

- Settings hub cleaned up: tiles are now calm dark cards with only the icon in color (no more rainbow gradients), the focused tile is clearly marked (white outline, lifts and grows), the arrows on every tile are gone, and descriptions can use two lines instead of being cut off. Tiles are grouped under section labels (Playback, Appearance, Content, People & safety, System, More); About and Donate sit together at the end. Page numbers and `SettingsNav` stay the same.

## Fof TV 1.3.124 (November 2026)

- Addon streams that need extra request headers (Stremio `proxyHeaders`, e.g. Referer/Origin – common with PenguPlay) are no longer thrown away: the player now sends those headers for that link (playlist, segments and keys). Before, such titles showed "none playable here". New file `StreamHeaders.kt`; any other stream (IPTV, plain links) is opened without them.

## Fof TV 1.3.123 (November 2026)

- Sports feeds are scored on this TV: how often a channel starts, how fast, how often it freezes and its picture size (4K, FHD, HD). For every game the best-playing feed goes first, among feeds that match the game equally surely (a channel that clearly shows the game always beats a sharper guess).
- Automatic failover during a game: a feed frozen for 8 seconds, or one that keeps stuttering, is swapped for the next-best feed of the same game ("Feed froze – switched to …"). Feeds from every playlist count, so a second IPTV subscription acts as a backup.
- Account website (web/index.html, published on GitHub Pages from the gh-pages branch) and the fof_clear_pin server function for removing a profile PIN.

## Fof TV 1.3.122 (November 2026)

- Smoother on the TV (measured on an onn 4K Plus: the graphics chip was the bottleneck): the big pictures behind Home, the top of Home and title pages are now painted once into a cached layer with their gradients, instead of four full-screen fills on every frame.
- Every title brings its own mood: a soft glow in the artwork's main color behind the top of Home and the title page.
- Faster play: when the title page is already looking up sources, Play joins that lookup instead of asking every addon again.
- Ambient screen: after 4 minutes without the remote (not while playing), large artwork slowly fades with the title and the clock. Any key returns to where you were.
- Sports game cards carry both teams' colors (away left, home right).

## Fof TV 1.3.121 (November 2026)

- Navigation follows the focus faster (stiffer spring: settles in about a quarter second, no overshoot).
- The big picture and info at the top of Home change only once the focus rests (450 ms), so no full-screen picture fades while moving through rows.
- Frame measurement on the TV itself: per screen, share of slow frames and which phase (input, animation, layout, draw, GPU) cost the time; a short summary goes to the account's problem list every few minutes and when the app is left. No titles or names are recorded.

## Fof TV 1.3.120 (November 2026)

- Smoother remote navigation: screens follow the focus with a spring instead of a 300 ms tween that restarted from standstill on every press (the uneven, jumpy movement on quick or held presses). Applies to Home, Movies, Shows, Search, details and menus.
- Home rows that load later (taste rows, Hidden gems, curated rows) keep their place while loading, so the screen no longer shifts when one appears.
- Title page: going back up to the top is one smooth move instead of four quick snaps.

## Fof TV 1.3.119 (November 2026)

- Forgot password on the TV (email → 6-digit code → new password) is built but switched off until the account service has its own email sender; see docs/RELEASE-READINESS.md.

## Fof TV 1.3.117 (November 2026)

- Player episode list: every episode shows its still, "E4 · Title", runtime, time left or Watched, two lines of synopsis, a progress bar, and Playing / Up next. Season chips at the top jump to a season.
- One shared episode store (EpisodeInfo): the player shows exactly the titles, stills and synopses of the title page (TMDB, mapped to the app's numbering; catalog episodes as fallback). Progress in both comes from the same per-profile store that syncs with the account.
- Episode list rows have fixed heights and stable keys, and stills are decoded small, so moving down the list does not re-layout or load full-size pictures.

## Fof TV 1.3.115 (November 2026)

- IPTV movies and shows: a provider title without a year is only matched when no other film of the same name is in the list (a plain "Dune" next to "Dune (1984)" is not offered for the 2021 film).
- docs/RELEASE-READINESS.md: verification results, backup and recovery, content-rights notes.

## Fof TV 1.3.114 (November 2026)

- Search: typing a genre ("comedy", "sci fi", "horor", "docs") adds rows of popular movies and shows in that genre.
- Home: "Hidden gems" (well rated titles beyond the most famous ones) and "Your teams today" (your teams' games today that are not live: upcoming, then final).
- Sports in the player: Show/Hide score button for the score box over a game (remembered).

## Fof TV 1.3.112 (November 2026)

- Sync: a seek is saved and sent to the account within a few seconds; the audio and subtitle language chosen per title now follows the profile to every TV.
- Hold OK (or Menu) on a title: new "Play" for catalog movies, "View sources" (opens the source list, at the saved episode and position when there is one) and "Show less <genre>".
- "Show less <genre>" keeps that genre out of this profile's recommendation rows.

## Fof TV 1.3.111 (November 2026)

- "Who's watching?" is cleaner: only the account's profiles, no account email, no "Owner" label, no greeting; Manage Profiles is a quiet action below the profiles.
- Profiles saved on a TV before it signed in (such as an old "Main profile") no longer show on the picker. In Manage Profiles you choose for each one: add it to your account as a new profile, or remove it from this TV. Nothing is merged on its own.
- Focus starts on the last used profile, or the first one shown.
- Kids profile setting now follows the profile to every TV.

## Fof TV 1.3.109 (November 2026)

- Continue Watching sync: progress goes to the account right away on pause, leaving the player, next episode and source change (plus every ~10 s while playing).
- Two TVs saving the same profile at once no longer overwrite each other: a save only lands over the version the TV last saw, otherwise both are merged (newest progress per title wins).

## Fof TV 1.3.107 (November 2026)

- New welcome screen on a TV that is not signed in: Sign in, Create account, or use the TV without an account (asked once).
- Sign-in screen: QR code and short code for the phone with live progress ("Waiting for your phone", "Phone connected", "Signing in"), a 10-minute expiry and "Get a new code"; email and password on the TV as the alternative, with clear errors (offline, wrong password, confirm email).
- "Who's watching?": Sign out moved into Manage profiles; the main screen only picks a profile.
- New profile: numbered steps, and a "Who is this profile for?" step (Everyone or Kids; Kids hides adult content). Cancel while naming removes the half-made profile. Adding a profile after the master PIN now runs the full setup.

## Fof TV 1.3.105 (November 2026)

- Search: small typos still find titles (1 wrong letter from 5 letters, 2 from 9).
- Home: new rows "Critically acclaimed", "Binge-worthy series", "Short movies for tonight" and "Rediscover a classic".
- Surprise me (profile menu): pick movie or show, genre, length and new or seen before; one pick with the reason, then Play, Details or Another.
- Sports: hold OK on a game for Watch live, Choose stream, Watch in multiview (this game plus other live games) and Add or remove either team from My Teams.
- Watch Together: text chat in the party panel; messages show over the picture for everyone.

## Fof TV 1.3.102 (November 2026)
**Watch Together**
- In the player: Watch together → Start a watch party gives a 6-digit code. On another TV (any Fof TV account):
  profile circle → Join a watch party → enter the code. The title opens there from that TV's own sources and follows
  the host: play, pause and seek (re-synced when more than 2.5 s apart); live channels and games share the channel
  and stay at the live edge
- Reactions (👍 😂 😮 🔥 ❤️ 👏) show over the picture for a few seconds; the chip shows the code and how many are watching
- Leave as a guest without stopping anyone; the host's "End the party" ends it for all. Only members can see a party
  (server rules); nothing is streamed through the party
- Quick menu: "Not interested" leaves a title out of this profile's recommendations

## Fof TV 1.3.101 (November 2026)
**Taste discovery is part of creating a profile**
- Also: genres rated Love / Like / Not interested; an "Actors and creators" step (TMDB popular people, search for
  anyone); more viewing questions (dark or light, serialized or standalone, preferred language). "Your taste" edits the
  saved answers instead of starting over; "Reset taste" starts blank. Home adds "Because you love <person>" rows
- Profile menu: Switch profile, Manage profiles, Profile settings, Account & devices, Sign out
- Add profile: name and picture → PIN (or none) → movies → shows → genres → how you like to watch → sports and teams
  → review → "Create my Fof TV". Every step can be skipped; the profile starts as a blank slate (nothing from another
  profile or the owner)
- Movies and shows: a balanced start of 48 titles (every genre, four decades, popular, top rated and new), search for
  any title, and "Show more". OK on a poster: Love it → Like it → Not for me → clear. Every third "Love it" adds more of
  the genres rated well plus one genre not touched yet, so the choice never narrows to one kind
- How you like to watch: movies or shows, mood, pace, real or fantasy, documentaries, reality TV, subtitles,
  episode length
- Save & exit keeps the answers as a draft of this profile only; opening the profile again continues where it stopped
- The new profile's Home: "Picked for you", "Movies you might love", "Shows matching your taste" and "Discover
  something new", from real catalog titles of the genres its ratings point to (titles rated "Not for me", already liked
  or watched are left out). A profile that skipped gets the normal varied rows

## Fof TV 1.3.100 (November 2026)
- Coming back to the app no longer throws away the screen you were on: it returns to the home screen only after more
  than 30 minutes away. Android also reports "left by the user" when the app opens another screen on top (voice
  search, installer, system settings), and every return from those reset the app to Home
- Top picture: a title you started shows "Resume · 23 min left" as its main button, and it resumes at the saved spot
- Back from a game: focus returns to that game on the sports list, Home's live games and the hub's match cards too
  (before only on the game tiles)
- New profile PINs are 4 digits and go in by themselves after the 4th digit (existing longer PINs still work)

## Fof TV 1.3.99 (November 2026)
- The update prompt never appears over playback any more (it waited only for sports before); it shows after the
  player closes, and "Later" still hides that version
- Profiles that come from the account (set up on another TV) no longer get the taste questions again on a new TV
- Taste setup posters: 7 even columns with titles under them; the focused poster lifts with a light rim, picked ones
  get a lavender frame, a tint and a check (before, focus and picked looked the same); Next shows how many are picked,
  or "Skip" when nothing is

## Fof TV 1.3.98 (November 2026)
**Profiles never mix any more**
- Cause: signing in renamed the profile in use to the account owner's name, and profiles were then linked to account
  profiles by name (or the TV's untouched first profile to the account's first profile), so a new profile could take
  over the owner's history. Now nothing is renamed on sign-in and nothing is merged by name or position
- A TV that signs in to an account that already has profiles keeps its earlier profiles apart under "On this TV only
  (not in your account)"; Manage Profiles can add one to the account as its own profile
- Who's watching: only the account's profiles, the owner's marked "Owner", Sign out next to Manage Profiles
- New profile: name, then picture, then it opens (create a PIN or skip it, then the optional taste questions)
- Profile circle at the top: "Watching as …" with Switch profile, Manage profiles and Account & devices

## Fof TV 1.3.96 (November 2026)
- Opening a movie or episode shows its sources: first your addon sources, then a "Your IPTV" section (checking,
  the provider's copy, or "not on your IPTV"). It no longer starts the first addon stream by itself before the IPTV
  check finishes; one-click play can be turned back on in Settings
- The IPTV lookup no longer needs an IMDb match, and its quality no longer mis-sorts the list

## Fof TV 1.3.95 (November 2026)
- Your IPTV as a source for addon movies and shows: the provider's movie and series names are kept as a small index
  (built once, refreshed daily; Xtream login). The source list of an addon title now also offers "Your IPTV" when the
  provider has the same title (cleaned name, year within one, English copy first) – the movie, or exactly that
  episode. The player can switch to it when an addon stream fails
- DragonStreams: when a title has only MP4 links (no MKV or CDN), they are no longer hidden completely: they appear at
  the end of the list marked "MP4 · may be wrong content" and are never started automatically

## Fof TV 1.3.94 (November 2026)
- Phone sign-in sends email and password in the request body instead of the web address (addresses end up in logs
  and browser history); the old address form is refused
- Crash and freeze reports go to the account (table fof_reports), so they arrive without a family household; the
  owner sees them on the phone page as before
- Settings > Account & devices > Security: Change password; Delete account (password asked again; removes every
  profile, PIN, addon list, device and saved progress)
- Releases keep the R8 map (90 days), so crash reports of a build can be read
- docs/INSTALL.md: one-page install guide for Fire TV and Google TV

## Fof TV 1.3.93 (November 2026)
**Playback that recovers by itself**
- Lost internet is no longer treated as a broken source: the player waits for the connection (up to 5 minutes),
  then resumes the same stream at the same spot, with growing pauses (1, 2, 4, 8, then 15 s; 12 tries). Before, a
  movie gave up after about 9 seconds, switched source or showed a dead end, and counted the source as broken
- When playback really cannot be restored, the message has Retry (same title, same spot) and Change source
  (other sources of exactly this movie or episode) instead of "press Back"
- Recovery stops when the player is closed

**Quick actions (hold OK)**
- Hold OK on a movie or show poster, or on a Continue watching card: a glass menu beside the content with
  Resume / Play next episode, Start over, View details / Seasons & episodes, My List, favorites, Mark as watched /
  unwatched (movies), Remove from Continue watching. Back closes it and focus returns to the card. One menu for the
  whole app; every action is saved in the profile and syncs to your other TVs

## Fof TV 1.3.92 (November 2026)
- Instant Continue watching between TVs: each TV listens to the account's realtime feed for the profile in use and
  syncs the moment another TV saves progress (applied 15 Nov 2026: fof_profile_data in supabase_realtime). The
  check every 20 s stays as a fallback (once a minute while the feed is up)

## Fof TV 1.3.91 (November 2026)
- Continue watching keeps titles watched on another TV or from another source: when this TV's playlist has the title
  under another id (or not yet), it is found by its exact name and kind (only one match, so similar names never mix);
  otherwise the saved entry is shown and resumes at its saved position

## Fof TV 1.3.90 (November 2026)
- Continue Watching reaches the account while you watch: progress is saved every 5 s, and each save used to restart
  the 8 s sync timer, so it only went up every 2 minutes or after stopping. Now the first change starts the timer and
  later ones join it (at most 8 s)
- Other TVs check the profile in use every 20 s (one small request when nothing changed), so progress from another
  TV shows within seconds; account checks (profiles, PINs, addons) stay every 2 minutes
- A TV that is not signed in now says so on Who's watching, with what signing in brings
- New official Fof TV logo: play ribbon on a deep indigo glass tile, "TV" in lavender. App icon, TV launcher banner,
  in-app mark and the phone pages' icon are drawn from vector sources in docs/brand/

## Fof TV 1.3.87 (November 2026)
**FOF Glass, Fof TV's own surface design**
- One shared glass style (Glass.kt) on buttons, pills, settings rows and cards, menus, the sidebar, the header, the
  player's bars and menus, the TV guide panels, Who's watching and the PIN screen: a translucent tinted pane, light
  from above, and an edge that catches light at the top
- Focused posters, game cards and tiles: no colored frame any more; the card lifts with a soft shadow and its rim
  catches light. Buttons stay white when focused (best to read from the couch)
- No live blur: three plain draw layers per surface, cached, so Fire TV stays as fast as before

## Fof TV 1.3.86 (November 2026)
- Fixed a frozen screen ("Freeze · GameDay < MainActivity"): Game Day (reminders, auto-tune for your teams, close-game
  alerts) ran on the main thread, including matching each game against every live channel. It now runs in the
  background; only the switch to the game and the alert use the main thread, and each game is matched once
- After a crash or freeze the TV shows one calm line; the details stay in Settings > Diagnostics and on the phone page
- Profile PIN is optional: "No PIN for this profile" on the create-PIN screen (a PIN can be set later in Manage profiles)

## Fof TV 1.3.84 (November 2026)
**One account for the household, like Netflix**
- Sign in once per TV (email and password on the phone); it stays signed in through restarts. Every profile of the
  account appears on every TV signed in to it
- Each profile has its own PIN (4 to 6 digits), checked by the account service with a lockout after wrong tries;
  existing profiles set theirs the first time they are opened. "Forgot PIN" asks for the account password
- The TV remembers the profile last opened (no PIN to come back to it), unless "Ask for the PIN every time" is on
- Stremio addons, the Real-Debrid token and the provider playlist belong to the account (encrypted on the server):
  added once, they are on every TV
- Continue Watching, watched episodes, My List, favorites, sports teams and taste are saved per profile in the account;
  newer progress wins, a TV that was offline cannot overwrite it
- Settings > Account & devices: signed-in TVs, rename, sign out one device, sign out all others, sign out this TV
- Earlier personal sign-ins (one per profile) are taken over: their saved data goes into the matching profile

## Fof TV 1.3.83 (November 2026)
- "Sign in with your phone" opens a short page with only email, password and Sign in; everything else syncs by
  itself (addons, lists, Continue Watching, taste). The full settings page stays on the normal phone code

## Fof TV 1.3.82 (November 2026)
- Signing in to your account on another TV now brings your Stremio addons (and your playlist, when that TV has none)
  automatically, also for the family owner. Nothing already on that TV is removed or replaced
- The owner's TVs keep the shared family setup up to date on their own: addons added on any of them are shared
  without pressing Share

## Fof TV 1.3.80 (November 2026)
- Live games also come from your Stremio addons (Pengu and other live/sports addons): their live channels and events
  are searched for the game, and matching streams are offered right after channels named after the game. Watch Live
  asks the addons first (up to 4 seconds)
- Live TV guide restyled like TiviMate: video preview top left with the show info beside it, flat slate rows with thin
  lines, channel logos without boxes, the chosen group as a light bar, light focus with dark text, thin time line

## Fof TV 1.3.79 (November 2026)
**Live games: right channel, fresh scores**
- European national teams (Spain, England, France …) are on Fubo and ViX in the US, not FOX: the app now looks for
  those channels ("fuboTV", "Fubo Sports", "ViX", "ViX+" …)
- Channels whose name lists the game ("Fubo 03: Spain vs England") are found in the whole channel list, not only in
  the sports groups. Order: your own pick → channel named after the game → TV guide → network → usual networks
- Scores refresh every 8 seconds (Sports page, the score in the corner) and every 10 seconds on Home

**Every profile is its own account**
- A new profile first asks "Do you already use Fof TV?". Yes: scan the code, sign in on your phone, and that person's
  Continue Watching, avatar, name, teams, taste and favorites come right over – no questions. No: the quick taste setup,
  with "Keep it on every TV" at the end
- Sign-in on the phone is one form: email and password (the same form creates a new account), name, and an optional
  family invite code. No avatar or mode to pick first
- Each profile on a TV signs in on its own, so everyone in the house has their own Continue Watching on every TV

## Fof TV 1.3.78 (November 2026)
- Live games: national-team soccer (Spain, France, England … in the Nations League, qualifiers and friendlies) finds
  its channels: FOX, FS1, FS2, FOX Deportes. When ESPN names no channel and nothing else matches, the channels that
  usually carry that sport are offered (tried one after another), so "no matching channel" no longer appears for a game on TV

## Fof TV 1.3.77 (November 2026)
- Live games: the score in the corner kept the score from when you started watching (it was only refreshed on the
  Sports page). It now refreshes itself every 12 seconds while you watch, so it matches the broadcast
- Your teams: no more "Points!" alert for every score. You get one alert when the game starts, and the close-game
  alerts at the end

## Fof TV 1.3.76 (November 2026)
**Make Fof TV yours (every profile)**
- The first time a profile is opened, a few quick questions: which sports you follow (NFL, NBA, WNBA, college,
  soccer), your teams, shows and movies you love, favorite genres. Everything can be skipped
- The answers shape that profile: Sports and the Home live row show only your sports, your teams' games come first,
  "Because you like …" rows from your favorites, your genres first. Redo it any time: Manage Profiles → profile → Your taste
- Travels with your account, like your teams and leagues

**Avatars like Netflix**
- Pick a scene from a show or movie (the same artwork the app shows on Home), a player from the teams in Sports (ESPN
  photos), or upload your own photo on the phone page ("Your avatar"). Search by name, preview, confirm
- The picture follows you to every TV you sign in on, your own photo included
- Profiles without a picture show their first letter on a color tile; the built-in 3D avatars are gone

## Fof TV 1.3.75 (November 2026)
- New Fof TV logo: a white F whose middle bar is a play button, on a graphite tile. App icon, Fire TV banner, menu,
  welcome screen and start screen
- Live games: when a channel does not start, the next one is tried after 6 seconds (was 9)
- Movies and episodes from the addons: a source that shows nothing for 12 seconds is replaced by the next one (was 20)
- Live TV: the Rewind button jumps back to the previous channel; Sports sits right under Favorites

## Fof TV 1.3.74 (November 2026)
**Avatars, redone**
- 73 avatars in six collections: TV Shows, Movies, NBA, Soccer, NFL and More Sports: polished 3D characters and
  athletes on cinematic color tiles (original art, no real people or studio characters: those need licenses)
- New selection screen: "Choose Your Avatar" with category tabs, search, the name of the focused avatar, a large preview
  with "Use this avatar", then the profile card (avatar, profile name, "as The Detective", change)
- The avatar shows everywhere: Who's watching, the profile button at the top of Home, Settings → Profiles, and the
  phone sign-up page; it travels with your account to other TVs
- Pictures ship inside the app (instant, also offline). Catalog: assets/avatars/catalog.json; new avatars or collections
  are a picture and a line there

## Fof TV 1.3.72 (November 2026)
**Your watching follows you**
- Signed in with a Fof account, your Continue watching (to the second), watched episodes and movies, Recently watched,
  My List, favorites and channel lists are saved to your account and come back on every TV you sign in on
- It syncs a few seconds after you stop watching or change a list, when you leave the app, when you come back, and
  every 2 minutes. If two TVs changed something at the same time, both are kept (per title the newer state wins)
- The account is linked to the profile that was active when you signed in on that TV; the phone page shows which one
  and when it last synced (Family account → Your watching)
- Only you can read your saved data (checked on the account service)

**Welcome screen and avatars**
- New avatars: bold Netflix-style color tiles with friendly faces (24 to choose from), drawn by the app, so they show
  instantly and also work offline. The phone sign-up page shows the same tiles
- "Who's watching?" redone: slowly drifting poster wall, Fof TV mark with greeting and time at the top, larger tiles and
  names, no hint lines, and a "+" tile to add a profile (asks for the master PIN when one is set)

**Playback**
- DragonStreams: MP4 links are never used any more (they often played the wrong title); only MKV and CDN links
- "Skip intro" is always in English (it showed in German until the controls opened)
- After "Skip intro" the episode keeps playing instead of stopping

**Fixed**
- Opening the first video after starting the app could freeze the screen for several seconds and Android closed the app
  ("not responding"): the check for the extra audio decoder (AC3/DTS) now runs in the background at start

## Fof TV 1.3.70 (November 2026)
**Look**
- Premium neutral look: the red accent is gone. Buttons, focus, the player's seek bar and progress bars are platinum white; intro and credits marks on the seek bar are soft amber; no glow under the played part
- Welcome screen: white logo, soft neutral light instead of the red glow

**Family**
- First start on a family member's TV: "Join my family" right on the playlist screen; the screen closes by itself once the family playlist arrives
- The owner's TV gets its setup back from the account after a reinstall (when it has no playlist yet)
- Problem reports: a crash, frozen screen or forced close on a family TV is sent to the account once; the owner sees them on the phone page (Family account → Problems on family TVs)

**Updates**
- Update channels: every new version goes to the owner's TV first (early updates). After 24 hours without problems it becomes the version everyone else gets, and the install link serves it. Settings → App update → "Early updates" switches the channel
- Install link for new TVs (Downloader): is.gd/getfoftv (always the latest tested version)
- New private signing key with key rotation: Android 9 and newer move to the new key through a normal update (no reinstall); the old, published key can no longer sign updates for them

**Sports**
- Home's live games row shows NBA and soccer only

**Fixed**
- Three text files started with a hidden byte-order character (Lint errors); now written as an escape

## Fof TV 1.3.68 (November 2026)
**Shows from the addons (Netflix-style)**
- The next episode plays by itself when one ends (with the "Next episode" countdown); in the last 3 minutes its stream is already looked up and chosen, so it starts right away
- The next episode uses the same addon and quality that worked for this one (only a source whose file name confirms that very episode); if none is confirmed, a message says so instead of playing something else
- Finished episodes are marked as watched, and Continue watching moves on to the next episode (addon shows were not linked to their episode list before)
- "Skip intro" (and credits) also for addon shows when the intro database knows the episode (the show's TMDB number now comes from Cinemeta, no key needed)

## Fof TV 1.3.67 (November 2026)
**New**
- Family account: the owner's account holds the shared setup (provider playlist and Stremio addons). Family members sign up on the phone page (Who's watching → "Sign in or join your family") with email, password, their name, their avatar and the owner's invite code; their TV then loads the family playlist and addons by itself and keeps them current (every 3 hours). Each TV keeps its own pages and settings. Owner on the phone page: "Share" (this TV's setup to the family) and "New code" (invite for one person, 14 days)
- Who's watching: poster wall from popular titles behind the profiles, the family line under the title

**Changed**
- Close-game alerts only for NBA games

## Fof TV 1.3.66 (November 2026)
**Fixed**
- Continue watching on Home showed "Connection lost", then "Playback not possible" for movies and shows from the addons: it replayed the saved address, but addon and Real-Debrid links expire after a few hours. It now finds a fresh stream for that title and episode (the last one that worked first) and starts at the saved spot, like Continue watching on the other screens already did. Right after start it also waits a moment for the addons to load

## Fof TV 1.3.65 (November 2026)
**New**
- Shared provider login (e.g. 4 streams for the family): before a channel starts, the app asks the provider how many streams run on the login right now. When all are in use, nothing starts and a message says so, with "Try again" – instead of the provider cutting off someone else's stream or blocking the login. Switching channels on a TV that is already watching never counts twice; multi view tiles count one each. If the provider does not answer within 2.5 s, playback goes ahead

## Fof TV 1.3.64 (November 2026)
**Sports**
- The overview always opens at the top (Live now): rows arriving later no longer leave the page scrolled down; once you move into the list it stays where you are
- Live scores refresh every 12 s (was 30 s), games about to start or just started every 20 s, the match page every 15 s, the score box and Home's live row every 15–20 s; each answer is fresh (past ESPN's edge cache)

**Profiles**
- Who's watching: larger rounded portrait tiles; hold OK on a profile to choose its picture right there
- New portrait avatars (16, most of them Black men and women) next to the earlier flat set; profiles without a choice get a portrait instead of a random cartoon
- Test TV checks that every avatar picture loads

## Fof TV 1.3.63 (November 2026)
**Faster**
- Playback starts with less buffered first (about 1 s instead of 1.5–2.5 s) – channel switches and Play feel quicker; after a stall it still waits for a safe buffer
- A Real-Debrid link unlocked once is reused for 30 minutes (playing the same title again starts at once)

**Polish**
- Titles without artwork (or whose image fails) show their name on a colored card instead of an empty box; channels without a logo show their short name (TNT, TBS) in the guide
- A new search starts at the top of the results
- Dark startup screen with the Fof TV mark (no grey flash)
- Calmer loading placeholders
- Diagnostics fully in English

**Reliability**
- Test TV: retries the playlist if the emulator's network was not ready, checks that the list loaded, checks smooth scrolling on Home, and shows its screens and any untranslated text in the report

## Fof TV 1.3.62 (November 2026)
**Improved**
- Search: Back from the results goes to the keyboard (then to the menu), never straight away; common short forms find the full title (GOT, HOTD, LOTR, TWD, TLOU, B99, SVU, BCS …); a search without any hit is tried again shorter (last letter or last word dropped), so a small typo still finds the title
- Sports: the channel match waits until the leagues stop answering, so the page shows its games sooner instead of recomputing in a loop

## Fof TV 1.3.61 (November 2026)
**Faster**
- A list saved before Live-TV-only still held the provider's 290,000 movies and series and was read at every start; they are dropped once and the smaller list is saved

**Fixed**
- Multi view: a tile that cannot play moves on by itself to another channel showing the same game

**Reliability**
- Phone settings page: new "App health" section with version, what is loaded, the speed of this run and the last crash (no photos of the TV needed)
- Every build is tested on a test TV shaped like the real one before release: 23,773 channels named like the provider's ("US: TNT East"), 120,000 movie and episode lines, 2 GB of memory. The run fails, and nothing is released, unless: provider movies/series are skipped, the screen never freezes, the app stays open through search and Live TV, nothing crashes, Home shows posters within 15 s of a restart, the Live TV guide shows the categories, and search finds a person

## Fof TV 1.3.60 (November 2026)
**Changed**
- Search: smaller keyboard with the search text on top and suggestions or recent searches below it, so results get most of the screen. Results in sections: Top results (best matches), Movies, TV Shows, People, Live TV, games and teams, each only when it has hits and never the same title twice. All / Movies / TV Shows / Live TV filter above the results, switching keeps the search

## Fof TV 1.3.59 (November 2026)
**Fixed**
- Games still found no channel when the provider names its channels by coast ("US: TNT East", "TBS (West)"): East/West feeds now count as the network. The usual networks of a competition are always added to what ESPN lists

## Fof TV 1.3.58 (November 2026)
**Changed**
- Live TV opens like TiviMate: the last watched channel plays in the corner above the TV guide (categories on the left, channels with their program grid below). Back once shows the channel full screen, Back again returns to where you were

## Fof TV 1.3.57 (November 2026)
**Fixed**
- "No channel found" for games ESPN lists without TV networks (USA vs Haiti on TBS/truTV/Universo): the usual US networks of the competition are tried then (USMNT, Mexico, Premier League, Champions League, LaLiga, Bundesliga, Serie A, Ligue 1, Liga MX and more)

## Fof TV 1.3.57 (November 2026)
**Changed**
- Sports follows soccer (all top leagues and cups), basketball (NBA, WNBA, college) and football (NFL, college) only: about 40 leagues instead of 60, so it loads faster
- Clean overview: Live now, Starting soon (next 3 hours), My teams, then Soccer, Basketball and Football sections (today plus the coming week), and the channels at the end. Popular leagues, sport tiles and news moved off the overview
- Flat game tiles without color gradients (cleaner, cheaper to draw), one name line under each tile
- Sports channels: ESPN networks and NBA TV only (games still play on any matching channel)
- Four tabs: Overview, Live, Schedule, Leagues

## Fof TV 1.3.56 (November 2026)
**Faster**
- The provider is used for live TV only: its 125,000 movies and 166,000 series are no longer read at start or downloaded on refresh (movies and shows come from the addons). The app works with about 24,000 titles instead of 315,000: faster start, less memory, search ready much sooner. Turning "Provider movies/series" on in the phone settings loads them again

**Changed**
- Search in the Netflix style: one poster grid for movies and shows (best match first), "Top searches" when nothing is typed, recent searches only before typing, no filter chips or empty info box

## Fof TV 1.3.54 (November 2026)
**Fixed**
- Search froze and Android closed the app ("app not responding") on the first key press: the screen waited for a lock the background index build held for seconds on a big playlist. Reading no longer waits, and the index is built in the background 12 s after start
- Sports: the Live now row appeared above the screen when live games arrived after the cached rows; the page now jumps to it if you have not scrolled. Golf-style events are listed after team games

**Diagnostics**
- Settings → diagnostics → Speed: how long this run took to show Home, open Sports, show live games and get Search ready

## Fof TV 1.3.53 (November 2026)
**Fixed**
- Search: a short query on a big provider matched tens of thousands of titles and every step after it paid for all of them; hits are now capped at 400 per kind, the heavy dedupe runs in the background, and a source that fails (network, bad data, memory) shows no hits instead of closing the app
- Sports: leagues that can have a game on right now are asked first, so live games appear before the other 60 leagues answer

**Changed**
- Sports overview starts with Live now; the "Today's results" row (finished games) is gone

**Diagnostics**
- When Android closes the app (low memory, not responding, native crash) or the screen freezes for 6 s, the next start shows what happened, with the place it got stuck

## Fof TV 1.3.51 (November 2026)
**Fixed**
- Wrong movie or episode playing: addon streams are now checked against the IMDb id, season and episode and the file name. Another episode, season or title is rejected; unclear sources are marked "Unverified". A playlist title only borrows addon streams that are confirmed
- A resume position is only used for the title it was saved for (a stale position could carry over to another show)

**New**
- Play starts only a confirmed source. If none is confirmed, the source list opens so you can choose
- Settings → Stremio addons: "Auto-select best source" or "Ask me every time"
- Sources button in the player for addon movies and episodes: switch streams without leaving, the position is kept, and a stream that fails returns you to the one before
- "Wrong content" in the player: marks the stream, skips it from now on and tries the next one
- The source list fills in while addons answer, shows quality, HDR/Dolby Vision, audio and size when the addon reports them, and tags each row (Playing, Match, Unverified, Reported wrong)
- The last stream that worked for a title is preferred next time

**Improved**
- Search: an exact title comes first, then titles starting with your words; the same title and year from two catalogs is shown once

## Fof TV 1.3.50 (November 2026)
**Fixed**
- Search closed the app on big playlists: the "On TV" guide search normalized every show title of the whole guide (millions on 20,000+ channels) on each keystroke and kept running after the next keystroke. It now compares without copies, stops when a newer query starts and collects at most 200 hits. Same fix for "Search channels" in the player
- Movies/episodes that never start no longer spin forever: after 20 s without a picture (or two failed reconnects) the next source is tried (other quality, next addon stream, next 24/7 episode), then a clear message
- Sports pages keep trying to take the focus for 1.5 s (the first element can appear a moment later), then the Back button

**Improved**
- Game tiles: background and shade built once and drawn in one pass
- Title page: Trailer moved into More, so Play stays the clear first action
- Live TV: the highlighted channel scrolls its full name
- One section title size on Home, Sports and Search (no accent bar in Search)

**Validated (emulator, 24,000 channels with a 240,000-show guide)**
- Search "lakers" (guide hits) and "denzel" (catalog and person row): results shown, app keeps running
- Home → title → Back and Sports → game → Back return to the same item; cold start 1.5 s to first frame

## Fof TV 1.3.49 (November 2026)
**Fixed**
- Sports: a game on a streaming service (e.g. WSL on "Paramount+") was matched to a TV channel with the same base name ("US: Paramount Network"). "+" now stays part of the network name
- Sports page: rows and enlarged tiles no longer slide over the tab bar
- Title page: the episode list never spins forever; after 15 s the retry screen shows
- Player: focus falls back to the first button when the button a panel came from is not on the bar

**Improved**
- Game tiles: one clear state label (live with match clock, started, final, postponed/canceled); a missing score shows VS, never 0 – 0
- Live player bar: picture format, second picture, quality, score overlay and "open externally" moved to Settings; "Back to live" only shows when behind live; "Other streams" only while games are live
- Posters: flat surface under the image in the clean look (no gradient painted under every poster)
- Startup: sports stores are read in the background; the sports warm-up starts after 6 s instead of 2.5 s

**Measured (emulator, Android TV API 30, CPU rendering, 24,000 channels + 4,000 movies)**
- Cold start to first frame 1.41 s; profile picked to first poster 0.75 s
- Journey: Home → title → Back and Sports → game → Back return to the same item

## Fof TV 1.3.47 (November 2026)
**Smoothness**
- Rows glide continuously: one follower per row moves the cards a share of the remaining distance each frame. Before, every press restarted a 230 ms animation from standstill, so held or quick presses stuttered and lagged behind the highlight
- Opening a title no longer waits on the disk or the keystore: episode progress, history, watchlist, addons and the debrid token are loaded in the background at app start (measured: 21 main-thread samples on the first open, now none)
- Performance test: main-thread sampler for test builds (tag FofProfile), triggered by the test; inactive in release builds

## Fof TV 1.3.46 (November 2026)
**Player seeking**
- The picture holds while seeking and continues from the new spot (as on Netflix); Back cancels and keeps playing
- The timeline marker glides to each new position instead of jumping
- The seek card shows the exact time you land on ("1:12:30 / 2:05:00"), the jump size underneath
- Holding left/right starts with a gentle 2.5x step before the big jumps

## Fof TV 1.3.45 (November 2026)
- When no addon stream plays, the sources window lists what each addon answered (not responding, timed out, HTTP error, no links, only links this app cannot play)

## Fof TV 1.3.44 (November 2026)
**Sports**
- The sports page shows the games first and adds the channel matches afterwards: matching every game to the playlist took seconds on a big playlist, and meanwhile the page showed "No games found today"
- "No games found today" only when the feed itself has no games

## Fof TV 1.3.43 (November 2026)
**Updates**
- The update is written into the installer off the main thread (the screen froze for a moment), with a note that Fof TV closes briefly
- After an update the app opens itself again with the new version (where the system allows it)

## Fof TV 1.3.42 (November 2026)
**Sports**
- The last ESPN answers are saved on the device: after a restart or an update the sports page opens with the last known games at once and refreshes them
- Today's games of all leagues load in the background 2.5 seconds after the app starts, before Sports is opened

## Fof TV 1.3.40 (November 2026)
**Sports**
- Games ESPN has no live data for (smaller cups and leagues) no longer stay "Upcoming" after kickoff: they show "Started", and drop off three hours later
- Opening Sports no longer shows "No games found today" while leagues are still loading (an old empty cache counted as an answer)
- League answers are collected and the page is updated at most every 400 ms instead of after every single league (dozens of rebuilds in the first seconds)

## Fof TV 1.3.39 (November 2026)
- Player: "Other streams" button on live channels lists every channel found for the game being watched (channels that worked before are marked); also works for a channel opened directly, by finding the live game it shows

## Fof TV 1.3.38 (November 2026)
**Speed**
- The compile profile now covers the app's own code (the rule had a syntax error, so only libraries were listed)
- Updates install through an installer session that hands the profile to the system (base.dm): the new version is compiled during the install instead of running uncompiled until the device compiles it while idle. Falls back to the installer screen if the session fails

## Fof TV 1.3.37 (November 2026)
- Menus opened with a long press (Multiview tiles, profiles) no longer close the moment the OK button is released; only a new press picks an option

## Fof TV 1.3.36 (November 2026)
**Sports**
- Soccer and NBA lead the sports page: their games of the coming week, live first
- Soccer covers 35 competitions: the big leagues, cups, women's leagues, Champions/Europa/Conference League, Libertadores, Concacaf, Nations League and international friendlies

**Search**
- Fixed a crash while typing (duplicate list keys from repeated catalog or guide entries); sports search now uses one request per league and keeps its result 3 minutes

## Fof TV 1.3.35 (November 2026)
**24/7 shows**
- New "24/7" button on a show's page: the show plays without end, in order (from the episode last watched) or shuffled; each episode gets a fresh addon link, an episode that will not play is skipped, at the end it starts over
- Next key on the remote skips to the next episode of the channel

## Fof TV 1.3.34 (November 2026)
**Profiles**
- Manage Profiles > a profile > Change avatar: a gallery of 22 modern illustrated avatars, among them Black men and Black women in several looks; the choice is kept per profile and cleared when the profile is deleted

## Fof TV 1.3.33 (November 2026)
**Search**
- One search finds everything: movies and shows (Cinemeta), titles of a person (TMDB, e.g. an actor's name), live and upcoming games, teams and leagues (ESPN, next three days), live channels and shows on TV now or later today
- Live games play at once on the best matching channel; other games, teams and leagues open their page in the sports area
- Search is shown in the menu right below Home (one-time menu update); filters: All, Movies, Shows, Live TV, Sports

## Fof TV 1.3.15 – 1.3.20 (November 2026)
**Catalog**
- One catalog for Home, Movies, Series, the big picture and the top buttons: Cinemeta (popular now, new this year, genres, top rated), kept on disk for instant rows (`Catalog.kt`)
- A catalog title opens as the provider's copy when the playlist has it (English, exact year and 1080p preferred), otherwise with the Stremio addon streams
- Stremio-only series load their seasons and episodes from Cinemeta; picking an episode opens its streams
- Provider category rows removed from Home, Movies and Series

**Playback**
- One-click play: the title page asks the addons ahead; Play starts the best stream (1080p direct link first). Can be turned off on the settings website
- Title logos on the big picture and the title page

**Sports**
- One press plays the best channel; no picture within 9 s or a failed stream moves to the next channel of the game; channels that worked are marked Verified and tried first (`SportSession.kt`)
- Up/Down in the player switches between live games; score bug and live ticker over the picture
- Close-game / overtime popup: OK switches to that game
- Multiview (2 x 2) from the sports Live tab; My Teams row with countdown and auto-tune for every game of your teams
- Team colors on game cards; spoiler-free mode hides scores everywhere

**Look and speed**
- R8 optimizes the libraries by default (`FOF_R8=0` turns it off); startup profile (`baseline-prof.txt`, profileinstaller)
- Rows glide once per key press; catalog posters and pictures need no TMDB lookup per card
- Default design: Fof Premium (red on true black) with Inter; Fof Coral stays as a preset

**Settings website**
- `http://<TV>:<port>/s` (QR via the phone icon in the menu): home rows, one-click play, big picture speed, Stremio addons. The server starts with the app

## Unreleased
**Playlists (T-009)**
- Xtream: any number of backup server addresses per login (same username and password). If the main server stops answering, the app switches to the next one by itself, for the playlist, TV guide, catch-up and streams
- Each server shows whether it is reachable or since when it is not; the playlist row in Settings > Playlists lists servers that are down
- Backup servers are included in the backup export and import

## 1.3
[PENDING: Änderung eintragen]

## 1.2
**Removed**
- Optional backup to Google Drive (sign-in with a code). Planned again for 1.4 as LiveSync. The old code is in tag V1.1

[PENDING: Änderung eintragen]

## 1.1
**Updates and your data**
- In-app updates from GitHub Releases: the app checks once a day and shows "Update available" in the bell; one click downloads and installs
- Release signing via `keystore.properties` (see docs/RELEASE.md) so updates install over the old version and keep history, favorites and settings

**Playlists**
- Xtream: if `get.php` fails or returns no playlist (e.g. custom error codes like 884), the app loads the account through `player_api.php` automatically
- Several playlists at the same time: "Also show" in Settings > Playlists; movies and series merged (duplicate movies once, same series as one series with several sources), "Source" filter in Movies/Series, source switch in Live TV
- Stalker/Ministra portals (portal address + MAC): live channels and movies
- M3U file from the device (file picker) or uploaded from the phone page

**Live TV**
- Rewind live TV (optional on-device buffer, 256 MB – 2 GB), pause without missing anything, "Back to live"
- Record the current show (from the buffer, no second connection), storage internal or USB, recordings list in Live TV
- Endless reconnect for live streams, automatic reconnect when the server ends a stream
- New "Sports" section: sports live now and coming up (from the TV guide), all sports channels

**Player**
- MPEG-DASH (.mpd) streams; unsupported formats show a message instead of crashing

**Interface**
- View options moved from the header to Settings > View, with a live preview of card size and artwork
- Sidebar on the left, right or top; icons only or always with text
- Phones: landscape by default, tap for controls, double-tap left/right to skip

**Sports, playlists, second stream**
- Sports hub with filters: sport (football, basketball, tennis, F1, MMA, ...) and time (now, today, tomorrow, next 48 h)
- In the Live TV list you can switch the playlist (or "All playlists") without going into the settings
- Second stream in the live player: picture-in-picture or split screen, sound from either stream, swap streams. Arrangement, window size (4 sizes) and corner are saved (Settings > Player > Second stream)

**Phone search**
- New button at the bottom of the sidebar: shows a QR code. Scan it and search movies, series and live channels on your phone (a web page served by the TV, same Wi-Fi, nothing to install). Tap a result to play it on the TV; pause, skip, stop and volume buttons included

**Languages**
- Dutch (Nederlands) is the 10th language

**Metadata**
- Own API keys for TMDB and OMDb in Settings > API keys
- Without keys: description, cover, rating, genres, running time and trailer straight from the Xtream provider
- OMDb ratings also without TMDB (lookup by title and year)
- Rating order for sorting and "Top rated": IMDb, Rotten Tomatoes, TMDB, provider

**Interface (new)**
- Settings > View rebuilt: 5 tabs (cards, sidebar, grid, home, categories) with a live preview of every option
- New "Donate" card in the settings (PayPal link and QR code)

**Transfer**
- Transfer history, favorites and settings to another device over Wi-Fi (optionally with playlists)
- QR codes: scan instead of typing the address (add playlist from phone, Wi-Fi transfer, Google sign-in)
- Settings > About: optional donation link (PayPal) with QR code
- Much faster loading of large Xtream accounts: series episodes are fetched when a series is opened instead of 50,000 requests while loading
- Optional backup to Google Drive (sign-in with a code, see docs/GOOGLE_DRIVE.md)
- Read the last crash report on the phone (no clipboard needed)

## 1.0 - first open-source release
- Android TV / Google TV / Fire TV IPTV player for Xtream Codes and M3U playlists
- Home, Movies, Series, Live TV with TV guide and catch-up
- Cinema and grid browse views, filters, search with typo tolerance
- Player with audio/subtitle selection, FFmpeg audio decoder, skip intro/credits, source fallback
- Profiles, parental controls, history, my list, favourites, backup and restore
- 9 languages, 12 colour themes
- Licensed under GPL-3.0
