/*
 * Host smoke test for libcarlink_apm. Far end: white noise. Microphone: 0.5 x far end,
 * delayed, plus a quiet sine standing in for the driver. Echo reduction is measured after
 * convergence (last 5 of 10 s) as echo energy in vs. whatever is left in the output once
 * the best-fitting sine is taken out.
 */
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>

#include "carlink_apm.h"

#define SECONDS 10
#define MEASURE_FROM 5
#define SINE_HZ 440.0
#define SINE_AMP 500.0
#define TAU 6.283185307179586

/* Energy of x (one second) after removing the least-squares sine at SINE_HZ. */
static double residual_energy(const int16_t *x, int n, int rate, double *sine_amp) {
    double s = 0, c = 0, e = 0;
    for (int i = 0; i < n; i++) {
        double w = TAU * SINE_HZ * i / rate;
        s += x[i] * sin(w);
        c += x[i] * cos(w);
    }
    s *= 2.0 / n;
    c *= 2.0 / n;
    for (int i = 0; i < n; i++) {
        double w = TAU * SINE_HZ * i / rate;
        double r = x[i] - s * sin(w) - c * cos(w);
        e += r * r;
    }
    *sine_amp = sqrt(s * s + c * c);
    return e;
}

static int run_echo(int rate, int delay_ms, int ns, int stream_delay, int gated) {
    const cl_apm_config config = {1, 1, ns, 0};
    cl_apm *apm = cl_apm_create(rate, &config);
    if (!apm) {
        printf("FAIL create %d\n", rate);
        return 1;
    }
    const int frame = cl_apm_frame_samples(apm);
    const int total = rate * SECONDS;
    const int delay = rate * delay_ms / 1000;
    int16_t *render = malloc(total * sizeof(int16_t));
    int16_t *out = malloc(total * sizeof(int16_t));
    srand(1);
    for (int i = 0; i < total; i++) render[i] = (int16_t)(rand() % 16001 - 8000);

    double echo_in = 0;
    for (int off = 0; off < total; off += frame) {
        int16_t mic[480];
        for (int i = 0; i < frame; i++) {
            int n = off + i;
            double echo = n >= delay ? 0.5 * render[n - delay] : 0.0;
            if (n >= rate * MEASURE_FROM) echo_in += echo * echo;
            mic[i] = (int16_t)lrint(echo + SINE_AMP * sin(TAU * SINE_HZ * n / rate));
        }
        if (cl_apm_process_render(apm, render + off) ||
            cl_apm_process_capture(apm, mic, stream_delay)) {
            printf("FAIL process\n");
            return 1;
        }
        for (int i = 0; i < frame; i++) out[off + i] = mic[i];
    }

    double left = 0, amp_sum = 0;
    for (int sec = MEASURE_FROM; sec < SECONDS; sec++) {
        double amp;
        left += residual_energy(out + sec * rate, rate, rate, &amp);
        amp_sum += amp;
    }
    cl_apm_stats stats;
    cl_apm_get_stats(apm, &stats);
    const double reduction = 10 * log10(echo_in / (left + 1.0));
    const double near_db = 20 * log10(amp_sum / (SECONDS - MEASURE_FROM) / SINE_AMP + 1e-9);
    const int ok = reduction >= 20.0 && abs(stats.delay_ms - delay_ms) <= 24;
    printf("%s rate=%5d echo_delay=%3d ns=%2d stream_delay=%3d: reduction %.1f dB, "
           "near-end %+.1f dB, delay %d ms, erle %.1f dB, residual %.2f\n",
           gated ? (ok ? "PASS" : "FAIL") : "info", rate, delay_ms, ns, stream_delay, reduction,
           near_db, stats.delay_ms, stats.echo_return_loss_enhancement_db,
           stats.residual_echo_likelihood);
    free(render);
    free(out);
    cl_apm_destroy(apm);
    return gated && !ok;
}

/* Everything on, no far end ever: must run and report no echo statistics. */
static int run_no_render(int rate) {
    const cl_apm_config config = {1, 1, 2, 1};
    cl_apm *apm = cl_apm_create(rate, &config);
    if (!apm) {
        printf("FAIL create %d\n", rate);
        return 1;
    }
    const int frame = cl_apm_frame_samples(apm);
    int16_t mic[480];
    for (int f = 0; f < 300; f++) {
        for (int i = 0; i < frame; i++) mic[i] = (int16_t)(rand() % 2001 - 1000);
        if (cl_apm_process_capture(apm, mic, -1)) {
            printf("FAIL capture without render at %d\n", rate);
            return 1;
        }
    }
    cl_apm_stats stats;
    cl_apm_get_stats(apm, &stats);
    cl_apm_destroy(apm);
    const int ok = frame == rate / 100 && stats.delay_ms == -1 &&
                   isnan(stats.echo_return_loss_enhancement_db);
    printf("%s rate=%5d no render, all features on\n", ok ? "PASS" : "FAIL", rate);
    return !ok;
}

int main(void) {
    const int rates[] = {8000, 16000, 24000, 32000, 48000};
    const cl_apm_config config = {1, 1, -1, 0};
    int failed = 0;

    for (int i = 0; i < 5; i++) failed += run_no_render(rates[i]);
    if (cl_apm_create(44100, &config)) {
        printf("FAIL 44100 accepted\n");
        failed++;
    }
    for (int i = 1; i < 5; i++) failed += run_echo(rates[i], 120, -1, -1, 1);
    run_echo(16000, 120, 2, -1, 0);
    run_echo(16000, 120, -1, 120, 0);
    failed += run_echo(16000, 400, -1, -1, 1);
    failed += run_echo(16000, 650, -1, -1, 1);

    printf(failed ? "%d check(s) FAILED\n" : "all checks passed\n", failed);
    return failed != 0;
}
