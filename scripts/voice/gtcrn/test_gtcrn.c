/* Host test for gtcrn.c.
 * usage: test_gtcrn IN.f32 OUT.f32   raw float32 16 kHz mono, processed hop by hop
 * Also checks reset and in-place processing, then times gtcrn_process. */
#define _POSIX_C_SOURCE 199309L
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "gtcrn.h"

static double now_ms(void)
{
    struct timespec t;

    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1e3 + t.tv_nsec / 1e6;
}

int main(int argc, char **argv)
{
    FILE *f;
    float *in, *out, hop[GTCRN_HOP];
    gtcrn *g;
    long bytes;
    size_t hops, h;
    int pass;
    double total = 0.0, worst = 0.0;

    if (argc != 3 || !(f = fopen(argv[1], "rb")))
        return 2;
    fseek(f, 0, SEEK_END);
    bytes = ftell(f);
    rewind(f);
    hops = (size_t)bytes / sizeof hop;
    in = malloc(hops * sizeof hop);
    out = malloc(hops * sizeof hop);
    if (!hops || !in || !out || fread(in, sizeof hop, hops, f) != hops)
        return 2;
    fclose(f);

    if (!(g = gtcrn_create()) || gtcrn_latency_samples() != GTCRN_HOP)
        return 2;
    for (h = 0; h < hops; h++)
        gtcrn_process(g, in + h * GTCRN_HOP, out + h * GTCRN_HOP);
    if (!(f = fopen(argv[2], "wb")) || fwrite(out, sizeof hop, hops, f) != hops || fclose(f))
        return 2;

    /* After a reset, processing in place must give the same samples bit for bit. */
    gtcrn_reset(g);
    for (h = 0; h < hops; h++) {
        memcpy(hop, in + h * GTCRN_HOP, sizeof hop);
        gtcrn_process(g, hop, hop);
        if (memcmp(hop, out + h * GTCRN_HOP, sizeof hop)) {
            fprintf(stderr, "reset/in-place mismatch at hop %zu\n", h);
            return 1;
        }
    }
    puts("reset and in-place processing: ok");

    for (pass = 0; pass < 5; pass++) {
        for (h = 0; h < hops; h++) {
            double t = now_ms();
            gtcrn_process(g, in + h * GTCRN_HOP, hop);
            t = now_ms() - t;
            total += t;
            if (t > worst)
                worst = t;
        }
    }
    printf("speech: %.3f ms per hop mean, %.3f ms worst\n", total / (5.0 * hops), worst);

    /* Long silence drives the recurrent states towards denormals. */
    memset(in, 0, hops * sizeof hop);
    total = 0.0;
    for (pass = 0; pass < 5; pass++) {
        double t = now_ms();
        for (h = 0; h < hops; h++)
            gtcrn_process(g, in + h * GTCRN_HOP, hop);
        total += now_ms() - t;
    }
    printf("silence: %.3f ms per hop mean\n", total / (5.0 * hops));

    gtcrn_destroy(g);
    free(in);
    free(out);
    return 0;
}
