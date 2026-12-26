# libcarlink_apm (WebRTC AudioProcessing)

AEC3 echo canceller, high-pass filter, noise suppression and AGC2 behind the C API in
`include/carlink_apm.h`. libc++ is linked statically and only `cl_apm_*` is exported.
Used by CarLink's "Enhanced voice".

| Source | Version |
| --- | --- |
| [webrtc-audio-processing](https://gitlab.freedesktop.org/pulseaudio/webrtc-audio-processing) | v2.1 (`846fe90a289f58b7c9303a635142aa2c7caa93e5`) |
| abseil-cpp | 20240722.0 (sha256 pinned by that tree's meson wrap) |
| Android NDK | 28.2.13676358, API 24, `-O2`, 16 KB LOAD alignment |
| meson / ninja | 1.6.1 / 1.11.1.3 |

| ABI | Size (bytes) |
| --- | --- |
| arm64-v8a | 734696 |
| armeabi-v7a (Neon) | 549488 |
| x86 | 834788 |
| x86_64 | 845696 |

## Rebuild

On Linux, with the NDK and network access:

```sh
scripts/voice/build-webrtc-apm.sh   # ANDROID_NDK_HOME, APM_SCRATCH and JOBS override defaults
```

It clones into `~/voice-work/apm`, leaves a host `libcarlink_apm.so` and header in
`~/voice-work/apm/host`, runs `scripts/voice/apm/smoke_test.c` against it, then builds the four
ABIs, copies them and the header here and regenerates `LICENSE`.

## Behaviour to know about

- AEC3's delay search uses 8 matched filters instead of 5: 800 ms instead of 512 ms.
- Statistics refresh on every capture frame. `delay_ms` is in 4 ms steps and reads about one step
  under the real echo delay.
- While the far end plays continuously, a near end much quieter than the echo is attenuated by
  roughly 20 dB (measured with a sine; not measured with speech).
