/* Streaming GTCRN speech enhancement (16 kHz mono). See README.md. */
#ifndef GTCRN_H
#define GTCRN_H

#define GTCRN_SAMPLE_RATE 16000
#define GTCRN_HOP 256          /* samples in and out per call */

typedef struct gtcrn gtcrn;

gtcrn *gtcrn_create(void);                 /* NULL on allocation failure */
void gtcrn_reset(gtcrn *g);                /* back to the start state (silence history) */
/* Consumes GTCRN_HOP new samples (float, nominal range [-1,1]) and writes GTCRN_HOP enhanced samples.
   The output is delayed by gtcrn_latency_samples() relative to the input. in and out may alias. */
void gtcrn_process(gtcrn *g, const float *in, float *out);
int gtcrn_latency_samples(void);
void gtcrn_destroy(gtcrn *g);

#endif
