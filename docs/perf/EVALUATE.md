# Evaluating 1.1.0 from a Diagnostics export

The owner drives a release build and shares one file (Diagnostics > Share log). This page says, per change
shipped in 1.1.0, which log line proves it works or regresses, which field, and what value is good or bad.
`scripts/perf/analyze.py <export> --verdicts` prints the table below from a real export.

There is no A/B in a release: every default is on, so "default vs off" is read against (a) the 1.0.18-era
numbers in `docs/perf/LEDGER.md` (iterations 1 to 4, Tang + S24 over Wi-Fi Direct), (b) the 1.0.18 export's
`... connected on <path> in N ms` line, (c) variation inside the drive (per rung, per path, kept group vs
created group, first vs later session) and (d) counterfactual fields the engines already log (`would-drop`,
`would-timeout`). A drive with the field build (`-Pcarlink.field=<label>`) still alternates experiments; a
release build never does.

## What performance logging records

**Performance logging is off by default.** Turn it on before the drive: tap the version in About seven times to unlock
Lab, then Settings > General > Performance logging, and restart CarLink. Off, no `PERF` line is written and no probe runs.
The switch (`Perf.measure`) is separate from `FIELD_BUILD` (A/B). It turns on, in both processes: the PERF probes (`PERF ui`, `stall`, `net`, `cpu`), the CarPlay
video trace (`PERF cp-video window/recovery/config`), DiAuto's frame trace (`PERF frame window/miss`), the head
unit's link ping (`PERF ping window`, no teardown unless `aa-ping-failfast`, which is on) and the
`PERF session` line. DiAuto's own `PERF flow`, `PERF net`, `PERF cfg` and `PERF ttff` lines were already on.
Not in release: the rolling logcat files (`files/perf/*.log`, a `logcat` child process; debug and field only).

| Cost | Per frame / per event | Per 5 s or per session |
|---|---|---|
| CarPlay video trace (`CarPlayVideoTrace`) | socket thread and decoder output thread: a few array stores under one lock; no allocation; no main-thread work | one window line (sort of 3 small arrays) |
| Android Auto frame trace (`FrameTrace`) | read, feed and render threads: array stores under one lock; frames recycled from a pool, 30 s delay minimum is a monotonic deque of primitives (it was a scan of up to 1800 boxed pairs per frame); allocates nothing once warm. **The codec's frame-rendered callback now runs on its own background thread, not the main looper** (60 main-thread wakeups a second before) | one window line; at most 5 `frame miss` lines per window (the window line counts all misses) |
| Link ping | one ping a second on its own thread (already on with `aa-ping-failfast`); one histogram increment per answer | none |
| `PerfProbe` | UI `FrameMetrics` listener on a background thread; stall watcher posts one no-op to the main looper 4 times a second while a screen is resumed (was 10) | `ui` per 10 s per screen, `cpu`/`net` per 10 s (one `/proc` read) |
| `PERF session` | nothing per frame: `onVideoWindow`/`onCarPlayVideoWindow` add one number per 5 s window, one ping histogram add per answer | one line at the session's end |

Summaries are at most one line per 5 s per stream (10 s for `ui`, `cpu`, `net sample`).

## Log volume and truncation

Per hour of driving (measured by line size x rate, not yet on a car): Android Auto wireless about 0.7 MB
(`frame window` ~330 B + `flow window` ~250 B + `ping window` ~150 B every 5 s = 540 KB; `ui` + `cpu` + `net sample`
every 10 s = 90 KB; DiAuto's other lines extra); CarPlay about 0.45 MB (`cp-video window` ~330 B + `cp-keepalive window`
~100 B every 5 s, `ui`/`cpu`/`net` every 10 s). Misses add at most 5 lines per window.

The journals roll too early for that (DiAuto's `files/diagnostics/current.log` + `previous.log` hold 2 MB of everything
DiAuto logs; CarLink's `files/logs/carlink.log` + `carlink.previous.log` 2 MB, and the export read only the last
192 KB of the saved ones). So every `PERF` line is also written to a file of its own, and the export merges those:
`files/diagnostics/perf.log` + `perf.previous.log` (`:aa`, tee in `DiagnosticJournal`, 1 MB each) and
`files/logs/perf.log` + `perf.previous.log` (main, tee in `EventLog`, 1 MB each). That is 2 MB per process: about
2.8 h of Android Auto and 4 h of CarPlay before the oldest PERF line goes. The export reads 2 MB of each
(`ConnectionLog.perfLines`) and drops duplicates.

## Per change

Lines are shown without their timestamp and source prefix. "1.0.18" means the pre-experiment numbers in
`docs/perf/LEDGER.md` unless said otherwise.

### The 13 BYD-default experiments

| Change | Line | Field | Good | Bad | Compare |
|---|---|---|---|---|---|
| `aa-ack-after-decode` | `PERF flow ack-after-decode on window=16 ...` (session start); `PERF flow window ...`; `PERF frame window ...` | `flow`: `leak`, `valve`, `unmatched`, `dup-pts`, `age-p50/p95`, `would-drop`; `frame`: `shown=` fps, `thrown-away=`, `car p50/p95` | `leak=0 valve=0 unmatched=0`; `shown` at least 54 fps on a 60 fps phone and `thrown-away=0`; `car p50` at most 80 ms, `p95` at most 110 ms; no `frame miss ... cause=car` | any `leak` or `valve` (credits lost; the picture freezes at 16); `thrown-away` above 1 per window; `car p95` above 150 ms | 1.0.18 (ack on receipt): phone ~45 fps, shown ~20, ~20 frames/s thrown away, car 70-80 ms (iteration 2); ack-on arm 54.0 to 57.6 fps, skipped 2 % to 0 %, render p50 62 to 74 ms (iteration 3). `would-drop` is what the old drop rule would have thrown away in the same window |
| `aa-ack-budget` | `PERF flow window ... eff-window-min= eff-window-avg= held-max= held-valve=` | `eff-window-min`, `held-valve`, `age-p95`, `car p95` | `held-valve=0`; `eff-window-avg` falls only while `car p95` rises; picture lag (`car p50`) steady | `held-valve` above 0 in more than 5 % of windows (a held ack aged out: the decoder stalled); `eff-window-min` pinned at the floor with `shown` below 30 fps | within the drive: windows with a small effective window against full ones (`car p95`, `shown`); no 1.0.18 equivalent (it did not hold acks) |
| `aa-ping-failfast` | `PERF ping on interval=1000ms timeout=3000ms failfast=on`; `PERF ping window ...`; `PERF ping failfast fired gap=...` | `rtt p50/p95/max`, `unanswered`, `gap-max`, `would-timeout`, `fired`; `PERF session ping-rtt-*`, `ping-timeouts`, `ping-would-timeout` | `fired=0` while the phone is there; `would-timeout=0` over the drive; `rtt p95` under 100 ms; a fire followed by a picture again within about 11 s (iteration 4) | a fire with the phone still connected (false teardown); `would-timeout` above 0 on a healthy link (3 s is too tight for this car); `gap-max` above 2000 ms often | iteration 4: Wi-Fi off, fired at gap 4011 ms, picture back ~11 s later; 1.0.18 noticed only at the 10 s read timeout (`AapRead: WiFi read timeout` lines in old exports) |
| `aa-quick-reconnect` | `PERF quick-reconnect result=started\|fallback`; next `PERF ttff aa` | `result`, the following `ttff total-ms` | `started` with a picture back in under 8 s; `fallback` rare | every attempt `fallback` (the Bluetooth link was not held) or `started` followed by a failed session | 1.0.18 and later fallbacks: `ttff` after a drop without quick reconnect (the `fallback` rows) |
| `aa-aac-media-audio` | `PERF cfg offer media-audio=aac video-extras=...` (every wireless session) | `media-audio`; `PERF audio underruns=... stream=...s`; `PERF session underruns`, `audio-s` | `media-audio=aac`; underruns per minute at most 2 | `media-audio=pcm` on a wireless session (the offer did not apply); underruns above 2 a minute | within the drive: underruns per minute on AAC vs the same car on `PCM` sessions if any (USB); AAC cuts a 1.5 Mbit/s stream to a fraction (`net sample rx`). Sound quality itself: not measurable |
| `aa-reader-urgent-audio` | `PERF net reader-priority nice=-19` | `nice` | `nice=-19` | `failed=...` (the unit refused) | n/a: the reader's wake-up latency is not logged (see "Not measurable") |
| `aa-socket-buffer-64k` | `PERF net socket-buffer recv=<bytes> requested=64k` | `recv` | `requested=64k` and a `recv` the kernel granted (about 128 KB, it doubles) | `requested=256k` (experiment not applied) | link: `frame window link-delay p95`, `transfer p95` against the 256 KB default only if an old export is at hand |
| `aa-video-config-byd` | `PERF cfg offer media-audio=... video-extras=...` | `video-extras` | present on each wireless session | absent | session `lost-pct`, `ttff` (a configuration the phone refuses ends before the first picture: `end=failed-*` with `ttff-ms=-`) |
| `aa-wifi-low-latency` | `PERF net wifi-lock mode=LOW_LATENCY` | `mode` | `LOW_LATENCY` on API 29+ | `HIGH_PERF` on API 29+ | `ping rtt p95` and `frame window link-delay p95` per session; no 1.0.18 value (the lock mode was not logged) |
| `cp-audio-latency` | `PERF cp-audio-latency advertised input-us= output-us=` | `output-us` | output greater than 0 (the real buffer, tens of ms) | `0` or no line | `PERF audio underruns` on CarPlay; lip-sync is not measurable |
| `cp-keepalive` | `PERF cp-keepalive on requested=...`; `PERF cp-keepalive window beacons= bytes= gap-max=`; `PERF cp-keepalive end asked= reason= beacons= tcp-liveness=` | `beacons`, `gap-max`, `tcp-liveness` | `beacons` above 0 every window; `gap-max` under 5000 ms | `on requested=true` but `beacons=0` for whole sessions (the iPhone did not send them); `tcp-liveness=fired` ending a session | within the drive: sessions that ended on `tcp-liveness=fired` vs `reason=` normal |
| `cp-screen-socket` | `PERF cp-screen-socket listen\|accepted rcvbuf-before= rcvbuf= requested= nodelay= tos=` | `rcvbuf`, `nodelay`, `tos` | `rcvbuf` at least 176 KB; `nodelay=true`; `tos=128` | `rcvbuf` below `requested`; `tos=0` (refused) | `PERF cp-video window gap-p95`, `link-delay-p95`, `rx-avg`; `rcvbuf-before` is the kernel default this unit had |
| `cp-video-output-thread` | `PERF cp-video config output-thread=true flush=...`; `PERF cp-video window ...` | `latency-p50/p95/max`, `input-stalls`, `recoveries`, `shown-avg` | `output-thread=true`; `shown-avg` within 2 fps of `rx-avg`; `latency-p95` under 3 frame intervals (50 ms at 60 fps, 100 ms at 30); `recoveries=0` | `output-thread=false`; recoveries or `input-stalls` in more than 1 window in 10; `latency-p95` above 150 ms | within the drive: windows after a recovery vs steady ones; no 1.0.18 CarPlay number on the Tang ("No CarPlay measurement on the Tang yet", LEDGER iteration 2) |
| `cp-reconnect-long` | `PERF redial start reason= pause=`; `PERF redial attempt n= since=`; `PERF redial ended attempts= window= outcome=` | `n`, `since`, `attempts`, `outcome` (only `gave-up` or `screen-off`: a redial that works writes no `ended` line) | `redial attempt` lines followed by a connected session (`connected on ...`); `n` under 15 | `outcome=gave-up` after the whole 5 min; station-link drops in `PERF net wifi station state=...` during a redial (the single-radio risk in the LEDGER row) | none logged in 1.0.18 (no `PERF redial` lines); read session `end=` and the gap to the next session's start |
| `cp-signal-aware-drop` | `PERF drop verdict=weak\|left arm=on bt=...` | `verdict` | `left` when the driver left (screen off, phone away); `weak` only with weak signal evidence in the same line | `weak` every time, or `left` while the iPhone stayed in the car (read with the phone's own state) | session `end=phone-left` vs the verdict |

### Other BYD-default and adaptive changes

| Change | Line | Field | Good | Bad | Compare |
|---|---|---|---|---|---|
| `p2p-keep-group` | `PERF p2pkeep event=created\|reused\|kept\|removed\|reuse-start\|retry engine= band= freq= station=`; `PERF ttff ... group=kept\|created` | `event`, `band`, `group=` in `ttff` | `kept` after a session, `reuse-start` or `reused` on the next, `band=5GHz` (channel 36 when the car's Wi-Fi is not joined); the `ttff` of a `group=kept` session clearly below a `group=created` one | `created` every time (the group never survived); `removed` with `reason=` other than idle, screen off, driver or other engine; `band=2.4GHz` on a unit with 5 GHz | within the drive: `ttff total-ms` of `group=kept` vs `group=created` sessions (the saving is the group build, read it from the `group` and `joined` steps); `WIRELESS_TIMING` `group` phase |
| Adaptive picture (Picture ladder, docs/perf/ADAPTIVE.md) | `PERF session quality <engine> ms=;w=;bad=;fed=;drop=;skip=;rec= verdict=bad\|clean\|neutral (why)`; `Automatic picture: <rung> ...` (`CarLink` tag); `PERF session ... picture=<rung>` | `verdict`, `lost-pct`, `bad-windows`, `picture` | mostly `clean`; the rung stays at the top or falls once then holds; `lost-pct` under 0.5 | `bad` on consecutive sessions (a rung never found), the rung falling below 30 fps / 720p on a Tang; `lost-pct` above 2 | rung 0 sessions (what 1.0.18 always used) against lower rungs: `lost-pct`, `fps-p50` per `picture=` value |
| Adaptive audio buffer | `PERF audio underruns=N window=Ns channel=MEDIA` (CarPlay), `PERF audio underruns=N stream=Ns multiplier=Nx` (AA), `PERF audio buffer state a -> b`; `PERF session underruns audio-s audio-buffer` | underruns per minute, `audio-buffer` (AA `2x`/`4x`/`8x`, CarPlay `L0`/`L1`) | at most 2 a minute; the buffer steps down after 10 clean minutes and stays | steps up and down every session; underruns above 2 a minute at the top step | sessions at different `audio-buffer` values: underruns per minute |
| `PERF ttff` (faster start: no accessory re-switch, read before the surface, TLS and codec warm-up, wired CarPlay without the VPN check) | `PERF ttff aa\|carplay transport= trig= aa=cold\|warm ... total-ms= <step>-ms=`; `PERF session ttff-ms` | `total-ms` and the steps (`tls`, `surface`, `read`, `sd`, `codec-up`, `render`; CarPlay: wireless phases) | USB AA 4 s or under, wireless AA 6 s or under, USB CarPlay 4 s or under, wireless CarPlay 20 s or under (the modern-tablet row of the LEDGER KPI table; a Tang may be slower: its first drive sets its own baseline) | any step over 3 s that is not a Wi-Fi/Bluetooth wait; `aa=cold` sessions twice the `warm` ones | 1.0.18 export's `connected on <path> in N ms` (analyze `first-picture`) and `WIRELESS_TIMING` phases; `warm` vs `cold` within the drive |
| Safe picture and fewer settings | `PERF session safe-picture=off\|safe\|software`; `settings migrated: Changes(...)` (`CarLink` tag, once per upgrade) | `safe-picture`, `ttff-ms`, `video-s`, `end` | after the upgrade one `settings migrated` line; sessions with `safe-picture=off` show a picture (`ttff-ms` a number, `video-s` above 0) | a session with `ttff-ms=-` and `end=failed-*` or `video-s=-` (black or green screen: switch Safe picture on and compare); `settings migrated` missing or repeated on every start | `safe` vs `software` sessions: `fps-p50`, `lost-pct`. Whether an old setting was carried over as the driver meant: not measurable from the log (read the export's settings block) |
| Car music link drop, Android Auto and CarPlay (BYD) | `car Bluetooth music dropped for this session's iPhone until CarPlay ends` / `... back: the link is up again`; `not held off`, `hold refused`, `hold unavailable`, `restore postponed`, `stops dropping it for this session` (CarLink tag; AA ones start `Android Auto:`) | counts per session | one `dropped` at the start and one `back` at the end; no refusal lines | `unavailable`, `refused` (the car plays its own music over the phone), repeated `dropped` in one session (the car raised the link again: a flap), `stops dropping it`, `restore postponed` after the drive | none before 1.1.0; flaps per hour within the drive. Whether the car's radio played underneath: not measurable |
| UI lag and stalls (all builds) | `PERF ui <screen> frames= slow= frozen= p50= p95= p99= max=`; `PERF stall main <ms> screen=`; `PERF cpu process=% threads= heap=MB` | `slow`, `frozen`, `p95` | `slow` under 5 % of frames, `frozen=0`, no `stall` | any `frozen`; `stall main` above 500 ms; `cpu process` above 80 % for minutes | per screen against the same screen earlier in the drive |

### The per-session line

```
PERF session <engine> transport= path= dur-s= end= ttff-ms= video-s= fps-p50= fed= dropped= lost-pct= skipped=
  recoveries= bad-windows=<bad>/<all> underruns= audio-s= ping-rtt-p50= ping-rtt-p95= ping-rtt-max= ping-unanswered=
  ping-would-timeout= ping-timeouts= picture= safe-picture= audio-buffer= exp-session=<n> exp=<token>
```

One line when the session ends, `CarLink` tag, in the main process's log (so `grep 'PERF session'` lists a drive).
`dur-s` is from the start request to the end event (connecting included); `video-s` is what the video windows covered.
`end` is `driver`, `phone-left`, `stopped`, `replaced` (another start took over), `failed-<reason>` or `unknown`.
`-` means not measured (no ping on USB or CarPlay, no first frame, no video window). Android Auto's side (fps,
ttff, ping, underruns) comes from `:aa` inside the quality event it already sends at session end.
`fps-p50` is the median of the 5 s windows' shown frames per second.

## Not measurable from a log

- Sound quality and lip-sync (only underruns and buffer level are logged).
- Whether the car's radio or Bluetooth music played under CarLink's audio (only the link drop's own lines).
- The reader thread's wake-up latency for `aa-reader-urgent-audio` (only the priority it got).
- Wi-Fi Direct bandwidth gained from AAC audio: `net sample rx/tx` counts the whole app, video included.
- CarPlay has no head unit ping: link health is `cp-video window gap-p95`, `link-delay-p95` and the keepalive beacons.
- A wired Android Auto or CarPlay session has no `ping` and no kept group: those columns read `-`.
- The user's intent behind a migrated setting.
- Anything on a unit whose `:aa` journal is disabled by low RAM: the PERF files still hold it, but DiAuto's other lines are fewer.
