#!/usr/bin/env python3
"""Test-only fixed catalog and paired Android TV remote benchmark (ABBA)."""
import functools
import http.server
import json
import pathlib
import re
import statistics
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zlib

APP = "com.fof.tv"
HOST = "http://10.0.2.2:8765"
TITLE = re.compile(r"Benchmark (?:Movie|Series) \d{3}")
OUT = pathlib.Path("controlled-nav")
SOURCE = pathlib.Path("app/src/main/java/com/ipvio/stream")


def replace(path, old, new):
    data = path.read_text()
    if data.count(old) != 1:
        raise RuntimeError(f"Fixture patch drift in {path}: {old}")
    path.write_text(data.replace(old, new))


def prepare(root):
    root = pathlib.Path(root) / SOURCE
    replace(root / "Catalog.kt", 'private const val CM = "https://v3-cinemeta.strem.io"',
            f'private const val CM = "{HOST}"')
    # Isolate exactly the same movie/series shelves, independent of sports schedules,
    # account history, hero rotation and external recommendation/catalog changes.
    replace(root / "HomeScreen.kt", "for (blockId in HomeLayout.order) {",
            'for (blockId in listOf("stremio")) {')
    replace(root / "HomeScreen.kt",
            'if (ready.isNotEmpty() && HomeLayout.shown("hero")',
            'if (false && ready.isNotEmpty() && HomeLayout.shown("hero")')


def meta(kind, i):
    name = "Series" if kind == "series" else "Movie"
    ident = f"tt{9900000 + i + (10000 if kind == 'series' else 0)}"
    return dict(id=ident, imdb_id=ident, type=kind, name=f"Benchmark {name} {i:03}",
                poster=f"{HOST}/poster/{i}.png", background=f"{HOST}/backdrop/{i}.png",
                description="Fixed navigation benchmark title.", imdbRating="7.2",
                genres=["Drama"], runtime="95 min", releaseInfo="2020")


@functools.lru_cache(maxsize=160)
def artwork(w, h, i):
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))
    rows = b"".join(b"\0" + bytes(((i * 13 + y // 4) % 256,
                                  (i * 31 + y // 3) % 256,
                                  (i * 7 + y // 2) % 256)) * w for y in range(h))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


class Fixture(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        path = self.path.split("?")[0]
        parts = path.strip("/").split("/")
        if path == "/test.m3u":
            body = "#EXTM3U\n" + "".join(
                f'#EXTINF:-1 tvg-id="ch{i}" group-title="USA | Sports",US: Channel {i}\n{HOST}/live/{i}.ts\n'
                for i in range(23773))
            return self.send(body.encode(), "audio/x-mpegurl")
        if parts[0] == "catalog" and len(parts) >= 3 and parts[1] in ("movie", "series"):
            skip = re.search(r"skip=(\d+)", path)
            start = int(skip.group(1)) if skip else 0
            body = {"metas": [meta(parts[1], i) for i in range(start, min(start + 40, 120))]}
            return self.send(json.dumps(body).encode(), "application/json")
        if parts[0] == "meta" and len(parts) == 3 and parts[1] in ("movie", "series"):
            i = int(parts[2].removesuffix(".json").removeprefix("tt")) - 9900000
            if parts[1] == "series":
                i -= 10000
            return self.send(json.dumps({"meta": meta(parts[1], i)}).encode(), "application/json")
        if parts[0] in ("poster", "backdrop") and len(parts) == 2:
            i = int(parts[1].removesuffix(".png"))
            return self.send(artwork(*( (360, 540) if parts[0] == "poster" else (960, 540)), i), "image/png")
        self.send_error(404)

    def send(self, body, mime):
        self.send_response(200)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=120)


def shell(cmd):
    return adb("shell", cmd)


def key(code, delay=1):
    shell(f"input keyevent {code}")
    time.sleep(delay)


def dump(folder, name):
    shell("uiautomator dump /sdcard/controlled-nav.xml")
    xml = shell("cat /sdcard/controlled-nav.xml")
    (folder / (name + ".xml")).write_text(xml)
    return ET.fromstring(xml)


def titles(node):
    return sorted(set(TITLE.findall(" ".join(
        el.get("text", "") + " " + el.get("content-desc", "") for el in node.iter()))))


def focused(root):
    nodes = [n for n in root.iter("node") if n.get("focused") == "true"]
    if len(nodes) != 1:
        return None
    names = titles(nodes[0])
    return names[0] if len(names) == 1 else None


def require(value, msg):
    if not value:
        raise RuntimeError(msg)


def metrics(raw):
    def num(pattern):
        match = re.search(pattern, raw)
        require(match, f"Missing gfxinfo field: {pattern}")
        return int(match.group(1))
    count = num(r"Total frames rendered:\s*(\d+)")
    require(count >= 5, f"Insufficient frames: {count}")
    slow = num(r"Number Slow UI thread:\s*(\d+)")
    return dict(frames=count, p50=num(r"50th percentile:\s*(\d+)ms"),
                p95=num(r"95th percentile:\s*(\d+)ms"), slow_pct=100 * slow / count)


def capture(folder, phase, min_frames=5):
    raw = shell(f"dumpsys gfxinfo {APP} framestats")
    (folder / (phase + ".txt")).write_text(raw)
    result = metrics(raw)
    require(result["frames"] >= min_frames, f"{phase}: too few frames {result}")
    return result


def reset():
    shell(f"dumpsys gfxinfo {APP} reset")


def run(apk, name):
    folder = OUT / name
    folder.mkdir(parents=True, exist_ok=True)
    subprocess.run(["adb", "uninstall", APP], check=False, capture_output=True)
    require("Success" in adb("install", apk), "APK install failed")
    adb("logcat", "-c")
    shell(f"am start -W -n {APP}/com.ipvio.stream.MainActivity --es fof_test_playlist {HOST}/test.m3u")
    time.sleep(60)
    if "playlist: ready" not in adb("logcat", "-d", "-s", "FofProfile"):
        shell(f"am force-stop {APP}")
        time.sleep(2)
        shell(f"am start -W -n {APP}/com.ipvio.stream.MainActivity --es fof_test_playlist {HOST}/test.m3u")
        time.sleep(60)
    log = adb("logcat", "-d", "-s", "FofProfile")
    (folder / "playlist.log").write_text(log)
    require("playlist: ready" in log, "Fixed playlist failed to load")
    key(23, 3)
    key(4, 2)
    key(20, 1)
    key(23, 3)
    key(23, 40)
    root = dump(folder, "home")
    start = focused(root)
    for i in range(12):
        if start and start.startswith("Benchmark Movie "):
            break
        key(20)
        start = focused(dump(folder, f"entry-{i}"))
    require(start and start.startswith("Benchmark Movie "), "Could not focus fixed Movie shelf")
    # All runs MUST start at the same title, and move six right / three left.
    before = int(start[-3:])
    time.sleep(5)
    reset()
    shell("for i in 1 2 3 4 5 6; do input keyevent 22; sleep 0.15; done")
    shell("for i in 1 2 3; do input keyevent 21; sleep 0.15; done")
    time.sleep(1)
    nav = capture(folder, "navigation", 20)
    end = focused(dump(folder, "navigation-end"))
    require(end == f"Benchmark Movie {before + 3:03}", f"Wrong remote destination: {start} -> {end}")
    time.sleep(2)
    reset()
    key(23, 4)
    opening = capture(folder, "detail")
    detail = dump(folder, "detail-open")
    require(end in titles(detail) and any("Play" in n.get("text", "") or
            "Play" in n.get("content-desc", "") for n in detail.iter("node")),
            f"Expected detail with Play for {end}")
    time.sleep(2)
    reset()
    key(4, 3)
    back = capture(folder, "back")
    restored = focused(dump(folder, "restored"))
    require(restored == end, f"Focus restoration failed: expected {end}, got {restored}")
    report = dict(start=start, end=end, restored=restored,
                  phases=dict(navigation=nav, detail=opening, back=back))
    (folder / "report.json").write_text(json.dumps(report, indent=2))
    print(name, json.dumps(report), flush=True)
    return report


def gate(reports):
    require(len(reports) == 4, "ABBA requires four complete runs")
    require(len({(r["start"], r["end"], r["restored"]) for r in reports}) == 1,
            "Navigation paths differ; comparison is invalid")
    failures = []
    for phase in ("navigation", "detail", "back"):
        for metric, abs_limit, rel_limit in (("p50", 3, .10), ("p95", 5, .10), ("slow_pct", 5, 0)):
            old = statistics.median(reports[i]["phases"][phase][metric] for i in (0, 3))
            new = statistics.median(reports[i]["phases"][phase][metric] for i in (1, 2))
            allowance = max(abs_limit, old * rel_limit)
            print(f"{phase} {metric}: baseline {old:.2f}, candidate {new:.2f}, allowance {allowance:.2f}", flush=True)
            if new > old + allowance:
                failures.append(f"{phase} {metric} median regression")
            # A good median must not hide a bad repeat.
            for a, b in ((0, 1), (3, 2)):
                x, y = (reports[i]["phases"][phase][metric] for i in (a, b))
                spread = 10 if metric == "slow_pct" else max(8, x * .25)
                if y > x + spread:
                    failures.append(f"{phase} {metric} repeat regression: {x:.2f} -> {y:.2f}")
    require(not failures, "; ".join(failures))


if __name__ == "__main__":
    if sys.argv[1] == "prepare":
        prepare(sys.argv[2])
    elif sys.argv[1] == "serve":
        http.server.ThreadingHTTPServer(("0.0.0.0", 8765), Fixture).serve_forever()
    elif sys.argv[1] == "run":
        baseline, candidate = sys.argv[2:4]
        reports = [run(apk, name) for apk, name in
                   [(baseline, "a1"), (candidate, "b1"), (candidate, "b2"), (baseline, "a2")]]
        gate(reports)
        print("CHECK PASS identical controlled navigation, focus restoration and frame pacing")
    else:
        raise SystemExit("prepare ROOT | serve | run BASELINE_APK CANDIDATE_APK")
