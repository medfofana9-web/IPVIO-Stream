# Household provider catalog (metadata only)

Deploy the new `fof-provider-metadata` Edge Function with `index.ts` and `broker.mjs` only after the exact PR passes browser, Android, playback and soak checks. The function is new; no existing tables, policies, passcodes, profile privileges, account RPCs or streaming player configuration are changed.

Set **FOF_TMDB_READ_TOKEN** in FOF TV's Supabase Edge Function secrets. Use the owner's TMDB API **read access token** (not a Supabase key). Enter it directly into the dashboard, never in the repository, client build, screenshots, chat, logs, or guest device. Do not overwrite a different secret. Keep the gateway's JWT verification enabled: the owner has a valid account JWT, and guests use the app's existing public anon JWT plus their guest session token.

Before deploying, verify the live project implements the existing `fof_verified_owner`, `fof_pin_status`, and `fof_guest_me` RPCs with the exact access controls documented in `guest_access.sql`, `accounts.sql`, and `guest_profiles.sql`. There are no migrations for this function. The function calls the RPCs as the existing caller or public guest, never as service_role.

Every metadata request independently authorizes the current unlocked household profile or approved guest. It permits only a fixed set of provider-filtered US subscription discovery queries, weekly trending metadata, and exact IMDb external ID lookups on the fixed TMDB API host, with no redirects or cookies. Responses contain only title metadata, never credentials or playback sources. The bounded cache contains only sanitized metadata and is checked after authorization, with a best-effort per-instance burst limit; it is not a global durable rate limit.

## Validation
- Local: `node desktop/test/provider-broker.test.js` and the existing regression/browser fixtures.
- Live: unauthenticated, locked and revoked sessions must be rejected (including warm-cache requests); test one real approved guest and unlocked household profile with the owner's authorization; confirm automatic connection, movie/series, genre, exact title details and absence of key from client response/storage. Never include real guest tokens or auth headers in logs.
- Physical Android TV, Fire Stick, Mac, iPhone/iPad require actual install/testing; browser fixtures are not live-provider or physical-device results.
- In native Android the existing configured key remains a fallback only when the new household metadata service is absent/not configured; kids mode remains excluded. The shared renderer retains a session-only personal-token fallback if the household service is unavailable.
