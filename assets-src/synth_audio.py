#!/usr/bin/env python3
"""
CC0 Copyright-Free Christmas Spatial Audio Suite Synthesizer
Project: PICO x TRAE Christmas Wonderland (SnowGlobe Room MR)
License: CC0 1.0 Universal (100% original procedural DSP synthesis; public-domain melodies)

Format:
- Sample rate: 48,000 Hz, 16-bit signed PCM WAV
- Stereo for BGM (bgm_musicbox.wav, peak normalized to -3.0 dBFS)
- Mono for all 3D point-source spatial SFX (required for crisp HRTF spatialization)
"""

from __future__ import annotations

import math
import os
import wave
from typing import List, Tuple

import numpy as np
from scipy import signal

SR = 48000


# ---------------------------------------------------------------------------
# DSP Utility Helpers
# ---------------------------------------------------------------------------

def midi_to_hz(midi: float) -> float:
    return 440.0 * (2.0 ** ((midi - 69.0) / 12.0))


def apply_fade(audio: np.ndarray, fade_in_s: float = 0.005, fade_out_s: float = 0.015) -> np.ndarray:
    out = audio.copy()
    n = out.shape[0]
    fi = min(int(round(fade_in_s * SR)), n // 2)
    fo = min(int(round(fade_out_s * SR)), n // 2)
    if fi > 1:
        win = 0.5 * (1.0 - np.cos(np.linspace(0.0, math.pi, fi)))
        if out.ndim == 2:
            out[:fi] *= win[:, None]
        else:
            out[:fi] *= win
    if fo > 1:
        win = 0.5 * (1.0 + np.cos(np.linspace(0.0, math.pi, fo)))
        if out.ndim == 2:
            out[-fo:] *= win[:, None]
        else:
            out[-fo:] *= win
    return out


def normalize_peak_dbfs(audio: np.ndarray, target_dbfs: float = -3.0) -> np.ndarray:
    peak = float(np.max(np.abs(audio)))
    if peak < 1e-9:
        return audio
    target = 10.0 ** (target_dbfs / 20.0)
    return audio * (target / peak)


def soft_limit(audio: np.ndarray, drive: float = 1.0) -> np.ndarray:
    return np.tanh(audio * drive) / math.tanh(drive) if drive > 0.05 else audio


def write_wav_16bit(filepath: str, audio: np.ndarray) -> Tuple[int, float, float, float]:
    """Write float [-1, 1] mono (N,) or stereo (N,2) array to 48kHz 16-bit PCM WAV."""
    os.makedirs(os.path.dirname(filepath), exist_ok=True)
    clipped = np.clip(audio, -0.9999, 0.9999)
    pcm = np.round(clipped * 32767.0).astype("<i2")
    channels = 1 if audio.ndim == 1 else audio.shape[1]
    with wave.open(filepath, "wb") as wf:
        wf.setnchannels(channels)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(pcm.tobytes())
    dur = audio.shape[0] / SR
    rms = float(np.sqrt(np.mean(clipped.astype(np.float64) ** 2)))
    rms_db = 20.0 * math.log10(max(rms, 1e-9))
    peak_db = 20.0 * math.log10(max(float(np.max(np.abs(clipped))), 1e-9))
    return channels, dur, rms_db, peak_db


def butter_filter(x: np.ndarray, cutoff, btype: str = "low", order: int = 3) -> np.ndarray:
    nyq = 0.5 * SR
    wn = np.array(cutoff) / nyq if isinstance(cutoff, (list, tuple)) else cutoff / nyq
    b, a = signal.butter(order, wn, btype=btype)
    if x.ndim == 2:
        return np.column_stack([signal.filtfilt(b, a, x[:, 0]), signal.filtfilt(b, a, x[:, 1])])
    return signal.filtfilt(b, a, x)


def stereo_reverb_shimmer(stereo: np.ndarray, wet: float = 0.24) -> np.ndarray:
    """Clean multi-tap warm velvet stereo reverb (no metallic ringing)."""
    n = stereo.shape[0]
    rev = np.zeros_like(stereo)
    taps_l = [(0.029, 0.34), (0.053, 0.28), (0.089, 0.22), (0.141, 0.16), (0.211, 0.11), (0.307, 0.07)]
    taps_r = [(0.037, 0.33), (0.067, 0.27), (0.107, 0.21), (0.163, 0.15), (0.239, 0.10), (0.337, 0.06)]
    for delay_s, gain in taps_l:
        d = int(delay_s * SR)
        if d < n:
            rev[d:, 0] += stereo[:-d, 0] * gain + stereo[:-d, 1] * (gain * 0.25)
    for delay_s, gain in taps_r:
        d = int(delay_s * SR)
        if d < n:
            rev[d:, 1] += stereo[:-d, 1] * gain + stereo[:-d, 0] * (gain * 0.25)
    # Warm low-pass on reverb tail
    rev = butter_filter(rev, 3800.0, btype="low", order=2)
    return stereo * (1.0 - wet * 0.35) + rev * wet


# ---------------------------------------------------------------------------
# Instrument Voices
# ---------------------------------------------------------------------------

def synth_musicbox_note(freq: float, dur_s: float, vel: float = 1.0) -> np.ndarray:
    """Warm Swiss music-box / celesta tone with delicate felt-tine shimmer."""
    n = int(round(dur_s * SR))
    t = np.arange(n, dtype=np.float64) / SR
    # Smooth 3ms attack to avoid clicks
    atk = 1.0 - np.exp(-t / 0.0035)
    # Fundamental + soft harmonic partials + subtle glassy bell tine partial
    sig = (
        1.00 * np.sin(2.0 * math.pi * freq * t) * np.exp(-t / (0.62 * max(0.45, dur_s)))
        + 0.30 * np.sin(2.0 * math.pi * (2.0 * freq) * t) * np.exp(-t / (0.24 * max(0.35, dur_s)))
        + 0.09 * np.sin(2.0 * math.pi * (3.0 * freq) * t) * np.exp(-t / 0.14)
        + 0.055 * np.sin(2.0 * math.pi * (4.0 * freq) * t) * np.exp(-t / 0.065)
        + 0.045 * np.sin(2.0 * math.pi * (2.756 * freq) * t) * np.exp(-t / 0.045)
    )
    return (sig * atk * vel * 0.42).astype(np.float64)


def synth_harp_note(freq: float, dur_s: float, vel: float = 1.0) -> np.ndarray:
    """Warm plucked harp / accompaniment voice."""
    n = int(round(dur_s * SR))
    t = np.arange(n, dtype=np.float64) / SR
    atk = 1.0 - np.exp(-t / 0.006)
    sig = (
        1.00 * np.sin(2.0 * math.pi * freq * t) * np.exp(-t / (0.85 * max(0.5, dur_s)))
        + 0.38 * np.sin(2.0 * math.pi * (2.0 * freq) * t) * np.exp(-t / 0.32)
        + 0.14 * np.sin(2.0 * math.pi * (3.0 * freq) * t) * np.exp(-t / 0.16)
    )
    return (sig * atk * vel * 0.28).astype(np.float64)


def synth_crystal_bell(freq: float, dur_s: float, vel: float = 1.0, rng: np.random.Generator | None = None) -> np.ndarray:
    """Sparkling crystal sleigh-bell chime (mono)."""
    n = int(round(dur_s * SR))
    t = np.arange(n, dtype=np.float64) / SR
    atk = 1.0 - np.exp(-t / 0.0025)
    # Harmonic + bell partials (tuned for pleasant musical warmth)
    partials = [
        (1.000, 1.00, 0.34),
        (2.000, 0.44, 0.22),
        (2.756, 0.18, 0.14),
        (3.000, 0.15, 0.12),
        (4.070, 0.10, 0.075),
        (5.404, 0.05, 0.045),
    ]
    sig = np.zeros(n, dtype=np.float64)
    for ratio, amp, tau in partials:
        if freq * ratio < SR * 0.44:
            sig += amp * np.sin(2.0 * math.pi * freq * ratio * t) * np.exp(-t / tau)
    # Tiny crisp sleigh-bell sparkle dust on attack
    if rng is not None:
        dust = rng.standard_normal(n) * np.exp(-t / 0.032) * atk
        dust = butter_filter(dust, [4500.0, 11500.0], btype="band", order=2)
        sig += dust * 0.16
    return apply_fade(sig * atk * vel * 0.55, fade_in_s=0.002, fade_out_s=0.04)


# ---------------------------------------------------------------------------
# 1. BGM: Seamless Music-Box Arrangement of Jingle Bells + We Wish You a Merry Christmas
# ---------------------------------------------------------------------------

def build_bgm_musicbox() -> np.ndarray:
    """
    ~27.5s warm stereo celesta/music-box medley in G Major:
      Part A: Public-domain "Jingle Bells" chorus (8 bars, 4/4, 136 BPM -> ~14.12s)
      Part B: Public-domain "We Wish You a Merry Christmas" (8 bars, 3/4, 116 BPM -> ~12.41s)
      Tail breath: ~1.47s gentle warm resolution ringout -> total 28.000s
    """
    total_s = 28.0
    n_total = int(total_s * SR)
    stereo = np.zeros((n_total, 2), dtype=np.float64)

    def place_note(buf: np.ndarray, start_s: float, mono: np.ndarray, pan: float) -> None:
        # Equal-power pan (-1 left .. +1 right)
        idx = int(round(start_s * SR))
        if idx >= buf.shape[0]:
            return
        end = min(buf.shape[0], idx + len(mono))
        seg = mono[: end - idx]
        ang = (pan + 1.0) * 0.25 * math.pi
        buf[idx:end, 0] += seg * math.cos(ang)
        buf[idx:end, 1] += seg * math.sin(ang)

    # Helper note names (MIDI)
    N = {
        "G3": 55, "A3": 57, "B3": 59,
        "C4": 60, "D4": 62, "E4": 64, "F#4": 66, "G4": 67, "A4": 69, "B4": 71,
        "C5": 72, "D5": 74, "E5": 76, "F#5": 78, "G5": 79, "A5": 81, "B5": 83,
        "C6": 84, "D6": 86, "E6": 88, "F#6": 90, "G6": 91,
    }

    # --- Part A: Jingle Bells Chorus in G Major (beats in quarter notes, 136 BPM) ---
    beat_a = 60.0 / 136.0
    # (beat_offset, note_name, duration_beats, velocity)
    jb_melody: List[Tuple[float, str, float, float]] = [
        # Bar 1: B B B-
        (0.0, "B5", 1.0, 0.92), (1.0, "B5", 1.0, 0.86), (2.0, "B5", 2.0, 0.95),
        # Bar 2: B B B-
        (4.0, "B5", 1.0, 0.92), (5.0, "B5", 1.0, 0.86), (6.0, "B5", 2.0, 0.95),
        # Bar 3: B D6 G A
        (8.0, "B5", 1.0, 0.94), (9.0, "D6", 1.0, 0.96), (10.0, "G5", 1.5, 0.92), (11.5, "A5", 0.5, 0.84),
        # Bar 4: B---
        (12.0, "B5", 3.5, 0.98),
        # Bar 5: C6 C6 C6 C6
        (16.0, "C6", 1.0, 0.92), (17.0, "C6", 1.0, 0.88), (18.0, "C6", 1.5, 0.94), (19.5, "C6", 0.5, 0.85),
        # Bar 6: C6 B B B B
        (20.0, "C6", 1.0, 0.90), (21.0, "B5", 1.0, 0.88), (22.0, "B5", 1.0, 0.86), (23.0, "B5", 0.5, 0.84), (23.5, "B5", 0.5, 0.86),
        # Bar 7: D6 D6 C6 A
        (24.0, "D6", 1.0, 0.96), (25.0, "D6", 1.0, 0.92), (26.0, "C6", 1.0, 0.90), (27.0, "A5", 1.0, 0.88),
        # Bar 8: G---
        (28.0, "G5", 3.5, 0.98),
    ]
    # Broken harp arpeggio chords for Part A (1 chord per bar)
    jb_chords = [
        (0.0, ["G4", "B4", "D5", "G5"]),
        (4.0, ["G4", "B4", "D5", "G5"]),
        (8.0, ["G4", "B4", "D5", "G5"]),
        (12.0, ["G4", "B4", "D5", "B4"]),
        (16.0, ["C4", "E4", "G4", "C5"]),
        (20.0, ["G4", "B4", "D5", "G5"]),
        (24.0, ["D4", "F#4", "A4", "D5"]),
        (28.0, ["G4", "B4", "D5", "G5"]),
    ]

    t_cursor = 0.25  # Gentle 250ms lead-in
    for b_off, note, dur_b, vel in jb_melody:
        t0 = t_cursor + b_off * beat_a
        hz = midi_to_hz(N[note])
        pan = np.clip((N[note] - 76) / 18.0, -0.45, 0.45)
        place_note(stereo, t0, synth_musicbox_note(hz, dur_b * beat_a + 0.55, vel), pan)

    for b_bar, chord in jb_chords:
        for k, note in enumerate(chord):
            t0 = t_cursor + (b_bar + k * 1.0) * beat_a
            hz = midi_to_hz(N[note])
            pan = -0.35 + 0.23 * k
            place_note(stereo, t0, synth_harp_note(hz, 1.35, 0.62 if k == 0 else 0.48), pan)

    # --- Part B: We Wish You a Merry Christmas in G Major (3/4 waltz, 120 BPM -> 0.5s/beat) ---
    t_b = t_cursor + 32.0 * beat_a + 0.18
    beat_b = 60.0 / 120.0
    # Pickup D5 + 8 waltz bars (24 beats)
    ww_melody: List[Tuple[float, str, float, float]] = [
        # Pickup
        (-1.0, "D5", 1.0, 0.85),
        # Bar 1: G G A G F#
        (0.0, "G5", 1.0, 0.94), (1.0, "G5", 0.5, 0.86), (1.5, "A5", 0.5, 0.88), (2.0, "G5", 0.5, 0.86), (2.5, "F#5", 0.5, 0.84),
        # Bar 2: E E E
        (3.0, "E5", 1.0, 0.90), (4.0, "E5", 1.0, 0.86), (5.0, "E5", 1.0, 0.88),
        # Bar 3: A A B A G
        (6.0, "A5", 1.0, 0.94), (7.0, "A5", 0.5, 0.86), (7.5, "B5", 0.5, 0.90), (8.0, "A5", 0.5, 0.86), (8.5, "G5", 0.5, 0.85),
        # Bar 4: F# D D
        (9.0, "F#5", 1.0, 0.90), (10.0, "D5", 1.0, 0.84), (11.0, "D5", 1.0, 0.88),
        # Bar 5: B B C6 B A
        (12.0, "B5", 1.0, 0.96), (13.0, "B5", 0.5, 0.88), (13.5, "C6", 0.5, 0.92), (14.0, "B5", 0.5, 0.88), (14.5, "A5", 0.5, 0.86),
        # Bar 6: G E D D
        (15.0, "G5", 1.0, 0.92), (16.0, "E5", 1.0, 0.86), (17.0, "D5", 0.5, 0.82), (17.5, "D5", 0.5, 0.84),
        # Bar 7: E A F#
        (18.0, "E5", 1.0, 0.90), (19.0, "A5", 1.0, 0.94), (20.0, "F#5", 1.0, 0.92),
        # Bar 8: G--- (warm resolution)
        (21.0, "G5", 3.2, 0.98),
        # Gentle high sparkle octave echo on final chord
        (21.5, "B5", 2.6, 0.55),
        (22.0, "D6", 2.2, 0.52),
        (22.5, "G6", 2.0, 0.48),
    ]
    ww_chords = [
        (0.0, ["G4", "B4", "D5"]),
        (3.0, ["C4", "E4", "G4"]),
        (6.0, ["A3", "E4", "A4"]),
        (9.0, ["D4", "F#4", "A4"]),
        (12.0, ["G4", "B4", "D5"]),
        (15.0, ["C4", "E4", "G4"]),
        (18.0, ["D4", "A4", "F#4"]),
        (21.0, ["G4", "B4", "D5"]),
    ]

    for b_off, note, dur_b, vel in ww_melody:
        t0 = t_b + b_off * beat_b
        hz = midi_to_hz(N[note])
        pan = np.clip((N[note] - 74) / 18.0, -0.45, 0.45)
        place_note(stereo, t0, synth_musicbox_note(hz, dur_b * beat_b + 0.65, vel), pan)

    for b_bar, chord in ww_chords:
        for k, note in enumerate(chord):
            t0 = t_b + (b_bar + k * 1.0) * beat_b
            hz = midi_to_hz(N[note])
            pan = -0.32 + 0.32 * k
            place_note(stereo, t0, synth_harp_note(hz, 1.4, 0.62 if k == 0 else 0.46), pan)

    # --- Soft Warm Harmonic Pad Bed (G major drone/swell gently following progression) ---
    t = np.arange(n_total, dtype=np.float64) / SR
    pad_l = (
        0.042 * np.sin(2.0 * math.pi * midi_to_hz(N["G3"]) * t)
        + 0.032 * np.sin(2.0 * math.pi * midi_to_hz(N["D4"]) * t * 1.0015)
        + 0.022 * np.sin(2.0 * math.pi * midi_to_hz(N["B4"]) * t * 0.9988)
    )
    pad_r = (
        0.042 * np.sin(2.0 * math.pi * midi_to_hz(N["G3"]) * t * 0.9992)
        + 0.032 * np.sin(2.0 * math.pi * midi_to_hz(N["D4"]) * t * 0.9985)
        + 0.022 * np.sin(2.0 * math.pi * midi_to_hz(N["B4"]) * t * 1.0012)
    )
    # Slow breathing LFO on pad
    lfo = 0.78 + 0.22 * np.sin(2.0 * math.pi * 0.125 * t)
    pad = np.column_stack([pad_l * lfo, pad_r * lfo])
    pad = apply_fade(pad, fade_in_s=1.2, fade_out_s=1.6)
    stereo += pad

    # Warm stereo reverb + gentle saturation + exact -3.0 dBFS peak normalization
    stereo = stereo_reverb_shimmer(stereo, wet=0.26)
    stereo = soft_limit(stereo, drive=0.65)
    stereo = apply_fade(stereo, fade_in_s=0.04, fade_out_s=0.25)
    stereo = normalize_peak_dbfs(stereo, target_dbfs=-3.0)
    return stereo


# ---------------------------------------------------------------------------
# 2. Spatial Mono SFX Suite
# ---------------------------------------------------------------------------

def build_sfx_bells() -> List[Tuple[str, np.ndarray]]:
    """3 harmonious G-major pentatonic crystal sleigh-bell chimes (mono)."""
    rng = np.random.default_rng(20251225)
    # G5 (79), B5 (83), D6 (86) — each paired with soft octave harmonic overtone
    specs = [
        ("sfx_bell_1.wav", midi_to_hz(79), midi_to_hz(91), 0.95),
        ("sfx_bell_2.wav", midi_to_hz(83), midi_to_hz(95), 0.95),
        ("sfx_bell_3.wav", midi_to_hz(86), midi_to_hz(98), 1.05),
    ]
    out = []
    for fname, f_main, f_hi, dur in specs:
        s1 = synth_crystal_bell(f_main, dur, vel=1.0, rng=rng)
        s2 = synth_crystal_bell(f_hi, dur, vel=0.32, rng=None)
        mix = normalize_peak_dbfs(apply_fade(s1 + s2, 0.002, 0.06), -2.5)
        out.append((fname, mix))
    return out


def build_sfx_lighting_ceremony() -> np.ndarray:
    """~2.55s magical rising harp/chime Gmaj9 arpeggio + warm golden shimmer swell (mono)."""
    rng = np.random.default_rng(1225)
    dur_s = 2.55
    n = int(dur_s * SR)
    buf = np.zeros(n, dtype=np.float64)
    # Rising G-major-9 sparkle cascade: G4 B4 D5 F#5 A5 B5 D6 F#6 G6
    notes = [67, 71, 74, 78, 81, 83, 86, 90, 91]
    for i, midi in enumerate(notes):
        t0 = 0.04 + i * 0.115
        idx = int(t0 * SR)
        bell = synth_crystal_bell(midi_to_hz(midi), min(1.5, dur_s - t0), vel=0.65 + 0.04 * i, rng=rng)
        end = min(n, idx + len(bell))
        buf[idx:end] += bell[: end - idx]

    # Warm golden shimmer chord swell blooming around 0.6s .. 2.4s
    t = np.arange(n, dtype=np.float64) / SR
    swell_env = np.exp(-((t - 1.15) ** 2) / (2.0 * 0.42 ** 2))
    chord_hz = [midi_to_hz(67), midi_to_hz(71), midi_to_hz(74), midi_to_hz(81), midi_to_hz(86)]
    shimmer = np.zeros(n, dtype=np.float64)
    for k, hz in enumerate(chord_hz):
        det = 1.0 + (k - 2) * 0.0012
        shimmer += (0.20 / len(chord_hz)) * (
            np.sin(2.0 * math.pi * hz * t) + 0.6 * np.sin(2.0 * math.pi * hz * det * t)
        )
    # Gentle airy fairy-dust sparkle over swell
    dust = butter_filter(rng.standard_normal(n), [3600.0, 9600.0], btype="band", order=2)
    buf += shimmer * swell_env * 1.15 + dust * swell_env * 0.09

    buf = soft_limit(buf, drive=0.7)
    buf = apply_fade(buf, fade_in_s=0.015, fade_out_s=0.22)
    return normalize_peak_dbfs(buf, -2.0)


def build_sfx_snowball_throw() -> np.ndarray:
    """~0.25s crisp soft winter air whoosh (mono)."""
    rng = np.random.default_rng(7701)
    dur_s = 0.25
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    noise = rng.standard_normal(n)
    # Crossfade between higher-band air rush (early) and lower-band whoosh tail (late)
    hi = butter_filter(noise, [900.0, 3200.0], btype="band", order=2)
    lo = butter_filter(noise, [260.0, 1100.0], btype="band", order=2)
    w_hi = np.exp(-((t - 0.065) ** 2) / (2.0 * 0.038 ** 2))
    w_lo = np.exp(-((t - 0.115) ** 2) / (2.0 * 0.055 ** 2))
    # Subtle soft sine air-sweep body
    phase = 2.0 * math.pi * (420.0 * t - 900.0 * (t ** 2))
    tone = 0.14 * np.sin(phase) * np.exp(-t / 0.085)
    sig = hi * w_hi * 0.72 + lo * w_lo * 0.85 + tone
    sig = apply_fade(sig, fade_in_s=0.012, fade_out_s=0.045)
    return normalize_peak_dbfs(sig, -3.0)


def build_sfx_snow_imp_hit() -> np.ndarray:
    """~0.36s playful snowy poof + bright sparkle pop (mono)."""
    rng = np.random.default_rng(8802)
    dur_s = 0.36
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    # 1. Soft snowy poof burst (0..130ms)
    poof_noise = butter_filter(rng.standard_normal(n), [240.0, 2200.0], btype="band", order=2)
    poof = poof_noise * np.exp(-t / 0.042) * 0.75
    # 2. Playful bouncy upward bubble-pop pitch chirp (0..90ms)
    f0, f1 = 420.0, 1280.0
    chirp_phase = 2.0 * math.pi * (f0 * t + 0.5 * (f1 - f0) * (t ** 2) / 0.085)
    chirp = np.sin(chirp_phase) * np.exp(-t / 0.038) * 0.55
    # 3. Bright twin crystal sparkle twinkle (offset 35ms & 85ms)
    sp1 = synth_crystal_bell(midi_to_hz(86), dur_s - 0.035, vel=0.65, rng=None)  # D6
    sp2 = synth_crystal_bell(midi_to_hz(93), dur_s - 0.085, vel=0.52, rng=None)  # A6
    sig = poof + chirp
    i1, i2 = int(0.035 * SR), int(0.085 * SR)
    sig[i1 : i1 + len(sp1)] += sp1
    sig[i2 : i2 + len(sp2)] += sp2
    sig = soft_limit(sig, drive=0.7)
    sig = apply_fade(sig, fade_in_s=0.003, fade_out_s=0.045)
    return normalize_peak_dbfs(sig, -2.0)


def build_sfx_gift_catch() -> np.ndarray:
    """~0.48s cheerful 3-note G-major triad chime (mono)."""
    rng = np.random.default_rng(9903)
    dur_s = 0.48
    n = int(dur_s * SR)
    buf = np.zeros(n, dtype=np.float64)
    # Bright cheerful G5 -> B5 -> D6 triad
    triad = [(0.005, 79, 0.85), (0.085, 83, 0.90), (0.165, 86, 1.00)]
    for t0, midi, vel in triad:
        idx = int(t0 * SR)
        rem = dur_s - t0
        tone = synth_crystal_bell(midi_to_hz(midi), rem, vel=vel, rng=rng)
        end = min(n, idx + len(tone))
        buf[idx:end] += tone[: end - idx]
    buf = soft_limit(buf, drive=0.6)
    buf = apply_fade(buf, fade_in_s=0.003, fade_out_s=0.065)
    return normalize_peak_dbfs(buf, -2.2)


def build_sfx_firework_burst() -> np.ndarray:
    """~1.25s festive distant launch whistle + warm celebratory burst + golden crackle (mono)."""
    rng = np.random.default_rng(2026)
    dur_s = 1.25
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    buf = np.zeros(n, dtype=np.float64)

    # Phase 1: Distant rising launch whistle (0.00 .. 0.28s)
    n_wh = int(0.28 * SR)
    tw = np.arange(n_wh, dtype=np.float64) / SR
    # Smooth frequency rise 580 Hz -> 1680 Hz with gentle airy hiss
    f_inst = 580.0 + 1100.0 * (tw / 0.28) ** 1.35
    ph = 2.0 * math.pi * np.cumsum(f_inst) / SR
    wh_env = np.sin(math.pi * tw / 0.28) ** 1.2
    wh_air = butter_filter(rng.standard_normal(n_wh), [1200.0, 4800.0], btype="band", order=2)
    buf[:n_wh] += (0.24 * np.sin(ph) + 0.14 * wh_air) * wh_env

    # Phase 2: Warm festive burst boom at t = 0.32s
    t_b0 = 0.32
    i_b0 = int(t_b0 * SR)
    tb = np.arange(n - i_b0, dtype=np.float64) / SR
    boom_f = 58.0 + 125.0 * np.exp(-tb / 0.045)
    boom_ph = 2.0 * math.pi * np.cumsum(boom_f) / SR
    boom = 0.85 * np.sin(boom_ph) * np.exp(-tb / 0.11)
    burst_noise = butter_filter(rng.standard_normal(len(tb)), [120.0, 2800.0], btype="band", order=2)
    burst = burst_noise * np.exp(-tb / 0.14) * 0.95
    buf[i_b0:] += (boom + burst) * (1.0 - np.exp(-tb / 0.004))

    # Phase 3: Sparkling festive golden crackle pops (0.36s .. 1.18s)
    for _ in range(38):
        tc = rng.uniform(0.36, 1.12)
        ic = int(tc * SR)
        plen = int(rng.uniform(0.014, 0.042) * SR)
        if ic + plen >= n:
            continue
        tp = np.arange(plen, dtype=np.float64) / SR
        f_crackle = rng.uniform(1800.0, 5600.0)
        amp = rng.uniform(0.08, 0.28) * math.exp(-(tc - 0.36) / 0.45)
        pop = (
            0.55 * np.sin(2.0 * math.pi * f_crackle * tp)
            + 0.45 * rng.standard_normal(plen)
        ) * np.exp(-tp / (plen / (3.8 * SR)))
        buf[ic : ic + plen] += pop * amp

    buf = soft_limit(buf, drive=0.85)
    buf = apply_fade(buf, fade_in_s=0.010, fade_out_s=0.14)
    return normalize_peak_dbfs(buf, -1.8)


def build_sfx_snow_pack() -> np.ndarray:
    """~0.35s tactile soft powdery snow compression & crisp crystalline crunch (mono)."""
    rng = np.random.default_rng(20261225)
    dur_s = 0.35
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR

    # Two-stage palm compression envelope (initial pack + firm final pat)
    env_body = (
        0.95 * np.exp(-((t - 0.095) ** 2) / (2.0 * 0.048 ** 2))
        + 0.72 * np.exp(-((t - 0.215) ** 2) / (2.0 * 0.052 ** 2))
    )
    # Soft muffled snow-pack low-mid thump (180..950 Hz)
    low_noise = butter_filter(rng.standard_normal(n), [180.0, 950.0], btype="band", order=2)
    body = low_noise * env_body * 0.72

    # Granular dry-snow crystalline crunch (1.4..5.8 kHz micro-crackles synchronized with compression)
    crisp_raw = butter_filter(rng.standard_normal(n), [1400.0, 5800.0], btype="band", order=2)
    grain_mod = np.zeros(n, dtype=np.float64)
    for _ in range(34):
        tc = float(rng.uniform(0.025, 0.285))
        w = float(rng.uniform(0.004, 0.011))
        amp = float(rng.uniform(0.35, 1.0)) * (0.45 + 0.55 * math.exp(-((tc - 0.14) ** 2) / (2.0 * 0.085 ** 2)))
        grain_mod += amp * np.exp(-((t - tc) ** 2) / (2.0 * w ** 2))
    grain_mod = np.clip(grain_mod, 0.0, 1.6)
    crunch = crisp_raw * grain_mod * 0.85

    # Subtle frosty high-frequency ice-crystal sparkle sheen (5..9.5 kHz)
    frost = butter_filter(rng.standard_normal(n), [5000.0, 9500.0], btype="band", order=2) * env_body * 0.18

    sig = soft_limit(body + crunch + frost, drive=0.65)
    sig = apply_fade(sig, fade_in_s=0.010, fade_out_s=0.048)
    return normalize_peak_dbfs(sig, -2.5)


def build_sfx_ui_click() -> np.ndarray:
    """~0.085s subtle glassy spatial tap (mono)."""
    dur_s = 0.085
    n = int(dur_s * SR)
    t = np.arange(n, dtype=np.float64) / SR
    atk = 1.0 - np.exp(-t / 0.0012)
    # Clean resonant glass droplet dual-tone
    sig = (
        0.75 * np.sin(2.0 * math.pi * 1480.0 * t) * np.exp(-t / 0.016)
        + 0.42 * np.sin(2.0 * math.pi * 2220.0 * t) * np.exp(-t / 0.011)
        + 0.20 * np.sin(2.0 * math.pi * 3520.0 * t) * np.exp(-t / 0.0055)
    ) * atk
    sig = apply_fade(sig, fade_in_s=0.001, fade_out_s=0.012)
    return normalize_peak_dbfs(sig, -3.5)


def main() -> None:
    out_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "audio")
    os.makedirs(out_dir, exist_ok=True)

    items: List[Tuple[str, np.ndarray]] = [
        ("bgm_musicbox.wav", build_bgm_musicbox()),
    ]
    items.extend(build_sfx_bells())
    items.extend([
        ("sfx_lighting_ceremony.wav", build_sfx_lighting_ceremony()),
        ("sfx_snowball_throw.wav", build_sfx_snowball_throw()),
        ("sfx_snow_imp_hit.wav", build_sfx_snow_imp_hit()),
        ("sfx_gift_catch.wav", build_sfx_gift_catch()),
        ("sfx_firework_burst.wav", build_sfx_firework_burst()),
        ("sfx_snow_pack.wav", build_sfx_snow_pack()),
        ("sfx_ui_click.wav", build_sfx_ui_click()),
    ])

    print(f"Synthesizing {len(items)} 48kHz 16-bit PCM WAV assets into {out_dir}")
    print(f"{'File':<28} {'Ch':>3} {'Dur(s)':>7} {'RMS(dB)':>8} {'Peak(dB)':>9} {'Bytes':>9}")
    print("-" * 70)
    for fname, audio in items:
        path = os.path.join(out_dir, fname)
        ch, dur, rms_db, peak_db = write_wav_16bit(path, audio)
        size = os.path.getsize(path)
        print(f"{fname:<28} {ch:>3} {dur:>7.3f} {rms_db:>8.2f} {peak_db:>9.2f} {size:>9}")


if __name__ == "__main__":
    main()
