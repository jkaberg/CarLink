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
are independent). The kill switch turns an experiment off on a device after `killThreshold`
symptoms in one treatment session, until a newer build or "revive". A driver override (on/off)
beats A/B and the kill switch, never the capability gate.

| Name | Gate | Status | DiLink 3 | DiLink 5 | low-end | modern |
|---|---|---|---|---|---|---|
| `aa-car-hotspot` | Main process, BYD vehicle (driver's brand or detection), Android Auto, Connection method Automatic, hotspot name and password known, radio not known to lack 5 GHz, saved AP not known to be 2.4 GHz. Kill: 1 fall-back in a treatment session. | built, untested (needs the car) | to test | not tested | n/a | n/a |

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

## Backlog

Score = (driver impact × reach × DiLink weight) / (risk × effort). Re-verified facts are marked ✓
with the file; the rest are seeds from the loop prompt, not yet checked.

| # | Item | Area | Score | Status |
|---|---|---|---|---|
| B1 | `PERF video` / `audio` / `net` / `main` / `hw` / `bt` lines through hooks in DiPlay `AndroidMediaSink`, `AudioStream`; DiAuto `VideoDecoder`, `AudioTrackWrapper`, `AudioMixer`, connection classes. `:aa` lines must reach DiAuto's journal (it is in the export). | infra | 5×5×1.5/(1×3) = 12.5 | next |
| B2 | Wire `Perf.experiments.startSession` into `SessionManager.start` and hand decisions to both engines (`CarPlaySettingsPolicy`, `AaSessionSettings`); advanced-settings override UI (with the first experiment, so the screen is never empty) | infra | 4×5×1.5/(1×2) = 15 | partly: `SessionManager.start` calls `Environment.startPerfSession` (`aa-car-hotspot`, branch perf/aa-car-hotspot); no engine hand-off and no override UI yet |
| B3 | Audio: nothing reads `AudioTrack.getUnderrunCount()` or sets `PERFORMANCE_MODE_*` / `setBufferSizeInFrames` (✓ grep over `vendor/`, `carlink-core/`, `app/`, 2026-11-30). Measure underruns first (part of B1). | audio | 5×5×1.5/(1×2) = 18.75 (measure) | after B1 |
| B4 | One Wi-Fi lock helper: DiAuto takes `WIFI_MODE_FULL_HIGH_PERF` (✓ `vendor/diauto/.../aap/AapService.kt:1790`), deprecated and often a no-op from API 29; CarLink's CarPlay path uses `WIFI_MODE_FULL_LOW_LATENCY` on 29+ (✓ `CarPlayAdapter.kt:406`). Experiment `aa-wifi-low-latency`. | connect | 4×4×1.5/(1×1) = 24 | ready; needs B2 |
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

## Field builds

Build one with `-Pcarlink.field=<label>` on the release task (the APK's version gets
`-field-<label>`, and `BuildConfig.FIELD_BUILD` turns per-session A/B on). Copy it to
`dist/field/` (not committed).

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
Next: B1 `PERF` lines in both engines (12.5, unblocks B3/B5/B6/B8), B4 Wi-Fi lock experiment (24,
needs B2), B2 session wiring + override UI (15).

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
Change: a kept group is remade on the car network's 5 GHz channel and never kept on 2.4 GHz
(`NativeGroupFrequencyPolicy.keepsLiveGroup`); `StereoQuirks` qcom-sm6125 sets Android Auto's
SurfaceView; BYD hardware (`HeadUnitDetector.bydHardware`, model "BYD AUTO") is a car display and
never handheld; `PerfProbe` samples the main thread through a stall.
Verification: L1 ✓ (`dev.sh test`), L3 ✓ on the Tang: SurfaceView showed 19-31 fps under the
same panning; margins 0x0, 324 dpi at Medium (240 x 135 %), picture full screen in the widescreen
layout; connected in 5.5 s. Not verified: the screen turned to portrait with the new car-display
rule, and drops away from the home network (the hopping stays while the car's Wi-Fi is on 2.4 GHz).
Decision: kept.
Next: B4 Wi-Fi lock, B11 critical path (the `:aa` cold start costs about 3 s of a debug cold start).


### Iteration 2 — 2026-12-01 — DiLink 3 Tang: where frames are lost (parked)

- Evidence: `FrameTrace` (`PERF frame window` / `PERF frame miss`, commit 7037bcc2) over ~3 min of
  map panning at home: link delay 1-5 s, link silent ~20 %, car decode+display 70-80 ms; phone
  ~45 fps, shown ~20, ~20 frames/s thrown away. Qualcomm decoder low-latency key: no change.
- BYD's official receiver compared line by line: `docs/perf/OFFICIAL_AA_RECEIVER.md` (flow control
  acked after decode, no frame drops, 5 GHz SoftAP, head-unit ping with a 3 s timeout, ping echo).
- Change: none yet. Plan and car tests in that file.
- Same comparison for CarPlay (BYD's `com.byd.carplay.ui` plus Apple's stack in `carplayserv`):
  `docs/perf/OFFICIAL_CARPLAY_RECEIVER.md`. No CarPlay measurement on the Tang yet.
