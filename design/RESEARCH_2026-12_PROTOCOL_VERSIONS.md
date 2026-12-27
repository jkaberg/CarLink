# Protocol versions: Android Auto (GAL) and CarPlay

> **Status: current.** Research from 2026-12-21. **Built since, untested on a phone or car
> (2026-12-22):** the Android Auto reply log, a 1.7 request (`aa-gal-1-7`) and the CarPlay video
> setting. The text below is as researched, except where marked. Sources were read, not run. Neither protocol is publicly documented, so version facts
> come from other projects' reverse engineering. Lines marked *inference* are ours.

## Verdict

- **Android Auto:** CarLink requests GAL 1.2. No current phone is known to refuse it. Log the phone's
  answer, then try 1.6 (48 kHz guidance) as an experiment. Take 6.x only as a port from
  open-headunit, for a feature we want.
- **CarPlay:** we found no newer version to move to. DiPlay announces AirPlay `950.7.1`, like every
  comparable receiver we checked but one, which is older. New features are separate capability flags.
- **Best unused feature:** iOS 27 video while parked is already in DiPlay, but nothing in CarLink can
  turn it on.

## Android Auto

### How the version works

The head unit sends a version request before TLS. The phone answers 1.7 to a request up to 1.7, and its
own maximum to anything higher (6.1 on Android Auto 17.3-18.0, 6.2 on 18.1-18.2). It then gates
features on the version **requested**, not the one it answered. Handlers from 9.7 to 18.2 were
inspected and never refuse; one 2018 Play services build refuses 6.x. [1] [2]

The wireless Bluetooth handshake (WPP) has its own version number. It is unrelated to GAL.

### What each version needs from CarLink

| GAL | Phone behaviour | CarLink today | Work | Worth it |
|---|---|---|---|---|
| any | Answers with its version and status | `AapTransport.handshake` logs only the frame length | Small: parse and log | **Yes, first** |
| 1.6 | Guidance may use 48 kHz | Offers 16 kHz mono; always answers config index 0; ignores the index in `Start` | Small to medium | **Experiment** |
| 4.3 | Reads the hidden UI elements (clock, battery, signal, exit arrow, cluster turn card); a UI config update replaces the whole config | `UpdateUiConfigRequest` sends margins only | Medium | Only for the cluster turn card or a cleaner status bar |
| 5.0 | Audio without acks; more fields in `Start`; may reject two codecs on one display | Acks every audio message; offers one codec for the main display | Medium | Not alone |
| 5.1 | Maps sends `VehicleEnergyForecast` (0x8008); audio media options (0x8014) | 0x8008 is logged and dropped; 0x8014 is logged as unsupported | Medium, plus a screen for the forecast | Later, for EV drivers |
| 6.0/6.1 | Video media options, new frame timing, newer H.265 path | Not implemented | Large | Port only |

Versions are cumulative: asking for 5.1 for the forecast also brings in 4.3 and 5.0.

### What open-headunit's 6.1 shows

PR #1220 (merged 2026-11-24): 149 files, +19,801/-2,406. [2]

- Its 1.6 hardware round was clean, and the phone captured guidance at 48 kHz.
- An earlier 6.1 build rendered 85 % of frames on a moving map; the fixed one rendered 100 %.
- Music without acks had no underruns at 6.1.
- Gearslip, a third-party sender, fails at 6.1 because it answers only one version request. The
  1.2 compatibility switch fixes it. [3]
- The missing picture in #1431 was not the protocol: the build with the GAL change worked.

DiAuto upstream still requests 1.2. Both projects are AGPL-3.0, so a port is allowed.

### Plan

1. Parse the reply: log version and status. No behaviour change.
   *Built.*
2. *Built differently:* `aa-gal-1-7`, on by default, a port of DiAuto #28. It offers 16 kHz guidance
   only, so the index in `Start` cannot matter; 48 kHz is still open. A refusal falls back to 1.2 on
   the same connection. The plan had been experiment `aa-gal-1-6`, off by default: request 1.6, offer 48 kHz **and** 16 kHz guidance, and use
   the index from `Start`. Offering both without reading the index could play guidance at the
   wrong speed. (*inference*)
3. Fall back to 1.2 on the next attempt when a 1.6 session fails before the first frame.
4. Verify on the tablet over USB and wireless with the `carlink-device` skill: phone's reply, guidance
   sample rate, a call, Assistant, and no change in time to first frame.
5. Decide on 5.1 when there is a design for showing the charging plan.

## CarPlay

### How the version works

`sourceVersion` is an AirPlay build number, sent in `/info`, Bonjour and iAP2. DiPlay, open-headunit,
openautolink and AllPlay all send `950.7.1`; showcase sends the older `280.33.8`. [4]

We found no feature unlocked by a higher number. Features come from the `/info` keys and the
`enabledFeatures` list in SETUP. One analysis of iOS 26 firmware lists `sourceVersion` among the keys
Apple uses to match **per-car display tweaks**, so changing it could alter the layout. [5] Leave it alone.

### Feature by feature

| Feature | Needs from the head unit | CarLink today |
|---|---|---|
| iOS 26/27 widgets, mini-player, audio scrubbing, wallpapers, Siri | Nothing; phone only [6] | Should work already; not tested |
| HEVC, view areas, second screen, corner masks | Capability flags | In DiPlay; HEVC is automatic |
| Buffered music (`mainBuffered`) | Flag and AAC-LC stream | In DiPlay; experiment `cp-buffered-music`, off |
| EV battery to Apple Maps | iAP2 vehicle status | In DiPlay; CarLink drives it on BYD |
| **Video while parked (iOS 27)** | `videoPlaybackInfo`, a player, a gear signal | **In DiPlay, unreachable in CarLink** |
| Route sharing (iOS 26.4+) | A vehicle that receives the route; driver approval [7] | Not implemented, wire format unknown |
| CarPlay Ultra | An automaker integration that draws the whole cluster | Not feasible (*inference*) |

### Video while parked

DiPlay implements it (`airplay/VideoInCar.kt`, `CarPlayVideo.kt`), switched by
`BydOutputSettings.videoWhileParked`, default off. CarLink only ever writes `false`
(`CarPlaySettingsPolicy.apply`) and has no setting for it.

- **Safety:** it plays only while the gear reads P, and an unreadable gear counts as not parked. That
  stays the default. The user chose a second switch (2026-12-22), off and behind a warning, that lets
  it play in any gear. Both are BYD-only.
- **Limits:** FairPlay video (Apple TV+) cannot play. Plain web video can. Which other apps work is
  untested. Press reports of a 1920x1080, HEVC and 4 GB minimum are second-hand.
- **Work:** small to medium. One BYD-only setting through `UnifiedSettings`, then a test in a real car.
- DiPlay's PR #1431 (merged, in 0.2.23) improves the player; CarLink carries it.

### Video while parked on Android Auto (added 2026-12-27)

YouTube plays on Android Auto in P with Android 17. Google publishes no head unit requirements, only a
[list of makes](https://support.google.com/androidauto/answer/19093605) without BYD.

- **Known conditions:** protocol 6.0 requested plus H.265 offered (static trace of 17.3 [1]). Android Auto's
  flags also hold `allow_video_apps` and `compatible_car_list`
  ([openautolink](https://github.com/mossyhub/openautolink/blob/main/docs/aa-phenotype-flags.md)), so Google
  may still leave our cars out. No open receiver was found that claims this feature.
- **Built, untested on a phone or car:** the CarPlay switches now serve both engines. Video while parked asks
  for 6.0 with H.265 and reports "no video" unless the gear reads P. Video while driving always reports a
  parked car (the user's decision, 2026-12-27).
- **Not built:** media statistics (0x8013) and the phone's timing wishes (0x8014), which are logged only.
- **First check:** `requested=6.0, phone=...` in the log, then "Parked video playback available" under the
  car's name in the phone's Android Auto settings.

### Route sharing

The iPhone shares the route's coordinates; the car can send a charging stop back. DiPlay's iAP2
catalog names a "Destination sharing" group (0x10DB-0x10DD), but whether it is the same feature is
unknown. It needs a capture from Apple's CarPlay Simulator, which has a Route Sharing view. Research only.

## Order of work

1. Android Auto: log the phone's version reply.
2. CarPlay: BYD-only setting for video while parked.
3. Android Auto: `aa-gal-1-6` experiment.
4. Later, one design for both phones: the EV charging plan (GAL 5.1 forecast, CarPlay route sharing).

Not planned: a higher `sourceVersion`, GAL 6.x written from scratch, CarPlay Ultra.

## Sources

1. [GAL version gates above 4.3](https://github.com/mrmees/open-android-auto/blob/main/analysis/reports/gal-version-gates-above-4.3.md) (static trace of Android Auto 17.3)
2. [open-headunit PR #1220](https://github.com/andreknieriem/open-headunit/pull/1220)
3. [open-headunit #1360](https://github.com/andreknieriem/open-headunit/issues/1360) (Gearslip), [#1431](https://github.com/andreknieriem/open-headunit/issues/1431)
4. [AllPlay](https://github.com/mraul22/AllPlay), [showcase](https://github.com/amineross/showcase), [openautolink](https://github.com/mossyhub/openautolink)
5. [mcarplay #173](https://github.com/wangxso/mcarplay/issues/173) (unreviewed iOS 26 firmware analysis)
6. [MacRumors: which iOS 27 CarPlay features work](https://www.macrumors.com/2026/09/17/which-ios-27-carplay-features-actually-work/), [Engadget: CarPlay video](https://www.engadget.com/2211714/apple-reveal-carplay-video-playback-ios-27/)
7. [WWDC26 session 212](https://developer.apple.com/videos/play/wwdc2026/212/), [CarPlay Developer Guide](https://developer.apple.com/download/files/CarPlay-Developer-Guide.pdf)
