#!/usr/bin/env python3
"""Summarise performance KPIs from an exported CarLink connection log, offline.

The log is the file Diagnostics > Share log writes (carlink-connection-log-*.txt); field logs live
in docs/perf/field/. Prints the device facts, then one block per CarLink session (#s<n>): start,
path, time to first picture, stop time, retries, stalls, the experiment variants and every
PERF stream's percentiles. No adb, no device.

    scripts/perf/analyze.py docs/perf/field/2026-12-01-dolphin.txt [--json]
    scripts/perf/analyze.py export.txt --verdicts    # per-change good/bad table (docs/perf/EVALUATE.md)

A release build records every line --verdicts reads (`PERF session` ends each session); there is no A/B, so the
table compares against the thresholds in docs/perf/EVALUATE.md and within the drive.
"""
import argparse
import json
import re
import statistics
import sys
from collections import defaultdict

LINE = re.compile(r"^(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3})\s+(CP|AA|CL)\s+(\S)\s+(.*)$")
SESSION = re.compile(r"#s(\d+)\s*$")
CONNECTED = re.compile(r"(CARPLAY|ANDROID_AUTO) connected on (.+?) in (\d+) ms")
STOPPED = re.compile(r"(CARPLAY|ANDROID_AUTO) stopped in (\d+) ms")
RETRY = re.compile(r"(CARPLAY|ANDROID_AUTO) retrying at (\S+) \(attempt (\d+), ([A-Z_]+)")
STALL = re.compile(r"^stall: ")
START = re.compile(r"^start (CARPLAY|ANDROID_AUTO) (\S+)")
WARMUP = re.compile(r"Bluetooth warm-up finished in (\d+) ms")
TIMING = re.compile(r"(WIRED_TIMING|WIRELESS_TIMING) (\S+) (?:plug|start)\+(\d+)ms")
PERF = re.compile(r"PERF (\S+) (.*)")
KV = re.compile(r"(\w[\w.-]*)=(\S+)")


def normalize(text):
    """The export prints CarLink's own entries as "<tag>: <message>"; the engines' lines carry "PERF " already."""
    m = re.match(r"^(CarLink|PERF): (.*)$", text)
    if not m:
        return text
    tag, rest = m.groups()
    return "PERF " + rest if tag == "PERF" and not rest.startswith("PERF ") else rest


def parse(path):
    caps, build, experiments_state = [], {}, []
    sessions = defaultdict(lambda: {
        "engine": None, "transport": None, "path": None, "connected_ms": None, "stopped_ms": None,
        "retries": [], "stalls": 0, "warmup_ms": None, "timing": {}, "exp": None, "perf": defaultdict(list), "events": [], "hotspot": [],
    })
    current = 0
    with open(path, encoding="utf-8", errors="replace") as f:
        for raw in f:
            raw = raw.rstrip("\n")
            if raw.startswith("PERF caps"):
                caps.append(dict(KV.findall(raw)) | {"_kind": raw.split()[2] if raw.split()[2] == "decoder" else "device"})
                continue
            if raw.startswith("PERF build"):
                build = dict(KV.findall(raw))
                continue
            if raw.startswith("PERF exp state"):
                experiments_state.append(raw[len("PERF exp state "):])
                continue
            m = LINE.match(raw)
            if not m:
                continue
            _, source, _, text = m.groups()
            text = normalize(text)
            sm = SESSION.search(text)
            if source == "CL" and sm:
                current = int(sm.group(1))
                text = text[: sm.start()].rstrip()
            s = sessions[current]
            if source == "CL":
                if (x := START.search(text)):
                    s["engine"], s["transport"] = x.group(1), x.group(2)
                elif (x := CONNECTED.search(text)):
                    s["path"], s["connected_ms"] = x.group(2), int(x.group(3))
                elif (x := STOPPED.search(text)):
                    s["stopped_ms"] = int(x.group(2))
                elif (x := RETRY.search(text)):
                    s["retries"].append(f"{x.group(2)}:{x.group(4)}")
                elif STALL.search(text):
                    s["stalls"] += 1
                elif (x := WARMUP.search(text)):
                    s["warmup_ms"] = int(x.group(1))
            if (x := TIMING.search(text)):
                # Keep the first occurrence of each milestone per session.
                s["timing"].setdefault(f"{x.group(1).split('_')[0].lower()}.{x.group(2)}", int(x.group(3)))
            if (x := PERF.search(text)):
                stream, rest = x.group(1), x.group(2)
                if stream == "exp" and rest.startswith("session="):
                    s["exp"] = rest.split(" ", 1)[1] if " " in rest else ""
                elif stream in ("redial", "drop"):
                    # One-off decision lines (cp-reconnect-long, cp-signal-aware-drop), kept as written.
                    s["events"].append(f"{stream} {rest}")
                elif stream == "aahotspot":
                    # Not a percentile stream: keep each line whole, in order (docs/perf/LEDGER.md).
                    s["hotspot"].append(f"{rest}")
                elif stream not in ("exp", "caps", "build"):
                    metric = rest.split(" ", 1)[0]
                    fields = dict(KV.findall(rest))
                    name = f"{stream}.{metric}"
                    if name == "cp-video.recovery":
                        # Flush and rebuild recoveries are compared, so they are summed apart; -1 means
                        # another recovery came before the picture returned, not a time.
                        name += "." + fields.get("mode", "unknown")
                        if fields.get("back-ms") == "-1":
                            del fields["back-ms"]
                    s["perf"][name].append(fields)
    return caps, build, experiments_state, sessions


def summarise_perf(rows):
    """Median of each per-second p50/p95/p99 and the worst max, over a session."""
    out = {}
    for key in ("p50", "p95", "p99"):
        values = [int(r[key]) for r in rows if r.get(key, "").lstrip("-").isdigit()]
        if values:
            out[key] = int(statistics.median(values))
    maxes = [int(r["max"]) for r in rows if r.get("max", "").lstrip("-").isdigit()]
    if maxes:
        out["max"] = max(maxes)
    # Any other number on a PERF line (a flow or ping counter, a gap in ms): summed over the session.
    # "...-max" gauges take their worst value, "...-min" their lowest, and averages, "...-ms" times and
    # per-window percentiles ("...-p50", "...-p95") their mean. A trailing "ms" on the value is ignored.
    keys = {k for r in rows for k in r} - {"p50", "p95", "p99", "max", "n", "s"}
    number = re.compile(r"^(\d+(?:\.\d+)?)(?:ms)?$")
    for key in sorted(keys):
        values = [float(m.group(1)) for r in rows if (m := number.match(r.get(key, "")))]
        if not values:
            continue
        if key.endswith("-max") or key == "gap":
            out[key] = max(values)
        elif key.endswith("-min"):
            out[key] = min(values)
        elif key.endswith(("-avg", "-ms", "-p50", "-p95")):
            out[key] = round(statistics.mean(values), 1)
        else:
            out[key] = int(sum(values))
        if isinstance(out[key], float) and out[key].is_integer() and not key.endswith(("-avg", "-ms")):
            out[key] = int(out[key])
    out["periods"] = len(rows)
    return out


# --- per-change verdicts (docs/perf/EVALUATE.md) ---------------------------------------------------

GOOD, BAD, WARN, NODATA = "GOOD", "BAD", "WARN", "no data"


class Facts:
    """Every PERF-bearing line of an export, normalised, with the numbers the verdicts read."""

    def __init__(self, path):
        self.texts, self.sessions = [], []
        with open(path, encoding="utf-8", errors="replace") as f:
            for raw in f:
                raw = raw.rstrip("\n")
                m = LINE.match(raw)
                if not m:
                    continue
                self.texts.append(normalize(m.group(4)))
        seen = set()
        for t in self.texts:
            if t.startswith("PERF session ") and not t.startswith("PERF session quality") and t not in seen:
                seen.add(t)
                head, _, rest = t[len("PERF session "):].partition(" ")
                self.sessions.append({"engine": head} | dict(KV.findall(rest)))

    def lines(self, prefix):
        return [t for t in self.texts if t.startswith(prefix)]

    def nums(self, prefix, key):
        """The numbers of `key=<n>` on every line starting with `prefix` (a trailing unit is ignored)."""
        out = []
        for t in self.lines(prefix):
            m = re.search(r"(?<![\w-])" + re.escape(key) + r"=(-?\d+(?:\.\d+)?)", t)
            if m:
                out.append(float(m.group(1)))
        return out

    def session_nums(self, key, engine=None):
        out = []
        for s in self.sessions:
            if engine and s["engine"] != engine:
                continue
            v = s.get(key, "-")
            if re.fullmatch(r"-?\d+(?:\.\d+)?", v):
                out.append(float(v))
        return out


def med(values):
    return statistics.median(values) if values else None


def fmt(v):
    return "-" if v is None else (str(int(v)) if float(v).is_integer() else f"{v:.1f}")


def verdicts(facts):
    """(change, status, evidence) per 1.1.0 change; thresholds are the ones in docs/perf/EVALUATE.md."""
    rows = []

    def add(change, status, evidence):
        rows.append((change, status, evidence))

    # aa-ack-after-decode
    flow = facts.lines("PERF flow window")
    if not flow:
        add("aa-ack-after-decode", NODATA, "no `PERF flow window` line (no Android Auto session?)")
    else:
        leak, valve = sum(facts.nums("PERF flow window", "leak")), sum(facts.nums("PERF flow window", "valve"))
        shown = [v for v in facts.nums("PERF frame window", "shown") if v >= 1]
        phone = facts.nums("PERF frame window", "phone")
        thrown = sum(facts.nums("PERF frame window", "thrown-away"))
        carp95 = [int(x) for x in (re.findall(r"car p50=\d+ p95=(\d+)", t) for t in facts.lines("PERF frame window")) for x in x]
        wd = sum(facts.nums("PERF flow window", "would-drop"))
        ev = (f"leak={fmt(leak)} valve={fmt(valve)} shown-median={fmt(med(shown))}fps phone-median={fmt(med(phone))}fps "
              f"thrown-away={fmt(thrown)} car-p95-median={fmt(med(carp95))}ms would-drop={fmt(wd)} (1.0.18: ~45 phone, ~20 shown)")
        bad = leak > 0 or valve > 0 or (carp95 and med(carp95) > 150)
        good = shown and med(shown) >= 54 and (not carp95 or med(carp95) <= 110)
        add("aa-ack-after-decode", BAD if bad else GOOD if good else WARN, ev)
    # aa-ack-budget
    held = facts.nums("PERF flow window", "held-valve")
    effmin = facts.nums("PERF flow window", "eff-window-min")
    if not effmin:
        add("aa-ack-budget", NODATA, "no `eff-window-min` (budget off or no session)")
    else:
        windows = len(facts.nums("PERF flow window", "eff-window-min"))
        late = sum(1 for v in held if v > 0)
        add("aa-ack-budget", BAD if late * 20 > windows else GOOD,
            f"held-valve windows={late}/{windows} eff-window-min={fmt(min(effmin))} eff-window-avg-median={fmt(med(facts.nums('PERF flow window', 'eff-window-avg')))}")
    # aa-ping-failfast
    pings = facts.lines("PERF ping window")
    if not pings:
        add("aa-ping-failfast", NODATA, "no `PERF ping window` (USB only, or no wireless Android Auto session)")
    else:
        fired, would = sum(facts.nums("PERF ping window", "fired")), sum(facts.nums("PERF ping window", "would-timeout"))
        p95 = [int(x) for t in pings for x in re.findall(r"rtt p50=\d+ p95=(\d+)", t)]
        gap = max(facts.nums("PERF ping window", "gap-max") or [0])
        ev = f"rtt-p95-median={fmt(med(p95))}ms gap-max={fmt(gap)}ms would-timeout={fmt(would)} fired={fmt(fired)}"
        add("aa-ping-failfast", BAD if would > 0 and fired == 0 or (med(p95) or 0) > 150 else WARN if fired else GOOD,
            ev + (" (a fire is good only if the phone was gone: check the session's end=)" if fired else ""))
    # aa-quick-reconnect
    q = [t.split("result=")[-1].split()[0] for t in facts.lines("PERF quick-reconnect")]
    add("aa-quick-reconnect", NODATA if not q else BAD if q.count("started") == 0 else GOOD if q.count("fallback") <= q.count("started") else WARN,
        f"started={q.count('started')} fallback={q.count('fallback')}" if q else "no reconnect after a drop in this export")
    # ttff
    ttffs = [t for t in facts.lines("PERF ttff")]
    by = defaultdict(list)
    for t in ttffs:
        eng = t.split()[2]
        kv = dict(KV.findall(t))
        if kv.get("total-ms", "-1").lstrip("-").isdigit() and int(kv["total-ms"]) >= 0:
            by[(eng, kv.get("transport", "?"), kv.get("group", "-"))].append(int(kv["total-ms"]))
    limits = {("aa", "usb"): 4000, ("aa", "wireless"): 6000, ("carplay", "wired"): 4000, ("carplay", "usb"): 4000, ("carplay", "wireless"): 20000}
    if not by:
        add("PERF ttff (faster start)", NODATA, "no `PERF ttff` line")
    else:
        parts, worst = [], False
        for (eng, tr, grp), vals in sorted(by.items()):
            lim = limits.get((eng, tr))
            worst |= lim is not None and med(vals) > lim * 1.5
            parts.append(f"{eng}/{tr}{'/group=' + grp if grp != '-' else ''}: {fmt(med(vals))} ms (n={len(vals)})")
        add("PERF ttff (faster start)", BAD if worst else WARN if any(lim and med(v) > lim for (e, t, g), v in by.items() for lim in [limits.get((e, t))]) else GOOD, "; ".join(parts))
    # p2p-keep-group
    kept = by.get(("aa", "wireless", "kept"), []) + by.get(("carplay", "wireless", "kept"), [])
    made = by.get(("aa", "wireless", "created"), []) + by.get(("carplay", "wireless", "created"), [])
    p2p = [t.split("event=")[1].split()[0] for t in facts.lines("PERF p2pkeep") if "event=" in t]
    if not p2p:
        add("p2p-keep-group", NODATA, "no `PERF p2pkeep` line (USB, API < 29, or one session)")
    else:
        reuse = sum(1 for e in p2p if e in ("reused", "reuse-start"))
        ev = f"events={dict((e, p2p.count(e)) for e in sorted(set(p2p)))} ttff kept={fmt(med(kept))}ms created={fmt(med(made))}ms"
        add("p2p-keep-group", WARN if not reuse else BAD if kept and made and med(kept) > med(made) else GOOD, ev)
    # AA config lines
    offers = facts.lines("PERF cfg offer")
    aac = sum(1 for t in offers if "media-audio=aac" in t)
    add("aa-aac-media-audio", NODATA if not offers else GOOD if aac == len(offers) else BAD, f"aac offered in {aac}/{len(offers)} sessions" if offers else "no `PERF cfg offer`")
    add("aa-video-config-byd", NODATA if not offers else GOOD if all("video-extras" in t for t in offers) else BAD, f"{len(offers)} offers")
    prio = facts.lines("PERF net reader-priority")
    add("aa-reader-urgent-audio", NODATA if not prio else BAD if any("failed" in t for t in prio) else GOOD, "; ".join(sorted(set(t.split("reader-priority ")[1] for t in prio))) or "no line")
    sock = facts.lines("PERF net socket-buffer")
    add("aa-socket-buffer-64k", NODATA if not sock else GOOD if all("requested=64k" in t for t in sock) else BAD, "; ".join(sorted(set(t.split("socket-buffer ")[1] for t in sock))) or "no line")
    lock = facts.lines("PERF net wifi-lock")
    add("aa-wifi-low-latency", NODATA if not lock else GOOD if all("LOW_LATENCY" in t for t in lock) else WARN, "; ".join(sorted(set(t.split("wifi-lock ")[1] for t in lock))) or "no line")
    # CarPlay
    lat = facts.lines("PERF cp-audio-latency advertised")
    out = facts.nums("PERF cp-audio-latency advertised", "output-us")
    add("cp-audio-latency", NODATA if not lat else GOOD if out and min(out) > 0 else BAD, f"output-us={[int(x) for x in out]}" if lat else "no line")
    ka = facts.lines("PERF cp-keepalive window")
    beacons = facts.nums("PERF cp-keepalive window", "beacons")
    fired = sum(1 for t in facts.lines("PERF cp-keepalive end") if "tcp-liveness=fired" in t)
    add("cp-keepalive", NODATA if not ka and not facts.lines("PERF cp-keepalive end") else BAD if ka and sum(beacons) == 0 else WARN if fired else GOOD,
        f"windows={len(ka)} beacons={fmt(sum(beacons))} gap-max={fmt(max(facts.nums('PERF cp-keepalive window', 'gap-max') or [0]))}ms tcp-liveness-fired={fired}")
    sk = facts.lines("PERF cp-screen-socket accepted")
    if not sk:
        add("cp-screen-socket", NODATA, "no `accepted` line (no CarPlay session?)")
    else:
        rcv, tos = facts.nums("PERF cp-screen-socket accepted", "rcvbuf"), facts.nums("PERF cp-screen-socket accepted", "tos")
        ok = all("nodelay=true" in t for t in sk) and min(rcv) >= 176_000 and min(tos) == 128
        add("cp-screen-socket", GOOD if ok else BAD, f"rcvbuf={[int(x) for x in rcv]} tos={[int(x) for x in tos]} nodelay={'true' if all('nodelay=true' in t for t in sk) else 'false'}")
    cfg = facts.lines("PERF cp-video config")
    win = facts.lines("PERF cp-video window")
    if not win:
        add("cp-video-output-thread", NODATA, "no `PERF cp-video window` (no CarPlay session?)")
    else:
        lp95 = facts.nums("PERF cp-video window", "latency-p95")
        rec, stalls = sum(facts.nums("PERF cp-video window", "recoveries")), sum(facts.nums("PERF cp-video window", "input-stalls"))
        thread = all("output-thread=true" in t for t in cfg) if cfg else None
        bad_w = sum(1 for t in win if re.search(r"(recoveries|input-stalls)=[1-9]", t))
        ev = f"output-thread={thread} latency-p95-median={fmt(med(lp95))}ms recoveries={fmt(rec)} input-stalls={fmt(stalls)} bad-windows={bad_w}/{len(win)}"
        add("cp-video-output-thread", BAD if thread is False or bad_w * 10 > len(win) or (med(lp95) or 0) > 150 else GOOD, ev)
    redial = facts.lines("PERF redial")
    gave = sum(1 for t in redial if "outcome=gave-up" in t)
    add("cp-reconnect-long", NODATA if not redial else BAD if gave else GOOD,
        f"attempt lines={len(facts.lines('PERF redial attempt'))} gave-up={gave}" if redial else "no CarPlay reconnect in this export")
    drops = [re.search(r"verdict=(\w+)", t).group(1) for t in facts.lines("PERF drop verdict") if "verdict=" in t]
    add("cp-signal-aware-drop", NODATA if not drops else WARN if len(set(drops)) == 1 and len(drops) > 2 else GOOD, f"weak={drops.count('weak')} left={drops.count('left')}" if drops else "no iPhone left the car's Wi-Fi")
    # adaptive and sessions
    sq = facts.lines("PERF session quality")
    if not sq:
        add("adaptive picture", NODATA, "no `PERF session quality` line")
    else:
        verdict_of = [re.search(r"verdict=(\w+)", t).group(1) for t in sq if "verdict=" in t]
        lost = facts.session_nums("lost-pct")
        pics = sorted({s.get("picture", "-") for s in facts.sessions})
        consecutive_bad = any(a == b == "bad" for a, b in zip(verdict_of, verdict_of[1:]))
        add("adaptive picture", BAD if consecutive_bad or (lost and med(lost) > 2) else GOOD,
            f"bad={verdict_of.count('bad')} clean={verdict_of.count('clean')} neutral={verdict_of.count('neutral')} lost-pct-median={fmt(med(lost))} rungs={pics}")
    ur = facts.lines("PERF audio underruns")
    secs = sum(facts.session_nums("audio-s"))
    total_ur = sum(facts.session_nums("underruns"))
    per_min = total_ur * 60 / secs if secs else None
    add("adaptive audio buffer", NODATA if not facts.sessions else BAD if per_min and per_min > 2 else GOOD,
        f"underruns={fmt(total_ur)} over {fmt(secs)} s ({fmt(per_min)}/min) underrun-lines={len(ur)} buffer-steps={len(facts.lines('PERF audio buffer state'))} levels={sorted({s.get('audio-buffer', '-') for s in facts.sessions})}")
    safe = [s for s in facts.sessions if s.get("safe-picture", "off") != "off"]
    nopic = [s for s in facts.sessions if s.get("ttff-ms", "-") == "-" and s.get("video-s", "-") == "-" and s.get("end", "").startswith("failed")]
    mig = len(facts.lines("settings migrated"))
    add("safe picture / fewer settings", NODATA if not facts.sessions else BAD if nopic and not safe else WARN if mig != 1 and mig != 0 else GOOD,
        f"sessions without a first picture={len(nopic)} safe-picture-on={len(safe)} `settings migrated` lines={mig}")
    music = facts.lines("car Bluetooth music") + [t for t in facts.texts if "car Bluetooth music" in t and not t.startswith("car Bluetooth music")]
    drop_n = sum(1 for t in music if "music dropped" in t)
    refused = sum(1 for t in music if re.search(r"not held off|refused|unavailable|restore postponed|stops dropping", t))
    nsess = len(facts.sessions) or 1
    add("car music link drop", NODATA if not music else BAD if refused else WARN if drop_n > 2 * nsess else GOOD,
        f"dropped={drop_n} back={sum(1 for t in music if 'music back' in t)} refusals/flaps={refused} sessions={len(facts.sessions)}")
    ui = facts.lines("PERF ui ")
    if ui:
        frames = sum(facts.nums("PERF ui ", "frames")); slow = sum(facts.nums("PERF ui ", "slow")); frozen = sum(facts.nums("PERF ui ", "frozen"))
        stalls = [int(x) for t in facts.lines("PERF stall main") for x in re.findall(r"main (\d+)ms", t)]
        add("UI lag", BAD if frozen or (stalls and max(stalls) > 500) or (frames and slow * 20 > frames) else GOOD,
            f"frames={fmt(frames)} slow={fmt(slow)} frozen={fmt(frozen)} stalls={len(stalls)} worst={fmt(max(stalls) if stalls else 0)}ms")
    else:
        add("UI lag", NODATA, "no `PERF ui` line")
    return rows


def print_verdicts(facts):
    print("per-session lines (PERF session):")
    if not facts.sessions:
        print("  none")
    for s in facts.sessions:
        keys = ("transport", "path", "dur-s", "end", "ttff-ms", "fps-p50", "lost-pct", "recoveries", "underruns",
                "ping-rtt-p50", "ping-rtt-p95", "ping-timeouts", "picture", "audio-buffer")
        print("  " + s["engine"] + " " + " ".join(f"{k}={s.get(k, '-')}" for k in keys))
    print("\nper-change verdicts (docs/perf/EVALUATE.md):")
    rows = verdicts(facts)
    width = max(len(r[0]) for r in rows)
    for change, status, evidence in rows:
        print(f"  {change.ljust(width)}  {status.ljust(7)}  {evidence}")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("log")
    ap.add_argument("--json", action="store_true", help="machine-readable output")
    ap.add_argument("--verdicts", action="store_true", help="only the per-session lines and the per-change verdict table")
    args = ap.parse_args()
    if args.verdicts:
        print_verdicts(Facts(args.log))
        return
    caps, build, state, sessions = parse(args.log)
    report = {
        "caps": caps, "build": build, "experiments": state,
        "sessions": {
            n: {k: v for k, v in s.items() if k != "perf"} | {"perf": {m: summarise_perf(r) for m, r in s["perf"].items()}}
            for n, s in sorted(sessions.items()) if n > 0
        },
    }
    if args.json:
        json.dump(report, sys.stdout, indent=2, default=str)
        print()
        return
    for c in caps:
        print("caps:", " ".join(f"{k}={v}" for k, v in c.items() if k != "_kind"))
    if build:
        print("build:", " ".join(f"{k}={v}" for k, v in build.items()))
    for line in state:
        print("experiment:", line)
    connected = []
    for n, s in report["sessions"].items():
        head = f"#s{n} {s['engine'] or '?'} {s['transport'] or '?'}"
        parts = [f"path={s['path']}" if s["path"] else "no picture"]
        if s["connected_ms"] is not None:
            parts.append(f"first-picture={s['connected_ms']} ms")
            connected.append((s["engine"], s["transport"], s["connected_ms"]))
        if s["stopped_ms"] is not None:
            parts.append(f"stop={s['stopped_ms']} ms")
        if s["warmup_ms"] is not None:
            parts.append(f"bt-warmup={s['warmup_ms']} ms")
        if s["retries"]:
            parts.append("retries=" + ",".join(s["retries"]))
        if s["stalls"]:
            parts.append(f"stalls={s['stalls']}")
        print(head + ": " + " ".join(parts))
        if s["exp"]:
            print("    " + s["exp"])
        for milestone, ms in s["timing"].items():
            print(f"    {milestone} +{ms} ms")
        for event in s["events"]:
            print(f"    PERF {event}")
        for metric, v in s["perf"].items():
            print(f"    PERF {metric} " + " ".join(f"{k}={x}" for k, x in v.items()))
        for line in s["hotspot"]:
            print(f"    PERF aahotspot {line}")
    if connected:
        print("\nfirst picture by engine/transport (median ms, n):")
        groups = defaultdict(list)
        for engine, transport, ms in connected:
            groups[(engine, transport)].append(ms)
        for (engine, transport), values in sorted(groups.items(), key=lambda kv: str(kv[0])):
            print(f"  {engine} {transport}: {int(statistics.median(values))} ({len(values)})")


if __name__ == "__main__":
    main()
