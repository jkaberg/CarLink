// Host test of CarLink's Enhanced voice pipeline (carlink-core/src/main/cpp/voice_pipeline.c) against the host
// build of libcarlink_apm and GTCRN. Run by scripts/voice/test_pipeline.sh. Exits non-zero on a failed check.
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "voice_pipeline.h"

#define RATE 16000

static unsigned rng = 12345;
static float noise(void) { /* uniform in [-1, 1) */
    rng = rng * 1664525u + 1013904223u;
    return (float) ((rng >> 8) & 0xffffff) / 8388608.0f - 1.0f;
}

static int16_t clip(float v) {
    if (v > 32767) return 32767;
    if (v < -32768) return -32768;
    return (int16_t) lrintf(v);
}

static double energy(const int16_t *x, int n) {
    double e = 0;
    for (int i = 0; i < n; i++) e += (double) x[i] * x[i];
    return e / (n > 0 ? n : 1) + 1e-9;
}

static int failures = 0;
static void check(int ok, const char *what) {
    printf("%s  %s\n", ok ? "ok  " : "FAIL", what);
    if (!ok) failures++;
}

/* Far end: speech-like bursts of shaped noise. */
static void make_far(int16_t *far, int n) {
    float lp = 0;
    for (int i = 0; i < n; i++) {
        lp = 0.7f * lp + 0.3f * noise();
        float envelope = (i / (RATE / 4)) % 3 == 2 ? 0.1f : 1.0f; /* syllable-ish gaps */
        far[i] = clip(6000.0f * envelope * lp);
    }
}

/* Echo: the far end 40 ms later through a short room response, at half level. */
static void make_echo(const int16_t *far, int16_t *mic, int n, int delay) {
    for (int i = 0; i < n; i++) {
        float v = 0;
        if (i >= delay) v += 0.5f * far[i - delay];
        if (i >= delay + 37) v += 0.2f * far[i - delay - 37];
        if (i >= delay + 91) v -= 0.1f * far[i - delay - 91];
        mic[i] = clip(v);
    }
}

/* CarPlay style: reference handed in with each block. Returns echo reduction (dB) over the last 4 s. */
static double echo_with_reference(int mode, int frame, int neural, voice_stats *stats) {
    int n = RATE * 12;
    int16_t *far = malloc(sizeof(int16_t) * n), *mic = malloc(sizeof(int16_t) * n), *in = malloc(sizeof(int16_t) * n);
    make_far(far, n);
    make_echo(far, mic, n, RATE * 40 / 1000);
    memcpy(in, mic, sizeof(int16_t) * n);
    voice_pipeline *p = voice_pipeline_create(RATE, mode, frame, neural);
    if (p == NULL) { free(far); free(mic); free(in); return -999; }
    for (int at = 0; at + frame <= n; at += frame) voice_pipeline_process(p, mic + at, frame, far + at);
    voice_pipeline_stats(p, stats);
    voice_pipeline_destroy(p);
    int tail = RATE * 4;
    double db = 10 * log10(energy(in + n - tail, tail) / energy(mic + n - tail, tail));
    free(far); free(mic); free(in);
    return db;
}

/* Android Auto style: render pushed on its own, in 20 ms bursts, 120 ms ahead of the speaker. */
static double echo_async(voice_stats *stats) {
    int n = RATE * 12, lead = RATE * 120 / 1000, burst = RATE / 50, block = 640;
    int16_t *far = malloc(sizeof(int16_t) * n), *mic = malloc(sizeof(int16_t) * n), *in = malloc(sizeof(int16_t) * n);
    make_far(far, n);
    make_echo(far, mic, n, lead + RATE * 15 / 1000); /* pushed 120 ms early, then 15 ms of air */
    memcpy(in, mic, sizeof(int16_t) * n);
    voice_pipeline *p = voice_pipeline_create(RATE, VOICE_MODE_ASSISTANT, 0, 0);
    if (p == NULL) { free(far); free(mic); free(in); return -999; }
    int pushed = 0;
    for (int at = 0; at + block <= n; at += block) {
        while (pushed < at + block && pushed + burst <= n) { voice_pipeline_push_render(p, far + pushed, burst, 1); pushed += burst; }
        voice_pipeline_process(p, mic + at, block, NULL);
    }
    voice_pipeline_stats(p, stats);
    voice_pipeline_destroy(p);
    int tail = RATE * 4;
    double db = 10 * log10(energy(in + n - tail, tail) / energy(mic + n - tail, tail));
    free(far); free(mic); free(in);
    return db;
}

/* Steady road-like noise alone: how much the call pipeline removes (last 4 s). */
static double noise_reduction(int neural, int *latency) {
    int n = RATE * 10, frame = 480;
    int16_t *mic = malloc(sizeof(int16_t) * n), *in = malloc(sizeof(int16_t) * n);
    float lp = 0;
    for (int i = 0; i < n; i++) { lp = 0.95f * lp + 0.05f * noise(); mic[i] = clip(8000.0f * lp + 300.0f * noise()); }
    memcpy(in, mic, sizeof(int16_t) * n);
    voice_pipeline *p = voice_pipeline_create(RATE, VOICE_MODE_CALL, frame, neural);
    if (p == NULL) { free(mic); free(in); return -999; }
    *latency = voice_pipeline_latency_samples(p);
    int16_t silence[480] = {0};
    for (int at = 0; at + frame <= n; at += frame) voice_pipeline_process(p, mic + at, frame, silence);
    voice_pipeline_destroy(p);
    int tail = RATE * 4;
    double db = 10 * log10(energy(in + n - tail, tail) / energy(mic + n - tail, tail));
    free(mic); free(in);
    return db;
}

/* Odd and large block sizes: never an underrun, never a crash. */
static void block_sizes(void) {
    int sizes[] = {480, 160, 333, 1, 1500, 4000};
    for (unsigned s = 0; s < sizeof(sizes) / sizeof(sizes[0]); s++) {
        for (int neural = 0; neural <= 1; neural++) {
            voice_pipeline *p = voice_pipeline_create(RATE, VOICE_MODE_CALL, 0, neural);
            int16_t *buf = calloc(4000, sizeof(int16_t));
            for (int i = 0; i < RATE * 2; i += sizes[s]) {
                for (int k = 0; k < sizes[s]; k++) buf[k] = clip(3000 * noise());
                voice_pipeline_process(p, buf, sizes[s], NULL);
            }
            voice_stats st;
            voice_pipeline_stats(p, &st);
            char what[96];
            snprintf(what, sizeof(what), "blocks of %d samples, neural %d: %lld underruns", sizes[s], neural, (long long) st.underruns);
            check(st.underruns == 0, what);
            voice_pipeline_destroy(p);
            free(buf);
        }
    }
}

int main(void) {
    voice_stats st;
    char what[160];
    voice_pipeline *odd = voice_pipeline_create(44100, VOICE_MODE_CALL, 0, 1);
    if (odd != NULL) {
        voice_pipeline_stats(odd, &st);
        check(st.neural == 0, "44.1 kHz call: no neural stage (GTCRN is 16 kHz only)");
        voice_pipeline_destroy(odd);
    }

    double db = echo_with_reference(VOICE_MODE_CALL, 480, 1, &st);
    snprintf(what, sizeof(what), "CarPlay call, 30 ms frames, neural: echo reduced %.1f dB (>= 25), AEC3 delay %d ms, neural %d",
             db, st.delay_ms, st.neural);
    check(db >= 25 && st.neural == 1 && st.underruns == 0, what);

    db = echo_with_reference(VOICE_MODE_CALL, 480, 0, &st);
    snprintf(what, sizeof(what), "CarPlay call without neural: echo reduced %.1f dB (>= 20), ERLE %.1f dB", db, st.erle_db);
    check(db >= 20, what);

    db = echo_with_reference(VOICE_MODE_CALL, 352, 1, &st);
    snprintf(what, sizeof(what), "CarPlay call, 22 ms frames: echo reduced %.1f dB (>= 25), %lld underruns", db, (long long) st.underruns);
    check(db >= 25 && st.underruns == 0, what);

    db = echo_async(&st);
    snprintf(what, sizeof(what), "Android Auto assistant, render pushed 120 ms early: echo reduced %.1f dB (>= 15), delay %d ms, missing %lld dropped %lld",
             db, st.delay_ms, (long long) st.render_missing, (long long) st.render_dropped);
    check(db >= 15, what);

    int latency = 0;
    db = noise_reduction(1, &latency);
    snprintf(what, sizeof(what), "steady noise, neural: reduced %.1f dB (>= 12), latency %d samples (%.1f ms)", db, latency, latency * 1000.0 / RATE);
    check(db >= 12, what);
    double plain = noise_reduction(0, &latency);
    snprintf(what, sizeof(what), "steady noise, WebRTC NS only: reduced %.1f dB, latency %.1f ms", plain, latency * 1000.0 / RATE);
    check(plain > 0, what);

    block_sizes();
    printf(failures ? "FAILED (%d)\n" : "PASS\n", failures);
    return failures ? 1 : 0;
}
