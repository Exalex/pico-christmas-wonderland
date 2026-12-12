#!/usr/bin/env python3
"""
Procedural Low-Poly PBR Binary glTF 2.0 (.glb) Asset Generator — V2 Luxury Nordic Winter Edition
Project: PICO x TRAE Christmas Wonderland (SnowGlobe Room MR)
License: CC0 1.0 Universal (100% original procedural geometry)

Conventions:
- Right-handed Y-up coordinate system (+X right, +Y up, +Z toward viewer)
- Scale in meters suitable for tabletop & room-scale Mixed Reality + Virtual Sanctuary
- Core glTF 2.0 PBR metallicRoughness materials with accurate sRGB->Linear hex conversion
- Triangle budget <= 4,000 tris per model (<= 3,500 tris for virtual_sanctuary_dome.glb)
"""

from __future__ import annotations

import json
import math
import os
import struct
from dataclasses import dataclass, field
from typing import Dict, List, Sequence, Tuple

Vec3 = Tuple[float, float, float]


# ---------------------------------------------------------------------------
# Color space & vector math helpers
# ---------------------------------------------------------------------------

def srgb_to_linear(c: float) -> float:
    if c <= 0.04045:
        return c / 12.92
    return ((c + 0.055) / 1.055) ** 2.4


def hex_rgba(hex_code: str, alpha: float = 1.0) -> Tuple[float, float, float, float]:
    h = hex_code.lstrip("#")
    r = int(h[0:2], 16) / 255.0
    g = int(h[2:4], 16) / 255.0
    b = int(h[4:6], 16) / 255.0
    return (srgb_to_linear(r), srgb_to_linear(g), srgb_to_linear(b), float(alpha))


def hex_rgb(hex_code: str, scale: float = 1.0) -> Tuple[float, float, float]:
    r, g, b, _ = hex_rgba(hex_code, 1.0)
    return (
        max(0.0, min(1.0, r * scale)),
        max(0.0, min(1.0, g * scale)),
        max(0.0, min(1.0, b * scale)),
    )


def v_add(a: Vec3, b: Vec3) -> Vec3:
    return (a[0] + b[0], a[1] + b[1], a[2] + b[2])


def v_sub(a: Vec3, b: Vec3) -> Vec3:
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def v_scale(a: Vec3, s: float) -> Vec3:
    return (a[0] * s, a[1] * s, a[2] * s)


def v_dot(a: Vec3, b: Vec3) -> float:
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def v_cross(a: Vec3, b: Vec3) -> Vec3:
    return (
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )


def v_len(a: Vec3) -> float:
    return math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])


def v_norm(a: Vec3) -> Vec3:
    l = v_len(a)
    if l < 1e-12:
        return (0.0, 1.0, 0.0)
    return (a[0] / l, a[1] / l, a[2] / l)


def rot_x(v: Vec3, ang: float) -> Vec3:
    c, s = math.cos(ang), math.sin(ang)
    return (v[0], v[1] * c - v[2] * s, v[1] * s + v[2] * c)


def rot_y(v: Vec3, ang: float) -> Vec3:
    c, s = math.cos(ang), math.sin(ang)
    return (v[0] * c + v[2] * s, v[1], -v[0] * s + v[2] * c)


def rot_z(v: Vec3, ang: float) -> Vec3:
    c, s = math.cos(ang), math.sin(ang)
    return (v[0] * c - v[1] * s, v[0] * s + v[1] * c, v[2])


def transform_pt(
    v: Vec3,
    pos: Vec3 = (0.0, 0.0, 0.0),
    rot: Vec3 = (0.0, 0.0, 0.0),
    scale: Vec3 = (1.0, 1.0, 1.0),
) -> Vec3:
    p = (v[0] * scale[0], v[1] * scale[1], v[2] * scale[2])
    if rot[0]:
        p = rot_x(p, rot[0])
    if rot[1]:
        p = rot_y(p, rot[1])
    if rot[2]:
        p = rot_z(p, rot[2])
    return v_add(p, pos)


# ---------------------------------------------------------------------------
# PBR Material & Multi-Primitive Mesh Builder
# ---------------------------------------------------------------------------

@dataclass
class MaterialSpec:
    name: str
    base_color: Tuple[float, float, float, float]
    metallic: float = 0.0
    roughness: float = 0.6
    emissive: Tuple[float, float, float] = (0.0, 0.0, 0.0)
    alpha_mode: str = "OPAQUE"  # OPAQUE or BLEND
    double_sided: bool = False

    def to_gltf(self) -> dict:
        m: dict = {
            "name": self.name,
            "pbrMetallicRoughness": {
                "baseColorFactor": [float(c) for c in self.base_color],
                "metallicFactor": float(self.metallic),
                "roughnessFactor": float(self.roughness),
            },
        }
        if any(e > 1e-6 for e in self.emissive):
            m["emissiveFactor"] = [max(0.0, min(1.0, float(e))) for e in self.emissive]
        if self.alpha_mode != "OPAQUE":
            m["alphaMode"] = self.alpha_mode
        if self.double_sided:
            m["doubleSided"] = True
        return m


@dataclass
class PrimitiveBuf:
    positions: List[Vec3] = field(default_factory=list)
    normals: List[Vec3] = field(default_factory=list)
    indices: List[int] = field(default_factory=list)


class MeshBuilder:
    """Collects procedural geometry grouped by PBR material and exports strict glTF 2.0 .glb."""

    def __init__(self, name: str):
        self.name = name
        self.materials: List[MaterialSpec] = []
        self.mat_index: Dict[str, int] = {}
        self.prims: Dict[int, PrimitiveBuf] = {}

    def mat(self, spec: MaterialSpec) -> int:
        if spec.name in self.mat_index:
            return self.mat_index[spec.name]
        idx = len(self.materials)
        self.materials.append(spec)
        self.mat_index[spec.name] = idx
        self.prims[idx] = PrimitiveBuf()
        return idx

    def _buf(self, mat_idx: int) -> PrimitiveBuf:
        return self.prims[mat_idx]

    def add_triangle_flat(self, mat_idx: int, a: Vec3, b: Vec3, c: Vec3) -> None:
        n = v_norm(v_cross(v_sub(b, a), v_sub(c, a)))
        buf = self._buf(mat_idx)
        base = len(buf.positions)
        buf.positions.extend([a, b, c])
        buf.normals.extend([n, n, n])
        buf.indices.extend([base, base + 1, base + 2])

    def add_quad_flat(self, mat_idx: int, a: Vec3, b: Vec3, c: Vec3, d: Vec3) -> None:
        n = v_norm(v_cross(v_sub(b, a), v_sub(c, a)))
        buf = self._buf(mat_idx)
        base = len(buf.positions)
        buf.positions.extend([a, b, c, d])
        buf.normals.extend([n, n, n, n])
        buf.indices.extend([base, base + 1, base + 2, base, base + 2, base + 3])

    def add_indexed_mesh(
        self,
        mat_idx: int,
        verts: Sequence[Vec3],
        tris: Sequence[Tuple[int, int, int]],
        smooth: bool = True,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
        scale: Vec3 = (1.0, 1.0, 1.0),
        invert_winding: bool = False,
    ) -> None:
        tverts = [transform_pt(v, pos, rot, scale) for v in verts]
        ordered_tris = [(t[0], t[2], t[1]) for t in tris] if invert_winding else list(tris)
        buf = self._buf(mat_idx)
        if not smooth:
            for i0, i1, i2 in ordered_tris:
                self.add_triangle_flat(mat_idx, tverts[i0], tverts[i1], tverts[i2])
            return
        acc = [[0.0, 0.0, 0.0] for _ in tverts]
        for i0, i1, i2 in ordered_tris:
            a, b, c = tverts[i0], tverts[i1], tverts[i2]
            fn = v_cross(v_sub(b, a), v_sub(c, a))
            for idx in (i0, i1, i2):
                acc[idx][0] += fn[0]
                acc[idx][1] += fn[1]
                acc[idx][2] += fn[2]
        norms = [v_norm((n[0], n[1], n[2])) for n in acc]
        base = len(buf.positions)
        buf.positions.extend(tverts)
        buf.normals.extend(norms)
        for i0, i1, i2 in ordered_tris:
            buf.indices.extend([base + i0, base + i1, base + i2])

    # --- Reusable procedural primitives (all CCW outward unless invert_winding=True) ---

    def add_box(
        self,
        mat_idx: int,
        size: Vec3,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
    ) -> None:
        hx, hy, hz = size[0] * 0.5, size[1] * 0.5, size[2] * 0.5
        faces = [
            ((-hx, -hy, hz), (hx, -hy, hz), (hx, hy, hz), (-hx, hy, hz)),
            ((hx, -hy, -hz), (-hx, -hy, -hz), (-hx, hy, -hz), (hx, hy, -hz)),
            ((hx, -hy, hz), (hx, -hy, -hz), (hx, hy, -hz), (hx, hy, hz)),
            ((-hx, -hy, -hz), (-hx, -hy, hz), (-hx, hy, hz), (-hx, hy, -hz)),
            ((-hx, hy, hz), (hx, hy, hz), (hx, hy, -hz), (-hx, hy, -hz)),
            ((-hx, -hy, -hz), (hx, -hy, -hz), (hx, -hy, hz), (-hx, -hy, hz)),
        ]
        for a, b, c, d in faces:
            self.add_quad_flat(
                mat_idx,
                transform_pt(a, pos, rot),
                transform_pt(b, pos, rot),
                transform_pt(c, pos, rot),
                transform_pt(d, pos, rot),
            )

    def add_sphere(
        self,
        mat_idx: int,
        radius: float,
        lat_segs: int = 12,
        lon_segs: int = 18,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
        scale: Vec3 = (1.0, 1.0, 1.0),
        smooth: bool = True,
    ) -> None:
        verts: List[Vec3] = [(0.0, radius, 0.0)]
        tris: List[Tuple[int, int, int]] = []
        for lat in range(1, lat_segs):
            phi = math.pi * lat / lat_segs
            y = radius * math.cos(phi)
            r = radius * math.sin(phi)
            for lon in range(lon_segs):
                theta = 2.0 * math.pi * lon / lon_segs
                verts.append((r * math.sin(theta), y, r * math.cos(theta)))
        bottom_idx = len(verts)
        verts.append((0.0, -radius, 0.0))

        for lon in range(lon_segs):
            nlon = (lon + 1) % lon_segs
            tris.append((0, 1 + lon, 1 + nlon))
        for lat in range(lat_segs - 2):
            row0 = 1 + lat * lon_segs
            row1 = row0 + lon_segs
            for lon in range(lon_segs):
                nlon = (lon + 1) % lon_segs
                a, b = row0 + lon, row0 + nlon
                c, d = row1 + lon, row1 + nlon
                tris.append((a, c, d))
                tris.append((a, d, b))
        last_row = 1 + (lat_segs - 2) * lon_segs
        for lon in range(lon_segs):
            nlon = (lon + 1) % lon_segs
            tris.append((bottom_idx, last_row + nlon, last_row + lon))

        self.add_indexed_mesh(mat_idx, verts, tris, smooth=smooth, pos=pos, rot=rot, scale=scale)

    def add_crystal(
        self,
        mat_idx: int,
        radius: float,
        height: float,
        sides: int = 6,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
    ) -> None:
        """Faceted hexagonal quartz/ice crystal prism with pointed apex."""
        shoulder_y = height * 0.65
        bot = [(radius * math.sin(2.0 * math.pi * i / sides), 0.0, radius * math.cos(2.0 * math.pi * i / sides)) for i in range(sides)]
        mid = [(radius * 0.85 * math.sin(2.0 * math.pi * i / sides), shoulder_y, radius * 0.85 * math.cos(2.0 * math.pi * i / sides)) for i in range(sides)]
        apex = transform_pt((0.0, height, 0.0), pos, rot)
        tb = [transform_pt(p, pos, rot) for p in bot]
        tm = [transform_pt(p, pos, rot) for p in mid]
        for i in range(sides):
            ni = (i + 1) % sides
            self.add_quad_flat(mat_idx, tb[i], tb[ni], tm[ni], tm[i])
            self.add_triangle_flat(mat_idx, apex, tm[i], tm[ni])

    def add_frustum(
        self,
        mat_idx: int,
        r_bottom: float,
        r_top: float,
        height: float,
        segs: int = 16,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
        cap_bottom: bool = True,
        cap_top: bool = True,
        smooth_sides: bool = True,
        scallop_amp: float = 0.0,
        scallop_freq: int = 0,
        scallop_phase: float = 0.0,
        y_wave_amp: float = 0.0,
    ) -> None:
        bot_ring: List[Vec3] = []
        top_ring: List[Vec3] = []
        for i in range(segs):
            th = 2.0 * math.pi * i / segs
            sc = 1.0 + scallop_amp * math.cos(scallop_freq * th + scallop_phase) if scallop_freq > 0 else 1.0
            yb = y_wave_amp * math.cos(scallop_freq * th + scallop_phase) if scallop_freq > 0 else 0.0
            rb = r_bottom * sc
            rt = r_top * (1.0 + 0.30 * (sc - 1.0)) if r_top > 1e-6 else 0.0
            bot_ring.append((rb * math.sin(th), yb, rb * math.cos(th)))
            top_ring.append((rt * math.sin(th), height, rt * math.cos(th)))

        if r_top <= 1e-6:
            apex = transform_pt((0.0, height, 0.0), pos, rot)
            tb = [transform_pt(p, pos, rot) for p in bot_ring]
            if smooth_sides:
                side_verts: List[Vec3] = [(0.0, height, 0.0)] + bot_ring
                side_tris = [(0, 1 + i, 1 + (i + 1) % segs) for i in range(segs)]
                self.add_indexed_mesh(mat_idx, side_verts, side_tris, smooth=True, pos=pos, rot=rot)
            else:
                for i in range(segs):
                    self.add_triangle_flat(mat_idx, apex, tb[i], tb[(i + 1) % segs])
        else:
            if smooth_sides:
                verts = bot_ring + top_ring
                tris: List[Tuple[int, int, int]] = []
                for i in range(segs):
                    ni = (i + 1) % segs
                    tris.append((i, ni, segs + ni))
                    tris.append((i, segs + ni, segs + i))
                self.add_indexed_mesh(mat_idx, verts, tris, smooth=True, pos=pos, rot=rot)
            else:
                tb = [transform_pt(p, pos, rot) for p in bot_ring]
                tt = [transform_pt(p, pos, rot) for p in top_ring]
                for i in range(segs):
                    ni = (i + 1) % segs
                    self.add_quad_flat(mat_idx, tb[i], tb[ni], tt[ni], tt[i])

        if cap_bottom and r_bottom > 1e-6:
            c_bot = transform_pt((0.0, 0.0, 0.0), pos, rot)
            tb = [transform_pt(p, pos, rot) for p in bot_ring]
            for i in range(segs):
                self.add_triangle_flat(mat_idx, c_bot, tb[(i + 1) % segs], tb[i])

        if cap_top and r_top > 1e-6:
            c_top = transform_pt((0.0, height, 0.0), pos, rot)
            tt = [transform_pt(p, pos, rot) for p in top_ring]
            for i in range(segs):
                self.add_triangle_flat(mat_idx, c_top, tt[i], tt[(i + 1) % segs])

    def add_lathe(
        self,
        mat_idx: int,
        profile: Sequence[Tuple[float, float]],
        segs: int = 24,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
        smooth: bool = True,
        cap_bottom: bool = True,
        cap_top: bool = True,
        invert_winding: bool = False,
    ) -> None:
        verts: List[Vec3] = []
        tris: List[Tuple[int, int, int]] = []
        n_rings = len(profile)
        for r, y in profile:
            for i in range(segs):
                th = 2.0 * math.pi * i / segs
                verts.append((r * math.sin(th), y, r * math.cos(th)))
        for k in range(n_rings - 1):
            r0 = k * segs
            r1 = (k + 1) * segs
            for i in range(segs):
                ni = (i + 1) % segs
                a, b = r0 + i, r0 + ni
                c, d = r1 + i, r1 + ni
                tris.append((a, b, d))
                tris.append((a, d, c))
        self.add_indexed_mesh(mat_idx, verts, tris, smooth=smooth, pos=pos, rot=rot, invert_winding=invert_winding)

        if cap_bottom and profile[0][0] > 1e-6:
            r, y = profile[0]
            c = transform_pt((0.0, y, 0.0), pos, rot)
            ring = [transform_pt((r * math.sin(2.0 * math.pi * i / segs), y, r * math.cos(2.0 * math.pi * i / segs)), pos, rot) for i in range(segs)]
            for i in range(segs):
                if invert_winding:
                    self.add_triangle_flat(mat_idx, c, ring[i], ring[(i + 1) % segs])
                else:
                    self.add_triangle_flat(mat_idx, c, ring[(i + 1) % segs], ring[i])
        if cap_top and profile[-1][0] > 1e-6:
            r, y = profile[-1]
            c = transform_pt((0.0, y, 0.0), pos, rot)
            ring = [transform_pt((r * math.sin(2.0 * math.pi * i / segs), y, r * math.cos(2.0 * math.pi * i / segs)), pos, rot) for i in range(segs)]
            for i in range(segs):
                if invert_winding:
                    self.add_triangle_flat(mat_idx, c, ring[(i + 1) % segs], ring[i])
                else:
                    self.add_triangle_flat(mat_idx, c, ring[i], ring[(i + 1) % segs])

    def add_torus(
        self,
        mat_idx: int,
        major_r: float,
        minor_r: float,
        major_segs: int = 24,
        minor_segs: int = 10,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
        scale: Vec3 = (1.0, 1.0, 1.0),
        arc: float = 2.0 * math.pi,
    ) -> None:
        closed = abs(arc - 2.0 * math.pi) < 1e-5
        n_u = major_segs if closed else major_segs + 1
        verts: List[Vec3] = []
        tris: List[Tuple[int, int, int]] = []
        for i in range(n_u):
            u = arc * i / major_segs
            cu, su = math.cos(u), math.sin(u)
            for j in range(minor_segs):
                v = 2.0 * math.pi * j / minor_segs
                cv, sv = math.cos(v), math.sin(v)
                r = major_r + minor_r * cv
                verts.append((r * su, minor_r * sv, r * cu))
        for i in range(major_segs):
            ni = (i + 1) % n_u
            for j in range(minor_segs):
                nj = (j + 1) % minor_segs
                a = i * minor_segs + j
                b = ni * minor_segs + j
                c = ni * minor_segs + nj
                d = i * minor_segs + nj
                tris.append((a, b, c))
                tris.append((a, c, d))
        self.add_indexed_mesh(mat_idx, verts, tris, smooth=True, pos=pos, rot=rot, scale=scale)

    def add_tube(
        self,
        mat_idx: int,
        points: Sequence[Vec3],
        radii: Sequence[float],
        radial_segs: int = 10,
        cap_start: bool = True,
        cap_end: bool = True,
        smooth: bool = True,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
    ) -> None:
        n = len(points)
        assert n >= 2 and len(radii) == n
        tangents: List[Vec3] = []
        for i in range(n):
            if i == 0:
                t = v_norm(v_sub(points[1], points[0]))
            elif i == n - 1:
                t = v_norm(v_sub(points[-1], points[-2]))
            else:
                t = v_norm(v_sub(points[i + 1], points[i - 1]))
            tangents.append(t)

        up_ref = (0.0, 0.0, 1.0) if abs(tangents[0][2]) < 0.9 else (1.0, 0.0, 0.0)
        b0 = v_norm(v_cross(tangents[0], up_ref))
        n0 = v_norm(v_cross(b0, tangents[0]))

        frames: List[Tuple[Vec3, Vec3]] = [(n0, b0)]
        for i in range(1, n):
            prev_n, _ = frames[-1]
            t = tangents[i]
            proj = v_sub(prev_n, v_scale(t, v_dot(prev_n, t)))
            if v_len(proj) < 1e-6:
                up_r = (0.0, 0.0, 1.0) if abs(t[2]) < 0.9 else (1.0, 0.0, 0.0)
                b = v_norm(v_cross(t, up_r))
                nn = v_norm(v_cross(b, t))
            else:
                nn = v_norm(proj)
                b = v_norm(v_cross(t, nn))
            frames.append((nn, b))

        verts: List[Vec3] = []
        for i in range(n):
            p = points[i]
            r = radii[i]
            nn, bb = frames[i]
            for j in range(radial_segs):
                ang = 2.0 * math.pi * j / radial_segs
                ca, sa = math.cos(ang), math.sin(ang)
                verts.append(v_add(p, v_add(v_scale(nn, r * ca), v_scale(bb, r * sa))))

        tris: List[Tuple[int, int, int]] = []
        for i in range(n - 1):
            r0 = i * radial_segs
            r1 = (i + 1) * radial_segs
            for j in range(radial_segs):
                nj = (j + 1) % radial_segs
                a, b = r0 + j, r0 + nj
                c, d = r1 + j, r1 + nj
                tris.append((a, b, d))
                tris.append((a, d, c))

        self.add_indexed_mesh(mat_idx, verts, tris, smooth=smooth, pos=pos, rot=rot)

        if cap_start:
            c = transform_pt(points[0], pos, rot)
            ring = [transform_pt(verts[j], pos, rot) for j in range(radial_segs)]
            for j in range(radial_segs):
                self.add_triangle_flat(mat_idx, c, ring[(j + 1) % radial_segs], ring[j])
        if cap_end:
            c = transform_pt(points[-1], pos, rot)
            off = (n - 1) * radial_segs
            ring = [transform_pt(verts[off + j], pos, rot) for j in range(radial_segs)]
            for j in range(radial_segs):
                self.add_triangle_flat(mat_idx, c, ring[j], ring[(j + 1) % radial_segs])

    def add_star3d(
        self,
        mat_idx: int,
        points: int,
        r_outer: float,
        r_inner: float,
        depth: float,
        pos: Vec3 = (0.0, 0.0, 0.0),
        rot: Vec3 = (0.0, 0.0, 0.0),
        angle_offset: float = 0.0,
    ) -> None:
        ring: List[Vec3] = []
        n = points * 2
        for i in range(n):
            ang = math.pi * 0.5 + angle_offset + 2.0 * math.pi * i / n
            r = r_outer if (i % 2 == 0) else r_inner
            ring.append(transform_pt((r * math.cos(ang), r * math.sin(ang), 0.0), pos, rot))
        front = transform_pt((0.0, 0.0, depth * 0.5), pos, rot)
        back = transform_pt((0.0, 0.0, -depth * 0.5), pos, rot)
        for i in range(n):
            ni = (i + 1) % n
            self.add_triangle_flat(mat_idx, front, ring[i], ring[ni])
            self.add_triangle_flat(mat_idx, back, ring[ni], ring[i])

    # --- Binary glTF 2.0 (.glb) serializer ---

    def export_glb(self, filepath: str) -> Tuple[int, int]:
        bin_chunks = bytearray()
        buffer_views: List[dict] = []
        accessors: List[dict] = []
        gltf_primitives: List[dict] = []
        total_verts = 0
        total_tris = 0

        def append_bin(data: bytes, target: int) -> Tuple[int, int]:
            pad = (4 - (len(bin_chunks) % 4)) % 4
            if pad:
                bin_chunks.extend(b"\x00" * pad)
            offset = len(bin_chunks)
            bin_chunks.extend(data)
            bv_idx = len(buffer_views)
            buffer_views.append({
                "buffer": 0,
                "byteOffset": offset,
                "byteLength": len(data),
                "target": target,
            })
            return bv_idx, len(data)

        for mat_idx, buf in self.prims.items():
            if not buf.indices:
                continue
            n_v = len(buf.positions)
            n_i = len(buf.indices)
            total_verts += n_v
            total_tris += n_i // 3

            min_p = [float("inf"), float("inf"), float("inf")]
            max_p = [float("-inf"), float("-inf"), float("-inf")]
            pos_bytes = bytearray(n_v * 12)
            nrm_bytes = bytearray(n_v * 12)
            for idx_v, (p, n) in enumerate(zip(buf.positions, buf.normals)):
                for k in range(3):
                    if p[k] < min_p[k]:
                        min_p[k] = p[k]
                    if p[k] > max_p[k]:
                        max_p[k] = p[k]
                struct.pack_into("<3f", pos_bytes, idx_v * 12, p[0], p[1], p[2])
                nn = v_norm(n)
                struct.pack_into("<3f", nrm_bytes, idx_v * 12, nn[0], nn[1], nn[2])

            bv_pos, _ = append_bin(bytes(pos_bytes), 34962)
            acc_pos = len(accessors)
            accessors.append({
                "bufferView": bv_pos,
                "byteOffset": 0,
                "componentType": 5126,
                "count": n_v,
                "type": "VEC3",
                "min": [float(x) for x in min_p],
                "max": [float(x) for x in max_p],
            })

            bv_nrm, _ = append_bin(bytes(nrm_bytes), 34962)
            acc_nrm = len(accessors)
            accessors.append({
                "bufferView": bv_nrm,
                "byteOffset": 0,
                "componentType": 5126,
                "count": n_v,
                "type": "VEC3",
            })

            if n_v < 65535:
                idx_bytes = struct.pack(f"<{n_i}H", *buf.indices)
                comp_type = 5123
            else:
                idx_bytes = struct.pack(f"<{n_i}I", *buf.indices)
                comp_type = 5125

            bv_idx, _ = append_bin(idx_bytes, 34963)
            acc_idx = len(accessors)
            accessors.append({
                "bufferView": bv_idx,
                "byteOffset": 0,
                "componentType": comp_type,
                "count": n_i,
                "type": "SCALAR",
                "min": [int(min(buf.indices))],
                "max": [int(max(buf.indices))],
            })

            gltf_primitives.append({
                "attributes": {
                    "POSITION": acc_pos,
                    "NORMAL": acc_nrm,
                },
                "indices": acc_idx,
                "material": mat_idx,
                "mode": 4,
            })

        bin_pad = (4 - (len(bin_chunks) % 4)) % 4
        if bin_pad:
            bin_chunks.extend(b"\x00" * bin_pad)

        gltf = {
            "asset": {
                "version": "2.0",
                "generator": "ChristmasWonderland-NordicLuxuryGLB-2.0",
                "copyright": "CC0 1.0 Universal",
            },
            "scene": 0,
            "scenes": [{"name": self.name, "nodes": [0]}],
            "nodes": [{"name": self.name, "mesh": 0}],
            "meshes": [{"name": self.name, "primitives": gltf_primitives}],
            "materials": [m.to_gltf() for m in self.materials],
            "buffers": [{"byteLength": len(bin_chunks)}],
            "bufferViews": buffer_views,
            "accessors": accessors,
        }

        json_raw = json.dumps(gltf, separators=(",", ":"), ensure_ascii=True).encode("utf-8")
        json_pad = (4 - (len(json_raw) % 4)) % 4
        json_bytes = json_raw + (b" " * json_pad)

        total_length = 12 + 8 + len(json_bytes) + 8 + len(bin_chunks)
        os.makedirs(os.path.dirname(filepath), exist_ok=True)
        with open(filepath, "wb") as f:
            f.write(struct.pack("<4sII", b"glTF", 2, total_length))
            f.write(struct.pack("<I4s", len(json_bytes), b"JSON"))
            f.write(json_bytes)
            f.write(struct.pack("<I4s", len(bin_chunks), b"BIN\x00"))
            f.write(bin_chunks)

        return total_verts, total_tris


# ---------------------------------------------------------------------------
# V2 Luxury Nordic Winter PBR Material Palette (sRGB->Linear accurate)
# ---------------------------------------------------------------------------

# Deep Nordic Spruce Greens (#1E4335 / #285443 / #346652)
MAT_SPRUCE_DEEP = MaterialSpec("nordic_spruce_deep", hex_rgba("#1E4335"), metallic=0.0, roughness=0.82)
MAT_SPRUCE_MID = MaterialSpec("nordic_spruce_mid", hex_rgba("#285443"), metallic=0.0, roughness=0.78)
MAT_SPRUCE_LIGHT = MaterialSpec("nordic_spruce_light", hex_rgba("#346652"), metallic=0.0, roughness=0.74)

# Matte Powdery Snow & Frosted Ice
MAT_SNOW_MATTE = MaterialSpec("snow_matte_nordic", hex_rgba("#EAEFF5"), metallic=0.0, roughness=0.84)
MAT_SNOW_DUST = MaterialSpec("snow_frost_dust", hex_rgba("#DCE7F2"), metallic=0.04, roughness=0.68)
MAT_ICE_CRYSTAL = MaterialSpec(
    "ice_crystal_frosted",
    hex_rgba("#CFE4F5", 0.42),
    metallic=0.14,
    roughness=0.12,
    emissive=hex_rgb("#7FB8DC", 0.16),
    alpha_mode="BLEND",
    double_sided=True,
)
MAT_ICE_RIM = MaterialSpec(
    "ice_glass_bevel_rim",
    hex_rgba("#D6E8F6", 0.34),
    metallic=0.12,
    roughness=0.09,
    alpha_mode="BLEND",
    double_sided=True,
)

# Architectural Dark Walnut, Alpine Cedar & Slate
MAT_WALNUT_DARK = MaterialSpec("dark_walnut_arch", hex_rgba("#2B1D17"), metallic=0.05, roughness=0.34)
MAT_WOOD_TRUNK = MaterialSpec("nordic_cedar_trunk", hex_rgba("#3D291E"), metallic=0.0, roughness=0.88)
MAT_CABIN_TIMBER = MaterialSpec("scandi_alpine_wood", hex_rgba("#5C4131"), metallic=0.0, roughness=0.80)
MAT_CABIN_ROOF_SLATE = MaterialSpec("nordic_roof_slate", hex_rgba("#2E3740"), metallic=0.08, roughness=0.72)
MAT_STONE_CHIMNEY = MaterialSpec("fjord_stone", hex_rgba("#6E7276"), metallic=0.0, roughness=0.90)

# Brushed Champagne Gold & Frosted Crystal Silver
MAT_CHAMPAGNE_GOLD = MaterialSpec("champagne_gold_brushed", hex_rgba("#D8BE8A"), metallic=0.88, roughness=0.28)
MAT_CHAMPAGNE_GLOW = MaterialSpec(
    "champagne_gold_luminous",
    hex_rgba("#E8D09A"),
    metallic=0.72,
    roughness=0.24,
    emissive=hex_rgb("#E8C476", 0.65),
)
MAT_PEARL_CORE = MaterialSpec(
    "warm_pearl_core",
    hex_rgba("#FAF3E0"),
    metallic=0.18,
    roughness=0.18,
    emissive=hex_rgb("#FCE8B8", 0.85),
)
MAT_CRYSTAL_SILVER = MaterialSpec("frosted_crystal_silver", hex_rgba("#CBD6E0"), metallic=0.84, roughness=0.26)

# Muted Luxury Festive Accents (Velvet Burgundy, Warm Ivory, Soft Amber Candlelight)
MAT_BURGUNDY_VELVET = MaterialSpec("velvet_burgundy", hex_rgba("#6E1B26"), metallic=0.04, roughness=0.62)
MAT_BURGUNDY_GLOSS = MaterialSpec("lacquer_burgundy", hex_rgba("#7C1924"), metallic=0.52, roughness=0.22)
MAT_WARM_IVORY = MaterialSpec("warm_ivory_cream", hex_rgba("#EFEAE0"), metallic=0.04, roughness=0.32)
MAT_PINE_VELVET_WRAP = MaterialSpec("velvet_spruce_wrap", hex_rgba("#1F4B3B"), metallic=0.12, roughness=0.46)
MAT_SACK_LINEN = MaterialSpec("nordic_linen_sack", hex_rgba("#8C745B"), metallic=0.0, roughness=0.88)
MAT_CARROT_MUTED = MaterialSpec("terracotta_carrot", hex_rgba("#C46336"), metallic=0.0, roughness=0.66)
MAT_CHARCOAL_WOOL = MaterialSpec("charcoal_wool", hex_rgba("#22252A"), metallic=0.04, roughness=0.80)

# Soft Emissive Micro-Lights & Frosted Window Glow (gentle, never cartoon neon)
MAT_MICRO_CHAMPAGNE = MaterialSpec(
    "micro_light_champagne",
    hex_rgba("#F7E2B2"),
    metallic=0.1,
    roughness=0.22,
    emissive=hex_rgb("#F4CF82", 0.86),
)
MAT_MICRO_PEARL = MaterialSpec(
    "micro_light_pearl",
    hex_rgba("#FFF5DC"),
    metallic=0.1,
    roughness=0.20,
    emissive=hex_rgb("#FFE8B8", 0.78),
)
MAT_WINDOW_FROSTED_AMBER = MaterialSpec(
    "window_frosted_amber",
    hex_rgba("#F4CF88"),
    metallic=0.0,
    roughness=0.30,
    emissive=hex_rgb("#EAA952", 0.78),
)
MAT_IMP_ICE_EYE = MaterialSpec(
    "glacial_ice_eye",
    hex_rgba("#9EE6F5"),
    metallic=0.08,
    roughness=0.16,
    emissive=hex_rgb("#6FD6EC", 0.72),
)

# Virtual Sanctuary 360° Nordic Aurora Environment Materials (self-luminous twilight bands)
MAT_SKY_ZENITH = MaterialSpec(
    "sanctuary_sky_zenith",
    hex_rgba("#091124"),
    metallic=0.0,
    roughness=1.0,
    emissive=hex_rgb("#132346", 0.48),
    double_sided=True,
)
MAT_SKY_UPPER = MaterialSpec(
    "sanctuary_sky_upper",
    hex_rgba("#10203E"),
    metallic=0.0,
    roughness=1.0,
    emissive=hex_rgb("#1D3964", 0.55),
    double_sided=True,
)
MAT_SKY_MID = MaterialSpec(
    "sanctuary_sky_mid",
    hex_rgba("#183454"),
    metallic=0.0,
    roughness=1.0,
    emissive=hex_rgb("#265676", 0.58),
    double_sided=True,
)
MAT_SKY_HORIZON = MaterialSpec(
    "sanctuary_sky_horizon",
    hex_rgba("#274666"),
    metallic=0.0,
    roughness=1.0,
    emissive=hex_rgb("#3C6586", 0.62),
    double_sided=True,
)
MAT_AURORA_EMERALD = MaterialSpec(
    "sanctuary_aurora_emerald",
    hex_rgba("#3FD1A8", 0.42),
    metallic=0.0,
    roughness=0.9,
    emissive=hex_rgb("#38C89E", 0.72),
    alpha_mode="BLEND",
    double_sided=True,
)
MAT_AURORA_VIOLET = MaterialSpec(
    "sanctuary_aurora_violet",
    hex_rgba("#6A92E8", 0.32),
    metallic=0.0,
    roughness=0.9,
    emissive=hex_rgb("#5D84DC", 0.62),
    alpha_mode="BLEND",
    double_sided=True,
)
MAT_SKY_STAR = MaterialSpec(
    "sanctuary_star_glint",
    hex_rgba("#F2F7FF"),
    metallic=0.0,
    roughness=0.2,
    emissive=hex_rgb("#E8F2FF", 0.92),
)
MAT_HORIZON_PINE = MaterialSpec(
    "sanctuary_horizon_pine",
    hex_rgba("#14282E"),
    metallic=0.0,
    roughness=0.92,
    emissive=hex_rgb("#17313A", 0.36),
)
MAT_HORIZON_PINE_SNOW = MaterialSpec(
    "sanctuary_horizon_pine_snow",
    hex_rgba("#B6CBE0"),
    metallic=0.0,
    roughness=0.88,
    emissive=hex_rgb("#587594", 0.42),
)
MAT_SANCTUARY_SNOW_FLOOR = MaterialSpec(
    "sanctuary_snow_floor",
    hex_rgba("#DCE7F2"),
    metallic=0.0,
    roughness=0.88,
    emissive=hex_rgb("#486280", 0.34),
)


# ---------------------------------------------------------------------------
# 13 Procedural V2 Luxury Nordic Christmas Models
# ---------------------------------------------------------------------------

def build_christmas_tree() -> MeshBuilder:
    """0.45m luxury Nordic spruce tree (#1E4335/#285443/#346652) with frosted snow dust & champagne micro-lights."""
    mb = MeshBuilder("christmas_tree")
    m_trunk = mb.mat(MAT_WOOD_TRUNK)
    m_sp_d = mb.mat(MAT_SPRUCE_DEEP)
    m_sp_m = mb.mat(MAT_SPRUCE_MID)
    m_sp_l = mb.mat(MAT_SPRUCE_LIGHT)
    m_snow = mb.mat(MAT_SNOW_DUST)
    m_champ = mb.mat(MAT_MICRO_CHAMPAGNE)
    m_pearl = mb.mat(MAT_MICRO_PEARL)

    # Slender architectural cedar trunk (y = 0.0 -> 0.11)
    mb.add_frustum(m_trunk, r_bottom=0.032, r_top=0.020, height=0.11, segs=12, pos=(0.0, 0.0, 0.0))

    # 6 refined layered Nordic spruce bough tiers up to y = 0.451
    tiers = [
        # (y_base, height, r_bot, r_top, mat, lobes, phase)
        (0.068, 0.118, 0.184, 0.062, m_sp_d, 9, 0.00),
        (0.138, 0.106, 0.156, 0.052, m_sp_m, 9, 0.35),
        (0.204, 0.098, 0.128, 0.042, m_sp_l, 8, 0.72),
        (0.266, 0.088, 0.100, 0.032, m_sp_d, 8, 1.08),
        (0.324, 0.078, 0.074, 0.020, m_sp_m, 7, 1.44),
        (0.376, 0.075, 0.048, 0.000, m_sp_l, 6, 1.80),
    ]
    for yb, h, rb, rt, mat_i, lobes, phase in tiers:
        mb.add_frustum(
            mat_i,
            r_bottom=rb,
            r_top=rt,
            height=h,
            segs=lobes * 2,
            pos=(0.0, yb, 0.0),
            cap_bottom=True,
            cap_top=(rt > 0.0),
            smooth_sides=False,
            scallop_amp=0.11,
            scallop_freq=lobes,
            scallop_phase=phase,
            y_wave_amp=0.006,
        )
        # Delicate frosted snow dusting hugging the outer upper bough edge
        snow_y = yb + h * 0.56
        snow_h = h * 0.45
        snow_rb = rb * 0.52
        snow_rt = rt * 1.02 if rt > 0.0 else 0.0
        mb.add_frustum(
            m_snow,
            r_bottom=snow_rb,
            r_top=snow_rt,
            height=snow_h,
            segs=lobes * 2,
            pos=(0.0, snow_y, 0.0),
            cap_bottom=False,
            cap_top=False,
            smooth_sides=False,
            scallop_amp=0.13,
            scallop_freq=lobes,
            scallop_phase=phase + 0.12,
            y_wave_amp=0.004,
        )

    # 26 refined warm champagne & pearl micro-lights spiraling delicately around the boughs
    n_lights = 26
    for i in range(n_lights):
        t = i / (n_lights - 1)
        y = 0.088 + t * 0.322
        r = 0.172 * (1.0 - t * 0.80) + 0.006
        ang = t * 4.8 * math.pi + 0.35
        px = r * math.sin(ang)
        pz = r * math.cos(ang)
        m_light = m_champ if (i % 3 != 0) else m_pearl
        mb.add_sphere(m_light, radius=0.0052, lat_segs=4, lon_segs=6, pos=(px, y, pz))

    return mb


def build_snow_globe_base() -> MeshBuilder:
    """Minimalist architectural dark-walnut plinth + brushed champagne-gold bevel rim + matte snow mound."""
    mb = MeshBuilder("snow_globe_base")
    m_walnut = mb.mat(MAT_WALNUT_DARK)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)
    m_snow = mb.mat(MAT_SNOW_MATTE)
    m_ice = mb.mat(MAT_ICE_RIM)

    # Clean architectural stepped dark-walnut pedestal (y = 0.0 .. 0.072)
    wood_profile = [
        (0.278, 0.000),
        (0.280, 0.008),
        (0.266, 0.014),
        (0.252, 0.018),
        (0.250, 0.062),
        (0.258, 0.068),
        (0.252, 0.072),
    ]
    mb.add_lathe(m_walnut, wood_profile, segs=36, smooth=True, cap_bottom=True, cap_top=True)

    # Crisp brushed champagne-gold bevel trim collars
    mb.add_torus(m_gold, major_r=0.276, minor_r=0.0042, major_segs=36, minor_segs=8, pos=(0.0, 0.009, 0.0))
    mb.add_torus(m_gold, major_r=0.256, minor_r=0.0056, major_segs=36, minor_segs=8, pos=(0.0, 0.069, 0.0))

    # Minimalist inset brushed-gold front plaque (+Z)
    mb.add_box(m_gold, (0.088, 0.018, 0.005), pos=(0.0, 0.039, 0.251))

    # Serene soft matte Nordic snow mound (y = 0.070 .. 0.092)
    snow_profile = [
        (0.248, 0.070),
        (0.240, 0.079),
        (0.200, 0.087),
        (0.135, 0.091),
        (0.060, 0.092),
        (0.002, 0.092),
    ]
    mb.add_lathe(m_snow, snow_profile, segs=30, smooth=True, cap_bottom=False, cap_top=True)

    # Subtle wind-swept snow contours around perimeter
    drifts = [
        (0.145, 0.081, 0.095, (0.064, 0.015, 0.048)),
        (-0.132, 0.080, -0.092, (0.058, 0.014, 0.052)),
        (-0.148, 0.079, 0.105, (0.048, 0.012, 0.044)),
    ]
    for dx, dy, dz, sc in drifts:
        mb.add_sphere(m_snow, radius=1.0, lat_segs=6, lon_segs=10, pos=(dx, dy, dz), scale=sc)

    # Sleek translucent frosted crystal rim collar (open top for unobstructed hand interaction)
    ice_profile = [
        (0.252, 0.072),
        (0.263, 0.092),
        (0.267, 0.111),
        (0.262, 0.114),
        (0.258, 0.094),
        (0.247, 0.074),
    ]
    mb.add_lathe(m_ice, ice_profile, segs=36, smooth=True, cap_bottom=False, cap_top=False)

    return mb


def build_snow_cabin() -> MeshBuilder:
    """Refined Scandinavian alpine wood chalet with soft amber frosted-glass glow & thick snow eaves."""
    mb = MeshBuilder("snow_cabin")
    m_wall = mb.mat(MAT_CABIN_TIMBER)
    m_beam = mb.mat(MAT_WALNUT_DARK)
    m_roof = mb.mat(MAT_CABIN_ROOF_SLATE)
    m_snow = mb.mat(MAT_SNOW_MATTE)
    m_win = mb.mat(MAT_WINDOW_FROSTED_AMBER)
    m_stone = mb.mat(MAT_STONE_CHIMNEY)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)

    w, h, d = 0.106, 0.062, 0.088
    mb.add_box(m_wall, (w, h, d), pos=(0.0, h * 0.5, 0.0))
    mb.add_box(m_stone, (w + 0.008, 0.010, d + 0.008), pos=(0.0, 0.005, 0.0))
    for sx in (-1, 1):
        for sz in (-1, 1):
            mb.add_box(m_beam, (0.010, h + 0.002, 0.010), pos=(sx * (w * 0.5 - 0.002), h * 0.5, sz * (d * 0.5 - 0.002)))

    ridge_y = h + 0.050
    hw, hd = w * 0.5, d * 0.5
    mb.add_triangle_flat(m_wall, (-hw, h, hd), (hw, h, hd), (0.0, ridge_y, hd))
    mb.add_triangle_flat(m_wall, (hw, h, -hd), (-hw, h, -hd), (0.0, ridge_y, -hd))

    # Steep Nordic slate A-frame roof + thick architectural snow eaves
    slope_len = math.hypot(hw + 0.018, ridge_y - h + 0.007)
    slope_ang = math.atan2(ridge_y - h, hw)
    roof_d = d + 0.026
    mb.add_box(m_roof, (slope_len, 0.009, roof_d), pos=((hw + 0.005) * 0.5, (h + ridge_y) * 0.5, 0.0), rot=(0.0, 0.0, -slope_ang))
    mb.add_box(m_roof, (slope_len, 0.009, roof_d), pos=(-(hw + 0.005) * 0.5, (h + ridge_y) * 0.5, 0.0), rot=(0.0, 0.0, slope_ang))

    mb.add_box(m_snow, (slope_len + 0.005, 0.012, roof_d + 0.005), pos=((hw + 0.005) * 0.5 + 0.003, (h + ridge_y) * 0.5 + 0.009, 0.0), rot=(0.0, 0.0, -slope_ang))
    mb.add_box(m_snow, (slope_len + 0.005, 0.012, roof_d + 0.005), pos=(-(hw + 0.005) * 0.5 - 0.003, (h + ridge_y) * 0.5 + 0.009, 0.0), rot=(0.0, 0.0, slope_ang))
    mb.add_frustum(m_snow, 0.0095, 0.0095, roof_d + 0.007, segs=8, pos=(0.0, ridge_y + 0.010, -(roof_d + 0.007) * 0.5), rot=(math.pi * 0.5, 0.0, 0.0))

    # Fjord-stone chimney + soft snow cap + gentle stylized smoke wisps
    mb.add_box(m_stone, (0.018, 0.044, 0.018), pos=(0.027, h + 0.036, -0.016))
    mb.add_box(m_snow, (0.022, 0.006, 0.022), pos=(0.027, h + 0.059, -0.016))
    mb.add_sphere(m_snow, 0.0075, lat_segs=6, lon_segs=8, pos=(0.029, h + 0.072, -0.016))
    mb.add_sphere(m_snow, 0.010, lat_segs=6, lon_segs=8, pos=(0.034, h + 0.087, -0.014))

    # Dark-walnut front door with champagne-gold handle
    mb.add_box(m_beam, (0.023, 0.036, 0.005), pos=(0.0, 0.023, hd + 0.001))
    mb.add_sphere(m_gold, 0.0022, lat_segs=5, lon_segs=6, pos=(0.007, 0.022, hd + 0.0042))

    # Warm frosted-amber mullioned windows
    def add_window(wx: float, wy: float, wz: float, rw: float, rh: float, rot_y_ang: float) -> None:
        mb.add_box(m_beam, (rw + 0.005, rh + 0.005, 0.004), pos=(wx, wy, wz), rot=(0.0, rot_y_ang, 0.0))
        off_x = math.sin(rot_y_ang) * 0.0012
        off_z = math.cos(rot_y_ang) * 0.0012
        mb.add_box(m_win, (rw, rh, 0.003), pos=(wx + off_x, wy, wz + off_z), rot=(0.0, rot_y_ang, 0.0))
        off_x2 = math.sin(rot_y_ang) * 0.0022
        off_z2 = math.cos(rot_y_ang) * 0.0022
        mb.add_box(m_beam, (0.002, rh, 0.002), pos=(wx + off_x2, wy, wz + off_z2), rot=(0.0, rot_y_ang, 0.0))
        mb.add_box(m_beam, (rw, 0.002, 0.002), pos=(wx + off_x2, wy, wz + off_z2), rot=(0.0, rot_y_ang, 0.0))

    add_window(-0.031, 0.033, hd + 0.001, 0.018, 0.019, 0.0)
    add_window(0.031, 0.033, hd + 0.001, 0.018, 0.019, 0.0)
    add_window(0.0, h + 0.020, hd + 0.001, 0.015, 0.015, 0.0)
    add_window(hw + 0.001, 0.034, 0.0, 0.022, 0.018, math.pi * 0.5)
    add_window(-hw - 0.001, 0.034, 0.0, 0.022, 0.018, -math.pi * 0.5)

    return mb


def build_ornament_bauble() -> MeshBuilder:
    """Luxury lacquer-burgundy sphere with brushed champagne-gold filigree band & frosted silver accents."""
    mb = MeshBuilder("ornament_bauble")
    m_burg = mb.mat(MAT_BURGUNDY_GLOSS)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)
    m_silver = mb.mat(MAT_CRYSTAL_SILVER)

    mb.add_sphere(m_burg, radius=0.026, lat_segs=14, lon_segs=20, pos=(0.0, 0.0, 0.0))
    mb.add_torus(m_gold, major_r=0.0258, minor_r=0.0020, major_segs=24, minor_segs=8, pos=(0.0, 0.0, 0.0))
    for i in range(8):
        ang = 2.0 * math.pi * i / 8
        mb.add_sphere(m_silver, radius=0.0026, lat_segs=5, lon_segs=6, pos=(0.0268 * math.sin(ang), 0.0, 0.0268 * math.cos(ang)))

    mb.add_frustum(m_gold, r_bottom=0.0092, r_top=0.0068, height=0.0088, segs=12, pos=(0.0, 0.023, 0.0), smooth_sides=False)
    mb.add_torus(m_gold, major_r=0.0082, minor_r=0.0016, major_segs=16, minor_segs=6, pos=(0.0, 0.024, 0.0))
    mb.add_torus(m_gold, major_r=0.0052, minor_r=0.0011, major_segs=16, minor_segs=6, pos=(0.0, 0.036, 0.0), rot=(math.pi * 0.5, 0.0, 0.0))

    return mb


def build_ornament_star() -> MeshBuilder:
    """Champagne-gold sculptural faceted 5-pointed star charm with warm luminous pearl heart."""
    mb = MeshBuilder("ornament_star")
    m_gold_glow = mb.mat(MAT_CHAMPAGNE_GLOW)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)
    m_pearl = mb.mat(MAT_PEARL_CORE)

    mb.add_star3d(m_gold_glow, points=5, r_outer=0.029, r_inner=0.0122, depth=0.015, pos=(0.0, 0.0, 0.0))
    mb.add_star3d(m_pearl, points=5, r_outer=0.0135, r_inner=0.0062, depth=0.0175, pos=(0.0, 0.0, 0.0))
    mb.add_torus(m_gold, major_r=0.0044, minor_r=0.0011, major_segs=14, minor_segs=6, pos=(0.0, 0.031, 0.0), rot=(math.pi * 0.5, 0.0, 0.0))

    return mb


def build_ornament_candy_cane() -> MeshBuilder:
    """Muted burgundy & warm-ivory peppermint candy cane with deep-spruce & champagne bow."""
    mb = MeshBuilder("ornament_candy_cane")
    m_burg = mb.mat(MAT_BURGUNDY_GLOSS)
    m_ivory = mb.mat(MAT_WARM_IVORY)
    m_spruce = mb.mat(MAT_PINE_VELVET_WRAP)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)

    pts: List[Vec3] = []
    n_stem = 8
    for i in range(n_stem):
        y = -0.032 + (0.046 * i / n_stem)
        pts.append((-0.009, y, 0.0))
    n_arc = 10
    for i in range(n_arc + 1):
        ang = math.pi - math.pi * i / n_arc
        pts.append((0.003 + 0.012 * math.cos(ang), 0.014 + 0.012 * math.sin(ang), 0.0))
    pts.append((0.015, 0.008, 0.0))

    r_cane = 0.0052
    for i in range(len(pts) - 1):
        mat_i = m_burg if (i % 2 == 0) else m_ivory
        mb.add_tube(mat_i, [pts[i], pts[i + 1]], [r_cane, r_cane], radial_segs=10, cap_start=(i == 0), cap_end=(i == len(pts) - 2), smooth=True)

    mb.add_sphere(m_gold, 0.0034, lat_segs=5, lon_segs=7, pos=(-0.009, 0.004, 0.005))
    mb.add_torus(m_spruce, major_r=0.0058, minor_r=0.0021, major_segs=12, minor_segs=6, pos=(-0.015, 0.005, 0.0055), rot=(math.pi * 0.5, 0.25, 0.2), scale=(1.2, 0.85, 0.7))
    mb.add_torus(m_spruce, major_r=0.0058, minor_r=0.0021, major_segs=12, minor_segs=6, pos=(-0.003, 0.005, 0.0055), rot=(math.pi * 0.5, -0.25, -0.2), scale=(1.2, 0.85, 0.7))

    return mb


def build_ornament_snowman() -> MeshBuilder:
    """Refined Nordic porcelain-matte miniature snowman with velvet burgundy scarf & charcoal wool top hat."""
    mb = MeshBuilder("ornament_snowman")
    m_snow = mb.mat(MAT_SNOW_MATTE)
    m_carrot = mb.mat(MAT_CARROT_MUTED)
    m_wool = mb.mat(MAT_CHARCOAL_WOOL)
    m_burg = mb.mat(MAT_BURGUNDY_VELVET)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)
    m_wood = mb.mat(MAT_WOOD_TRUNK)

    mb.add_sphere(m_snow, 0.019, lat_segs=10, lon_segs=14, pos=(0.0, -0.016, 0.0), scale=(1.0, 0.92, 1.0))
    mb.add_sphere(m_snow, 0.0145, lat_segs=10, lon_segs=14, pos=(0.0, 0.004, 0.0), scale=(1.0, 0.95, 1.0))
    mb.add_sphere(m_snow, 0.0115, lat_segs=10, lon_segs=14, pos=(0.0, 0.021, 0.0))

    mb.add_torus(m_burg, major_r=0.0104, minor_r=0.0031, major_segs=16, minor_segs=7, pos=(0.0, 0.013, 0.0))
    mb.add_box(m_burg, (0.0058, 0.015, 0.003), pos=(0.009, 0.005, 0.0095), rot=(0.25, -0.2, 0.18))

    mb.add_frustum(m_carrot, r_bottom=0.0024, r_top=0.0, height=0.0105, segs=8, pos=(0.0, 0.021, 0.0105), rot=(math.pi * 0.5, 0.0, 0.0))

    mb.add_sphere(m_wool, 0.0017, lat_segs=5, lon_segs=6, pos=(-0.0042, 0.0245, 0.010))
    mb.add_sphere(m_wool, 0.0017, lat_segs=5, lon_segs=6, pos=(0.0042, 0.0245, 0.010))
    for by, bz in ((0.007, 0.0138), (0.001, 0.0142), (-0.012, 0.0182)):
        mb.add_sphere(m_gold, 0.0018, lat_segs=5, lon_segs=6, pos=(0.0, by, bz))

    mb.add_frustum(m_wood, 0.0015, 0.0009, 0.018, segs=6, pos=(0.012, 0.005, 0.0), rot=(0.0, 0.0, -1.15))
    mb.add_frustum(m_wood, 0.0015, 0.0009, 0.018, segs=6, pos=(-0.012, 0.005, 0.0), rot=(0.0, 0.0, 1.15))

    hat_rot = (0.08, 0.0, -0.14)
    mb.add_frustum(m_wool, 0.0138, 0.0138, 0.0026, segs=14, pos=(0.001, 0.0295, 0.0), rot=hat_rot)
    mb.add_frustum(m_wool, 0.0090, 0.0100, 0.0128, segs=14, pos=(0.0015, 0.032, 0.0), rot=hat_rot)
    mb.add_frustum(m_burg, 0.0094, 0.0096, 0.0030, segs=14, pos=(0.0013, 0.0325, 0.0), rot=hat_rot)
    mb.add_torus(m_gold, major_r=0.0035, minor_r=0.0009, major_segs=12, minor_segs=6, pos=(0.0035, 0.047, 0.0), rot=(math.pi * 0.5, 0.0, -0.14))

    return mb


def build_gift_box() -> MeshBuilder:
    """Luxury velvet-burgundy & Nordic-spruce wrapped gift box with brushed champagne-gold satin ribbon."""
    mb = MeshBuilder("gift_box")
    m_wrap = mb.mat(MAT_BURGUNDY_VELVET)
    m_lid = mb.mat(MAT_PINE_VELVET_WRAP)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)

    mb.add_box(m_wrap, (0.062, 0.052, 0.062), pos=(0.0, 0.026, 0.0))
    mb.add_box(m_lid, (0.068, 0.016, 0.068), pos=(0.0, 0.058, 0.0))

    mb.add_box(m_gold, (0.011, 0.054, 0.0645), pos=(0.0, 0.027, 0.0))
    mb.add_box(m_gold, (0.0645, 0.054, 0.011), pos=(0.0, 0.027, 0.0))
    mb.add_box(m_gold, (0.012, 0.0185, 0.0705), pos=(0.0, 0.0585, 0.0))
    mb.add_box(m_gold, (0.0705, 0.0185, 0.012), pos=(0.0, 0.0585, 0.0))

    mb.add_sphere(m_gold, 0.0064, lat_segs=6, lon_segs=8, pos=(0.0, 0.071, 0.0))
    for i in range(4):
        ang = math.pi * 0.25 + i * math.pi * 0.5
        bx = 0.0125 * math.sin(ang)
        bz = 0.0125 * math.cos(ang)
        mb.add_torus(
            m_gold,
            major_r=0.0098,
            minor_r=0.0030,
            major_segs=14,
            minor_segs=6,
            pos=(bx, 0.0755, bz),
            rot=(0.45, ang, 0.0),
            scale=(0.75, 1.15, 1.0),
        )

    return mb


def build_snow_imp() -> MeshBuilder:
    """Clean sculptural frosted-snow sprite with soft glacial-cyan glowing eyes & burgundy Nordic beanie."""
    mb = MeshBuilder("snow_imp")
    m_frost = mb.mat(MAT_SNOW_DUST)
    m_snow = mb.mat(MAT_SNOW_MATTE)
    m_eye = mb.mat(MAT_IMP_ICE_EYE)
    m_wool = mb.mat(MAT_CHARCOAL_WOOL)
    m_burg = mb.mat(MAT_BURGUNDY_VELVET)

    mb.add_sphere(m_frost, radius=0.034, lat_segs=12, lon_segs=18, pos=(0.0, 0.034, 0.0), scale=(1.02, 0.96, 1.0))
    mb.add_sphere(m_snow, 0.0105, lat_segs=6, lon_segs=8, pos=(-0.0145, 0.008, 0.010), scale=(1.0, 0.7, 1.25))
    mb.add_sphere(m_snow, 0.0105, lat_segs=6, lon_segs=8, pos=(0.0145, 0.008, 0.010), scale=(1.0, 0.7, 1.25))
    mb.add_sphere(m_frost, 0.0095, lat_segs=6, lon_segs=8, pos=(-0.037, 0.040, 0.006), scale=(1.18, 0.85, 0.85))
    mb.add_sphere(m_frost, 0.0095, lat_segs=6, lon_segs=8, pos=(0.037, 0.040, 0.006), scale=(1.18, 0.85, 0.85))

    mb.add_sphere(m_eye, 0.0058, lat_segs=6, lon_segs=8, pos=(-0.012, 0.042, 0.030), scale=(1.08, 0.82, 0.65))
    mb.add_sphere(m_eye, 0.0058, lat_segs=6, lon_segs=8, pos=(0.012, 0.042, 0.030), scale=(1.08, 0.82, 0.65))
    mb.add_box(m_wool, (0.012, 0.0028, 0.0038), pos=(-0.012, 0.0485, 0.0315), rot=(0.0, 0.18, -0.26))
    mb.add_box(m_wool, (0.012, 0.0028, 0.0038), pos=(0.012, 0.0485, 0.0315), rot=(0.0, -0.18, 0.26))
    for gx, gy in ((-0.0085, 0.0285), (-0.0028, 0.0265), (0.0028, 0.0265), (0.0085, 0.0285)):
        mb.add_sphere(m_wool, 0.0021, lat_segs=5, lon_segs=6, pos=(gx, gy, 0.033))

    mb.add_torus(m_snow, major_r=0.0255, minor_r=0.0064, major_segs=18, minor_segs=7, pos=(0.0, 0.058, -0.002), rot=(-0.18, 0.0, 0.0))
    hat_pts = [
        (0.0, 0.060, -0.002),
        (0.002, 0.073, -0.006),
        (0.008, 0.084, -0.014),
        (0.018, 0.088, -0.022),
    ]
    mb.add_tube(m_burg, hat_pts, [0.0245, 0.0175, 0.0098, 0.004], radial_segs=14, cap_start=False, cap_end=True)
    mb.add_sphere(m_snow, 0.0084, lat_segs=7, lon_segs=10, pos=(0.020, 0.089, -0.024))

    return mb


def build_santa_sleigh() -> MeshBuilder:
    """Sleek wine-crimson & brushed champagne-gold Nordic sleigh with warm lantern & linen gift sack."""
    mb = MeshBuilder("santa_sleigh")
    m_burg = mb.mat(MAT_BURGUNDY_GLOSS)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)
    m_lantern = mb.mat(MAT_CHAMPAGNE_GLOW)
    m_spruce = mb.mat(MAT_PINE_VELVET_WRAP)
    m_sack = mb.mat(MAT_SACK_LINEN)
    m_ivory = mb.mat(MAT_WARM_IVORY)

    runner_curve = [
        (0.0, 0.010, -0.072),
        (0.0, 0.005, -0.055),
        (0.0, 0.004, 0.000),
        (0.0, 0.005, 0.052),
        (0.0, 0.018, 0.072),
        (0.0, 0.034, 0.078),
        (0.0, 0.040, 0.068),
    ]
    for sx in (-0.031, 0.031):
        r_pts = [(sx, p[1], p[2]) for p in runner_curve]
        mb.add_tube(m_gold, r_pts, [0.0030] * len(r_pts), radial_segs=8)
        for sz in (-0.036, 0.028):
            mb.add_frustum(m_gold, 0.0026, 0.0026, 0.020, segs=6, pos=(sx, 0.006, sz))

    mb.add_box(m_gold, (0.064, 0.0038, 0.0048), pos=(0.0, 0.014, -0.036))
    mb.add_box(m_gold, (0.064, 0.0038, 0.0048), pos=(0.0, 0.014, 0.028))

    mb.add_box(m_burg, (0.066, 0.010, 0.112), pos=(0.0, 0.026, -0.004))
    for sx in (-0.033, 0.033):
        mb.add_box(m_burg, (0.007, 0.028, 0.106), pos=(sx, 0.042, -0.004))
        mb.add_box(m_gold, (0.009, 0.0045, 0.110), pos=(sx, 0.057, -0.004))
    mb.add_box(m_burg, (0.068, 0.034, 0.009), pos=(0.0, 0.043, 0.053), rot=(0.35, 0.0, 0.0))
    mb.add_box(m_gold, (0.072, 0.0055, 0.011), pos=(0.0, 0.059, 0.059), rot=(0.35, 0.0, 0.0))
    mb.add_box(m_burg, (0.070, 0.048, 0.009), pos=(0.0, 0.052, -0.058), rot=(-0.22, 0.0, 0.0))
    mb.add_torus(m_gold, major_r=0.034, minor_r=0.0036, major_segs=18, minor_segs=6, pos=(0.0, 0.075, -0.063), rot=(math.pi * 0.5 - 0.22, 0.0, 0.0), arc=math.pi)

    mb.add_box(m_spruce, (0.058, 0.014, 0.036), pos=(0.0, 0.036, 0.012))
    mb.add_sphere(m_lantern, 0.0078, lat_segs=7, lon_segs=10, pos=(0.0, 0.050, 0.066))

    mb.add_sphere(m_sack, 0.026, lat_segs=9, lon_segs=12, pos=(0.0, 0.056, -0.026), scale=(1.05, 1.15, 0.92))
    mb.add_box(m_spruce, (0.018, 0.018, 0.018), pos=(-0.014, 0.075, -0.022), rot=(0.2, 0.4, -0.15))
    mb.add_box(m_gold, (0.016, 0.016, 0.016), pos=(0.013, 0.076, -0.030), rot=(-0.25, -0.3, 0.2))
    mb.add_box(m_ivory, (0.013, 0.015, 0.013), pos=(0.001, 0.082, -0.018), rot=(0.15, 0.6, 0.1))

    return mb


def build_golden_topper() -> MeshBuilder:
    """Museum-grade champagne-gold starburst tree topper with frosted silver halo & warm pearl core."""
    mb = MeshBuilder("golden_topper")
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)
    m_gold_glow = mb.mat(MAT_CHAMPAGNE_GLOW)
    m_pearl = mb.mat(MAT_PEARL_CORE)
    m_silver = mb.mat(MAT_CRYSTAL_SILVER)

    mb.add_frustum(m_gold, r_bottom=0.0155, r_top=0.0052, height=0.034, segs=14, pos=(0.0, 0.0, 0.0), cap_bottom=False)
    for k in range(4):
        y = 0.005 + k * 0.008
        r = 0.0145 - k * 0.0025
        mb.add_torus(m_gold, major_r=r, minor_r=0.0016, major_segs=16, minor_segs=6, pos=(0.0, y, 0.0))

    star_y = 0.068
    mb.add_torus(m_silver, major_r=0.036, minor_r=0.0022, major_segs=28, minor_segs=8, pos=(0.0, star_y, 0.0), rot=(math.pi * 0.5, 0.0, 0.0))
    mb.add_star3d(m_gold_glow, points=5, r_outer=0.044, r_inner=0.0175, depth=0.021, pos=(0.0, star_y, 0.0))
    mb.add_star3d(m_gold, points=5, r_outer=0.031, r_inner=0.0115, depth=0.013, pos=(0.0, star_y, 0.0), angle_offset=math.pi / 5.0)
    mb.add_star3d(m_pearl, points=5, r_outer=0.0185, r_inner=0.0080, depth=0.024, pos=(0.0, star_y, 0.0))

    for i in range(5):
        ang = math.pi * 0.5 + math.pi / 5.0 + 2.0 * math.pi * i / 5.0
        mb.add_sphere(m_pearl, 0.0034, lat_segs=5, lon_segs=7, pos=(0.036 * math.cos(ang), star_y + 0.036 * math.sin(ang), 0.0))

    return mb


# --- NEW V2 MODEL 12: Interactive Snowball-Packing Snow Mound ---

def build_snow_mound() -> MeshBuilder:
    """
    Tactile sculptural frosted snow-pile basin (~0.24m diameter, y in [0, 0.14m])
    with architectural walnut/champagne rim, glistening ice crystals & starter snowballs.
    """
    mb = MeshBuilder("snow_mound")
    m_walnut = mb.mat(MAT_WALNUT_DARK)
    m_gold = mb.mat(MAT_CHAMPAGNE_GOLD)
    m_snow = mb.mat(MAT_SNOW_MATTE)
    m_frost = mb.mat(MAT_SNOW_DUST)
    m_ice = mb.mat(MAT_ICE_CRYSTAL)

    # Low sculpted dark-walnut & champagne-gold architectural tray rim (diameter ~0.24m, y=0..0.026)
    tray_profile = [
        (0.114, 0.000),
        (0.120, 0.008),
        (0.118, 0.020),
        (0.112, 0.025),
        (0.104, 0.021),
    ]
    mb.add_lathe(m_walnut, tray_profile, segs=28, smooth=True, cap_bottom=True, cap_top=False)
    mb.add_torus(m_gold, major_r=0.116, minor_r=0.0034, major_segs=28, minor_segs=8, pos=(0.0, 0.023, 0.0))

    # Central heaped powdery snow pile cresting at y ~ 0.128m
    mound_profile = [
        (0.110, 0.018),
        (0.108, 0.038),
        (0.092, 0.068),
        (0.066, 0.098),
        (0.034, 0.120),
        (0.002, 0.128),
    ]
    mb.add_lathe(m_snow, mound_profile, segs=24, smooth=True, cap_bottom=False, cap_top=True)

    # Soft organic secondary snowdrifts hugging the base for natural powdery silhouette
    lobe_specs = [
        (0.056, 0.044, 0.036, (0.048, 0.030, 0.044)),
        (-0.054, 0.048, 0.028, (0.046, 0.034, 0.042)),
        (0.012, 0.052, -0.054, (0.052, 0.038, 0.044)),
        (-0.036, 0.038, -0.042, (0.042, 0.026, 0.038)),
    ]
    for lx, ly, lz, lsc in lobe_specs:
        mb.add_sphere(m_frost, radius=1.0, lat_segs=7, lon_segs=10, pos=(lx, ly, lz), scale=lsc)

    # 2 tactile hand-packed starter snowballs resting on the front-right lip (inviting pinch!)
    mb.add_sphere(m_snow, radius=0.022, lat_segs=8, lon_segs=12, pos=(0.058, 0.040, 0.056))
    mb.add_sphere(m_snow, radius=0.019, lat_segs=8, lon_segs=12, pos=(0.022, 0.037, 0.074))

    # 10 glistening faceted translucent ice crystals emerging cleanly around the snow mound
    crystals = [
        (-0.072, 0.026, 0.052, 0.0085, 0.034, (0.28, 0.4, 0.35)),
        (-0.060, 0.032, 0.062, 0.0062, 0.024, (0.36, 0.9, 0.18)),
        (0.078, 0.024, -0.034, 0.0088, 0.036, (-0.22, -0.5, -0.32)),
        (0.068, 0.030, -0.046, 0.0060, 0.025, (-0.34, 0.2, -0.18)),
        (-0.026, 0.092, -0.018, 0.0072, 0.038, (-0.18, 0.6, 0.20)),
        (0.020, 0.102, 0.010, 0.0065, 0.036, (0.15, -0.4, -0.16)),
        (0.084, 0.024, 0.018, 0.0068, 0.026, (0.12, 0.3, -0.38)),
        (-0.082, 0.024, -0.016, 0.0074, 0.028, (-0.15, -0.7, 0.36)),
    ]
    for cx, cy, cz, cr, ch, crot in crystals:
        mb.add_crystal(m_ice, radius=cr, height=ch, sides=6, pos=(cx, cy, cz), rot=crot)

    return mb


# --- NEW V2 MODEL 13: 360° Nordic Aurora Winter Sanctuary Environment ---

def build_virtual_sanctuary_dome() -> MeshBuilder:
    """
    Seamless inward-facing 360° Nordic Aurora Winter Sanctuary (~9m radius dome):
    - 4 self-luminous twilight sky bands (deep midnight indigo -> boreal teal horizon)
    - 2 undulating translucent Aurora Borealis curtains sweeping overhead
    - 40 delicate crystal star glints across upper hemisphere
    - 28 low-poly frosted Nordic pine-forest horizon silhouettes ringing 360°
    - Serene snow-covered circular floor at y = 0m (dead-flat central 3.5m zone + gentle outer drifts)
    Budget: <= 3,500 tris.
    """
    mb = MeshBuilder("virtual_sanctuary_dome")
    m_zenith = mb.mat(MAT_SKY_ZENITH)
    m_upper = mb.mat(MAT_SKY_UPPER)
    m_mid = mb.mat(MAT_SKY_MID)
    m_horizon = mb.mat(MAT_SKY_HORIZON)
    m_aurora_e = mb.mat(MAT_AURORA_EMERALD)
    m_aurora_v = mb.mat(MAT_AURORA_VIOLET)
    m_star = mb.mat(MAT_SKY_STAR)
    m_pine = mb.mat(MAT_HORIZON_PINE)
    m_pine_snow = mb.mat(MAT_HORIZON_PINE_SNOW)
    m_floor = mb.mat(MAT_SANCTUARY_SNOW_FLOOR)

    R = 9.0
    segs = 28

    def sky_band(mat_idx: int, deg_low: float, deg_high: float, steps: int = 2) -> None:
        prof = []
        for s in range(steps + 1):
            deg = deg_low + (deg_high - deg_low) * (s / steps)
            rad = math.radians(deg)
            r = max(0.01, R * math.cos(rad))
            y = R * math.sin(rad)
            prof.append((r, y))
        mb.add_lathe(
            mat_idx,
            prof,
            segs=segs,
            smooth=True,
            cap_bottom=False,
            cap_top=(deg_high >= 89.5),
            invert_winding=True,  # Inward-facing dome!
        )

    # 1. Seamless 360° inward-facing Nordic twilight sky hemisphere (slightly below y=0 to prevent horizon seams)
    sky_band(m_horizon, -4.0, 16.0, steps=2)
    sky_band(m_mid, 16.0, 38.0, steps=2)
    sky_band(m_upper, 38.0, 64.0, steps=2)
    sky_band(m_zenith, 64.0, 89.8, steps=2)

    # 2. Undulating translucent Aurora Borealis ribbons sweeping across the upper sky
    def add_aurora_ribbon(mat_idx: int, r_base: float, y_base: float, height: float, az_start: float, az_span: float, wave_freq: float, phase: float) -> None:
        n_u = 28
        verts: List[Vec3] = []
        tris: List[Tuple[int, int, int]] = []
        for i in range(n_u + 1):
            t = i / n_u
            az = az_start + az_span * t
            # Organic sinusoidal sway in radius & elevation
            sway_r = 0.55 * math.sin(t * math.pi * wave_freq + phase)
            sway_y = 0.45 * math.cos(t * math.pi * (wave_freq * 0.7) + phase)
            # Taper ribbon height at both ends so curtains fade gracefully into sky
            taper = math.sin(t * math.pi) ** 0.7
            r_cur = r_base + sway_r
            y_lo = y_base + sway_y
            y_hi = y_lo + height * (0.35 + 0.65 * taper)
            r_top = r_cur * 0.88  # Curves gently inward toward zenith
            verts.append((r_cur * math.sin(az), y_lo, r_cur * math.cos(az)))
            verts.append((r_top * math.sin(az), y_hi, r_top * math.cos(az)))
        for i in range(n_u):
            b0, t0 = i * 2, i * 2 + 1
            b1, t1 = (i + 1) * 2, (i + 1) * 2 + 1
            # Inward facing toward origin
            tris.append((b0, t0, t1))
            tris.append((b0, t1, b1))
        mb.add_indexed_mesh(mat_idx, verts, tris, smooth=True)

    add_aurora_ribbon(m_aurora_e, r_base=7.9, y_base=2.8, height=2.5, az_start=-2.4, az_span=4.2, wave_freq=2.5, phase=0.3)
    add_aurora_ribbon(m_aurora_v, r_base=7.5, y_base=3.4, height=2.1, az_start=-1.4, az_span=3.9, wave_freq=2.0, phase=1.7)

    # 3. Crisp starry winter night sky (36 diamond star points distributed cleanly via golden angle)
    golden_ang = 2.399963229728653
    for i in range(36):
        t = (i + 0.5) / 36.0
        elev = math.radians(22.0 + 62.0 * (t ** 0.82))
        az = i * golden_ang
        rs = 8.45
        sx = rs * math.cos(elev) * math.sin(az)
        sy = rs * math.sin(elev)
        sz = rs * math.cos(elev) * math.cos(az)
        # Tiny 4-sided diamond octahedron (8 tris each -> 288 tris total)
        sr = 0.042 if (i % 4 == 0) else 0.028
        mb.add_sphere(m_star, radius=sr, lat_segs=2, lon_segs=4, pos=(sx, sy, sz), smooth=False)

    # 4. Serene snow-covered circular floor at y = 0.0m (flat central 3.5m zone, gentle snowbanks near edge)
    # Build as radial concentric rings facing +Y upward
    radii = [0.0, 1.8, 3.6, 5.8, 7.6, 9.15]
    floor_segs = 32
    f_verts: List[Vec3] = [(0.0, 0.0, 0.0)]
    for ri, rad in enumerate(radii[1:], start=1):
        for j in range(floor_segs):
            th = 2.0 * math.pi * j / floor_segs
            # Dead-flat y=0 in central 3.6m zone; subtle natural snowdrifts along outer ring
            if rad <= 3.7:
                fy = 0.0
            else:
                outer_t = (rad - 3.6) / (9.15 - 3.6)
                fy = 0.28 * (outer_t ** 1.6) + 0.14 * outer_t * math.sin(th * 5.0 + ri * 0.8) + 0.08 * outer_t * math.cos(th * 9.0)
                fy = max(0.0, fy)
            f_verts.append((rad * math.sin(th), fy, rad * math.cos(th)))

    f_tris: List[Tuple[int, int, int]] = []
    # Center fan (facing +Y: center -> ring[i] -> ring[ni] has normal +Y in right-handed Y-up where x=r*sin, z=r*cos)
    for j in range(floor_segs):
        nj = (j + 1) % floor_segs
        f_tris.append((0, 1 + j, 1 + nj))
    # Outer rings
    for r_idx in range(len(radii) - 2):
        row0 = 1 + r_idx * floor_segs
        row1 = row0 + floor_segs
        for j in range(floor_segs):
            nj = (j + 1) % floor_segs
            a, b = row0 + j, row0 + nj
            c, d = row1 + j, row1 + nj
            # Normal +Y: (c - a) is +radial, (b - a) is +theta (+X at th=0 where radial is +Z) -> (+Z)x(+X) = +Y!
            f_tris.append((a, c, d))
            f_tris.append((a, d, b))
    mb.add_indexed_mesh(m_floor, f_verts, f_tris, smooth=True)

    # 5. Subtle Nordic pine-forest horizon silhouette ring (26 varied low-poly frosted firs around r = 7.4..8.4m)
    n_pines = 26
    for i in range(n_pines):
        az = 2.0 * math.pi * i / n_pines + 0.06 * math.sin(i * 3.1)
        dist = 7.55 + 0.65 * math.sin(i * 2.3)
        px = dist * math.sin(az)
        pz = dist * math.cos(az)
        h_scale = 0.82 + 0.48 * (0.5 + 0.5 * math.sin(i * 1.9 + 0.5))
        # Lower pine bough cone
        mb.add_frustum(
            m_pine,
            r_bottom=0.58 * h_scale,
            r_top=0.14 * h_scale,
            height=1.35 * h_scale,
            segs=6,
            pos=(px, 0.05, pz),
            cap_bottom=False,
            cap_top=False,
            smooth_sides=False,
        )
        # Upper frosted snow-dusted pine spire
        mb.add_frustum(
            m_pine_snow,
            r_bottom=0.38 * h_scale,
            r_top=0.0,
            height=1.15 * h_scale,
            segs=6,
            pos=(px, 1.05 * h_scale, pz),
            cap_bottom=False,
            cap_top=False,
            smooth_sides=False,
        )

    return mb


BUILDERS = [
    ("christmas_tree.glb", build_christmas_tree),
    ("snow_globe_base.glb", build_snow_globe_base),
    ("snow_cabin.glb", build_snow_cabin),
    ("ornament_bauble.glb", build_ornament_bauble),
    ("ornament_star.glb", build_ornament_star),
    ("ornament_candy_cane.glb", build_ornament_candy_cane),
    ("ornament_snowman.glb", build_ornament_snowman),
    ("gift_box.glb", build_gift_box),
    ("snow_imp.glb", build_snow_imp),
    ("santa_sleigh.glb", build_santa_sleigh),
    ("golden_topper.glb", build_golden_topper),
    ("snow_mound.glb", build_snow_mound),
    ("virtual_sanctuary_dome.glb", build_virtual_sanctuary_dome),
]


def main() -> None:
    out_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "models")
    os.makedirs(out_dir, exist_ok=True)
    print(f"Generating {len(BUILDERS)} V2 Luxury Nordic PBR glTF 2.0 (.glb) models into {out_dir}")
    print(f"{'Model':<30} {'Verts':>7} {'Tris':>7} {'Bytes':>9}")
    print("-" * 58)
    grand_verts = 0
    grand_tris = 0
    for filename, fn in BUILDERS:
        builder = fn()
        path = os.path.join(out_dir, filename)
        verts, tris = builder.export_glb(path)
        size = os.path.getsize(path)
        grand_verts += verts
        grand_tris += tris
        print(f"{filename:<30} {verts:>7} {tris:>7} {size:>9}")
    print("-" * 58)
    print(f"{'TOTAL':<30} {grand_verts:>7} {grand_tris:>7}")


if __name__ == "__main__":
    main()
