# Cinema release validation

This is a release candidate, not a release. Keep the existing Android Early channel, automatic stable promotion after 24 hours, device-health gate, signing and guest data boundaries. Do not merge until the exact candidate has passed automated checks and device validation.

## Automated validation

- FOF TV pull request checks: Android unit tests and debug assembly; desktop/shared renderer regression tests; Chromium and WebKit browser-rendered offline journeys (desktop, iPhone and iPad sizes); Mac Intel/Apple Silicon packaging with verified ad hoc signing; unsigned native iOS compilation and iPhone/iPad simulator launch. These are pre-release artifacts only, not production updates. The browser fixtures intentionally replace real sign-in and use synthetic catalog data; they cannot verify actual provider or customer-network behavior.
- Performance test: generated 4,000-movie and 24,000-channel playlist, navigation and search, memory and frame metrics, no app crash/freeze, no regression from previous passing measurements.
- Playback test: expired links, unavailable streams, recovery and seek, and fast channel zapping.
- Soak test: eight rounds of normal TV navigation and playback, memory and stability.
- Check all test jobs for the proposed commit, not for a different branch or an older release.

## Manual release gate (not yet performed)

Repeat the following on onn 4K, Fire TV Stick, Mac, iPhone, iPad and web (Safari and Chromium); use authorized test media and an owner plus guest test profile.

| Journey | Expected result |
| --- | --- |
| Home / Movies / Series | Artwork has stable dimensions, no flashing while scrolling, no empty shelves, consistent navigation, no clipped labels. |
| Remote / keyboard / touch | Reach every visible destination and playback control; focus stays visible and Back restores the prior title and scroll position; no unintended selection on rapid key repeats. |
| Detail / Episodes / List | Play, resume, start over, seasons, source selection, saved titles, ratings, trailers and return from detail work; correct episode starts. |
| Search | Rapid typing, mixed results, clear query, no stale results after navigation; keyboard and touch accessible. |
| Sports / Live TV | Verify supported sports and actual game identity, current programme titles, guide, source switches, channel zapping, score preference, multiview. |
| Playback | Test play/pause, audio/captions, intro/credits, seeking, source recovery, offline/reconnecting, rotation, Fullscreen, Next Episode and Watch Together invitations. |
| Profiles / welcome / settings | Owner and guest access stay isolated; guest can reach allowed catalog and sign out; PIN/profile changes and sync stay correct. |
| Background / resume | App resumes without black screen or lost position; repeat at least 20 times on each mobile device. |

Measure scrolling at the actual display refresh rate; target sustained 60 fps where possible, no visible freezes, p95 frame time close to a display frame, and no regression in startup or memory on low-memory TV devices. Emulator frame timings are comparative, not evidence of physical device smoothness. Record device model, OS, exact candidate SHA, date, test outcome and any failures. No untested platform is marked passed.

After verification and merge, check signed published artifacts for the actual merge commit. Do not manually promote or bypass safeguards.
