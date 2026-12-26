// CarLink Enhanced voice: one microphone pipeline for both engines.
//
// capture (mic) -> WebRTC APM (high-pass, AEC3 against the far end, noise suppression, AGC2) -> GTCRN (calls at 16 kHz)
//
// The pipeline accepts any number of samples per call and returns the same number in place, delayed by a
// fixed latency (voice_pipeline_latency_samples). The far end ("render", what the car's speakers play) is
// either handed in with each capture block (CarPlay: DiPlay's time-aligned echo reference) or pushed on its
// own from the playback thread (Android Auto). Either way it goes into one FIFO that the capture side
// drains 10 ms at a time, so APM is only ever called from the capture thread.
#ifndef CARLINK_VOICE_PIPELINE_H
#define CARLINK_VOICE_PIPELINE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

enum voice_mode {
    VOICE_MODE_CALL = 0,      /* a phone call: everything, AI noise removal at 16 kHz */
    VOICE_MODE_ASSISTANT = 1, /* speech recognition: echo cancelling and gentle cleanup only */
};

typedef struct voice_pipeline voice_pipeline;

typedef struct {
    float erle_db;           /* AEC3's echo return loss enhancement, NaN when unknown */
    int delay_ms;            /* AEC3's echo delay estimate, -1 when unknown */
    float echo_likelihood;   /* NaN when unknown */
    int64_t captured;        /* samples processed */
    int64_t render_missing;  /* render samples padded with silence (render FIFO ran dry) */
    int64_t render_dropped;  /* render samples dropped (render FIFO overflowed) */
    int64_t underruns;       /* output samples that had to be silence (should stay 0) */
    int neural;              /* 1 when GTCRN runs */
    int echo;                /* 1 when AEC3 runs */
} voice_stats;

/*
 * sample_rate: the microphone's rate. frame_hint: the capture block size when it is constant (0 = unknown);
 * a block that is a multiple of 10 ms removes the 10 ms framing delay. neural: allow GTCRN (CALL, 16 kHz only).
 * NULL when APM refuses the rate or memory runs out.
 */
voice_pipeline *voice_pipeline_create(int sample_rate, int mode, int frame_hint, int neural);
int voice_pipeline_latency_samples(const voice_pipeline *p);
/* Processes count mono PCM16 samples in place. reference: count far-end samples at the same rate, or NULL. */
int voice_pipeline_process(voice_pipeline *p, int16_t *pcm, int count, const int16_t *reference);
/* Thread safe against process(): queues far-end audio, interleaved over channels (downmixed). */
void voice_pipeline_push_render(voice_pipeline *p, const int16_t *pcm, int frames, int channels);
void voice_pipeline_stats(voice_pipeline *p, voice_stats *out);
void voice_pipeline_destroy(voice_pipeline *p);

#ifdef __cplusplus
}
#endif

#endif
