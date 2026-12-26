#!/usr/bin/env python3
"""Exports the GTCRN DNS3 checkpoint to gtcrn_weights.h (BatchNorm folded into the convolutions).

usage: export.py UPSTREAM_CLONE OUTPUT_HEADER
"""
import os
import sys

import numpy as np
import torch

def load_models(upstream):
    """The offline and streaming PyTorch models from an upstream clone, with the DNS3 weights."""
    upstream = os.path.abspath(upstream)
    sys.path.insert(0, os.path.join(upstream, "stream"))
    from gtcrn import GTCRN
    from gtcrn_stream import StreamGTCRN
    from modules.convert import convert_to_stream

    ckpt = os.path.join(upstream, "checkpoints", "model_trained_on_dns3.tar")
    offline = GTCRN().eval()
    offline.load_state_dict(torch.load(ckpt, map_location="cpu")["model"])
    stream = StreamGTCRN().eval()
    convert_to_stream(stream, offline)
    return offline, stream


def arr(t):
    return t.detach().cpu().numpy().astype(np.float64)


def fold(conv, bn, transposed, groups=1):
    """Conv followed by BatchNorm (eval mode) as one conv: returns weight and bias."""
    w, b = arr(conv.weight), arr(conv.bias)
    s = arr(bn.weight) / np.sqrt(arr(bn.running_var) + bn.eps)
    b = (b - arr(bn.running_mean)) * s + arr(bn.bias)
    if transposed:  # weight is (in, out/groups, kT, kF)
        per = w.shape[1]
        for i in range(w.shape[0]):
            g = i // (w.shape[0] // groups)
            w[i] *= s[g * per:(g + 1) * per, None, None]
    else:  # weight is (out, in/groups, kT, kF)
        w *= s[:, None, None, None]
    return w, b


def pointwise(conv, bn):
    """1x1 convolution as W[out][in], whether it is a Conv2d or a ConvTranspose2d."""
    transposed = isinstance(conv, torch.nn.ConvTranspose2d)
    w, b = fold(conv, bn, transposed)
    w = w[:, :, 0, 0]
    return (w.T if transposed else w), b


def gru(m, suffix=""):
    return [arr(getattr(m, n + suffix)) for n in
            ("weight_ih_l0", "weight_hh_l0", "bias_ih_l0", "bias_hh_l0")]


def collect(model):
    out = {}

    w = arr(model.erb.erb_fc.weight)
    assert np.array_equal(arr(model.erb.ierb_fc.weight), w.T)
    start, length, flat = [], [], []
    for row in w:
        nz = np.nonzero(row)[0]
        start.append(nz[0])
        length.append(nz[-1] - nz[0] + 1)
        flat.extend(row[nz[0]:nz[-1] + 1])
    out["ERB_START"] = np.array(start, dtype=np.int16)
    out["ERB_LEN"] = np.array(length, dtype=np.int16)
    out["ERB_W"] = np.array(flat)

    enc, dec = model.encoder.en_convs, model.decoder.de_convs
    for name, blk, transposed, groups in (("EN0", enc[0], False, 1), ("EN1", enc[1], False, 2),
                                          ("DE3", dec[3], True, 2), ("DE4", dec[4], True, 1)):
        w, b = fold(blk.conv, blk.bn, transposed, groups)
        out[name + "_W"] = w[:, :, 0, :]
        out[name + "_B"] = b
        if isinstance(blk.act, torch.nn.PReLU):
            out[name + "_A"] = arr(blk.act.weight)

    blocks = [enc[2], enc[3], enc[4], dec[0], dec[1], dec[2]]
    cols = {}

    def add(key, value):
        cols.setdefault(key, []).append(value)

    for blk in blocks:
        for key, value in zip(("P1_W", "P1_B"), pointwise(blk.point_conv1, blk.point_bn1)):
            add(key, value)
        # The streaming decoder stores its depthwise transposed conv as a time- and
        # frequency-flipped Conv2d, so both sides have the same correlation form here.
        dw = getattr(blk.depth_conv, "Conv2d", None) or blk.depth_conv.ConvTranspose2d
        w, b = fold(dw, blk.depth_bn, False)
        add("DW_W", w[:, 0])
        add("DW_B", b)
        for key, value in zip(("P2_W", "P2_B"), pointwise(blk.point_conv2, blk.point_bn2)):
            add(key, value)
        add("P1_A", arr(blk.point_act.weight)[0])
        add("DW_A", arr(blk.depth_act.weight)[0])
        for key, value in zip(("GRU_WIH", "GRU_WHH", "GRU_BIH", "GRU_BHH"), gru(blk.tra.att_gru)):
            add("TRA_" + key, value)
        add("TRA_FC_W", arr(blk.tra.att_fc.weight))
        add("TRA_FC_B", arr(blk.tra.att_fc.bias))
    for key, value in cols.items():
        out["GT_" + key] = np.stack(value)

    cols = {}
    for dp in (model.dpgrnn1, model.dpgrnn2):
        intra = [list(zip(*[gru(r, s) for s in ("", "_reverse")])) for r in
                 (dp.intra_rnn.rnn1, dp.intra_rnn.rnn2)]
        inter = [gru(r) for r in (dp.inter_rnn.rnn1, dp.inter_rnn.rnn2)]
        for i, key in enumerate(("WIH", "WHH", "BIH", "BHH")):
            add("INTRA_" + key, np.stack([np.stack(group[i]) for group in intra]))
            add("INTER_" + key, np.stack([group[i] for group in inter]))
        for side, fc, ln in (("INTRA", dp.intra_fc, dp.intra_ln), ("INTER", dp.inter_fc, dp.inter_ln)):
            add(side + "_FC_W", arr(fc.weight))
            add(side + "_FC_B", arr(fc.bias))
            add(side + "_LN_W", arr(ln.weight))
            add(side + "_LN_B", arr(ln.bias))
    for key, value in cols.items():
        out["DP_" + key] = np.stack(value)
    return out


def literal(a):
    if a.ndim == 1:
        if a.dtype == np.int16:
            items = [str(int(v)) for v in a]
        else:
            items = ["%.8ef" % float(np.float32(v)) for v in a]
        lines = [", ".join(items[i:i + 6]) for i in range(0, len(items), 6)]
        return "{" + ",\n ".join(lines) + "}"
    return "{" + ",\n".join(literal(x) for x in a) + "}"


def main():
    _, stream = load_models(sys.argv[1])
    weights = collect(stream)
    with open(sys.argv[2], "w") as f:
        f.write("/* Generated by scripts/voice/gtcrn/export.py. Do not edit.\n"
                " * GTCRN weights trained on DNS3, (c) 2024 Rong Xiaobin, MIT: see LICENSE-GTCRN. */\n"
                "#ifndef GTCRN_WEIGHTS_H\n#define GTCRN_WEIGHTS_H\n\n")
        for name, a in weights.items():
            ctype = "short" if a.dtype == np.int16 else "float"
            dims = "".join("[%d]" % d for d in a.shape)
            f.write("static const %s W_%s%s =\n%s;\n\n" % (ctype, name, dims, literal(a)))
        f.write("#endif\n")


if __name__ == "__main__":
    main()
