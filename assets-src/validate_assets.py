#!/usr/bin/env python3
"""
Comprehensive Asset Pipeline Validator (GLB 2.0 + 48kHz WAV + 1024x1024 Layered PNG Icons)
Project: PICO x TRAE Christmas Wonderland (SnowGlobe Room MR)
"""

from __future__ import annotations

import json
import math
import os
import struct
import sys
import wave
from typing import List, Tuple

import numpy as np
from PIL import Image

BASE_DIR = os.path.dirname(os.path.abspath(__file__))

EXPECTED_MODELS = [
    ("christmas_tree.glb", 4000),
    ("snow_globe_base.glb", 4000),
    ("snow_cabin.glb", 4000),
    ("ornament_bauble.glb", 4000),
    ("ornament_star.glb", 4000),
    ("ornament_candy_cane.glb", 4000),
    ("ornament_snowman.glb", 4000),
    ("gift_box.glb", 4000),
    ("snow_imp.glb", 4000),
    ("santa_sleigh.glb", 4000),
    ("golden_topper.glb", 4000),
    ("snow_mound.glb", 4000),
    ("virtual_sanctuary_dome.glb", 3500),
]

EXPECTED_AUDIO = [
    ("bgm_musicbox.wav", 2, 24.0, 32.0, -3.25, -2.75),
    ("sfx_bell_1.wav", 1, 0.5, 1.5, -6.0, -1.0),
    ("sfx_bell_2.wav", 1, 0.5, 1.5, -6.0, -1.0),
    ("sfx_bell_3.wav", 1, 0.5, 1.5, -6.0, -1.0),
    ("sfx_lighting_ceremony.wav", 1, 2.0, 3.2, -6.0, -1.0),
    ("sfx_snowball_throw.wav", 1, 0.15, 0.40, -6.0, -1.0),
    ("sfx_snow_imp_hit.wav", 1, 0.20, 0.55, -6.0, -1.0),
    ("sfx_gift_catch.wav", 1, 0.30, 0.70, -6.0, -1.0),
    ("sfx_firework_burst.wav", 1, 0.90, 1.60, -6.0, -1.0),
    ("sfx_snow_pack.wav", 1, 0.20, 0.55, -6.0, -1.0),
    ("sfx_ui_click.wav", 1, 0.05, 0.15, -6.0, -1.0),
]

EXPECTED_ICONS = [
    ("icon_bg.png", False),  # fully opaque
    ("icon_fg.png", True),   # transparent alpha background
]

MAX_TRIS_PER_MODEL = 4000


def validate_glb(filepath: str, max_tris: int = MAX_TRIS_PER_MODEL) -> Tuple[List[str], dict]:
    errors: List[str] = []
    if not os.path.isfile(filepath):
        return [f"Missing file: {filepath}"], {}

    data = open(filepath, "rb").read()
    if len(data) < 28:
        return [f"File too small ({len(data)} bytes)"], {}

    magic, version, total_len = struct.unpack_from("<4sII", data, 0)
    if magic != b"glTF":
        errors.append(f"Invalid magic: {magic!r}")
    if version != 2:
        errors.append(f"Unsupported glTF version: {version}")
    if total_len != len(data):
        errors.append(f"Header length {total_len} != file size {len(data)}")

    # Chunk 0: JSON
    json_len, json_type = struct.unpack_from("<I4s", data, 12)
    if json_type != b"JSON":
        errors.append(f"Chunk 0 type {json_type!r} != b'JSON'")
    if json_len % 4 != 0:
        errors.append(f"JSON chunk length {json_len} not 4-byte aligned")

    json_start = 20
    json_end = json_start + json_len
    try:
        gltf = json.loads(data[json_start:json_end].decode("utf-8"))
    except Exception as e:
        return errors + [f"JSON parse error: {e}"], {}

    # Chunk 1: BIN
    if json_end + 8 > len(data):
        return errors + ["Missing BIN chunk header"], {}
    bin_len, bin_type = struct.unpack_from("<I4s", data, json_end)
    if bin_type != b"BIN\x00":
        errors.append(f"Chunk 1 type {bin_type!r} != b'BIN\\x00'")
    if bin_len % 4 != 0:
        errors.append(f"BIN chunk length {bin_len} not 4-byte aligned")

    bin_start = json_end + 8
    bin_end = bin_start + bin_len
    if bin_end != len(data):
        errors.append(f"BIN chunk end {bin_end} != file size {len(data)}")
    bin_data = data[bin_start:bin_end]

    buffers = gltf.get("buffers", [])
    if not buffers or buffers[0].get("byteLength") != bin_len:
        errors.append(f"buffers[0].byteLength mismatch vs BIN chunk {bin_len}")

    bvs = gltf.get("bufferViews", [])
    accs = gltf.get("accessors", [])
    mats = gltf.get("materials", [])
    meshes = gltf.get("meshes", [])

    for idx, bv in enumerate(bvs):
        off = bv.get("byteOffset", 0)
        bl = bv.get("byteLength", 0)
        if off % 4 != 0:
            errors.append(f"bufferView[{idx}].byteOffset={off} not 4-byte aligned")
        if off + bl > len(bin_data):
            errors.append(f"bufferView[{idx}] exceeds BIN buffer")

    for idx, m in enumerate(mats):
        ef = m.get("emissiveFactor")
        if ef is not None:
            if len(ef) != 3 or any(not (0.0 <= float(c) <= 1.0) for c in ef):
                errors.append(f"material[{idx}].emissiveFactor out of [0,1]: {ef}")

    total_verts = 0
    total_tris = 0
    g_min = [float("inf")] * 3
    g_max = [float("-inf")] * 3

    for mi, mesh in enumerate(meshes):
        for pi, prim in enumerate(mesh.get("primitives", [])):
            attrs = prim.get("attributes", {})
            if "POSITION" not in attrs or "NORMAL" not in attrs:
                errors.append(f"mesh[{mi}].prim[{pi}] missing POSITION or NORMAL")
                continue

            # Validate POSITION accessor
            pos_acc = accs[attrs["POSITION"]]
            pos_bv = bvs[pos_acc["bufferView"]]
            pos_off = pos_bv.get("byteOffset", 0) + pos_acc.get("byteOffset", 0)
            n_v = pos_acc["count"]
            total_verts += n_v
            pos_arr = np.frombuffer(bin_data, dtype="<f4", count=n_v * 3, offset=pos_off).reshape((n_v, 3))
            if not np.all(np.isfinite(pos_arr)):
                errors.append(f"mesh[{mi}].prim[{pi}] non-finite POSITION values")
            actual_min = pos_arr.min(axis=0).tolist()
            actual_max = pos_arr.max(axis=0).tolist()
            decl_min = pos_acc.get("min")
            decl_max = pos_acc.get("max")
            if not decl_min or not decl_max:
                errors.append(f"mesh[{mi}].prim[{pi}] POSITION accessor missing min/max")
            else:
                for k in range(3):
                    if abs(actual_min[k] - decl_min[k]) > 1e-4 or abs(actual_max[k] - decl_max[k]) > 1e-4:
                        errors.append(f"mesh[{mi}].prim[{pi}] min/max mismatch axis {k}")
                    g_min[k] = min(g_min[k], actual_min[k])
                    g_max[k] = max(g_max[k], actual_max[k])

            # Validate NORMAL accessor
            nrm_acc = accs[attrs["NORMAL"]]
            nrm_bv = bvs[nrm_acc["bufferView"]]
            nrm_off = nrm_bv.get("byteOffset", 0) + nrm_acc.get("byteOffset", 0)
            if nrm_acc["count"] != n_v:
                errors.append(f"mesh[{mi}].prim[{pi}] NORMAL count != POSITION count")
            nrm_arr = np.frombuffer(bin_data, dtype="<f4", count=nrm_acc["count"] * 3, offset=nrm_off).reshape((-1, 3))
            if not np.all(np.isfinite(nrm_arr)):
                errors.append(f"mesh[{mi}].prim[{pi}] non-finite NORMAL values")
            lens = np.linalg.norm(nrm_arr, axis=1)
            if np.max(np.abs(lens - 1.0)) > 1e-2:
                errors.append(f"mesh[{mi}].prim[{pi}] non-unit NORMAL length max_err={np.max(np.abs(lens - 1.0)):.4f}")

            # Validate indices
            idx_acc = accs[prim["indices"]]
            idx_bv = bvs[idx_acc["bufferView"]]
            idx_off = idx_bv.get("byteOffset", 0) + idx_acc.get("byteOffset", 0)
            ct = idx_acc["componentType"]
            dtype = "<u2" if ct == 5123 else "<u4"
            idx_arr = np.frombuffer(bin_data, dtype=dtype, count=idx_acc["count"], offset=idx_off)
            if idx_acc["count"] % 3 != 0:
                errors.append(f"mesh[{mi}].prim[{pi}] index count not multiple of 3")
            if int(idx_arr.max()) >= n_v:
                errors.append(f"mesh[{mi}].prim[{pi}] index out of bounds")
            total_tris += idx_acc["count"] // 3

    if total_tris > max_tris:
        errors.append(f"Triangle count {total_tris} exceeds cap {max_tris}")

    # Cross-check with trimesh if installed
    trimesh_ok = "skip"
    try:
        import trimesh  # type: ignore
        scene = trimesh.load(filepath)
        if hasattr(scene, "geometry") and len(scene.geometry) > 0:
            trimesh_ok = "OK"
        elif hasattr(scene, "faces") and len(scene.faces) > 0:
            trimesh_ok = "OK"
        else:
            errors.append("trimesh loaded empty geometry")
            trimesh_ok = "FAIL"
    except ImportError:
        pass
    except Exception as e:
        errors.append(f"trimesh load error: {e}")
        trimesh_ok = "FAIL"

    info = {
        "verts": total_verts,
        "tris": total_tris,
        "mats": len(mats),
        "bytes": len(data),
        "dims": (g_max[0] - g_min[0], g_max[1] - g_min[1], g_max[2] - g_min[2]),
        "y_min": g_min[1],
        "y_max": g_max[1],
        "trimesh": trimesh_ok,
    }
    return errors, info


def validate_wav(filepath: str, exp_ch: int, min_dur: float, max_dur: float, min_peak_db: float, max_peak_db: float) -> Tuple[List[str], dict]:
    errors: List[str] = []
    if not os.path.isfile(filepath):
        return [f"Missing file: {filepath}"], {}

    with wave.open(filepath, "rb") as wf:
        ch = wf.getnchannels()
        sw = wf.getsampwidth()
        sr = wf.getframerate()
        n_frames = wf.getnframes()
        raw = wf.readframes(n_frames)

    if sr != 48000:
        errors.append(f"Sample rate {sr} != 48000")
    if sw != 2:
        errors.append(f"Sample width {sw} != 2 (16-bit)")
    if ch != exp_ch:
        errors.append(f"Channels {ch} != expected {exp_ch}")

    dur = n_frames / sr if sr else 0.0
    if not (min_dur <= dur <= max_dur):
        errors.append(f"Duration {dur:.3f}s outside [{min_dur}, {max_dur}]")

    pcm = np.frombuffer(raw, dtype="<i2").astype(np.float64) / 32768.0
    if ch > 1:
        pcm = pcm.reshape((-1, ch))
    peak = float(np.max(np.abs(pcm)))
    rms = float(np.sqrt(np.mean(pcm ** 2)))
    peak_db = 20.0 * math.log10(max(peak, 1e-9))
    rms_db = 20.0 * math.log10(max(rms, 1e-9))

    if rms_db < -35.0:
        errors.append(f"Audio too quiet / silent: RMS={rms_db:.2f} dB")
    if peak >= 0.999:
        errors.append(f"Digital clipping detected: peak={peak:.5f}")
    if not (min_peak_db <= peak_db <= max_peak_db):
        errors.append(f"Peak {peak_db:.2f} dBFS outside [{min_peak_db}, {max_peak_db}]")

    # Fade-in / fade-out click check (first & last sample should be near 0)
    start_edge = float(np.max(np.abs(pcm[:8])))
    end_edge = float(np.max(np.abs(pcm[-8:])))
    if start_edge > 0.05:
        errors.append(f"Abrupt start (no clean fade-in): edge={start_edge:.4f}")
    if end_edge > 0.03:
        errors.append(f"Abrupt end (no clean fade-out): edge={end_edge:.4f}")

    info = {
        "ch": ch,
        "sr": sr,
        "dur": dur,
        "rms_db": rms_db,
        "peak_db": peak_db,
        "edge": max(start_edge, end_edge),
        "bytes": os.path.getsize(filepath),
    }
    return errors, info


def validate_icon(filepath: str, expect_alpha_bg: bool) -> Tuple[List[str], dict]:
    errors: List[str] = []
    if not os.path.isfile(filepath):
        return [f"Missing file: {filepath}"], {}
    im = Image.open(filepath)
    if im.size != (1024, 1024):
        errors.append(f"Size {im.size} != (1024, 1024)")
    if im.mode != "RGBA":
        errors.append(f"Mode {im.mode} != RGBA")
    arr = np.array(im)
    alpha = arr[..., 3]
    corners = [int(alpha[0, 0]), int(alpha[0, -1]), int(alpha[-1, 0]), int(alpha[-1, -1])]
    opaque_pct = 100.0 * float(np.mean(alpha > 200))
    if expect_alpha_bg:
        if any(c > 0 for c in corners):
            errors.append(f"Foreground icon corners not transparent: {corners}")
        if not (15.0 <= opaque_pct <= 70.0):
            errors.append(f"Foreground icon opaque coverage {opaque_pct:.1f}% unusual")
    else:
        if int(alpha.min()) < 255:
            errors.append(f"Background icon not fully opaque: min_alpha={int(alpha.min())}")
    info = {
        "size": f"{im.size[0]}x{im.size[1]}",
        "mode": im.mode,
        "opaque_pct": opaque_pct,
        "bytes": os.path.getsize(filepath),
    }
    return errors, info


def main() -> int:
    all_errors: List[str] = []

    print("=== 1. GLB 2.0 3D MODEL VALIDATION ===")
    print(f"{'Model':<28} {'Verts':>6} {'Tris':>6} {'Mats':>4} {'W x H x D (m)':<24} {'Y-range (m)':<17} {'Trimesh':>7} {'Status':>6}")
    print("-" * 108)
    tot_v, tot_t = 0, 0
    for name, max_t in EXPECTED_MODELS:
        p = os.path.join(BASE_DIR, "models", name)
        errs, info = validate_glb(p, max_tris=max_t)
        status = "PASS" if not errs else "FAIL"
        if errs:
            all_errors.extend([f"[{name}] {e}" for e in errs])
        if info:
            tot_v += info["verts"]
            tot_t += info["tris"]
            w, h, d = info["dims"]
            dim_s = f"{w:.3f}x{h:.3f}x{d:.3f}"
            yr_s = f"[{info['y_min']:+.3f},{info['y_max']:+.3f}]"
            print(f"{name:<28} {info['verts']:>6} {info['tris']:>6} {info['mats']:>4} {dim_s:<24} {yr_s:<17} {info['trimesh']:>7} {status:>6}")
        else:
            print(f"{name:<28} {'ERR':>6} {'ERR':>6} {'-':>4} {'-':<24} {'-':<17} {'-':>7} {status:>6}")
    print("-" * 108)
    print(f"{'TOTAL (13 models)':<28} {tot_v:>6} {tot_t:>6}")

    print("\n=== 2. 48kHz PCM WAV AUDIO VALIDATION ===")
    print(f"{'Audio File':<28} {'Ch':>3} {'Rate':>6} {'Dur(s)':>7} {'RMS(dB)':>8} {'Peak(dB)':>9} {'EdgeMax':>8} {'Status':>6}")
    print("-" * 82)
    for name, ch, min_d, max_d, min_p, max_p in EXPECTED_AUDIO:
        p = os.path.join(BASE_DIR, "audio", name)
        errs, info = validate_wav(p, ch, min_d, max_d, min_p, max_p)
        status = "PASS" if not errs else "FAIL"
        if errs:
            all_errors.extend([f"[{name}] {e}" for e in errs])
        if info:
            print(f"{name:<28} {info['ch']:>3} {info['sr']:>6} {info['dur']:>7.3f} {info['rms_db']:>8.2f} {info['peak_db']:>9.2f} {info['edge']:>8.5f} {status:>6}")
        else:
            print(f"{name:<28} {'-':>3} {'-':>6} {'-':>7} {'-':>8} {'-':>9} {'-':>8} {status:>6}")

    print("\n=== 3. LAYERED 1024x1024 PNG ICON VALIDATION ===")
    print(f"{'Icon File':<24} {'Dimensions':<12} {'Mode':<6} {'Opaque%':>8} {'Bytes':>9} {'Status':>6}")
    print("-" * 70)
    for name, exp_alpha in EXPECTED_ICONS:
        p = os.path.join(BASE_DIR, "icons", name)
        errs, info = validate_icon(p, exp_alpha)
        status = "PASS" if not errs else "FAIL"
        if errs:
            all_errors.extend([f"[{name}] {e}" for e in errs])
        if info:
            print(f"{name:<24} {info['size']:<12} {info['mode']:<6} {info['opaque_pct']:>7.1f}% {info['bytes']:>9} {status:>6}")
        else:
            print(f"{name:<24} {'-':<12} {'-':<6} {'-':>8} {'-':>9} {status:>6}")

    print()
    if all_errors:
        print(f"VALIDATION FAILED with {len(all_errors)} error(s):")
        for e in all_errors:
            print("  -", e)
        return 1
    total_assets = len(EXPECTED_MODELS) + len(EXPECTED_AUDIO) + len(EXPECTED_ICONS)
    print(f"ALL {total_assets} ASSETS PASSED STRICT VALIDATION ({len(EXPECTED_MODELS)} GLB + {len(EXPECTED_AUDIO)} WAV + {len(EXPECTED_ICONS)} PNG)!")
    return 0


if __name__ == "__main__":
    sys.exit(main())
