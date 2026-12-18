# Adaptive quality

The driver should not have to fix lag or stutter in Settings. With Picture and Audio delay on their
automatic values CarLink learns per car, from the engines' own statistics, and applies what it learned at the
start of the next session. Nothing changes picture size or frame rate mid-session (neither protocol allows it
without a reconnect of several seconds).

## What runs where, and what costs what

| Work | When | Cost |
|---|---|---|
| DiAuto video window (`HostIntegration.onVideoWindow`) | once per 5 s, from DiAuto's own throughput tick | a few additions |
| DiPlay video window (`HostStats.onVideoWindow`), audio window (`onAudioWindow`) | once per 5 s, from DiPlay's own statistics | a few additions |
| `AudioTrack.underrunCount` | once per audio track, as it is torn down (Android Auto); once per 5 s window (CarPlay, already read for DiPlay's own line) | one call |
| Learned reads | session start, on the session worker | one cached SharedPreferences read |
| Learned writes, verdicts | session end, on the `carlink-learn` thread, `apply()` only | none on the main or a media thread |
| PERF lines | one per session end, one per underrun window | none per frame |

The per-frame and per-buffer paths of both engines are unchanged. Per frame: only DiAuto's and DiPlay's existing
counter increments.

## Picture ladder

Rung 0 is `PicturePolicy`'s choice (the ceiling). Android Auto: 60 to 30 fps, then 1080p, 720p, 480p at 30. CarPlay:
60 to 30 fps, HEVC to H.264, then 100, 75, 50 %. Remembered per engine, car, phone and path (`LadderMemory`).

- A session is BAD when it ran 5 min or more (90 s when severe) and lost more than 2 % of its frames, or had more than
  20 % bad windows, or needed 3 recoveries. A window is bad when DiAuto dropped 5 % (or 5 frames) or waited 20 % of it
  for an input buffer; or DiPlay's decode p90 passed 3 frame intervals, under 70 % of arriving frames were shown, or
  the picture needed a recovery. (DiPlay's decoder holds two frames itself, so the plan's "one interval" would call
  every healthy window bad; 3 and 2.5 are guesses to be checked on a car.)
- CLEAN: 5 min or more, under 0.5 % lost, no bad window. Three CLEAN sessions in a row raise one rung.
- One rung per session. A rung that failed twice is pinned for 30 days. The floor stays at the lowest rung and the
  Diagnostics line suggests Safe picture.

## Audio buffer

`AudioBufferLadder`: one step up when a stream underruns more than twice a minute, one step down after 10 clean
minutes, never in a stream under 20 s. Android Auto: 2x, 4x, 8x (starts at 8x, DiAuto's own); changes between
streams, inside the session, and the main process stores the state each media stream ends with. CarPlay: DiPlay's
default or its most stable wireless buffer, moved at the end of a session. Only with Audio delay on Normal.

## Learned and Reset

`Learned.reasons(context)` returns the "chosen because" lines (also in the Diagnostics export as `LEARNED`) and
`Learned.resetAll(context)` clears the ladders, HEVC memory, path memory, Wi-Fi Direct crash memory, the connection
history and experiment kill switches. No Settings row calls them yet.
