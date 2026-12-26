// CarLink Enhanced voice: see voice_pipeline.h.
#include "voice_pipeline.h"

#include <math.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "carlink_apm.h"
#include "gtcrn.h"

/* Far end kept for at most this long; Android Auto pushes playback ahead of the speaker by its track buffer. */
#define RENDER_FIFO_MS 600
/* GTCRN's output is mixed with this much of the (echo-cancelled) input, delayed to match: at most 30 dB of
   noise removal. A floor sounds more natural than silence between words and hides the model's rare slips. */
#define NEURAL_DRY_GAIN 0.0316f
/* Largest block handled in one pass; longer calls are cut into slices so the output ring never overflows. */
#define SLICE 1024

typedef struct {
    int16_t *data;
    int capacity, read, count;
} ring16;

static int ring_init(ring16 *r, int capacity) {
    r->data = calloc((size_t) capacity, sizeof(int16_t));
    r->capacity = capacity;
    r->read = r->count = 0;
    return r->data != NULL;
}

static void ring_push(ring16 *r, int16_t v) {
    if (r->count == r->capacity) { /* full: drop the oldest */
        r->read = (r->read + 1) % r->capacity;
        r->count--;
    }
    r->data[(r->read + r->count) % r->capacity] = v;
    r->count++;
}

static int16_t ring_pop(ring16 *r) {
    int16_t v = r->data[r->read];
    r->read = (r->read + 1) % r->capacity;
    r->count--;
    return v;
}

struct voice_pipeline {
    int rate, mode, chunk;
    cl_apm *apm;
    int echo;

    pthread_mutex_t lock; /* guards render and the render counters */
    ring16 render;
    int64_t render_missing, render_dropped;

    int16_t *capture;     /* one 10 ms chunk being filled */
    int16_t *far;         /* one 10 ms chunk of far end */
    int capture_fill;

    gtcrn *nn;
    float hop_in[GTCRN_HOP], hop_out[GTCRN_HOP];
    int hop_fill;
    float *dry;           /* delay line matching GTCRN's latency */
    int dry_len, dry_at;

    ring16 out;
    int latency;
    int64_t captured, underruns;
};

static int16_t to_pcm(float v) {
    float s = v * 32768.0f;
    if (s > 32767.0f) return 32767;
    if (s < -32768.0f) return -32768;
    return (int16_t) lrintf(s);
}

voice_pipeline *voice_pipeline_create(int sample_rate, int mode, int frame_hint, int neural) {
    if (sample_rate <= 0 || (mode != VOICE_MODE_CALL && mode != VOICE_MODE_ASSISTANT)) return NULL;
    voice_pipeline *p = calloc(1, sizeof(*p));
    if (p == NULL) return NULL;
    p->rate = sample_rate;
    p->mode = mode;
    p->chunk = sample_rate / 100;
    pthread_mutex_init(&p->lock, NULL);

    int use_nn = neural && mode == VOICE_MODE_CALL && sample_rate == GTCRN_SAMPLE_RATE;
    if (use_nn) {
        p->nn = gtcrn_create();
        p->dry_len = gtcrn_latency_samples();
        p->dry = p->dry_len > 0 ? calloc((size_t) p->dry_len, sizeof(float)) : NULL;
        if (p->nn == NULL || (p->dry_len > 0 && p->dry == NULL)) goto fail;
    }

    cl_apm_config config;
    config.enable_high_pass = 1;
    config.enable_echo_canceller = 1;
    if (mode == VOICE_MODE_CALL) {
        config.noise_suppression = p->nn != NULL ? -1 : 2; /* GTCRN does it better; otherwise WebRTC's high */
        config.enable_agc2 = 1;
    } else {
        config.noise_suppression = 0; /* low: recognisers prefer natural noise to filter artefacts */
        config.enable_agc2 = 0;
    }
    p->apm = cl_apm_create(sample_rate, &config);
    if (p->apm == NULL || cl_apm_frame_samples(p->apm) != p->chunk) goto fail;
    p->echo = 1;

    p->capture = calloc((size_t) p->chunk, sizeof(int16_t));
    p->far = calloc((size_t) p->chunk, sizeof(int16_t));
    if (p->capture == NULL || p->far == NULL) goto fail;
    if (!ring_init(&p->render, sample_rate * RENDER_FIFO_MS / 1000)) goto fail;

    /* Output primed with the most input that can wait inside the pipeline, so every call returns full blocks. */
    int waiting = (frame_hint > 0 && frame_hint % p->chunk == 0) ? 0 : p->chunk - 1;
    if (p->nn != NULL) waiting += GTCRN_HOP - 1;
    if (!ring_init(&p->out, waiting + 2 * p->chunk + 2 * GTCRN_HOP + SLICE)) goto fail;
    for (int i = 0; i < waiting; i++) ring_push(&p->out, 0);
    p->latency = waiting + (p->nn != NULL ? gtcrn_latency_samples() : 0);
    return p;

fail:
    voice_pipeline_destroy(p);
    return NULL;
}

int voice_pipeline_latency_samples(const voice_pipeline *p) {
    return p != NULL ? p->latency : 0;
}

static void emit(voice_pipeline *p, int16_t v) {
    if (p->out.count == p->out.capacity) return; /* cannot happen with the sizing above */
    ring_push(&p->out, v);
}

static void neural_hop(voice_pipeline *p) {
    gtcrn_process(p->nn, p->hop_in, p->hop_out);
    for (int i = 0; i < GTCRN_HOP; i++) {
        float dry = p->hop_in[i];
        if (p->dry_len > 0) { /* dry delayed by the model's latency, so it lines up with the output */
            float delayed = p->dry[p->dry_at];
            p->dry[p->dry_at] = dry;
            p->dry_at = (p->dry_at + 1) % p->dry_len;
            dry = delayed;
        }
        emit(p, to_pcm(p->hop_out[i] + NEURAL_DRY_GAIN * dry));
    }
}

static void process_chunk(voice_pipeline *p) {
    pthread_mutex_lock(&p->lock);
    int available = p->render.count < p->chunk ? p->render.count : p->chunk;
    for (int i = 0; i < available; i++) p->far[i] = ring_pop(&p->render);
    for (int i = available; i < p->chunk; i++) p->far[i] = 0;
    p->render_missing += p->chunk - available;
    pthread_mutex_unlock(&p->lock);

    if (cl_apm_process_render(p->apm, p->far) != 0 || cl_apm_process_capture(p->apm, p->capture, -1) != 0) {
        /* Leave the chunk as it is rather than lose it. */
    }
    if (p->nn == NULL) {
        for (int i = 0; i < p->chunk; i++) emit(p, p->capture[i]);
        return;
    }
    for (int i = 0; i < p->chunk; i++) {
        p->hop_in[p->hop_fill++] = p->capture[i] / 32768.0f;
        if (p->hop_fill == GTCRN_HOP) {
            neural_hop(p);
            p->hop_fill = 0;
        }
    }
}

static void process_slice(voice_pipeline *p, int16_t *pcm, int count) {
    for (int i = 0; i < count; i++) {
        p->capture[p->capture_fill++] = pcm[i];
        if (p->capture_fill == p->chunk) {
            process_chunk(p);
            p->capture_fill = 0;
        }
    }
    /* As many out as came in: the output ring was primed with whatever input can still be waiting. */
    for (int i = 0; i < count; i++) {
        if (p->out.count > 0) {
            pcm[i] = ring_pop(&p->out);
        } else {
            pcm[i] = 0;
            p->underruns++;
        }
    }
}

int voice_pipeline_process(voice_pipeline *p, int16_t *pcm, int count, const int16_t *reference) {
    if (p == NULL || pcm == NULL || count <= 0) return -1;
    if (reference != NULL) voice_pipeline_push_render(p, reference, count, 1);
    for (int start = 0; start < count; start += SLICE) {
        process_slice(p, pcm + start, count - start < SLICE ? count - start : SLICE);
    }
    p->captured += count;
    return 0;
}

void voice_pipeline_push_render(voice_pipeline *p, const int16_t *pcm, int frames, int channels) {
    if (p == NULL || pcm == NULL || frames <= 0 || channels <= 0) return;
    pthread_mutex_lock(&p->lock);
    for (int f = 0; f < frames; f++) {
        int sum = 0;
        for (int c = 0; c < channels; c++) sum += pcm[f * channels + c];
        if (p->render.count == p->render.capacity) p->render_dropped++;
        ring_push(&p->render, (int16_t) (sum / channels));
    }
    pthread_mutex_unlock(&p->lock);
}

void voice_pipeline_stats(voice_pipeline *p, voice_stats *out) {
    if (p == NULL || out == NULL) return;
    memset(out, 0, sizeof(*out));
    out->erle_db = NAN;
    out->echo_likelihood = NAN;
    out->delay_ms = -1;
    if (p->apm != NULL) {
        cl_apm_stats s;
        if (cl_apm_get_stats(p->apm, &s) == 0) {
            out->erle_db = s.echo_return_loss_enhancement_db;
            out->delay_ms = s.delay_ms;
            out->echo_likelihood = s.residual_echo_likelihood;
        }
    }
    pthread_mutex_lock(&p->lock);
    out->render_missing = p->render_missing;
    out->render_dropped = p->render_dropped;
    pthread_mutex_unlock(&p->lock);
    out->captured = p->captured;
    out->underruns = p->underruns;
    out->neural = p->nn != NULL;
    out->echo = p->echo;
}

void voice_pipeline_destroy(voice_pipeline *p) {
    if (p == NULL) return;
    if (p->apm != NULL) cl_apm_destroy(p->apm);
    if (p->nn != NULL) gtcrn_destroy(p->nn);
    free(p->dry);
    free(p->capture);
    free(p->far);
    free(p->render.data);
    free(p->out.data);
    pthread_mutex_destroy(&p->lock);
    free(p);
}
