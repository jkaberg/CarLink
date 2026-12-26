/*
 * CarLink "Enhanced voice": a small C API over WebRTC's AudioProcessing module
 * (AEC3, high-pass filter, noise suppression, AGC2). Built by scripts/voice/build-webrtc-apm.sh.
 *
 * Mono int16 audio in 10 ms frames. Not thread safe: call from one thread.
 */
#ifndef CARLINK_APM_H
#define CARLINK_APM_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct cl_apm cl_apm;

typedef struct {
    int enable_high_pass;      /* 1: HPF on capture */
    int enable_echo_canceller; /* 1: AEC3 (full, not mobile mode) */
    int noise_suppression;     /* -1 off, 0 low, 1 moderate, 2 high, 3 very high */
    int enable_agc2;           /* 1: AGC2 adaptive digital gain + limiter, input volume controller OFF */
} cl_apm_config;

typedef struct {
    float echo_return_loss_enhancement_db; /* NaN when unknown */
    int   delay_ms;                        /* AEC3's estimated echo delay, -1 when unknown */
    float residual_echo_likelihood;        /* NaN when unknown */
} cl_apm_stats;

/* sample_rate: 8000, 16000, 24000, 32000 or 48000 (others return NULL). Mono only. */
cl_apm *cl_apm_create(int sample_rate, const cl_apm_config *config);
int cl_apm_frame_samples(const cl_apm *apm); /* sample_rate / 100 */
/* One 10 ms frame of what the speaker plays (far end). 0 on success. */
int cl_apm_process_render(cl_apm *apm, const int16_t *frame);
/* One 10 ms frame of the microphone, processed in place. stream_delay_ms < 0 = not given. 0 on success. */
int cl_apm_process_capture(cl_apm *apm, int16_t *frame, int stream_delay_ms);
int cl_apm_get_stats(cl_apm *apm, cl_apm_stats *out);
void cl_apm_destroy(cl_apm *apm);

#ifdef __cplusplus
}
#endif

#endif /* CARLINK_APM_H */
