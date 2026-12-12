#!/usr/bin/env python3
"""
Watch Together end-to-end check against the real account service (Supabase), the way two TVs use it.

Two signed-in sessions of a dedicated test account ("TV A" hosts, "TV B" is invited) go through what the TV app does:
presence rows with the targeted invitation marker, a party started by A, B joining with the code, both on the realtime
channel, A's play/pause/seek reaching B, B's control broadcast reaching A, the version hello, a renewed access token
on the channel, and A ending the party. Every step has a time limit; any failure exits 1 so the release stops.

Needs FOF_SUPABASE_SERVICE_KEY (only to create the test account and its two profiles). The app's own public key and
address are read from FofAccount.kt. Cleans up its rows at the end.
"""
import asyncio, json, os, re, secrets, sys, time, urllib.request, urllib.error

SRC = "app/src/main/java/com/ipvio/stream/FofAccount.kt"
src = open(SRC, encoding="utf-8").read()
URL = re.search(r'const val URL = "([^"]+)"', src).group(1)
ANON = re.search(r'private const val KEY = "([^"]+)"', src).group(1)
SERVICE = os.environ.get("FOF_SUPABASE_SERVICE_KEY", "")
EMAIL = "watchparty-ci@fof-tv.test"
FAILS = []


def http(method, path, body=None, token=None, key=ANON, prefer=None):
    h = {"apikey": key, "Authorization": "Bearer " + (token or key), "Content-Type": "application/json"}
    if prefer: h["Prefer"] = prefer
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(URL + path, data=data, method=method, headers=h)
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            t = r.read().decode() or "null"
            return r.status, json.loads(t) if t.strip()[:1] in "[{n" else t
    except urllib.error.HTTPError as e:
        t = e.read().decode()
        try: return e.code, json.loads(t)
        except Exception: return e.code, t


def step(ok, name, detail=""):
    print(("PASS " if ok else "FAIL ") + name + ("" if ok or not detail else "  – " + str(detail)[:300]))
    if not ok: FAILS.append(name)
    return ok


def setup():
    """Test account with a fresh password and two profiles (service key)."""
    pw = secrets.token_urlsafe(24)
    code, res = http("POST", "/auth/v1/admin/users", {"email": EMAIL, "password": pw, "email_confirm": True}, key=SERVICE)
    if code not in (200, 201):
        code, res = http("GET", "/auth/v1/admin/users?per_page=1000", key=SERVICE)
        users = res.get("users", []) if isinstance(res, dict) else []
        uid = next((u["id"] for u in users if u.get("email") == EMAIL), None)
        if not uid: sys.exit("could not create or find the test account: " + str(res)[:200])
        http("PUT", "/auth/v1/admin/users/" + uid, {"password": pw}, key=SERVICE)
    else:
        uid = res["id"]
    profiles = []
    for slot, name in ((0, "CI Host"), (1, "CI Guest")):
        code, res = http("POST", "/rest/v1/fof_profiles?on_conflict=account_id,slot", {"account_id": uid, "slot": slot, "name": name, "deleted": False},
                         key=SERVICE, prefer="resolution=merge-duplicates,return=representation")
        if code not in (200, 201): sys.exit("could not make profile: " + str(res)[:200])
        profiles.append(res[0]["id"])
    return uid, pw, profiles


def sign_in(pw):
    code, res = http("POST", "/auth/v1/token?grant_type=password", {"email": EMAIL, "password": pw})
    if code != 200: sys.exit("sign in failed: " + str(res)[:200])
    return res["access_token"]


class Channel:
    """One TV on the party's realtime channel (same messages as WatchParty.listen)."""
    def __init__(self, name, token, code):
        self.name, self.token, self.code, self.ref, self.inbox = name, token, code, 0, []

    async def open(self):
        import websockets
        u = URL.replace("https://", "wss://") + "/realtime/v1/websocket?apikey=" + ANON + "&vsn=1.0.0"
        self.ws = await websockets.connect(u, open_timeout=15)
        changes = [{"event": "*", "schema": "public", "table": t, "filter": "code=eq." + self.code}
                   for t in ("fof_parties", "fof_party_msgs", "fof_party_members")]
        await self.send("phx_join", {"access_token": self.token, "config": {"postgres_changes": changes, "broadcast": {"self": False, "ack": False}}})
        self.task = asyncio.create_task(self.read())
        return await self.wait(lambda m: m.get("event") == "phx_reply" and m.get("topic") == self.topic, 10)

    @property
    def topic(self): return "realtime:party-" + self.code

    async def send(self, event, payload, topic=None):
        self.ref += 1
        await self.ws.send(json.dumps({"topic": topic or self.topic, "event": event, "payload": payload, "ref": str(self.ref)}))

    async def read(self):
        try:
            async for raw in self.ws: self.inbox.append(json.loads(raw))
        except Exception: pass

    async def wait(self, pred, secs):
        end = time.time() + secs
        while time.time() < end:
            for m in self.inbox:
                if pred(m): self.inbox.remove(m); return m
            await asyncio.sleep(0.05)
        return None

    async def cast(self, m):
        await self.send("broadcast", {"type": "broadcast", "event": "fof", "payload": m})

    async def close(self):
        self.task.cancel()
        await self.ws.close()


def change_on(table, pred=lambda r: True):
    def f(m):
        d = (m.get("payload") or {}).get("data") or {}
        return m.get("event") == "postgres_changes" and d.get("table") == table and pred(d.get("record") or {})
    return f


def cast_on(t):
    def f(m):
        p = m.get("payload") or {}
        return m.get("event") == "broadcast" and p.get("event") == "fof" and (p.get("payload") or {}).get("t") == t
    return f


async def main():
    if not SERVICE: sys.exit("FOF_SUPABASE_SERVICE_KEY is not set")
    uid, pw, (prof_a, prof_b) = setup()
    tok_a, tok_b = sign_in(pw), sign_in(pw)
    code = str(100000 + secrets.randbelow(900000))
    now = time.strftime("%Y-%m-%dT%H:%M:%S.000Z", time.gmtime())
    try:
        # Presence: A online on Home with a targeted invitation, B sees it (the columns the TV writes must exist)
        mark = "invite:%d:%s" % (int(time.time() * 1000), prof_b)
        c, r = http("POST", "/rest/v1/fof_presence?on_conflict=profile_id", {"profile_id": prof_a, "name": "CI Host", "avatar": mark,
                    "item_id": "", "title": "", "season": 0, "ep": 0, "pos_ms": 0, "dur_ms": 0, "device": "CI TV A", "party": code,
                    "updated_at": now}, token=tok_a, prefer="resolution=merge-duplicates,return=minimal")
        step(c in (200, 201, 204), "presence row with party and invitation is accepted", r)
        c, r = http("POST", "/rest/v1/fof_presence?on_conflict=profile_id", {"profile_id": prof_b, "name": "CI Guest", "avatar": "",
                    "item_id": "", "title": "", "device": "CI TV B", "party": "", "updated_at": now}, token=tok_b, prefer="resolution=merge-duplicates,return=minimal")
        step(c in (200, 201, 204), "online-only presence row (no title) is accepted", r)
        c, rows = http("GET", "/rest/v1/fof_presence?select=*&profile_id=eq." + prof_a, token=tok_b)
        row = rows[0] if c == 200 and rows else {}
        step(row.get("avatar") == mark and row.get("party") == code, "TV B reads TV A as online with the invitation for B", rows)

        # A paused guest should be able to acknowledge without a playback save.
        for status in ("seen", "declined"):
            receipt = status + ":" + mark.split(":")[1] + ":" + prof_a
            c, r = http("PATCH", "/rest/v1/fof_presence?profile_id=eq." + prof_b,
                        {"avatar": receipt, "updated_at": now}, token=tok_b, prefer="return=minimal")
            step(c in (200, 204), "TV B posts " + status + " while paused", r)
            c, rows = http("GET", "/rest/v1/fof_presence?select=*&profile_id=eq." + prof_b, token=tok_a)
            row = rows[0] if c == 200 and rows else {}
            step(row.get("avatar") == receipt and row.get("item_id") == "",
                 "TV A reads matching " + status + " receipt without a title change")

        # A starts the party, B joins with the code
        c, r = http("POST", "/rest/v1/fof_parties", {"code": code, "host_device": "ci-a", "host_name": "CI Host", "item_id": "stremio:tt0111161",
                    "title": "CI movie", "kind": "MOVIE", "season": 0, "ep": 0, "live": False, "playing": True, "pos_ms": 1000}, token=tok_a, prefer="return=minimal")
        if not step(c in (200, 201, 204), "TV A starts a party", r): return
        c, r = http("POST", "/rest/v1/rpc/fof_join_party", {"p_code": code, "p_device": "ci-b", "p_name": "CI Guest"}, token=tok_b)
        if not step(c == 200 and isinstance(r, dict) and r.get("ok"), "TV B joins with the code", r): return
        c, r = http("GET", "/rest/v1/fof_parties?select=*&code=eq." + code, token=tok_b)
        step(c == 200 and r and r[0]["item_id"] == "stremio:tt0111161", "TV B reads the party", r)

        # Both on the realtime channel
        a, b = Channel("A", tok_a, code), Channel("B", tok_b, code)
        ra, rb = await a.open(), await b.open()
        step(ra and ra["payload"].get("status") == "ok", "TV A joins the realtime channel", ra)
        step(rb and rb["payload"].get("status") == "ok", "TV B joins the realtime channel", rb)
        await asyncio.sleep(1.5)

        # Host pauses at 42 s: B hears it
        t0 = time.time()
        http("PATCH", "/rest/v1/fof_parties?code=eq." + code, {"playing": False, "pos_ms": 42000, "state_at": "now"}, token=tok_a)
        m = await b.wait(change_on("fof_parties", lambda r: r.get("pos_ms") == 42000 and r.get("playing") is False), 6)
        step(m is not None, "host pause reaches TV B (%.1f s)" % (time.time() - t0))

        # Host plays after a skip to 600 s
        t0 = time.time()
        http("PATCH", "/rest/v1/fof_parties?code=eq." + code, {"playing": True, "pos_ms": 600000, "state_at": "now"}, token=tok_a)
        m = await b.wait(change_on("fof_parties", lambda r: r.get("pos_ms") == 600000 and r.get("playing") is True), 6)
        step(m is not None, "host skip and play reach TV B (%.1f s)" % (time.time() - t0))

        # Guest controls: B's pause broadcast reaches A
        t0 = time.time()
        await b.cast({"t": "ctl", "playing": False, "pos": 610000, "from": "ci-b", "name": "CI Guest"})
        m = await a.wait(cast_on("ctl"), 6)
        step(m is not None and m["payload"]["payload"].get("pos") == 610000, "guest pause reaches the host (%.1f s)" % (time.time() - t0))

        # Version hello both ways, waiting for a loading TV
        await a.cast({"t": "hi", "v": 354, "vn": "ci", "from": "ci-a", "name": "CI Host"})
        step(await b.wait(cast_on("hi"), 6) is not None, "version hello reaches the other TV")
        await b.cast({"t": "wait", "on": True, "from": "ci-b", "name": "CI Guest"})
        step(await a.wait(cast_on("wait"), 6) is not None, "'still loading' reaches the host")

        # Chat message (stored) reaches the other TV
        http("POST", "/rest/v1/fof_party_msgs", {"code": code, "name": "CI Guest", "body": "hello"}, token=tok_b, prefer="return=minimal")
        step(await a.wait(change_on("fof_party_msgs"), 6) is not None, "chat message reaches the host")

        # A renewed sign-in pass on the channel is accepted (the fix for guests that stopped following)
        tok_a2 = sign_in(pw)
        await a.send("access_token", {"access_token": tok_a2})
        bad = await a.wait(lambda m: m.get("topic") == a.topic and (m.get("event") in ("phx_close", "phx_error") or
                           (m.get("event") == "system" and (m.get("payload") or {}).get("status") == "error")), 3)
        step(bad is None, "renewed sign-in pass keeps the channel open", bad)
        http("PATCH", "/rest/v1/fof_parties?code=eq." + code, {"playing": True, "pos_ms": 700000, "state_at": "now"}, token=tok_a2)
        step(await b.wait(change_on("fof_parties", lambda r: r.get("pos_ms") == 700000), 6) is not None, "updates still arrive after the renewal")

        # Host ends the party: B hears it
        http("PATCH", "/rest/v1/fof_parties?code=eq." + code, {"ended": True}, token=tok_a)
        step(await b.wait(change_on("fof_parties", lambda r: r.get("ended") is True), 6) is not None, "end of the party reaches TV B")
        await a.close(); await b.close()
    finally:
        http("DELETE", "/rest/v1/fof_parties?code=eq." + code, key=SERVICE)
        http("DELETE", "/rest/v1/fof_presence?profile_id=in.(%s,%s)" % (prof_a, prof_b), key=SERVICE)


asyncio.run(main())
print("\n%d check(s) failed" % len(FAILS) if FAILS else "\nwatch party check passed")
sys.exit(1 if FAILS else 0)
