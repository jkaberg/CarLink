# Enhanced voice

Settings › Sound › Show advanced › **Enhanced voice (experimental)**. Off by default. When it is on, CarLink
cleans the microphone itself instead of leaving it to the engines and the head unit's Android effects.

## What runs where

| Engine | Microphone use | Pipeline | Echo reference |
|---|---|---|---|
| CarPlay | Calls (`telephony` stream) | High-pass → WebRTC AEC3 → AGC2 → GTCRN neural noise removal (16 kHz calls; other rates use WebRTC's noise suppression, level high) | DiPlay's `EchoReference`: the call audio as the speaker plays it, time-aligned per frame |
| CarPlay | Siri | Unchanged (DiPlay's own) | None in DiPlay |
| Android Auto | Assistant, dictation, voice messages | High-pass → WebRTC AEC3 → WebRTC noise suppression (low); no AGC, no neural stage | The speech channel (`Channel.ID_AU1`: assistant answers, navigation prompts), pushed from playback |
| Android Auto | Calls | Not reachable: Android Auto carries calls over Bluetooth hands-free, not through the projection | |

Why the split: Apple expects the head unit to cancel echo on CarPlay calls (DiPlay's Speex canceller exists for
that), so calls get everything. Speech recognisers are trained on noisy speech and do worse on heavily filtered
audio, so the assistant paths get echo cancelling and only gentle cleanup.

## Pieces

- `carlink-core/src/main/cpp/voice_pipeline.c`: framing (any block size in, the same out, fixed latency), the far-end
  FIFO, APM and GTCRN in series. GTCRN's output is mixed with the input at -30 dB (an attenuation floor: more
  natural between words, hides the model's rare slips).
- `carlink-core/src/main/cpp/gtcrn/`: GTCRN (Rong et al., ICASSP 2024, MIT), streaming C99 port with the DNS3
  weights. 48k parameters, about 33 M multiply-adds per second; 0.4 ms per 16 ms hop on an x86 server core.
  `scripts/voice/gtcrn/verify.sh` checks it against the official PyTorch streaming model (pass: 60 dB SNR;
  measured 132 dB).
- `carlink-core/src/main/cpp/third_party/webrtc-apm/`: WebRTC's AudioProcessing behind a C API
  (`carlink_apm.h`), prebuilt per ABI by `scripts/voice/build-webrtc-apm.sh` (versions and sizes in its README).
- `com.carlink.core.voice.VoicePipeline` (JNI wrapper), `EnhancedVoice` (CarPlay: answers DiPlay's
  `HostAudio.callVoiceProcessor`), `connection/aa/AaVoice` (":aa": DiAuto's `microphonePcm`/`playbackPcm` hooks).

## Settings it writes

- CarPlay: DiPlay's call echo cancellation on (`voiceProcessing || enhancedVoice`), which makes DiPlay keep the
  far-end reference, switch the platform AEC and noise filter off and ask the host for a canceller. The
  playback voice filter stays with Voice processing.
- Android Auto: DiAuto's platform microphone effects off (they would stack under the pipeline) and
  `carlink-enhanced-voice` true, read by `AaVoice` at each microphone read.

If the native library is missing or refuses the rate, DiPlay keeps Speex and Android Auto's microphone goes out
unprocessed; the session log says so.

## Latency

CarPlay calls at 16 kHz with 30 ms frames: 255 samples of hop framing plus GTCRN's 256-sample delay, about 32 ms.
Frames that are not a multiple of 10 ms add up to 10 ms more. The assistant path adds at most 10 ms.

## Reading the logs

`carlink.log` (CarPlay) and logcat tag `CarLink-Voice` (both engines):

- `Enhanced voice on for the call: 16000 Hz, 480-sample frames, latency 32 ms`
- At the end of each call or microphone session: `Enhanced voice: call at 16000 Hz for 63.2 s, AI noise removal on,
  echo reduction 21.4 dB, echo delay 48 ms, latency 32 ms, far end missing 0 / dropped 0 samples, 0 underruns`.
  Echo reduction (AEC3's ERLE) under ~6 dB with a known delay during far-end speech means the canceller is not
  converging; `unknown` delay means it never locked on (no far end, or the delay is out of range).
  On Android Auto, a large `dropped` count means the speech channel is pushed far ahead of the speaker.

## Testing

- Host: `scripts/voice/test_pipeline.sh` (echo with a per-frame reference and with an asynchronous one, steady
  noise, odd block sizes, no underruns).
- Unit: `CarPlaySettingsTest.enhancedVoiceReplacesDiPlaysCanceller`,
  `AaSessionSettingsTest.enhancedVoiceTurnsThePlatformEffectsOff`.
- Not yet: real calls in a car. Before it can become a default: A/B recordings with Voice processing and with
  Enhanced voice at speed, scored with DNSMOS (P.835) and by the far end; Siri and Google Assistant recognition
  checked unchanged or better.
