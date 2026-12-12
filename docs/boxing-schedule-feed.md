# Boxing in FOF TV

Sports has a Boxing filter on Android TV, Mac and iPhone. The default discovery source is the account's TV guide. A program must explicitly identify boxing (title or channel/category) and contain a two-fighter matchup. Replays, generic PPV placeholders, unrelated sports and expired programs are excluded. A guide event's `On now · TV guide` indicates the listed broadcast window, not a verified live bout or ring-walk time. Android uses its loaded XMLTV guide; desktop and mobile check the next two Xtream guide entries for up to 24 relevant provider channels, with four concurrent workers. No guide means no guide-derived matches.

For broader cards, undercards and independently reported live/final status, an authorized schedule server may expose normalized HTTPS JSON. On Mac or iPhone: Sports → Boxing → Boxing schedule settings. Enter the endpoint (no credentials, query parameters or fragment) and save; this account setting syncs to Android on account refresh. Keep any provider API key server-side and obtain the appropriate data rights. No provider key or subscription is bundled.

The endpoint returns a JSON object with `events`, each containing a stable unique `id`, `a` and `b` fighter objects (`name`, optionally `id` and HTTPS `photo`), UTC ISO-8601 `start` (with `Z`), `status` (`scheduled`, `live`, `final`), optionally `card`, `venue`, `note`. Omit cancelled and time-unknown bouts until confirmed. Only `live` explicitly from the source is independently reported live. Use actual bout times; do not treat the card start as each undercard's start. Example (synthetic test fixture):

```json
{"events":[{"id":"example-1","a":{"name":"Example Fighter A"},"b":{"name":"Example Fighter B"},"start":"2027-01-01T23:00:00Z","status":"scheduled","card":"Example fight night"}]}
```

Serve the endpoint with an appropriate CORS policy for desktop/web clients. The app refreshes the schedule at most every two minutes. Generic PPV feeds are not automatically chosen; both fighters or a matching current guide listing are required. The presence of a listing does not establish stream availability or playback rights. Actual devices and provider coverage must be tested before claiming complete event discovery.
