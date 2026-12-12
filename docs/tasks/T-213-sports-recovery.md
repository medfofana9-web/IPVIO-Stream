# T-213 Sports recovery

Goal and scope: prioritize reliable same-game options without probing a second stream on a limited playlist.
TV uses SportHealth, SportWatch, SportSession and PlayerScreen. Mac and iPhone share desktop/renderer/app.js.
League history is local, limited to 240 rows, and expires after seven days. Failures lower priority for ten minutes.
A successful start clears the cooldown. Incorrect provider metadata can still misidentify a broadcast.

Acceptance: a failed exact feed yields to an exact backup. No unrelated event can gain eligibility through history.
On a TV, interrupt a fixture after first frame, verify the backup and retry limit, then try another league and manual selection.
On Mac and iPhone, freeze a game for 12 seconds and verify a same-game backup starts before reconnecting to the frozen feed.
Status: implemented. Node regression tests and Compose state check passed locally. Android unit tests and native builds require CI.
