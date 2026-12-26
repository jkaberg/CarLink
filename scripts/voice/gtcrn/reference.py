#!/usr/bin/env python3
"""Test signal, official PyTorch reference and comparison for the C port of GTCRN.

usage: reference.py run UPSTREAM_CLONE WORKDIR       writes input.f32, ref.f32, offline.f32
       reference.py compare WORKDIR                  compares c.f32 with them
"""
import os
import sys
import wave

import numpy as np

SR, HOP, NFFT = 16000, 256, 512
MIN_SNR_DB = 60.0


def read_wav(path):
    with wave.open(path, "rb") as w:
        assert w.getframerate() == SR and w.getsampwidth() == 2 and w.getnchannels() == 1
        return np.frombuffer(w.readframes(w.getnframes()), dtype="<i2").astype(np.float32) / 32768.0


def test_signal(upstream):
    """10 s: upstream's noisy speech repeated, plus seeded low-pass "road" noise and hiss."""
    speech = read_wav(os.path.join(upstream, "test_wavs", "mix.wav"))
    n = 10 * SR // HOP * HOP
    speech = np.resize(speech, n)
    rng = np.random.default_rng(1)
    road = np.convolve(rng.standard_normal(n + 63), np.ones(64) / 64, "valid")
    hiss = rng.standard_normal(n)
    x = speech + 0.15 * road + 0.01 * hiss
    x[5 * SR:5 * SR + SR // 2] = 0.0  # digital silence in the middle
    return np.clip(x, -1.0, 1.0).astype(np.float32)


def synthesize(frames, window):
    """Hop-by-hop inverse STFT and overlap-add, frames is (F, T, 2)."""
    spec = (frames[..., 0] + 1j * frames[..., 1]).numpy()
    overlap = np.zeros(HOP, dtype=np.float32)
    out = []
    for t in range(spec.shape[1]):
        frame = np.fft.irfft(spec[:, t], NFFT).astype(np.float32) * window
        out.append(overlap + frame[:HOP])
        overlap = frame[HOP:]
    return np.concatenate(out)


def run(upstream, workdir):
    import torch
    from export import load_models

    torch.set_num_threads(1)
    offline, stream = load_models(upstream)
    x = test_signal(upstream)
    window = torch.hann_window(NFFT).pow(0.5)
    # The frames a causal stream sees: silence before the first sample, no centre padding.
    padded = torch.cat([torch.zeros(HOP), torch.from_numpy(x)])
    spec = torch.view_as_real(torch.stft(padded, NFFT, HOP, NFFT, window, center=False,
                                         return_complex=True))[None]
    conv_cache = torch.zeros(2, 1, 16, 16, 33)
    tra_cache = torch.zeros(2, 3, 1, 1, 16)
    inter_cache = torch.zeros(2, 1, 33, 16)
    frames = []
    with torch.no_grad():
        for t in range(spec.shape[2]):
            y, conv_cache, tra_cache, inter_cache = stream(spec[:, :, t:t + 1], conv_cache,
                                                           tra_cache, inter_cache)
            frames.append(y)
        off = offline(spec)[0]
    x.tofile(os.path.join(workdir, "input.f32"))
    synthesize(torch.cat(frames, dim=2)[0], window.numpy()).tofile(os.path.join(workdir, "ref.f32"))
    synthesize(off, window.numpy()).tofile(os.path.join(workdir, "offline.f32"))


def report(name, a, b):
    diff = a.astype(np.float64) - b
    snr = 10 * np.log10(np.sum(b.astype(np.float64) ** 2) / max(np.sum(diff ** 2), 1e-30))
    print("%-22s max abs diff %.3e   SNR %.1f dB" % (name, np.abs(diff).max(), snr))
    return snr


def compare(workdir):
    def load(name):
        return np.fromfile(os.path.join(workdir, name), dtype=np.float32)

    c, ref, off, x = load("c.f32"), load("ref.f32"), load("offline.f32"), load("input.f32")
    assert c.shape == ref.shape == off.shape == x.shape
    print("%d samples; output/input level %.1f dB" % (
        len(c), 10 * np.log10(np.mean(ref.astype(np.float64) ** 2) / np.mean(x.astype(np.float64) ** 2))))
    snr = report("C vs stream (PyTorch)", c, ref)
    report("stream vs offline", ref, off)
    report("C vs offline", c, off)
    print("PASS" if snr >= MIN_SNR_DB else "FAIL")
    return 0 if snr >= MIN_SNR_DB else 1


if __name__ == "__main__":
    if sys.argv[1] == "run":
        run(sys.argv[2], sys.argv[3])
    else:
        sys.exit(compare(sys.argv[2]))
