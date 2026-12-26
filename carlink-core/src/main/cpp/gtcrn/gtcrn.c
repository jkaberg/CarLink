/* Streaming GTCRN (Rong et al., ICASSP 2024) in plain C99.
 * A port of stream/gtcrn_stream.py from https://github.com/Xiaobin-Rong/gtcrn (MIT, see
 * LICENSE-GTCRN). Feature maps are [channel][frequency] for one time frame. */
#include "gtcrn.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

#include "gtcrn_weights.h"

#define NFFT 512
#define BINS 257               /* NFFT / 2 + 1 */
#define ERB_LOW 65             /* bins passed through unmerged */
#define ERB_HIGH 64            /* bands for the remaining 192 bins */
#define BANDS 129              /* ERB_LOW + ERB_HIGH */
#define MID 65                 /* frequency size after the first strided conv */
#define F 33                   /* frequency size inside the model */
#define CH 16
#define HALF 8
#define GT_BLOCKS 6            /* 3 encoder + 3 decoder */
#define MAX_CACHE 10           /* 2 * the largest time dilation */

static const int DILATION[GT_BLOCKS] = {1, 2, 5, 5, 2, 1};

struct gtcrn {
    float window[NFFT];
    float tw_re[NFFT / 2], tw_im[NFFT / 2];
    unsigned short bitrev[NFFT];

    /* Everything below is stream state, cleared by gtcrn_reset. */
    float history[GTCRN_HOP];
    float overlap[GTCRN_HOP];
    float cache[GT_BLOCKS][MAX_CACHE][CH][F];
    int cache_pos[GT_BLOCKS];
    float tra_h[GT_BLOCKS][CH];
    float inter_h[2][F][CH];
};

/* ---- FFT ---- */

/* In-place radix-2 complex FFT; sign -1 is forward, +1 the unscaled inverse. */
static void fft(const gtcrn *g, float *re, float *im, float sign)
{
    int i, j, len;

    for (i = 0; i < NFFT; i++) {
        j = g->bitrev[i];
        if (j > i) {
            float t = re[i];
            re[i] = re[j];
            re[j] = t;
            t = im[i];
            im[i] = im[j];
            im[j] = t;
        }
    }
    for (len = 2; len <= NFFT; len *= 2) {
        int half = len / 2, step = NFFT / len;
        for (i = 0; i < NFFT; i += len) {
            for (j = 0; j < half; j++) {
                float wr = g->tw_re[j * step], wi = -sign * g->tw_im[j * step];
                int a = i + j, b = a + half;
                float tr = re[b] * wr - im[b] * wi;
                float ti = re[b] * wi + im[b] * wr;
                re[b] = re[a] - tr;
                im[b] = im[a] - ti;
                re[a] += tr;
                im[a] += ti;
            }
        }
    }
}

/* ---- layers ---- */

static float sigmoidf_(float x)
{
    return 1.0f / (1.0f + expf(-x));
}

static void prelu(float *x, int n, float slope)
{
    int i;

    for (i = 0; i < n; i++)
        x[i] = x[i] > 0.0f ? x[i] : slope * x[i];
}

/* Merges the 257 linear bins into 129 ERB-spaced bands. */
static void erb_merge(const float *restrict x, float *restrict y)
{
    const float *w = W_ERB_W;
    int i, k;

    memcpy(y, x, ERB_LOW * sizeof *y);
    for (i = 0; i < ERB_HIGH; i++) {
        const float *src = x + ERB_LOW + W_ERB_START[i];
        float sum = 0.0f;
        for (k = 0; k < W_ERB_LEN[i]; k++)
            sum += w[k] * src[k];
        w += W_ERB_LEN[i];
        y[ERB_LOW + i] = sum;
    }
}

/* The transpose of erb_merge: 129 bands back to 257 bins. */
static void erb_split(const float *restrict x, float *restrict y)
{
    const float *w = W_ERB_W;
    int i, k;

    memcpy(y, x, ERB_LOW * sizeof *y);
    memset(y + ERB_LOW, 0, (BINS - ERB_LOW) * sizeof *y);
    for (i = 0; i < ERB_HIGH; i++) {
        float *dst = y + ERB_LOW + W_ERB_START[i];
        for (k = 0; k < W_ERB_LEN[i]; k++)
            dst[k] += w[k] * x[ERB_LOW + i];
        w += W_ERB_LEN[i];
    }
}

/* Subband feature extraction: each bin with its two neighbours, per channel. */
static void sfe(const float *restrict x, float *restrict y, int channels, int n)
{
    int c, i;

    for (c = 0; c < channels; c++, x += n, y += 3 * n) {
        for (i = 0; i < n; i++) {
            y[i] = i > 0 ? x[i - 1] : 0.0f;
            y[n + i] = x[i];
            y[2 * n + i] = i < n - 1 ? x[i + 1] : 0.0f;
        }
    }
}

/* 1x1 convolution. w is [out][in]. */
static void pointwise(const float *restrict w, const float *restrict b,
                      const float *restrict x, float *restrict y, int in_ch, int out_ch)
{
    int o, i, f;

    for (o = 0; o < out_ch; o++, y += F) {
        for (f = 0; f < F; f++)
            y[f] = b[o];
        for (i = 0; i < in_ch; i++) {
            float k = w[o * in_ch + i];
            const float *src = x + i * F;
            for (f = 0; f < F; f++)
                y[f] += k * src[f];
        }
    }
}

/* (1,5) convolution with frequency stride 2 and padding 2. w is [out][in/groups][5]. */
static void conv_down(const float *restrict w, const float *restrict b,
                      const float *restrict x, float *restrict y,
                      int in_ch, int out_ch, int groups, int in_n)
{
    int out_n = (in_n - 1) / 2 + 1;
    int in_per = in_ch / groups, out_per = out_ch / groups;
    float padded[BANDS + 4];
    int o, i, f;

    memset(y, 0, (size_t)(out_ch * out_n) * sizeof *y);
    for (i = 0; i < in_ch; i++) {
        int group = i / in_per;
        padded[0] = padded[1] = 0.0f;
        memcpy(padded + 2, x + i * in_n, (size_t)in_n * sizeof *padded);
        padded[in_n + 2] = padded[in_n + 3] = 0.0f;
        for (o = group * out_per; o < (group + 1) * out_per; o++) {
            const float *k = w + (o * in_per + i % in_per) * 5;
            float *dst = y + o * out_n;
            for (f = 0; f < out_n; f++) {
                const float *s = padded + 2 * f;
                dst[f] += k[0] * s[0] + k[1] * s[1] + k[2] * s[2] + k[3] * s[3] + k[4] * s[4];
            }
        }
    }
    for (o = 0; o < out_ch; o++)
        for (f = 0; f < out_n; f++)
            y[o * out_n + f] += b[o];
}

/* (1,5) transposed convolution with frequency stride 2 and padding 2.
 * w is [in][out/groups][5]; the output has 2 * in_n - 1 bins. */
static void conv_up(const float *restrict w, const float *restrict b,
                    const float *restrict x, float *restrict y,
                    int in_ch, int out_ch, int groups, int in_n)
{
    int out_n = 2 * in_n - 1;
    int in_per = in_ch / groups, out_per = out_ch / groups;
    float full[2 * MID - 1 + 4];
    int o, i, f, k;

    for (o = 0; o < out_ch; o++) {
        int group = o / out_per;
        memset(full, 0, sizeof full);
        for (i = group * in_per; i < (group + 1) * in_per; i++) {
            const float *kern = w + (i * out_per + o % out_per) * 5;
            const float *src = x + i * in_n;
            for (f = 0; f < in_n; f++)
                for (k = 0; k < 5; k++)
                    full[2 * f + k] += src[f] * kern[k];
        }
        for (f = 0; f < out_n; f++)
            y[o * out_n + f] = full[f + 2] + b[o];
    }
}

/* One step of a GRU with PyTorch's gate order (reset, update, new). w_ih is [3H][I],
 * w_hh is [3H][H]. h is updated in place. */
static inline void gru_step(const float *restrict w_ih, const float *restrict w_hh,
                            const float *restrict b_ih, const float *restrict b_hh,
                            const float *restrict x, float *restrict h, int in_n, int hid)
{
    float a[3 * CH], m[3 * CH];
    int i, j;

    for (j = 0; j < 3 * hid; j++) {
        float u = b_ih[j], v = b_hh[j];
        for (i = 0; i < in_n; i++)
            u += w_ih[j * in_n + i] * x[i];
        for (i = 0; i < hid; i++)
            v += w_hh[j * hid + i] * h[i];
        a[j] = u;
        m[j] = v;
    }
    for (j = 0; j < hid; j++) {
        float r = sigmoidf_(a[j] + m[j]);
        float z = sigmoidf_(a[hid + j] + m[hid + j]);
        float n = tanhf(a[2 * hid + j] + r * m[2 * hid + j]);
        h[j] = (1.0f - z) * n + z * h[j];
    }
}

/* Grouped temporal convolution block with temporal recurrent attention. x is updated in place. */
static void gt_block(gtcrn *g, int n, float x[CH][F])
{
    float spread[3 * HALF][F];
    float h1[CH][F], h2[CH][F], h3[HALF][F];
    float energy[HALF], gain[HALF];
    int d = DILATION[n], len = 2 * d, pos = g->cache_pos[n];
    int c, f, i, t;

    sfe(&x[0][0], &spread[0][0], HALF, F);
    pointwise(&W_GT_P1_W[n][0][0], W_GT_P1_B[n], &spread[0][0], &h1[0][0], 3 * HALF, CH);
    prelu(&h1[0][0], CH * F, W_GT_P1_A[n]);

    /* Depthwise (3,3) convolution, causal in time: frames t-2d, t-d and t. */
    for (c = 0; c < CH; c++) {
        const float *taps[3];
        taps[0] = g->cache[n][pos][c];
        taps[1] = g->cache[n][(pos + d) % len][c];
        taps[2] = h1[c];
        for (f = 0; f < F; f++)
            h2[c][f] = W_GT_DW_B[n][c];
        for (t = 0; t < 3; t++) {
            const float *k = W_GT_DW_W[n][c][t];
            float padded[F + 2];
            padded[0] = padded[F + 1] = 0.0f;
            memcpy(padded + 1, taps[t], F * sizeof *padded);
            for (f = 0; f < F; f++)
                h2[c][f] += k[0] * padded[f] + k[1] * padded[f + 1] + k[2] * padded[f + 2];
        }
    }
    memcpy(g->cache[n][pos], h1, sizeof h1);
    g->cache_pos[n] = (pos + 1) % len;
    prelu(&h2[0][0], CH * F, W_GT_DW_A[n]);

    pointwise(&W_GT_P2_W[n][0][0], W_GT_P2_B[n], &h2[0][0], &h3[0][0], CH, HALF);

    for (c = 0; c < HALF; c++) {
        float sum = 0.0f;
        for (f = 0; f < F; f++)
            sum += h3[c][f] * h3[c][f];
        energy[c] = sum / F;
    }
    gru_step(&W_GT_TRA_GRU_WIH[n][0][0], &W_GT_TRA_GRU_WHH[n][0][0],
             W_GT_TRA_GRU_BIH[n], W_GT_TRA_GRU_BHH[n], energy, g->tra_h[n], HALF, CH);
    for (c = 0; c < HALF; c++) {
        float sum = W_GT_TRA_FC_B[n][c];
        for (i = 0; i < CH; i++)
            sum += W_GT_TRA_FC_W[n][c][i] * g->tra_h[n][i];
        gain[c] = sigmoidf_(sum);
    }

    /* Channel shuffle: interleave the processed half with the untouched half. Going
     * upwards is safe in place, because 2c and 2c+1 never exceed HALF + c. */
    for (c = 0; c < HALF; c++) {
        float kept[F];
        memcpy(kept, x[HALF + c], sizeof kept);
        for (f = 0; f < F; f++)
            x[2 * c][f] = h3[c][f] * gain[c];
        memcpy(x[2 * c + 1], kept, sizeof kept);
    }
}

/* Fully connected layer, layer norm over the whole [F][CH] frame, then added to x. */
static void project_norm_add(const float *restrict fc_w, const float *restrict fc_b,
                             const float *restrict ln_w, const float *restrict ln_b,
                             float y[F][CH], float x[CH][F])
{
    float z[F][CH];
    float mean = 0.0f, var = 0.0f, scale;
    int c, f, i;

    for (f = 0; f < F; f++) {
        for (c = 0; c < CH; c++) {
            float sum = fc_b[c];
            for (i = 0; i < CH; i++)
                sum += fc_w[c * CH + i] * y[f][i];
            z[f][c] = sum;
            mean += sum;
        }
    }
    mean /= F * CH;
    for (f = 0; f < F; f++)
        for (c = 0; c < CH; c++)
            var += (z[f][c] - mean) * (z[f][c] - mean);
    scale = 1.0f / sqrtf(var / (F * CH) + 1e-8f);
    for (f = 0; f < F; f++)
        for (c = 0; c < CH; c++)
            x[c][f] += (z[f][c] - mean) * scale * ln_w[f * CH + c] + ln_b[f * CH + c];
}

/* Grouped dual-path RNN: bidirectional over frequency, then causal over time. */
static void dpgrnn(gtcrn *g, int n, float x[CH][F])
{
    float in[F][CH], y[F][CH];
    int group, dir, step, f, c;

    for (f = 0; f < F; f++)
        for (c = 0; c < CH; c++)
            in[f][c] = x[c][f];
    for (group = 0; group < 2; group++) {
        for (dir = 0; dir < 2; dir++) {
            float h[HALF / 2] = {0.0f};
            for (step = 0; step < F; step++) {
                f = dir ? F - 1 - step : step;
                gru_step(&W_DP_INTRA_WIH[n][group][dir][0][0], &W_DP_INTRA_WHH[n][group][dir][0][0],
                         W_DP_INTRA_BIH[n][group][dir], W_DP_INTRA_BHH[n][group][dir],
                         &in[f][group * HALF], h, HALF, HALF / 2);
                memcpy(&y[f][group * HALF + dir * (HALF / 2)], h, sizeof h);
            }
        }
    }
    project_norm_add(&W_DP_INTRA_FC_W[n][0][0], W_DP_INTRA_FC_B[n],
                     &W_DP_INTRA_LN_W[n][0][0], &W_DP_INTRA_LN_B[n][0][0], y, x);

    for (f = 0; f < F; f++)
        for (c = 0; c < CH; c++)
            in[f][c] = x[c][f];
    for (f = 0; f < F; f++) {
        for (group = 0; group < 2; group++) {
            float *h = &g->inter_h[n][f][group * HALF];
            gru_step(&W_DP_INTER_WIH[n][group][0][0], &W_DP_INTER_WHH[n][group][0][0],
                     W_DP_INTER_BIH[n][group], W_DP_INTER_BHH[n][group],
                     &in[f][group * HALF], h, HALF, HALF);
            memcpy(&y[f][group * HALF], h, HALF * sizeof *h);
        }
    }
    project_norm_add(&W_DP_INTER_FC_W[n][0][0], W_DP_INTER_FC_B[n],
                     &W_DP_INTER_LN_W[n][0][0], &W_DP_INTER_LN_B[n][0][0], y, x);
}

static void add_maps(float x[CH][F], float y[CH][F])
{
    int c, f;

    for (c = 0; c < CH; c++)
        for (f = 0; f < F; f++)
            x[c][f] += y[c][f];
}

/* Runs the network on one spectrum frame, replacing it with the enhanced one. */
static void enhance(gtcrn *g, float *re, float *im)
{
    float spec[3][BINS], feat[3][BANDS], spread[9][BANDS];
    float e0[CH][MID], e1[CH][F], skip[3][CH][F];
    float x[CH][F], up[CH][MID], mask_erb[2][BANDS], mask[2][BINS];
    int c, f, n;

    for (f = 0; f < BINS; f++) {
        spec[0][f] = sqrtf(re[f] * re[f] + im[f] * im[f] + 1e-12f);
        spec[1][f] = re[f];
        spec[2][f] = im[f];
    }
    for (c = 0; c < 3; c++)
        erb_merge(spec[c], feat[c]);
    sfe(&feat[0][0], &spread[0][0], 3, BANDS);

    conv_down(&W_EN0_W[0][0][0], W_EN0_B, &spread[0][0], &e0[0][0], 9, CH, 1, BANDS);
    prelu(&e0[0][0], CH * MID, W_EN0_A[0]);
    conv_down(&W_EN1_W[0][0][0], W_EN1_B, &e0[0][0], &e1[0][0], CH, CH, 2, MID);
    prelu(&e1[0][0], CH * F, W_EN1_A[0]);

    memcpy(x, e1, sizeof x);
    for (n = 0; n < 3; n++) {
        gt_block(g, n, x);
        memcpy(skip[n], x, sizeof x);
    }
    dpgrnn(g, 0, x);
    dpgrnn(g, 1, x);
    for (n = 0; n < 3; n++) {
        add_maps(x, skip[2 - n]);
        gt_block(g, 3 + n, x);
    }

    add_maps(x, e1);
    conv_up(&W_DE3_W[0][0][0], W_DE3_B, &x[0][0], &up[0][0], CH, CH, 2, F);
    prelu(&up[0][0], CH * MID, W_DE3_A[0]);
    for (c = 0; c < CH; c++)
        for (f = 0; f < MID; f++)
            up[c][f] += e0[c][f];
    conv_up(&W_DE4_W[0][0][0], W_DE4_B, &up[0][0], &mask_erb[0][0], CH, 2, 1, MID);
    for (c = 0; c < 2; c++) {
        for (f = 0; f < BANDS; f++)
            mask_erb[c][f] = tanhf(mask_erb[c][f]);
        erb_split(mask_erb[c], mask[c]);
    }

    for (f = 0; f < BINS; f++) {
        float r = re[f] * mask[0][f] - im[f] * mask[1][f];
        im[f] = im[f] * mask[0][f] + re[f] * mask[1][f];
        re[f] = r;
    }
}

/* ---- public API ---- */

gtcrn *gtcrn_create(void)
{
    const double pi = 3.14159265358979323846;
    gtcrn *g = calloc(1, sizeof *g);
    int i, bit;

    if (!g)
        return NULL;
    for (i = 0; i < NFFT; i++) {
        unsigned r = 0;
        for (bit = 1; bit < NFFT; bit <<= 1)
            r = (r << 1) | ((i & bit) != 0);
        g->bitrev[i] = (unsigned short)r;
        /* Square root of the periodic Hann window, for analysis and synthesis. */
        g->window[i] = (float)sqrt(0.5 - 0.5 * cos(2.0 * pi * i / NFFT));
    }
    for (i = 0; i < NFFT / 2; i++) {
        g->tw_re[i] = (float)cos(2.0 * pi * i / NFFT);
        g->tw_im[i] = (float)-sin(2.0 * pi * i / NFFT);
    }
    return g;
}

void gtcrn_reset(gtcrn *g)
{
    memset(g->history, 0, sizeof g->history);
    memset(g->overlap, 0, sizeof g->overlap);
    memset(g->cache, 0, sizeof g->cache);
    memset(g->cache_pos, 0, sizeof g->cache_pos);
    memset(g->tra_h, 0, sizeof g->tra_h);
    memset(g->inter_h, 0, sizeof g->inter_h);
}

void gtcrn_process(gtcrn *g, const float *in, float *out)
{
    float re[NFFT], im[NFFT];
    int i;

    for (i = 0; i < GTCRN_HOP; i++) {
        re[i] = g->history[i] * g->window[i];
        re[GTCRN_HOP + i] = in[i] * g->window[GTCRN_HOP + i];
    }
    memcpy(g->history, in, sizeof g->history);
    memset(im, 0, sizeof im);
    fft(g, re, im, -1.0f);

    enhance(g, re, im);

    for (i = 1; i < NFFT / 2; i++) {
        re[NFFT - i] = re[i];
        im[NFFT - i] = -im[i];
    }
    im[0] = im[NFFT / 2] = 0.0f;
    fft(g, re, im, 1.0f);

    for (i = 0; i < GTCRN_HOP; i++) {
        out[i] = g->overlap[i] + re[i] * g->window[i] / NFFT;
        g->overlap[i] = re[GTCRN_HOP + i] * g->window[GTCRN_HOP + i] / NFFT;
    }
}

int gtcrn_latency_samples(void)
{
    return GTCRN_HOP;
}

void gtcrn_destroy(gtcrn *g)
{
    free(g);
}
