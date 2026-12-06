# FOF TV 2.0 — cross-device quality plan

Priority hardware: onn 4K Android TV; also Fire TV, Mac, and iPhone. Preserve the existing TV rail, artwork, profiles, account, playlists, and playback features. Use authorized media only. Do not weaken release gates.

## Implemented in the initial reliability branch (pending CI and physical-device tests)
- TV: channel grouping cache generation guard and precomputed quality ranks; lazy row content types; reset stale recommendation results.
- Shared Mac/iPhone renderer: bounded VOD stall recovery, position-preserving source changes, native playback reload guard, stale profile response guards, embedded English caption preference.
- Native iOS: report VLC mid-playback errors to the shared recovery path.
- Mac: downloaded renderer blob integrity verification and crash rollback; new shell required.
- CI: JavaScript syntax checks and recovery-position and sports matching tests alongside Android checks.

## Remaining implementation and validation
| Workstream | Acceptance criteria |
|---|---|
| Playback | First-frame and stall metrics; validate network loss, midstream recovery, device changes and multiview with real authorized fixtures. Tune onn/Fire buffer only after memory measurements. |
| Subtitles | External subtitle lookup and release-aware synchronization on Mac/iPhone, native VLC track controls, persistent per-profile preferences. Test exact episode, offset, drift and missing tracks; do not claim universal coverage. |
| TV rendering | Profile actual onn scrolling, GPU frame times, image decode and memory; retain existing visual design and focus restoration. |
| Account | Durable per-profile offline progress outbox, correct season transitions, secure tokens, conflict and removal tests, device management. |
| Security | Sandboxed Electron renderer with restricted network bridge; no silent credential downgrade; signed update manifests for all clients; secure storage; dependency and backend permissions review. |
| Sports | Same-event accuracy, audio selection and bounded multiview on low-memory TVs, favorites and spoiler preferences. |
| Discovery | Profile-specific deduplicated recommendations and useful title diversity. |
| Cinema and remote | Verify skip/next controls, subtitle appearance, phone remote pairing and casting; use existing features instead of duplicating them. |
| Diagnostics | Local redacted playback and device metrics; measured benchmarks and cross-platform integration tests. |

Proposed controlled-fixture goals: cached startup <2s, live first frame 1–2s, VOD startup <5s where provider permits, 60 fps navigation on capable hardware, cached search <300ms. Report measured p50/p95 and failures instead of promising these targets. Do not publish before CI and relevant hardware smoke tests.

## Follow-up changes committed to the same branch
- Offline resume queue, metadata-based next season transitions, single-flight refresh and TV compare-and-set sync.
- Online English caption fallback and manual timing for the shared player; native VLC caption bridge (new IPA).
- Six-digit local phone pairing, safer multiview tile capacity and audio, cached card gradients and local performance display.
- Git blob integrity checks for both Mac and iPhone, restricted desktop IPC/navigation, fail-closed provider HTTPS, native iPhone compile check and main-only release publishing.
- Shared profile-specific discovery, duplicate filtering, device management, local playback health, and safer stale page results.

Outstanding: hardware benchmarks, accurate subtitle fingerprint and voice alignment parity on native paths, signed manifests with owner-managed signing keys, fully sandboxed Electron network bridge, secure credential migration, real backend authorization test, and native packaging and runtime validation. These are not marked completed. Existing TV buffering caps remain unchanged pending hardware evidence.

## Further implementation
- Fixed the CocoaPods Debug configuration and improved native build error visibility.
- OS-backed session migration via macOS safeStorage and iOS Keychain; desktop renderer process sandbox enabled with a tighter content-security policy. Cross-origin provider access remains a compatibility dependency; a restricted networking bridge is still needed before enabling full web security.
- Added bounded exact-file subtitle fingerprint lookup, native manual subtitle timing and persisted caption choices, and native stall recovery. Voice-based automatic alignment is still specific to Android; the new hash/offset paths do not guarantee dialogue alignment for unmatched releases.
- Verify SHA-256 for downloaded Mac shell assets. Independent signed manifests require deployment signing configuration and client trust-root provisioning.
