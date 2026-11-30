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
| (none yet) | | | | | | |

## Backlog

Score = (driver impact × reach × DiLink weight) / (risk × effort). Re-verified facts are marked ✓
with the file; the rest are seeds from the loop prompt, not yet checked.

| # | Item | Area | Score | Status |
|---|---|---|---|---|
| B1 | `PERF video` / `audio` / `net` / `main` / `hw` / `bt` lines through hooks in DiPlay `AndroidMediaSink`, `AudioStream`; DiAuto `VideoDecoder`, `AudioTrackWrapper`, `AudioMixer`, connection classes. `:aa` lines must reach DiAuto's journal (it is in the export). | infra | 5×5×1.5/(1×3) = 12.5 | next |
| B2 | Wire `Perf.experiments.startSession` into `SessionManager.start` and hand decisions to both engines (`CarPlaySettingsPolicy`, `AaSessionSettings`); advanced-settings override UI (with the first experiment, so the screen is never empty) | infra | 4×5×1.5/(1×2) = 15 | with first experiment |
| B3 | Audio: nothing reads `AudioTrack.getUnderrunCount()` or sets `PERFORMANCE_MODE_*` / `setBufferSizeInFrames` (✓ grep over `vendor/`, `carlink-core/`, `app/`, 2026-11-30). Measure underruns first (part of B1). | audio | 5×5×1.5/(1×2) = 18.75 (measure) | after B1 |
| B4 | One Wi-Fi lock helper: DiAuto takes `WIFI_MODE_FULL_HIGH_PERF` (✓ `vendor/diauto/.../aap/AapService.kt:1790`), deprecated and often a no-op from API 29; CarLink's CarPlay path uses `WIFI_MODE_FULL_LOW_LATENCY` on 29+ (✓ `CarPlayAdapter.kt:406`). Experiment `aa-wifi-low-latency`. | connect | 4×4×1.5/(1×1) = 24 | ready; needs B2 |
| B5 | Renderer: DiAuto `ProjectionRendererPolicy` picks SurfaceView only for model `"DiLink5.1"` (✓ `vendor/diauto/.../view/ProjectionRendererPolicy.kt:7`), TextureView for everyone else; DiPlay `carPlayVideoSurfaceMode` picks TEXTURE with hardware acceleration. Capability decision + experiment `surface-view-default` with black-screen kill. | projection | 4×5×1.5/(2×2) = 7.5 | needs B1, B2 |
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
