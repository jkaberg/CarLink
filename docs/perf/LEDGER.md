# Performance ledger

The state of the performance loop (`CARLINK_PERF_LOOP` prompt): KPIs, experiments, backlog,
iteration log and pending field tests. Each iteration reads this first and updates it last.
Field logs go in `docs/perf/field/<date>-<car>.txt` (Diagnostics > Share log), host benchmark
output in `docs/perf/runs/`. Analyse a field log with `scripts/perf/analyze.py <file>`.

Device classes: **DiLink 3** (API 29, SM6125 class), **DiLink 5** (API 30-33), **low-end**
(API 25-33, MTK/UNISOC/Allwinner, 1-4 GB), **modern** (API 34+). Classes come from the `PERF caps`
block of each log (API, SoC, RAM, cores), never from the make or model.

## KPIs

No field log yet: every cell is "no data" until field build 0 comes back. The only numbers in the
repo are from the user's tablet (Redmi Pad Pro, Android 16, "modern"), 2026-10-09, quoted from
`.claude/skills/carlink-dev/SKILL.md`; they are the modern-class reference, not a baseline.

| KPI | DiLink 3 | DiLink 5 | low-end | modern (tablet ref.) |
|---|---|---|---|---|
| USB CarPlay plug → picture | no data | no data | no data | ≈ 3.4 s |
| USB Android Auto plug → picture | no data | no data | no data | ≈ 3.8 s |
| Wireless Android Auto Connect → picture | no data | no data | no data | ≈ 5 s |
| Wireless CarPlay Connect → picture | no data | no data | no data | ≈ 16-20 s |
| Engine stop | no data | no data | no data | no data |
| Video frame interval p99 | no data | no data | no data | no data |
| Audio underruns per drive | no data | no data | no data | no data |
| Drops per drive | no data | no data | no data | no data |

## Experiments

Registry: `carlink-core/.../perf/Perf.kt` (`Perf.EXPERIMENTS`), policy in `PerfExperiments.kt`.
Default off; on field builds (`-Pcarlink.field=<label>`) each experiment alternates per session
(sessions 2k and 2k+1 always differ; the order is a hash of the pair and the key, so experiments
are independent). The registry has a kill switch (`reportSymptom`, `reviveAll`) and a per-key
override (`setOverride`), but nothing calls them yet: the kill switch is not wired, and an override
exists only as a debug-build preference, with no driver-facing UI. When wired, the kill switch
turns an experiment off on a device after `killThreshold` symptoms in one treatment session, and an
override beats A/B and the kill switch, never the capability gate.

| Name | Gate | Status | DiLink 3 | DiLink 5 | low-end | modern |
|---|---|---|---|---|---|---|
| `aa-aac-media-audio` | none (wireless only, in the engine) | on by default since 2026-12-18 (BYD's own receiver does it); not run on a car yet | no data | no data | no data | no data |
| `aa-ack-after-decode` | none | on by default since 2026-12-18 (BYD's own receiver does it) | Tang, S24, Wi-Fi Direct, 60 s map pan: shown 54.0 to 57.6 fps, skipped 2 % to 0 %, credit age p50 about 20 ms, no leak, no valve; render latency p50 62 to 74 ms, p95 82 to 90 ms | no data | no data | no data |
| `aa-ack-budget` | needs `aa-ack-after-decode` on | on by default since 2026-12-18 (adaptive quality: it is the live "fewer frames when the car cannot keep up" lever, docs/perf/ADAPTIVE.md); not run on a car yet | no data | no data | no data | no data |
| `aa-car-hotspot` | Main process, BYD vehicle (driver's brand or detection), Android Auto, Connection method Automatic, hotspot name and password known, radio not known to lack 5 GHz, saved AP not known to be 2.4 GHz. Kill: 1 fall-back in a treatment session. | built, untested (needs the car) | to test | not tested | n/a | n/a |
| `aa-gal-1-7` | none; a refusal is asked again as 1.2 on the same connection, and the engine process then stays on 1.2 | on by default since 2026-12-22 (port of DiAuto #28: 8 sessions on a BYD Yuan Up with a Galaxy A55 answered `1.7 status=0`, no drops in a 12 min drive; open-headunit has shipped a newer request since #1220); not run on our devices: check the HUD and dashboard directions on a route with a roundabout, and `requested=1.7, phone=…` in the version response line | no data | no data | no data | no data |
| `aa-low-latency-decoder` | none | ships as an experiment, default off (BYD measured no change from the decoder's low-latency key); was Lab's `aa_low_latency`, moved here 2026-12-18; not run on a car yet | no data | no data | no data | no data |
| `aa-ping-failfast` | wireless only (checked in the engine); the ping itself is sent when this is on or while performance logging is on (`Perf.measure`) | on by default since 2026-12-18 (BYD's own receiver does it); default-on needs field logs from units other than the Tang with `would-timeout=0` over at least 10 driving hours in total, or the timeout re-tuned (`LinkPing.DEFAULT_TIMING`) | Tang, S24, Wi-Fi Direct: with the phone's Wi-Fi off it fired at gap=4011 ms, picture back about 11 s after the drop (7.1 s after restart); 0 false teardowns in 60 s healthy runs; `would-timeout` is the check before default-on | no data | no data | no data |
| `aa-quick-reconnect` | wireless only (the policy checks the transport and a live Bluetooth link in the engine) | on by default since 2026-12-18 (BYD's own receiver does it); was Lab's `aa_quick_reconnect`; needs a forced Wi-Fi drop on the Tang before it counts as verified | no data | no data | no data | no data |
| `aa-reader-urgent-audio` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a car yet | no data | no data | no data | no data |
| `aa-socket-buffer-64k` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a car yet | no data | no data | no data | no data |
| `aa-video-config-byd` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a car yet | no data | no data | no data | no data |
| `aa-wifi-low-latency` | API 29+ | on by default since 2026-12-18 (BYD's own receiver does it); not run on a car yet | no data | no data | no data | no data |
| `cp-audio-latency` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a car yet | no data | no data | no data | no data |
| `cp-buffered-music` | none | ships as an experiment, default off (no sign BYD asks for it); was an Advanced switch `cp_buffered_music`, moved here 2026-12-18; not run on a head unit yet | no data | no data | no data | no data |
| `cp-keepalive` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a car yet | no data | no data | no data | no data |
| `cp-reconnect-long` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a device; each re-dial builds a fresh Wi-Fi Direct group (DiPlay cannot keep one), about 15 in 5 min: on a single-radio unit whose home Wi-Fi is on 2.4 GHz this may disturb the station link, so check `carlink.log` for station drops | no data | no data | no data | no data |
| `cp-screen-socket` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a car yet | no data | no data | no data | no data |
| `cp-signal-aware-drop` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a device | no data | no data | no data | no data |
| `cp-smooth-video` | none | ships as an experiment, default off (BYD shows frames as decoded); was Lab's `cp_smooth`, moved here 2026-12-18; not run on a head unit yet | no data | no data | no data | no data |
| `cp-video-flush` | none | ships as an experiment, default off; not run on a head unit yet | no data | no data | no data | no data |
| `cp-video-output-thread` | none | on by default since 2026-12-18 (BYD's own receiver does it); not run on a head unit yet | no data | no data | no data | no data |
| `p2p-keep-group` | API 29+ (Android 9 and older unchanged) | on by default since 2026-12-18 (BYD keeps its hotspot up for the drive); not verified on a device | no data | no data | no data | no data |
| *(every other experiment, in key order)* | | | | | | |

### `p2p-keep-group` (Wi-Fi Direct group kept for the drive, both engines)

BYD's own receivers keep one 5 GHz hotspot up for the whole drive and retry by re-dialling Bluetooth
only. CarLink built a Wi-Fi Direct group per session (CarPlay removed it at every session end, Android
Auto kept it 30 s after Disconnect), so each retry cost a new group (10-20 s) that could land on
another band. With the experiment on (API 29+, Wi-Fi Direct, not self mode):

- A session that ends without the driver's Disconnect leaves its group up (`SessionManager.stopSession`
  and the recovery paths pass `keepWirelessNetwork`; DiPlay: `P2pKeepGroup.keepOnClose`; DiAuto:
  `keepWifiDirectGroupOnStop` plus a 10 min grace in `:aa`). The next session reads it (same name and
  passphrase). A retry re-dials Bluetooth only (`cp-reconnect-long` and wireless recovery included),
  except after a Wi-Fi set-up failure.
- It goes after 10 min with no session or retry, at screen off, on the driver's Disconnect (Android Auto
  still has its 30 s grace), when the other engine or a non-Wi-Fi-Direct path starts, (Home's
  Wi-Fi recovery removes any group too). Not done: removal when the app is stopped or killed; the next
  start reclaims or resets a group left by a dead process.
- While the head unit's own Wi-Fi is not joined, the first group request is channel 36 (5180 MHz,
  5 GHz, non-DFS); a driver that refuses falls back to the engine's ladder. A joined station keeps the
  follow-the-station-channel behaviour. CarLink never touches the station.

Log lines (CarLink log, `PERF p2pkeep key=value`, never a name or passphrase):
`event=kept|removed|retry|reuse-start|driver-stop` from `SessionManager` (`reason`, `keptFor`, `reused=yes|no`
per retry), `event=created|reused|kept engine=carplay|aa band= freq= station=yes|no stationMhz=` from the
engines (DiPlay in the CarLink log, DiAuto in `:aa`'s journal).

Check on the car: with the experiment on, drop the phone's Bluetooth or Wi-Fi mid-drive and compare
the retry's time to picture against off; `event=retry ... reused=yes`, one `created` for the drive,
`freq=5180` while the car's Wi-Fi is off. Kill-switch not wired.

### How an experiment reaches Android Auto

`SessionManager.start` decides the set once per connection request (`startPerfSession` →
`Perf.experiments.startSession`, both engines; a retry, recovery or path fall-back of the request
keeps the arm, so the session number steps once per request and the 2k/2k+1 pairing holds) →
`Connection.writeSession` → `AaSessionSettings.values(perf = …)` writes `carlink-perf-on`
(the keys that are on) and `carlink-perf-token` into DiAuto's preferences with the other session
settings → in `:aa`, `AaCommandReceiver` on every start command calls
`AaEngineHooks.refreshExperiments`, which sets `HostIntegration.experiments` and logs one line:

    PERF exp session=<n> exp=<key>=<on|off>(<why>),…      (or  exp=none)

If writing the settings to `:aa` fails, a `PERF exp settings write failed` line says `:aa` runs with
the previous set.

The engine reads `HostIntegration.experiments` once per session and caches it. The kill switch is
not wired yet and could not see symptoms counted in `:aa` anyway (the registry lives in the main
process): the symptom counters are in the PERF summaries and the analyser reads them from the log.

### aa-aac-media-audio and aa-video-config-byd

Both log the offer in every service discovery:

    PERF cfg offer media-audio=aac|pcm video-extras=on|off    (every service discovery: aa-aac-media-audio, aa-video-config-byd)

### `PERF ttff` (once per session, at the first rendered frame)

Where the time to the first picture goes. One line per session, written from stamps taken when each step
happened (one store into an array made once; nothing per frame or audio buffer), all on
`SystemClock.elapsedRealtime()` and counted from the trigger (`trig=bt|home|acc|usb|user|retry`). `-` is a
step that did not happen. Time keys end in `-ms`, so `scripts/perf/analyze.py` reads them as `ttff.aa` and
`ttff.carplay` and averages them per session.

    PERF ttff aa transport=wireless|usb trig=<t> aa=cold|warm [path=<p>] [group=created|kept|<mode>] [carrier=<c>]
        [retransmits=<b> phone-first=<b> poked=<n> phone-joined-at-type1=<b> clients=<n>] total-ms=<n>
        start-cmd-ms svc-ms group-req-ms group-ms creds-ms poke-ms poke-conn-ms rfcomm-ms type1-ms type3-ms
        joined-ms tcp-ms tls-ms act-ms surface-ms read-ms sd-ms focus-ms codec-up-ms render-ms
    PERF ttff carplay transport=wireless|wired path=<p> trig=<t> attempt=<n> pre-ms=<trigger to start> total-ms=<n>
        start-ms hotspot-ready-ms listener-ready-ms bonjour-started-ms rfcomm-connected-ms identified-ms
        authenticated-ms wifi-config-ms start-session-ms peer-associated-ms tcp-accepted-ms session-active-ms render-ms

`aa=cold` means the `:aa` process started after the trigger. `render` is `onFrameRendered` for Android Auto and
DiPlay's first-frame state for CarPlay. Not in the line yet: the CarPlay warm-up page, host open and decoder
stages (they need DiPlay stamps), the Android Auto first SPS/IDR and first decoder input and output, and the
adbd CPU. Android Auto lines are in the `:aa` log (`diagnostics/current.log`) and logcat, CarPlay lines in
`carlink.log`. Nothing was measured on a car yet.

### Android Auto flow lines (`:aa`, `PERF` prefix)

Written by `AapTransport` through `AppLog.i("PERF ...")` when `aa-ack-after-decode` is on; the
analyser sums the counters per session.

    PERF flow ack-after-decode on window=<n> valve=1000ms queue=<n> shown=newest|every-frame keyframe-on-drop=kept[ budget=on]
        (once per session: window 16 on wireless, and `queue=` the capacity the feed queue will have,
        `maxOf(its normal depth, 24)`, whatever the decoder; real drops still ask for a keyframe, only
        the pacing and catch-up requests are gone because those no longer drop)
    PERF flow window 5.0s outstanding-max=14 credits=300 released=290 acks output=288 never=2 valve=0 extra-out=0 would-drop=3 leak=0 unmatched=0 dup-pts=0 service-ms=21.0 age-p50=40 age-p95=90 age-max=120
        (every 5 s with activity: credits opened, acks paid by output / never-output / safety valve,
        extra-out = outputs with no credit open, would-drop = frames the old pacer would have skipped,
        leak = credits paid for frames the codec swallowed without an event (found by presentation
        time, see VideoAckLedger; also counted in never), dup-pts = outputs repeating or reordering a
        time already paid (they owe nothing), age-p50/p95/max = age in ms of the credit paid at each
        output (receipt to release, the share of phone-to-screen latency the car controls),
        service-ms = the decoder's per-frame service time, averaged (from the later of feed and
        previous release, so a slow phone or a Wi-Fi stall does not count), unmatched = outputs whose
        time matched no fed frame (a codec that does not carry the time through: only the 1 s valve
        backs those up); the catch-up pass cannot be shadowed, so would-drop undercounts the old
        path's drops)
    PERF flow valve acked=N oldest=Xms still-open=N since-last-release=Yms        (valve fired)

Every `PERF` line of a session sits between that session's `PERF exp session=<n> exp=...` line and
the next one, so `scripts/perf/analyze.py` groups `video` (FrameTrace) and `flow` lines under the
session token and the arms compare on `age-p50`, `age-p95` and `age-max` next to FrameTrace's
phone-to-screen percentiles.

`shown=newest` (Settings > Display > Advanced > Skip to the newest picture, on by default): a burst is released
with show times at most one refresh ahead, so the compositor drops what is overtaken. Those frames are acked
like any other and counted in `thrown-away` of `PERF frame window`. Before, on the Tang (jkaberg/CarLink#4):
waiting for the compositor 15 ms median, 49 ms p90; car p50 54-79 ms, p95 about 110 ms. After: to measure, with
the switch on and off.

With `aa-ack-budget` on the window line ends with ` eff-window-min=9 eff-window-avg=11.5 held-max=7
held-valve=0`: eff-window-* = frames the phone may have in flight after the latency budget (16 minus
the held-back acks; the budget is 250 ms of in-flight frames x the decode interval, floor 3 frames),
held-max = most acks held at once, held-valve = held acks released by age (at the latest after 1 s).
The `ack-after-decode on` line then ends ` budget=on`. A slow head unit with the budget on should show
`age-*` near the 250 ms budget where the control arm's ages grow with its backlog.

### aa-ack-budget

`aa-ack-budget` is its own experiment because the hold changes what `aa-ack-after-decode` means:
it only has an effect when that one is on (the engine builds the ledger only then), so compare
the sessions that have both on against those with only the first. The budget cannot be met below
about 13 fps: 13 held acks take longer than the 1 s release to turn over, so the floor and the
release win there.

### `aa-car-hotspot` lines (main process, `PERF aahotspot <metric> key=value ...`)

Written by `connection/aa/AaCarHotspotTrial`, only on a BYD with Android Auto on Automatic.
`analyze.py` prints them under the session. Tokens: `station=N@MHz` is the number of client Wi-Fi
networks and the first one's frequency (`0@-` = no client Wi-Fi); `band` is the saved AP band
where a normal app can read it (`5ghz`, `2.4ghz`, `any`, `unknown`).

| Line | When | Keys |
|---|---|---|
| `PERF aahotspot decision` | once per start | `first` (true = hotspot tried before Wi-Fi Direct), `why`, `band`, `bandSrc` (`apconfig`/`unreadable`), `radio5`, `apOn`, `canStart`, `station`, `exp=...` |
| `PERF aahotspot ap` | CarLink switched the hotspot on | `result` (`READY`, `TIMED_OUT`, ...), `upMs` (the start call to AP up), `sinceStartMs`, `stationBefore`, `stationAfter` (right after), `band` |
| `PERF aahotspot ap-settled` | 3 s after the AP came up | `stationAfter3s`, `apOn` |
| `PERF aahotspot fallback` | hotspot given up, Wi-Fi Direct next (pre-flight CAR_HOTSPOT_OFF/DETAILS, or `runtime-<reason>`); counts as a kill-switch symptom | `from`, `to`, `why`, `ownAp` (this trial switched the AP on), `sinceStartMs` |
| `PERF aahotspot released` | after a fall-back with `ownAp=true`: the AP is switched off and Wi-Fi given up to 8 s to return | `apOff`, `offMs`, `wifiBack`, `waitedMs`, `station` |
| `PERF aahotspot abandoned` | the attempt ended before the AP this trial switched on was used; the AP is switched off (then a `released` line), no symptom | `ownAp`, `sinceStartMs` |
| `PERF aahotspot adbwifi` | read only `dumpsys wifi` through the already approved local ADB (never prompts; off the main thread, 6 s bound), at `decision`, `ap-up`, `ap+3s`, `joined`, `end`; not in the 5 s link line (each read is a new ADB connection). Format from the AOSP Q sources, not yet checked against a real BYD. The band it finds (only while the AP runs) feeds the next decision as `bandSrc=adb` | `at`, `access`, `apBand`, `apMhz` (real AP frequency), `apBw`, `apClients`, `apIfaceUp`, `stationState`, `stationMhz` |
| `PERF aahotspot link` | every 5 s on the hotspot path, and `final=true` at the end | `n` samples, `apDown`, `stationUp` (samples with client Wi-Fi), `stationChanges`, `stationMhz` |
| `PERF aahotspot joined` | the session reached its picture on the hotspot | `sinceStartMs`, `sinceApUpMs`, `station`, `band` |

Reading it: `station` before/after confirms or refutes "client Wi-Fi drops when tethering
starts" (`stationBefore=1@2437 stationAfter=0@-` confirms). `link` with `stationUp=0` all along
means the radio serves only the AP. If `stationMhz` stays above 5000 the station is on 5 GHz too.
An unreadable `band` is expected on Android 10 (see the commit body); the AP's frequency then
comes from the phone's side (`WIRELESS_TIMING` and DiAuto's journal) and `dumpsys wifi` on the car.

### Network experiments (aa-reader-urgent-audio, aa-socket-buffer-64k, aa-wifi-low-latency)

Each logs one decision line per session (`net` stream, no rolling summary: the
setting is constant for the session):

    PERF net socket-buffer recv=<bytes the kernel granted> requested=64k|256k     (aa-socket-buffer-64k)
    PERF net reader-priority nice=-19                                             (aa-reader-urgent-audio)
    PERF net wifi-lock mode=LOW_LATENCY|HIGH_PERF                                 (aa-wifi-low-latency)

### aa-socket-buffer-64k

`aa-socket-buffer-64k` sets SO_RCVBUF, which turns off the kernel's receive autotuning for that
socket. On a 20-100 ms Wi-Fi round trip a fixed 64 KB window caps the link at about 5-26 Mbit/s
(window / RTT), and a 150-300 KB keyframe then takes 3-5 round trips. The kernel reports the doubled
size (131072) in `PERF net socket-buffer`. It can therefore make things worse on a slow link, which
is the reason to run it as an experiment: the A/B must compare keyframe-to-display time and the ping
RTT (`PERF ping window`) per arm, not only the frame rate. (The first commit message said 64 KB
carries 100 Mbit/s at 5 ms; that holds only at 5 ms.)

### CarPlay lines (main process, `PERF` prefix)

Written by DiPlay's classes through `HostPerf.emit` (`CarPlayHostIntegration.perfLog`, set in
`CarPlayAdapter.install`) into CarLink's own log. These lines (and `PERF drop verdict`) carry no
`#s<n>` tag: they belong to the session whose `PERF exp session=<n>` line comes before them, and
`analyze.py` files them that way. CarPlay experiments are decided in
`SessionManager.start` like Android Auto's and reach the engine through
`CarPlayHostIntegration.experiments` (set in `CarPlaySettingsPolicy.apply`); an engine class reads the
set once per session.

    PERF cp-video window 5.0s rx=300 decoded=298 shown=297 rx-avg=60.0 shown-avg=59.4 kbps-avg=8000 gap-p50=16 gap-p95=22 gap-max=140 phone-gap-max=17 link-delay-p95=4 link-delay-max=120 latency-p50=35 latency-p95=70 latency-max=130 input-wait-max=3 input-stalls=0 recoveries=0 flushes=0 lost=0 back-ms-max=0
        (every measuring build, release included; main screen only, every 5 s with activity. rx = frames whose body arrived, decoded =
        frames the codec released, shown = released to the screen (not the parked surface); gap-* = ms
        between arrivals; phone-gap-max = the largest gap between the iPhone's own frame times, so a
        quiet phone shows here and a slow link only in gap-*; link-delay = arrival minus the iPhone's
        frame time, less the window's smallest, in ms (grows when frames wait on the network);
        latency = arrival to the decoder's release, in ms, the car's share; input-wait-max = longest
        wait for a free decoder input buffer, input-stalls = waits over 20 ms; recoveries, flushes
        (the ones done by `cp-video-flush`) and lost frames are counted when the recovery begins and
        back-ms-max is the longest time to the next picture)
    PERF cp-video recovery cause=<backlog|overflow|input-stall|invalid-frame|input-size> mode=<flush|rebuild> lost=12 queued=10 in-decoder=2 back-ms=130
        (one per recovery, written when the picture returns; back-ms=-1 when another recovery came
        first. queued = frames dropped from the queue, the one in hand included; in-decoder = frames
        inside the codec)

    PERF cp-video recovery cause=backlog mode=flush lost=9 queued=7 in-decoder=2 back-ms=130
        (cp-video-flush: mode=flush when the decoder was flushed, mode=rebuild otherwise; compare back-ms
        and lost between the two arms. A flush that produced nothing shows as a following
        cause=input-stall mode=rebuild recovery about 1 s later, and flushing stays off for the session)
    PERF cp-video config output-thread=true flush=false hard-age-ms=1500 soft-age-ms=250 queue-frames=60
        (once per session at the first video input, main screen: whether the dedicated output thread runs,
        whether cp-video-flush is allowed, and the backlog bounds in force; the arm is output-thread=)
    PERF cp-screen-socket accepted rcvbuf-before=212992 rcvbuf=425984 requested=0 nodelay=true tos=128
        (cp-screen-socket, also a `listen` line before bind; rcvbuf is what the kernel reports, which on
        Linux is double the value asked for; requested=0 means the system's buffer was already large
        enough and was left alone; nodelay and tos are read back after being set, tos=0 or -1 means refused.
        The effect is read from the cp-video window's gap-* and link-delay-* figures, not from a line of its own)
    PERF cp-audio-latency advertised input-us=40000 output-us=40000
        (cp-audio-latency, each time the iPhone asks /info; the figure is four periods of the device's
        output buffer, 20 to 80 ms, an estimate and not a measurement)
    PERF cp-keepalive on requested=true port=49160 low-power=true stats-body=true tcp-liveness=idle10s/3s/x3
        (cp-keepalive, once per session at the iPhone's SETUP; requested=false when the iPhone did not ask
        for the keepalive port although it was advertised)
    PERF cp-keepalive window 5.0s beacons=3 bytes=120 gap-max=2500
        (every 5 s while the session is up; gap-max = longest ms between beacons, the first counted from
        the session's start, a gap still open at the window's end included)
    PERF cp-keepalive end asked=true reason=peer_EOF beacons=40 since-last-ms=900 tcp-liveness=no
        (when the control connection ends; tcp-liveness=fired when TCP keepalive or the user timeout
        ended it, so beacons=0 with a long session means the iPhone never sent any)

### `cp-reconnect-long` and `cp-signal-aware-drop` (wireless CarPlay, main process)

Both are decided by `SessionManager.start` like every experiment and read from
`Perf.experiments.current` (`SessionManager`, `CarPlayAdapter`). No engine code changed, so there is
no `VENDOR_CHANGES.md` row. The lines are one-off decisions written to `carlink.log` (the
`SessionManager` ones end `#s<n>`), not a 5 s summary: there is nothing to count between events.
`analyze.py` prints them under their session.

`cp-reconnect-long` (control: a dropped link gets no automatic retry, the driver taps Try again; the
`SessionManager` restart budget of 4 x 10 s is Android Auto's only). Treatment: after a CarPlay
session that showed a picture ends in a recoverable failure (link too weak, iPhone silent, Bluetooth,
Wi-Fi setup, never reached the car), the same request restarts after a 5 s pause, 15 s once the drop
is 2 min old, until 5 min after the first failure (`CarPlayRedial`). BYD's receiver re-dials
Bluetooth every 3 s for up to 600 s; CarLink's attempts are whole sessions of 10 to 20 s, so a 3 s
pause would only add churn. Home says "Retrying: the iPhone dropped; trying again for up to N more
minutes". It ends on Disconnect, a USB phone, a new request (another phone, Try again), the screen
going off (`ACTION_SCREEN_OFF`; CarLink knows no ACC-off signal, only FYT/Joying ACC on) and when the
window is over, after which the iPhone's own Bluetooth reconnect starts a fresh session as before.
Another phone's Bluetooth is offered as "Switch to", never started. DiPlay's own retry loop, once
spent, reports a failure (control: "the driver left", session ended).

    PERF redial start reason=<FailureReason> pause=5000ms slow-pause=15000ms slow-after=120s window=300s #s<n>
        (once per drop window: the failure that started it and the policy)
    PERF redial attempt n=<k> since=<s>s #s<n>             (each restart: attempt number, time since the window began)
    PERF redial ended attempts=<k> window=<s>s outcome=gave-up|screen-off #s<n>

What to read in a field log: attempts per window, and whether the session after `redial attempt`
reached `CARPLAY connected` (a window that ends `gave-up` after 20+ attempts with no picture cost
Bluetooth pages for nothing). Not yet a kill-switch symptom.

`cp-signal-aware-drop` (control: when the iPhone has been out of the Wi-Fi Direct group for 2 s,
Bluetooth still linked means "weak link, restart", otherwise "the driver left, end the session").
Treatment: `CarPlayDropJudge` also counts Wi-Fi drop-outs earlier in the session that came back; one
or more, with Bluetooth gone, is still a weak link. A Wi-Fi signal reading is NOT used: a normal app
on Android 10 cannot read a Wi-Fi Direct or hotspot client's RSSI (`WifiP2pGroup` clients carry no
signal; `WifiManager.getRssi` is the app's own station link; Bluetooth RSSI exists only while
scanning). The judge takes `rssiDbm` (BYD's line: <= -77 dBm is poor) so a reader checked on a head
unit can feed it later; the line prints `rssi=n/a` until then.

    PERF drop verdict=weak|left arm=on|off bt=<bool> dropouts=<n> rssi=n/a why=<text>
        (once per departure, in both arms: `verdict` is what the arm decided; `why` is the judge's
        reading, so a control log shows where the treatment would have differed)

<!-- A section for each experiment's log lines goes here, in key order: one above this line, the
     next below it. -->

### Android Auto ping lines (`:aa`, `PERF` prefix)

Written by `AapTransport` through `AppLog.i("PERF ...")`; the analyser sums the counters per session
(`gap` takes its worst value, and a trailing `ms` on a value is read).

    PERF ping on interval=1000ms timeout=3000ms failfast=off|on                   (once per session)
    PERF ping window 5.0s sent=5 answered=5 unanswered=0 rtt p50=12 p95=80 max=95 ms gap-max=1010 ms would-timeout=0 fired=0
        (wireless only, and only when `aa-ping-failfast` is on or performance logging is on (`Perf.measure`): the head
        unit pings the phone every 1 s and matches the echoed timestamp; would-timeout counts 3 s of silence after the first answer, fired counts actual teardowns)
    PERF ping failfast fired gap=4011ms last-rtt=12ms sent=40 answered=39 timeout=3000ms

No `PingRequest` is sent on USB, and none with performance logging and the experiment both off. A
measuring build (every normal build) pings every wireless session; a log from before this has no ping lines and a run with it
is not a clean baseline for ping-free behaviour.

The timer runs on its own thread (`AapTransport:LinkPing`, started with the session's ping and quit
with the transport), not the send thread, so a write blocked on a full buffer cannot delay the check
or the teardown. After a ping timeout the host keeps Android Auto's Wi-Fi Direct group: the engine
ends the session as an unexpected loss, the tracker answers with a same-path retry and no engine
stop, and the engine's group is released only on a user exit.

`aa-ping-failfast` (wireless only): after the first ping answer, a silence ends the session as a
lost link (`EngineEvent.PING_TIMEOUT`, then the ordinary `SESSION_ENDED` recovery on the same path,
shown as "no ping answer for 3-4 s"). A timeout that arrives when no session is live is ignored.
Interval and timeout are `LinkPing.DEFAULT_TIMING`. The 3 s count from the oldest unanswered ping,
which went out up to one interval after the last answer, so the real silence before the teardown is
about 3.0 to 4.25 s (`gap=` in the fired line); BYD's behaviour, kept.

## Backlog

Score = (driver impact × reach × DiLink weight) / (risk × effort). Re-verified facts are marked ✓
with the file; the rest are seeds from the loop prompt, not yet checked.

| # | Item | Area | Score | Status |
|---|---|---|---|---|
| B1 | `PERF video` / `audio` / `net` / `main` / `hw` / `bt` lines through hooks in DiPlay `AndroidMediaSink`, `AudioStream`; DiAuto `VideoDecoder`, `AudioTrackWrapper`, `AudioMixer`, connection classes. `:aa` lines must reach DiAuto's journal (it is in the export). | infra | 5×5×1.5/(1×3) = 12.5 | next |
| B2 | Hand the decisions to CarPlay (`CarPlaySettingsPolicy`; the Android Auto hand-off through `AaSessionSettings` is done) and add the advanced-settings override UI (with the first experiment, so the screen is never empty) | infra | 4×5×1.5/(1×2) = 15 | with first experiment |
| B3 | Audio: nothing reads `AudioTrack.getUnderrunCount()` or sets `PERFORMANCE_MODE_*` / `setBufferSizeInFrames` (✓ grep over `vendor/`, `carlink-core/`, `app/`, 2026-11-30). Measure underruns first (part of B1). | audio | 5×5×1.5/(1×2) = 18.75 (measure) | after B1 |
| B5 | (Android Auto on SM6125 done in iteration 1, `StereoQuirks` qcom-sm6125; the general default is still open.) Renderer: DiAuto `ProjectionRendererPolicy` picks SurfaceView only for model `"DiLink5.1"` (✓ `vendor/diauto/.../view/ProjectionRendererPolicy.kt:7`), TextureView for everyone else; DiPlay `carPlayVideoSurfaceMode` picks TEXTURE with hardware acceleration. Capability decision + experiment `surface-view-default` with black-screen kill. | projection | 4×5×1.5/(2×2) = 7.5 | needs B1, B2 |
| B6 | Shared decoder config (vendor low-latency keys by probe ≤ API 30, `KEY_LOW_LATENCY` by `FEATURE_LowLatency` 30+, `KEY_PRIORITY`, `KEY_OPERATING_RATE`); DiAuto sets no vendor keys today (seed). | projection | 4×5×1.5/(2×2) = 7.5 | needs B1, B2 |
| B7 | Wireless CarPlay ChaCha20 per frame; provider may be BouncyCastle (pure Java) on API 25-27; per-frame `ByteArray` copies (seed: `airplay/ScreenStream.kt`, `AirPlayCrypto.kt`). Host benchmark first. | projection | 4×3×1/(2×2) = 3 | open |
| B8 | Hardware map `docs/perf/HARDWARE_MAP.md` + `PERF hw` per session (decoder, renderer, crypto provider, Opus encoder, AEC, per-thread CPU from `/proc/self/task`) | infra | 4×5×1.5/(1×2) = 15 | after B1 |
| B9 | DiAuto `music-via-bluetooth` defaults to on only for `Build.MODEL == "DiLink5.1"` (✓ `vendor/diauto/.../utils/Settings.kt:687`): a model check that decides audio routing. Relevant to the "BYD AA routes audio over Bluetooth" claim; verify with `PERF bt` field data before acting. | audio | 3×2×1.5/(2×2) = 2.25 | needs field data |
| B10 | Car hands-free calls for Android Auto (real HFP-HF detection, own BT address in `BluetoothService`, skip stand-in SLC) | connect | 5×3×1.5/(3×3) = 2.5 | stop condition: changes what the phone sees; ask first |
| B11 | Critical-path map per start path; replace fixed waits (`delay(`, `Thread.sleep`, `postDelayed`) with events | connect | 4×5×1.5/(2×3) = 5 | open |
| B12 | Self-recovery parity: wireless CarPlay and USB re-enumeration mid-session (wireless AA has it, `32e1004`) | connect | 5×4×1.5/(2×3) = 5 | open |
| B13 | Native libopus for the microphone on API 25-28 (Concentus today) | native | 3×2×1/(2×3) = 1 | open; prove with a host benchmark first |
| B14 | Host benchmarks: PCM gain/soft-clip (`playbackPcm`), mixer, jitter buffer | infra | 3×5×1.5/(1×2) = 11.25 | open |
| B15 | One resident ADB reader for the BYD polls (speed, gear, battery and the rest) instead of a new `service call` process per value (jkaberg/CarLink#1). The pattern exists: `BydAmbientLightTool --stdin` over `LocalAdb.openShell`. Read no faster than the phone is told: `BydWheelSpeed` reads every 250 ms, `AaMotionFeed` sends every 500 ms. About 19 % of a core and 8 process starts a second (A/B in iteration 5). | cpu | not scored | built (`BydAutoReader`); repeat the 120 s window on the car |
| B16 | `PERF ttff` `total-ms` on an automatic recovery counts from the first trigger of the session (133 s, 264 s and 283 s logged for reconnects of about 4 s). Restart the trigger per attempt, else the numbers jkaberg/CarLink#1 waits for are unusable. | infra | not scored | built: counts from the drop, `trigger=drop` |
| B17 | Recovery after a failed reconnect took over 2 min (iteration 5): handshake stall, three Bluetooth waits, give up, 10 s pause, then 34 s. | connect | not scored | part built: pauses 2, 5, 10, 10 s, ended by the phone's Bluetooth; one nudge instead of two. The 12 s handshake wait stays. Not run on the car. |
| B18 | Car-side hitches on a clean link: 300-470 ms frame misses in bursts, all `cause=car`. Find what runs then (GC, compositor, `autoservice`, the codec). | projection | not scored | open |
| B19 | CPU of `:aa`: the two transport threads (10 %) and music as AAC (about 10 % with its codec looper, an inference from the thread ids). Compare with PCM over Wi-Fi, and profile the transport threads. | cpu | not scored | part built: PCM music on a BYD with AAC for the rest of the drive once it breaks up (`MusicLink`); CPU before and after not measured |
| B20 | Android Auto's `PERF session` line can miss its last audio stream: `AaAdaptive.flush` runs on `SESSION_ENDED`, the stream reports its underruns while its track is torn down (seen 2026-12-18 21:00:49.412, after `stopped` at .397). The learned buffer step is sent separately and is not affected by the order. Send the totals after the streams have ended. | infra | not scored | open |
| B21 | `PERF session`, `session quality`, `Automatic picture` and the CarPlay buffer steps go to CarLink's own log only, not logcat, so a release build cannot be judged over ADB. Mirror these few lines to logcat. | infra | not scored | open |

## Field builds

Build one with `-Pcarlink.field=<label>` on the release task (the APK's version gets
`-field-<label>`, and `BuildConfig.FIELD_BUILD` turns per-session A/B on). Copy it to
`dist/field/` (not committed).
The probes (`PERF ui/stall/net/cpu/frame/cp-video/ping/session`) run when performance logging is on (Lab, off by default;
`Perf.measure`; always on in a field build; docs/perf/EVALUATE.md says what each line proves); only the rolling logcat files stay with
debug and field builds. A field build never checks for or
installs updates (`Updates.isSupported`); a driver leaves it by installing the normal release.

### Pending field tests

None yet. Field build 0 (telemetry only, no behaviour change) is prepared once B1 lands, so the
first drive already carries `PERF` lines.

## Iteration log

### Iteration 0a — 2026-11-30 — perf-infrastructure
Area: infra
Classes: all
Hypothesis: nothing can be kept without field data, and field data cannot be read without device
facts, experiment variants and an offline analyser; building those first makes every later
iteration measurable.
Evidence before: no `PERF` lines, no experiment framework, no capability facts in the export
(`app/.../diagnostics/ConnectionLog.kt:181` wrote only the stereo probe); no reader of
`getUnderrunCount` anywhere (grep).
Change: `carlink-core/.../perf/` — `PerfExperiments` (registry policy: gate, default, A/B per
session pair, kill switch with build-scoped kills, override), `PerfWindow` (no-allocation
per-second percentile window for `PERF` lines), `PerfDeviceFacts` (API, SoC, cores, RAM, refresh
rate, audio frames per buffer and rate, low-latency/pro audio, GPU, chosen AVC/HEVC decoder with
hw/vendor/`FEATURE_LowLatency`), `Perf` (main-process registry on SharedPreferences, export block);
export header now carries `PERF caps`, `PERF build`, `PERF exp`; `-Pcarlink.field=<label>` →
`FIELD_BUILD` + version suffix; `scripts/perf/analyze.py` (per-session first picture, stop,
retries, stalls, timing milestones, experiment token, PERF percentiles). No vendor edit.
Verification: L1 ✓ (perf unit tests; `dev.sh test`, `dev.sh build`), L2 n.a., L3 not needed (no
behaviour change).
Result: infrastructure only; no KPI moved.
Decision: kept (no behaviour change).
Next: B1 `PERF` lines in both engines (12.5, unblocks B3/B5/B6/B8), B2 CarPlay hand-off + override UI (15).

### Iteration 1 — 2026-12-01 — DiLink 3 Tang: reconnects, Android Auto lag, picture size
Area: connect, projection
Classes: BYD DiLink 3 Tang (SM6125 "trinket", Adreno 610, Android 10, 1920x1080 at 240 dpi)
Hypothesis: the reconnects, the sluggish Android Auto menus and the soft picture have causes that
show in the field logs.
Evidence before (`PERF` lines, DiAuto journal, `files/perf/aa.log`):
- Reconnects: the car's own Wi-Fi on 2437 MHz, the group on 5240 MHz; one radio hopping between
  them left the phone's stream quiet up to 23 % of 30 s windows and timed out every 1-3 minutes
  (`AapRead: WiFi read timeout`). A same-channel group earlier stayed under 5 %. A 2.4 GHz group
  was tried: the S24 closed the link 3 s after opening it, every time.
- Lag: with the TextureView the decoder rendered 26-42 fps while 12-13 fps reached the screen
  (`TextureProjectionView: displayed`), under map panning.
- Picture: `HeadUnitDetector.handheld` took the Tang for a tablet (accelerometer, auto-rotate on,
  4G modem; manufacturer QUALCOMM, brand qti), so Android Auto drew a 1120x630 region scaled up
  to 1920x1080 at 195 dpi, whatever the Interface size.
- Not a cause: the 2.6 s main-thread stall at Home start in the debug build. Sampled through the
  stall it is first-composition cost spread over Compose, class loading and text layout; an R8
  build of the same code cold-starts Home in 0.8-0.9 s (debug 5.8-6.3 s).
Change: this branch ships `PerfProbe` sampling the main thread through a stall and the frame trace.
The fixes the evidence called for (a kept group remade on the car network's 5 GHz channel,
`NativeGroupFrequencyPolicy.keepsLiveGroup`; `StereoQuirks` qcom-sm6125 and
`HeadUnitDetector.bydHardware`) are shipped separately, in fix/byd-tang-display.
Verification (of those fixes, on the Tang): L1 ✓ (`dev.sh test`), L3 ✓ on the Tang: SurfaceView showed 19-31 fps under the
same panning; margins 0x0, 324 dpi at Medium (240 x 135 %), picture full screen in the widescreen
layout; connected in 5.5 s. Not verified: the screen turned to portrait with the new car-display
rule, and drops away from the home network (the hopping stays while the car's Wi-Fi is on 2.4 GHz).
Decision: kept.
Next: B11 critical path (the `:aa` cold start costs about 3 s of a debug cold start).


### Iteration 2 — 2026-12-01 — DiLink 3 Tang: where frames are lost (parked)

- Evidence: `FrameTrace` (`PERF frame window` / `PERF frame miss`, commit 42de19da) over ~3 min of
  map panning at home: link delay 1-5 s, link silent ~20 %, car decode+display 70-80 ms; phone
  ~45 fps, shown ~20, ~20 frames/s thrown away. Qualcomm decoder low-latency key: no change.
- BYD's official receiver compared: `docs/perf/OFFICIAL_AA_RECEIVER.md` (flow control
  acked after decode, no frame drops, 5 GHz SoftAP, head-unit ping with a 3 s timeout, ping echo).
- Change: none in this branch. The comparison and what was tried on the car are in that file.
- Same comparison for CarPlay (BYD's app plus Apple's stack):
  `docs/perf/OFFICIAL_CARPLAY_RECEIVER.md`. No CarPlay measurement on the Tang yet.

### Iteration 3 — 2026-12-01 — DiLink 3 Tang: ack Android Auto video after decode
Area: projection
Classes: BYD DiLink 3 Tang (SM6125, Android 10), Samsung S24 over Wi-Fi Direct
Hypothesis: the phone's flow-control window counts what the socket received, so a decoder that
cannot keep up hides its backlog and the picture lags by the queue; paying each credit when the
decoder releases the frame (BYD's receiver does) lets the phone's own pacing follow what the car can
show, and showing every decoded frame stops the car throwing away what it already received.
Evidence before: iteration 2 (phone about 45 fps, shown about 20, about 20 frames/s thrown away;
`docs/perf/OFFICIAL_AA_RECEIVER.md`: BYD acks after decode and drops no frames).
Change: experiment `aa-ack-after-decode` (`VideoAckLedger`, window 16, every decoded frame shown, a
real drop still asks for a keyframe); the ledger, valve and `PERF flow` lines are described above.
Verification: L1 ✓ (`dev.sh test`, `dev.sh build`), L3 ✓ on the Tang: a 60 s map pan over Wi-Fi
Direct from the S24, experiment on against off:

| | off | on |
|---|---|---|
| frames shown | 54.0 fps | 57.6 fps |
| frames skipped | 2 % | 0 % |
| credit age p50 | | about 20 ms |
| leaked credits, valve firings | | none |
| render latency p50 (last byte to `onFrameRendered`) | 62 ms | 74 ms |
| render latency p95 | 82 ms | 90 ms |

Result: more frames shown and none skipped, for about 12 ms more latency at p50; the ledger never
leaked and the valve never fired. One car, one phone, one run: no A/B over sessions yet, and the
kill switch is not wired (`PerfExperiments.reportSymptom` has no caller).
Decision: ships as an experiment, default off.
Next: a field build that alternates the arms per session on the Tang and one other car before
default-on.

<!-- An experiment's own iteration entry goes above this line, the next one below it. -->

### Iteration 4 — 2026-12-01 — DiLink 3 Tang: end a wireless session on a silent ping
Area: connect, recovery
Classes: BYD DiLink 3 Tang (SM6125, Android 10), Samsung S24 over Wi-Fi Direct
Hypothesis: upstream notices a dead Wi-Fi link only when the 10 s socket read times out; BYD's
receiver pings the phone every second and tears the session down after 3 s of silence, so the
host can rebuild the link several seconds sooner.
Evidence before: `docs/perf/OFFICIAL_AA_RECEIVER.md` (head unit ping, interval 1 s, timeout 3 s)
and iteration 1 (reconnects every 1-3 minutes with `AapRead: WiFi read timeout`).
Change: `LinkPing` pings the phone once a second over wireless, in debug and field builds as a
measurement and in a release only with the experiment on (never over USB); with experiment
`aa-ping-failfast` and a wireless session whose phone has answered once, a silence ends the session
(`EngineEvent.PING_TIMEOUT`, recovery on the same path).
Verification: L1 ✓ (`dev.sh test`, `dev.sh build`), L3 ✓ on the Tang with the experiment on:
- the phone's Wi-Fi switched off: it fired at `gap=4011ms`; the picture was back about 11 s after
  the drop (7.1 s after the restart began);
- 0 false teardowns in 60 s runs with a healthy link.
Result: the dead link is noticed within 3-4 s instead of the read timeout. One car, one phone, a
handful of runs: `would-timeout`, counted also while the experiment is off, stays the check for
false teardowns before default-on. The kill switch is not wired.
Decision: ships as an experiment, default off.
Next: a field build that alternates the arms on the Tang and one other car; read `would-timeout`
and `fired` per session.

### Iteration 5 — 2026-12-18 — DiLink 3 Tang: where 1.1.1 stands, and where the CPU goes
Area: connect, projection, cpu
Classes: BYD DiLink 3 Tang (SM6125, Android 10), Samsung S24, wireless Android Auto over Wi-Fi Direct
(group on 5200 MHz), release 1.1.1. Read live over ADB, which shares the car's Wi-Fi. Measurement
only; nothing in this entry was changed by it.

**The link.** The car's own Wi-Fi decides it. One radio serves both:

| | car's Wi-Fi on 2437 MHz | on 5200 MHz, the group's channel | car's Wi-Fi left (60 s) |
|---|---|---|---|
| ping p95 per 5 s window | 440-1170 ms, mostly | 10 ms median, 176 ms worst | 7-15 ms, 62 ms worst |
| frames shown | 0-16 fps | 23 fps median (16-29) | 20-30 fps, 13 in the last window |
| link delay p50 | 240-7190 ms, mostly | 10 ms median | 7-12 ms |
| drops | 3 seen in 3 min | 0 | 0 |

The 5200 MHz column is 90 s from 20:50:55. Shown equals what the phone sent, none thrown away; the
content (a map) sets the rate, so it is not comparable with the 54-58 fps of a map pan in iteration 3.
Car latency p50 81 ms, p95 115 ms (median of the windows). 12 misses, all `cause=car`, 7 of them
(233-467 ms) within 4 s at 20:52:20. Audio: 8 underruns in 20 s on 2.4 GHz; no figure yet on 5 GHz.

Ways to leave 2.4 GHz from the ADB shell on Android 10: `disableNetwork` does not hold (the firmware
enables it again within 0.1 s, joined again after 8 s). `enableWifiConnectivityManager(false)` and
`disconnect` hold, and undo cleanly. Pinning the network's BSSID works, but Android refuses to clear it.

**Connecting** (start command to first frame): 4.4 s and 3.8 s on a kept group. In those two: RFCOMM to
Type 1 0.33 s (the `delay(300)` of jkaberg/CarLink#1), video focus to codec up 0.46-0.59 s, codec up to
first frame 0.43-0.46 s. Bad case, on 2.4 GHz: dropped at 20:26:42, back at 20:28:49.

**CPU**, 30 s from the kernel's counters, phone connected, percent of one core (the car has 8; 223 %
busy in all):

| What | CPU |
|---|---|
| `com.carlink.app:aa` | 34.9 |
| of it: the two `AapTransport` handler threads | 10.4 |
| of it: video and music codec threads | about 20 |
| `com.carlink.app` (main process) | 0.8 |
| `media.codec` (hardware decoder service) | 17.6 |
| `adbd`, itself 5.5 and the short processes it started 14.6 | 20.1 |
| `autoservice` (BYD's car data; also serves the car) | 12.5 |
| `logd` 14.7 and the system's own `logcat` 6.8 | 21.5 |
| the PERF probes (`carlink-perf*`) | 0.2 |

8.2 processes were started per second. A recording of ours ran at the time (2.6 % for its `logcat`, and
part of `adbd`). Log volume is mostly the car's: CarLink was not among the eight busiest writers.

**Share car data on against off**, 120 s each, parked, recorded by a script on the car with our ADB
connection closed, a new session in between, map and music up:

| | on | off |
|---|---|---|
| processes started per second | 8.0 | 0.4 |
| `adbd` with its children | 19.4 | 0.7 |
| `autoservice` | 12.7 | 13.0 |
| `com.carlink.app:aa` | 39.8 | 43.5 |
| whole car (of 800) | 216 | 221 |

So the sharing causes the process starts and the `adbd` cost, but not `autoservice`. The whole car did
not get lower: one run each, and the rest of the load moves by more than this between runs.

The reconnect in between: 6.2 s to first frame, of it 3.7 s from credentials to the phone's RFCOMM.

Result: the link is the first-order problem and is solved by not hopping. Next comes B15, the largest
CPU cost CarLink causes outside video, then B18.
Decision: no change from this entry. The automatic leave (`HomeWifiPause`) is built separately and not yet
run on the car.
Next: after B15, repeat the 120 s window parked and driving, with no ADB client connected from outside.

**B15's helper against `service call`**, same evening, parked, no phone connected, gear read in a loop in the car's shell
(CPU is user + system of the started processes; `adbd` and `autoservice` are not in it): 200 `service call` processes
took 5.45 s of CPU, 27 ms a read. The helper took 0.52 s for one read and 0.98 s for 2001, so about 0.2 ms a read after
a 0.5 s start. It holds about 22 MB of its own memory. One run each. Not yet measured: a whole session with it.

**Wireless CarPlay, same evening**, iPhone (iOS 27.2.1), Wi-Fi Direct on 5200 MHz, 1.1.1. Five sessions in a row
ended because the iPhone left the car's Wi-Fi 15.9-17.6 s after joining it (its data stops at the link change; `CarPlayLinkWatch`
then ended the session correctly, 2-3 s later). A USB device named "Auto Box" (a wireless CarPlay adapter) was
plugged into the car. It was removed at 21:13:48; the iPhone joined at 21:14:03 and was still connected at
21:18:36. Likely cause: the iPhone went over to the adapter. One try without it, not repeated with it back in.

| 120 s from 21:16:15, map and music up, Share car data on | |
|---|---|
| frames shown per second | 30 median (30-47), none lost, no recoveries |
| decode p90 | 28 ms worst |
| music | 0 underruns, 0 packets dropped (28 windows) |
| `com.carlink.app` | 53.9 % of a core |
| `adbd` with its children | 19.9 %, 8.4 processes started per second |
| whole car (of 800) | 252 |

Connect to picture: 24.4 s the first time, then 4.4, 5.1, 7.3 and 7.2 s on the kept group.

### Iteration 6 — 2026-12-19 — DiLink 3 Tang: who takes the radio during a drive
Area: connect, projection
Classes: BYD DiLink 3 Tang (SM6125, Android 10), wireless Android Auto over Wi-Fi Direct, build 7a1622ce4. Read over
ADB after two drives the driver called laggy in sound and picture. `dumpsys wifi`, `wifip2p` and `wifiscanner`.

**Band.** All 11 groups since the evening before came up on 5180 or 5200 MHz. Only the frequency at creation is
recorded, so a move during a session is not excluded. The car's own Wi-Fi was on 5200 MHz or on none.

**Searches.** In the drive of 11:41:54-11:48:47, on no Wi-Fi, 22 searches over all channels covered 167 of 412 s (41 %):
19 by `com.baidu.map.location` every 20 s, 3 by Android. `com.overdrive.app` asks for network location every 5 s, the
likely reason. Joined to Wi-Fi and parked, Baidu's stop and Android's come every 160 s or more.

**What a search costs**, parked, ping to the car's station at 5/s for 9 min, no phone connected: in 3 searches p50 47,
p95 148, max 161 ms and nothing lost; outside p50 43, p95 117, max 281 ms. So on an idle link next to nothing. Not
measured with a phone streaming, so the searches are not shown to cause the lag.

Change: `HomeWifiPause` now stops Android's searches (`enableWifiConnectivityManager(false)`) and Baidu's (app op
`WIFI_SCAN`) for every Wi-Fi Direct session on a BYD, not only beside a 2.4 GHz network.
Next: with a phone connected, the same ping from the car to the phone with searches on and off.

**Searches with a phone streaming** (parked, Android Auto, 4 runs of 100 s, one search every 20 s or none): without
searches the link delay p95 was 6 and 8 ms with 4 and 2 late pictures, the longest gap 0.1 s. With searches p95 was 246
and 231 ms with 53 and 50 late pictures and freezes up to 1.6 s. One search takes about 7.5 s. So searches do cause lag.
Sound was not measured, and a drive with the searches off is still to be recorded.

**Picture size.** Balanced (720p) against Automatic (1080p), parked, a few 5 s windows each: car p50 28-32 ms against
67-75 ms. Not a controlled comparison; a longer one is next.
