"""Median and 90th percentile of each frame phase from `dumpsys gfxinfo <pkg> framestats` (ms).

input = key handling, anim = animations and recomposition, layout = measure/layout, record = building the draw
commands on the main thread, sync = handing them to the render thread, gpu = the render thread drawing and swapping."""
import sys, statistics

def phases(path):
    rows, cols = [], None
    for ln in open(path, errors="ignore"):
        ln = ln.strip()
        if ln.startswith("Flags,"):
            cols = ln.rstrip(",").split(","); continue
        if cols and ln and ln[0].isdigit() and ln.count(",") >= len(cols) - 2:
            v = ln.rstrip(",").split(",")
            try:
                r = dict(zip(cols, (int(x) for x in v)))
            except ValueError:
                continue
            if r.get("Flags", 1) == 0:
                rows.append(r)
    out = {}
    def d(a, b):
        return [(r[b] - r[a]) / 1e6 for r in rows if r.get(a) and r.get(b) and r[b] >= r[a]]
    spans = {"input": ("HandleInputStart", "AnimationStart"), "anim": ("AnimationStart", "PerformTraversalsStart"),
             "layout": ("PerformTraversalsStart", "DrawStart"), "record": ("DrawStart", "SyncQueued"),
             "sync": ("SyncStart", "IssueDrawCommandsStart"), "gpu": ("IssueDrawCommandsStart", "FrameCompleted"),
             "total": ("IntendedVsync", "FrameCompleted")}
    for k, (a, b) in spans.items():
        x = d(a, b)
        if x:
            x.sort()
            out[k] = (statistics.median(x), x[int(len(x) * 0.9) - 1 if len(x) > 1 else 0])
    return len(rows), out

for p in sys.argv[1:]:
    n, o = phases(p)
    print(f"PHASES {p}: {n} frames · " + " · ".join(f"{k} {m:.1f}/{q:.1f}" for k, (m, q) in o.items()) + "  (median/p90 ms)")
