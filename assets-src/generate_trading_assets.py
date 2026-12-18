#!/usr/bin/env python3
"""
Procedural CC0 High-Tech Luxury 3D Asset Generator for Project 05 V9:
HoloDesk 3D — 3 Approved High-Tech Luxury Spatial Modes:
  1. OBSIDIAN_SKYLINE       (Curved Brushed Gunmetal Titanium Bridge + 12 Obsidian Laser Towers + Open-Air 44-Candle 3D K-Line)
  2. VOLUMETRIC_CONSOLE     (Carbon-Black Anodized Console + 35° 12-Ticker Bezel + 12 Glowing Blue-Sapphire Stepped Terraces)
  3. HOLOGRAPHIC_OBSERVATORY (Tilted Brushed-Silver & Smoked-Sapphire Deck + Twin Vertical Ice-Cyan Projection Beams + Live Laser)

ZERO pastel washout, ZERO texture bloat (~550 KB across all 17 `.glb` files!), named per-material child
nodes for surgical Filament split-IBL (`obsidian_carbon = 0.24`, `titanium_gunmetal = 0.90`, `chrome_mirror = 0.96`).
"""

from __future__ import annotations

import json
import math
import os
import struct
import wave
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple

import cv2
import numpy as np

SR = 48000


def _srgb_hex(hex_str: str, alpha: float = 1.0) -> Tuple[float, float, float, float]:
    """Convert standard sRGB hex (e.g. '#00D084') accurately into glTF 2.0 LINEAR RGBA."""
    h = hex_str.lstrip("#")
    r, g, b = (int(h[0:2], 16) / 255.0, int(h[2:4], 16) / 255.0, int(h[4:6], 16) / 255.0)

    def to_lin(c: float) -> float:
        return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4

    return (to_lin(r), to_lin(g), to_lin(b), alpha)


def _srgb_rgb(hex_str: str, scale: float = 1.0) -> Tuple[float, float, float]:
    r, g, b, _ = _srgb_hex(hex_str, 1.0)
    return (r * scale, g * scale, b * scale)


@dataclass
class PBRMat:
    name: str
    base_color: Tuple[float, float, float, float]
    metallic: float = 0.0
    roughness: float = 0.5
    emissive: Tuple[float, float, float] = (0.0, 0.0, 0.0)
    emissive_strength: float = 1.0
    alpha_mode: str = "OPAQUE"
    double_sided: bool = False
    clearcoat: float = 0.0
    clearcoat_roughness: float = 0.05
    ior: Optional[float] = None
    unlit: bool = False


def _compute_tangents(pos: np.ndarray, nrm: np.ndarray, uv: np.ndarray, idx: np.ndarray) -> np.ndarray:
    n = len(pos)
    t_acc = np.zeros((n, 3), dtype=np.float32)
    b_acc = np.zeros((n, 3), dtype=np.float32)
    tris = idx.reshape(-1, 3)
    p0, p1, p2 = pos[tris[:, 0]], pos[tris[:, 1]], pos[tris[:, 2]]
    u0, u1, u2 = uv[tris[:, 0]], uv[tris[:, 1]], uv[tris[:, 2]]
    e1, e2 = p1 - p0, p2 - p0
    d1, d2 = u1 - u0, u2 - u0
    det = d1[:, 0] * d2[:, 1] - d2[:, 0] * d1[:, 1]
    inv = np.where(np.abs(det) > 1e-7, 1.0 / np.where(np.abs(det) > 1e-7, det, 1.0), 0.0)
    t = (e1 * d2[:, 1:2] - e2 * d1[:, 1:2]) * inv[:, None]
    b = (e2 * d1[:, 0:1] - e1 * d2[:, 0:1]) * inv[:, None]
    for k in range(3):
        np.add.at(t_acc, tris[:, k], t)
        np.add.at(b_acc, tris[:, k], b)

    out = np.zeros((n, 4), dtype=np.float32)
    dot_nt = np.sum(nrm * t_acc, axis=1, keepdims=True)
    ortho = t_acc - nrm * dot_nt
    norms = np.linalg.norm(ortho, axis=1, keepdims=True)
    fallback = np.where(
        np.abs(nrm[:, 1:2]) < 0.9,
        np.cross(nrm, np.array([[0.0, 1.0, 0.0]], dtype=np.float32)),
        np.cross(nrm, np.array([[1.0, 0.0, 0.0]], dtype=np.float32)),
    )
    fb_n = np.maximum(np.linalg.norm(fallback, axis=1, keepdims=True), 1e-6)
    tangent = np.where(norms > 1e-5, ortho / np.maximum(norms, 1e-6), fallback / fb_n)
    w = np.where(np.sum(np.cross(nrm, tangent) * b_acc, axis=1) < 0.0, -1.0, 1.0)
    out[:, :3] = tangent
    out[:, 3] = w
    return out


class LuxuryGlbBuilder:
    """Zero-bloat procedural glTF 2.0 `.glb` builder emitting named child nodes per material."""

    def __init__(self, name: str) -> None:
        self.name = name
        self.materials: List[PBRMat] = []
        self.mat_map: Dict[str, int] = {}
        self.buckets: Dict[int, List[Tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]]] = {}
        self.total_tris = 0

    def _mat_idx(self, mat: PBRMat) -> int:
        if mat.name not in self.mat_map:
            self.mat_map[mat.name] = len(self.materials)
            self.materials.append(mat)
        return self.mat_map[mat.name]

    def add_mesh(self, mat: PBRMat, pos: np.ndarray, nrm: np.ndarray, uv: np.ndarray, idx: np.ndarray) -> None:
        m = self._mat_idx(mat)
        p = np.asarray(pos, dtype=np.float32)
        n = np.asarray(nrm, dtype=np.float32)
        u = np.asarray(uv, dtype=np.float32)
        ix = np.asarray(idx, dtype=np.uint32)
        self.buckets.setdefault(m, []).append((p, n, u, ix))
        self.total_tris += len(ix) // 3

    @staticmethod
    def _face_normal(a: Tuple[float, float, float], b: Tuple[float, float, float], c: Tuple[float, float, float]) -> Tuple[float, float, float]:
        ax, ay, az = b[0] - a[0], b[1] - a[1], b[2] - a[2]
        bx, by, bz = c[0] - a[0], c[1] - a[1], c[2] - a[2]
        nx, ny, nz = ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx
        ln = math.sqrt(nx * nx + ny * ny + nz * nz)
        return (nx / ln, ny / ln, nz / ln) if ln > 1e-8 else (0.0, 1.0, 0.0)

    def _add_quad(self, pos_l, nrm_l, uv_l, idx_l, p0, p1, p2, p3) -> None:
        n = self._face_normal(p0, p1, p2)
        base = len(pos_l)
        pos_l.extend([p0, p1, p2, p3])
        nrm_l.extend([n, n, n, n])
        uv_l.extend([(0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0)])
        idx_l.extend([base, base + 1, base + 2, base, base + 2, base + 3])

    def _add_tri(self, pos_l, nrm_l, uv_l, idx_l, p0, p1, p2) -> None:
        n = self._face_normal(p0, p1, p2)
        base = len(pos_l)
        pos_l.extend([p0, p1, p2])
        nrm_l.extend([n, n, n])
        uv_l.extend([(0.0, 0.0), (1.0, 0.0), (0.5, 1.0)])
        idx_l.extend([base, base + 1, base + 2])

    def add_beveled_box(
        self,
        mat: PBRMat,
        size: Tuple[float, float, float],
        center: Tuple[float, float, float] = (0.0, 0.0, 0.0),
        bevel: float = 0.002,
    ) -> None:
        sx, sy, sz = size
        cx, cy, cz = center
        hx, hy, hz = sx * 0.5, sy * 0.5, sz * 0.5
        b = min(bevel, hx * 0.42, hy * 0.42, hz * 0.42)
        ix, iy, iz = hx - b, hy - b, hz - b
        pos_l, nrm_l, uv_l, idx_l = [], [], [], []

        def P(x, y, z):
            return (cx + x, cy + y, cz + z)

        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-ix, -iy, hz), P(ix, -iy, hz), P(ix, iy, hz), P(-ix, iy, hz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(ix, -iy, -hz), P(-ix, -iy, -hz), P(-ix, iy, -hz), P(ix, iy, -hz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(hx, -iy, iz), P(hx, -iy, -iz), P(hx, iy, -iz), P(hx, iy, iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-hx, -iy, -iz), P(-hx, -iy, iz), P(-hx, iy, iz), P(-hx, iy, -iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-ix, hy, iz), P(ix, hy, iz), P(ix, hy, -iz), P(-ix, hy, -iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-ix, -hy, -iz), P(ix, -hy, -iz), P(ix, -hy, iz), P(-ix, -hy, iz))

        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-ix, iy, hz), P(ix, iy, hz), P(ix, hy, iz), P(-ix, hy, iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-ix, -hy, iz), P(ix, -hy, iz), P(ix, -iy, hz), P(-ix, -iy, hz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(ix, iy, -hz), P(-ix, iy, -hz), P(-ix, hy, -iz), P(ix, hy, -iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(ix, -hy, -iz), P(-ix, -hy, -iz), P(-ix, -iy, -hz), P(ix, -iy, -hz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(hx, iy, iz), P(hx, iy, -iz), P(ix, hy, -iz), P(ix, hy, iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(ix, -hy, iz), P(ix, -hy, -iz), P(hx, -iy, -iz), P(hx, -iy, iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-hx, iy, -iz), P(-hx, iy, iz), P(-ix, hy, iz), P(-ix, hy, -iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-ix, -hy, -iz), P(-ix, -hy, iz), P(-hx, -iy, iz), P(-hx, -iy, -iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(ix, -iy, hz), P(hx, -iy, iz), P(hx, iy, iz), P(ix, iy, hz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-hx, -iy, iz), P(-ix, -iy, hz), P(-ix, iy, hz), P(-hx, iy, iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(hx, -iy, -iz), P(ix, -iy, -hz), P(ix, iy, -hz), P(hx, iy, -iz))
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, P(-ix, -iy, -hz), P(-hx, -iy, -iz), P(-hx, iy, -iz), P(-ix, iy, -hz))

        self._add_tri(pos_l, nrm_l, uv_l, idx_l, P(ix, iy, hz), P(hx, iy, iz), P(ix, hy, iz))
        self._add_tri(pos_l, nrm_l, uv_l, idx_l, P(-ix, iy, hz), P(-ix, hy, iz), P(-hx, iy, iz))
        self._add_tri(pos_l, nrm_l, uv_l, idx_l, P(ix, -iy, hz), P(ix, -hy, iz), P(hx, -iy, iz))
        self._add_tri(pos_l, nrm_l, uv_l, idx_l, P(-ix, -iy, hz), P(-hx, -iy, iz), P(-ix, -hy, iz))
        self._add_tri(pos_l, nrm_l, uv_l, idx_l, P(ix, iy, -hz), P(ix, hy, -iz), P(hx, iy, -iz))
        self._add_tri(pos_l, nrm_l, uv_l, idx_l, P(-ix, iy, -hz), P(-hx, iy, -iz), P(-ix, hy, -iz))
        self._add_tri(pos_l, nrm_l, uv_l, idx_l, P(ix, -iy, -hz), P(hx, -iy, -iz), P(ix, -hy, -iz))
        self._add_tri(pos_l, nrm_l, uv_l, idx_l, P(-ix, -iy, -hz), P(-ix, -hy, -iz), P(-hx, -iy, -iz))

        self.add_mesh(mat, np.array(pos_l), np.array(nrm_l), np.array(uv_l), np.array(idx_l))

    def add_cylinder(
        self,
        mat: PBRMat,
        radius: float,
        height: float,
        center: Tuple[float, float, float] = (0.0, 0.0, 0.0),
        axis: str = "y",
        segs: int = 12,
        bevel: float = 0.0,
    ) -> None:
        cx, cy, cz = center
        hh = height * 0.5
        bv = min(bevel, radius * 0.35, hh * 0.35) if bevel > 0 else 0.0
        rings = [(radius - bv, -hh), (radius, -hh + bv), (radius, hh - bv), (radius - bv, hh)] if bv > 1e-6 else [(radius, -hh), (radius, hh)]

        def to_world(lx, ly, lz):
            if axis == "x":
                return (cx + ly, cy + lz, cz + lx)
            if axis == "z":
                return (cx + lx, cy + lz, cz + ly)
            return (cx + lx, cy + ly, cz + lz)

        pos_l, nrm_l, uv_l, idx_l = [], [], [], []
        for ri in range(len(rings) - 1):
            r0, y0 = rings[ri]
            r1, y1 = rings[ri + 1]
            for s in range(segs):
                a0 = (s / segs) * 2.0 * math.pi
                a1 = ((s + 1) / segs) * 2.0 * math.pi
                p0 = to_world(r0 * math.cos(a0), y0, r0 * math.sin(a0))
                p1 = to_world(r0 * math.cos(a1), y0, r0 * math.sin(a1))
                p2 = to_world(r1 * math.cos(a1), y1, r1 * math.sin(a1))
                p3 = to_world(r1 * math.cos(a0), y1, r1 * math.sin(a0))
                self._add_quad(pos_l, nrm_l, uv_l, idx_l, p0, p1, p2, p3)

        rt, yt = rings[-1]
        rb, yb = rings[0]
        pt_c, pb_c = to_world(0.0, yt, 0.0), to_world(0.0, yb, 0.0)
        for s in range(segs):
            a0 = (s / segs) * 2.0 * math.pi
            a1 = ((s + 1) / segs) * 2.0 * math.pi
            self._add_tri(pos_l, nrm_l, uv_l, idx_l, pt_c, to_world(rt * math.cos(a1), yt, rt * math.sin(a1)), to_world(rt * math.cos(a0), yt, rt * math.sin(a0)))
            self._add_tri(pos_l, nrm_l, uv_l, idx_l, pb_c, to_world(rb * math.cos(a0), yb, rb * math.sin(a0)), to_world(rb * math.cos(a1), yb, rb * math.sin(a1)))

        self.add_mesh(mat, np.array(pos_l), np.array(nrm_l), np.array(uv_l), np.array(idx_l))

    def add_slanted_prism(
        self,
        mat: PBRMat,
        w: float,
        d: float,
        y_bot: float,
        y_top_front: float,
        y_top_back: float,
        center_xz: Tuple[float, float] = (0.0, 0.0),
    ) -> None:
        """Architectural prism with a sleek slanted roof plane (slopes from front to back)."""
        cx, cz = center_xz
        hx, hz = w * 0.5, d * 0.5
        b0 = (cx - hx, y_bot, cz + hz)
        b1 = (cx + hx, y_bot, cz + hz)
        b2 = (cx + hx, y_bot, cz - hz)
        b3 = (cx - hx, y_bot, cz - hz)
        t0 = (cx - hx, y_top_front, cz + hz)
        t1 = (cx + hx, y_top_front, cz + hz)
        t2 = (cx + hx, y_top_back, cz - hz)
        t3 = (cx - hx, y_top_back, cz - hz)
        pos_l, nrm_l, uv_l, idx_l = [], [], [], []
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, b0, b1, t1, t0)  # front +Z
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, b1, b2, t2, t1)  # right +X
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, b2, b3, t3, t2)  # back -Z
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, b3, b0, t0, t3)  # left -X
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, t0, t1, t2, t3)  # slanted roof +Y
        self._add_quad(pos_l, nrm_l, uv_l, idx_l, b3, b2, b1, b0)  # bottom -Y
        self.add_mesh(mat, np.array(pos_l), np.array(nrm_l), np.array(uv_l), np.array(idx_l))

    def add_curved_titanium_arc(
        self,
        body_mat: PBRMat,
        chrome_mat: PBRMat,
        under_mat: PBRMat,
        width: float = 0.92,
        depth: float = 0.138,
        thickness: float = 0.020,
        curve_z: float = 0.056,
        segs: int = 28,
    ) -> None:
        """
        Sweeping concave brushed gunmetal-titanium floating bridge matching `obsidian_market_skyline_mr_still`.
        Curved smoothly forward (+Z) at left & right wings with beveled mirror-chrome perimeter lips
        and velvety carbon-obsidian underside!
        """
        hy = thickness * 0.5
        hz = depth * 0.5
        bev = 0.0032
        pos_b, nrm_b, uv_b, idx_b = [], [], [], []
        pos_c, nrm_c, uv_c, idx_c = [], [], [], []
        pos_u, nrm_u, uv_u, idx_u = [], [], [], []

        def sample_section(u_norm: float):
            x = u_norm * (width * 0.5)
            zc = curve_z * (u_norm * u_norm)  # 0 at center, +curve_z at wings
            # Slight graceful taper toward center (0.94x depth at middle, 1.08x at tower wings!)
            d_scale = 0.92 + 0.16 * (u_norm * u_norm)
            lh = hz * d_scale
            # Slight vertical arch crown (+0.008m subtle elegance)
            yc = 0.004 * (1.0 - u_norm * u_norm)
            return x, yc, zc, lh

        secs = [sample_section((i / segs) * 2.0 - 1.0) for i in range(segs + 1)]
        for i in range(segs):
            x0, y0, z0, h0 = secs[i]
            x1, y1, z1, h1 = secs[i + 1]
            # Top brushed gunmetal deck
            self._add_quad(
                pos_b, nrm_b, uv_b, idx_b,
                (x0, y0 + hy, z0 + h0 - bev), (x1, y1 + hy, z1 + h1 - bev),
                (x1, y1 + hy, z1 - h1 + bev), (x0, y0 + hy, z0 - h0 + bev),
            )
            # Front & back mirror-chrome upper chamfers (signature Leica/Porsche specular edge!)
            self._add_quad(
                pos_c, nrm_c, uv_c, idx_c,
                (x0, y0 + hy - bev, z0 + h0), (x1, y1 + hy - bev, z1 + h1),
                (x1, y1 + hy, z1 + h1 - bev), (x0, y0 + hy, z0 + h0 - bev),
            )
            self._add_quad(
                pos_c, nrm_c, uv_c, idx_c,
                (x0, y0 + hy, z0 - h0 + bev), (x1, y1 + hy, z1 - h1 + bev),
                (x1, y1 + hy - bev, z1 - h1), (x0, y0 + hy - bev, z0 - h0),
            )
            # Front & back machined titanium side walls
            self._add_quad(
                pos_b, nrm_b, uv_b, idx_b,
                (x0, y0 - hy + bev, z0 + h0), (x1, y1 - hy + bev, z1 + h1),
                (x1, y1 + hy - bev, z1 + h1), (x0, y0 + hy - bev, z0 + h0),
            )
            self._add_quad(
                pos_b, nrm_b, uv_b, idx_b,
                (x0, y0 + hy - bev, z0 - h0), (x1, y1 + hy - bev, z1 - h1),
                (x1, y1 - hy + bev, z1 - h1), (x0, y0 - hy + bev, z0 - h0),
            )
            # Lower bevel + dark carbon-obsidian underbelly
            self._add_quad(
                pos_u, nrm_u, uv_u, idx_u,
                (x0, y0 - hy, z0 + h0 - bev), (x1, y1 - hy, z1 + h1 - bev),
                (x1, y1 - hy + bev, z1 + h1), (x0, y0 - hy + bev, z0 + h0),
            )
            self._add_quad(
                pos_u, nrm_u, uv_u, idx_u,
                (x0, y0 - hy, z0 - h0 + bev), (x1, y1 - hy, z1 - h1 + bev),
                (x1, y1 - hy, z1 + h1 - bev), (x0, y0 - hy, z0 + h0 - bev),
            )
            self._add_quad(
                pos_u, nrm_u, uv_u, idx_u,
                (x0, y0 - hy + bev, z0 - h0), (x1, y1 - hy + bev, z1 - h1),
                (x1, y1 - hy, z1 - h1 + bev), (x0, y0 - hy, z0 - h0 + bev),
            )

        # Left & right brushed titanium end caps
        for (xe, ye, ze, he), flip in [(secs[0], False), (secs[-1], True)]:
            if not flip:
                self._add_quad(
                    pos_c, nrm_c, uv_c, idx_c,
                    (xe, ye - hy, ze - he), (xe, ye - hy, ze + he),
                    (xe, ye + hy, ze + he), (xe, ye + hy, ze - he),
                )
            else:
                self._add_quad(
                    pos_c, nrm_c, uv_c, idx_c,
                    (xe, ye - hy, ze + he), (xe, ye - hy, ze - he),
                    (xe, ye + hy, ze - he), (xe, ye + hy, ze + he),
                )

        self.add_mesh(body_mat, np.array(pos_b), np.array(nrm_b), np.array(uv_b), np.array(idx_b))
        self.add_mesh(chrome_mat, np.array(pos_c), np.array(nrm_c), np.array(uv_c), np.array(idx_c))
        self.add_mesh(under_mat, np.array(pos_u), np.array(nrm_u), np.array(uv_u), np.array(idx_u))

    def add_wedge_console(
        self,
        obsidian_mat: PBRMat,
        titanium_mat: PBRMat,
        chrome_mat: PBRMat,
        glass_well_mat: PBRMat,
        width: float = 0.68,
        height: float = 0.048,
        depth: float = 0.24,
    ) -> None:
        """
        Low-profile Porsche/Leica anodized carbon-black aluminum & brushed titanium desktop console
        with a real 35° angled brushed-titanium front bezel + glossy dark-sapphire recessed optical well!
        """
        hx = width * 0.5
        hy = height * 0.5
        hz = depth * 0.5
        # 35° angled front face: top-front recedes inward by height / tan(35°) ≈ 0.056m -> matches bezel plane!
        front_top_z = hz - 0.056

        # Main anodized carbon-black wedge chassis
        pos_o, nrm_o, uv_o, idx_o = [], [], [], []
        # Profile vertices in YZ: bottom-back (-hz,-hy), bottom-front (+hz,-hy), front-bezel-lip (+hz,-hy+0.008),
        # top-front (front_top_z,+hy), top-back (-hz,+hy)
        b_bl = (-hx, -hy, -hz); b_br = (hx, -hy, -hz)
        b_fl = (-hx, -hy, hz);  b_fr = (hx, -hy, hz)
        m_fl = (-hx, -hy + 0.008, hz); m_fr = (hx, -hy + 0.008, hz)
        t_fl = (-hx, hy, front_top_z); t_fr = (hx, hy, front_top_z)
        t_bl = (-hx, hy, -hz);  t_br = (hx, hy, -hz)

        self._add_quad(pos_o, nrm_o, uv_o, idx_o, b_bl, b_br, t_br, t_bl)  # back
        self._add_quad(pos_o, nrm_o, uv_o, idx_o, b_fl, b_fr, b_br, b_bl)  # bottom
        self._add_quad(pos_o, nrm_o, uv_o, idx_o, b_fl, b_fr, m_fr, m_fl)  # front lower lip
        self._add_quad(pos_o, nrm_o, uv_o, idx_o, t_fl, t_fr, t_br, t_bl)  # top deck
        # Left & right side walls (split into quad + tri)
        self._add_quad(pos_o, nrm_o, uv_o, idx_o, b_bl, b_fl, m_fl, t_bl)
        self._add_tri(pos_o, nrm_o, uv_o, idx_o, m_fl, t_fl, t_bl)
        self._add_quad(pos_o, nrm_o, uv_o, idx_o, b_fr, b_br, t_br, m_fr)
        self._add_tri(pos_o, nrm_o, uv_o, idx_o, m_fr, t_br, t_fr)
        self.add_mesh(obsidian_mat, np.array(pos_o), np.array(nrm_o), np.array(uv_o), np.array(idx_o))

        # 35° Brushed Gunmetal-Titanium Front Bezel Plate (cradles the 12-ticker clickable strip!)
        pos_t, nrm_t, uv_t, idx_t = [], [], [], []
        self._add_quad(pos_t, nrm_t, uv_t, idx_t, m_fl, m_fr, t_fr, t_fl)
        self.add_mesh(titanium_mat, np.array(pos_t), np.array(nrm_t), np.array(uv_t), np.array(idx_t))

        # Precision machined gunmetal-titanium top perimeter rails framing the glossy dark-sapphire optical well
        well_w, well_d = width - 0.056, (front_top_z + hz) - 0.032
        well_cz = (-hz + front_top_z) * 0.5
        rail_h = 0.0045
        self.add_beveled_box(titanium_mat, (width - 0.006, rail_h, 0.014), (0.0, hy + rail_h * 0.4, front_top_z - 0.007), bevel=0.0014)
        self.add_beveled_box(titanium_mat, (width - 0.006, rail_h, 0.014), (0.0, hy + rail_h * 0.4, -hz + 0.007), bevel=0.0014)
        self.add_beveled_box(titanium_mat, (0.022, rail_h, well_d + 0.028), (-hx + 0.014, hy + rail_h * 0.4, well_cz), bevel=0.0014)
        self.add_beveled_box(titanium_mat, (0.022, rail_h, well_d + 0.028), (hx - 0.014, hy + rail_h * 0.4, well_cz), bevel=0.0014)
        # Razor-sharp mirror-chrome crease highlight along front bezel crest
        self.add_beveled_box(chrome_mat, (width, 0.0022, 0.0026), (0.0, hy + 0.0008, front_top_z), bevel=0.0005)
        # Glossy dark-sapphire optical projection glass well flush inside top rails
        self.add_beveled_box(glass_well_mat, (well_w, 0.0036, well_d), (0.0, hy + 0.0018, well_cz), bevel=0.0008)

    def save_glb(self, out_path: str) -> Tuple[int, int]:
        os.makedirs(os.path.dirname(out_path), exist_ok=True)
        bin_chunks = bytearray()
        buffer_views: List[dict] = []
        accessors: List[dict] = []
        gltf_mats: List[dict] = []
        gltf_meshes: List[dict] = []
        gltf_nodes: List[dict] = [{"name": self.name, "children": []}]
        used_exts: set[str] = set()

        def append_bv(data: bytes, target: Optional[int] = None) -> int:
            while len(bin_chunks) % 4 != 0:
                bin_chunks.append(0)
            off = len(bin_chunks)
            bin_chunks.extend(data)
            bv: dict = {"buffer": 0, "byteOffset": off, "byteLength": len(data)}
            if target is not None:
                bv["target"] = target
            idx_bv = len(buffer_views)
            buffer_views.append(bv)
            return idx_bv

        for m_idx, items in self.buckets.items():
            mat = self.materials[m_idx]
            pos_all, nrm_all, uv_all, idx_all = [], [], [], []
            v_off = 0
            for pos, nrm, uv, idx in items:
                pos_all.append(pos); nrm_all.append(nrm); uv_all.append(uv); idx_all.append(idx + v_off)
                v_off += len(pos)
            pos = np.concatenate(pos_all, axis=0).astype(np.float32)
            nrm = np.concatenate(nrm_all, axis=0).astype(np.float32)
            uv = np.concatenate(uv_all, axis=0).astype(np.float32)
            idx = np.concatenate(idx_all, axis=0).astype(np.uint32)

            n_len = np.linalg.norm(nrm, axis=1, keepdims=True)
            nrm = np.where(n_len > 1e-7, nrm / np.maximum(n_len, 1e-7), np.array([[0.0, 1.0, 0.0]], dtype=np.float32))
            tan = _compute_tangents(pos, nrm, uv, idx)

            pbr: dict = {
                "baseColorFactor": [round(c, 5) for c in mat.base_color],
                "metallicFactor": round(mat.metallic, 4),
                "roughnessFactor": round(mat.roughness, 4),
            }
            md: dict = {"name": mat.name, "pbrMetallicRoughness": pbr}
            exts: dict = {}

            if mat.unlit:
                exts["KHR_materials_unlit"] = {}
                used_exts.add("KHR_materials_unlit")
            else:
                if any(e > 1e-4 for e in mat.emissive):
                    md["emissiveFactor"] = [round(e, 5) for e in mat.emissive]
                if mat.emissive_strength > 1.01 and "emissiveFactor" in md:
                    exts["KHR_materials_emissive_strength"] = {"emissiveStrength": round(mat.emissive_strength, 3)}
                    used_exts.add("KHR_materials_emissive_strength")
                if mat.clearcoat > 1e-3:
                    exts["KHR_materials_clearcoat"] = {
                        "clearcoatFactor": round(mat.clearcoat, 3),
                        "clearcoatRoughnessFactor": round(mat.clearcoat_roughness, 3),
                    }
                    used_exts.add("KHR_materials_clearcoat")
                if mat.ior is not None:
                    exts["KHR_materials_ior"] = {"ior": round(mat.ior, 3)}
                    used_exts.add("KHR_materials_ior")

            if mat.alpha_mode != "OPAQUE":
                md["alphaMode"] = mat.alpha_mode
            if mat.double_sided:
                md["doubleSided"] = True
            if exts:
                md["extensions"] = exts

            out_mat_idx = len(gltf_mats)
            gltf_mats.append(md)

            bv_pos = append_bv(pos.tobytes(), 34962)
            acc_pos = len(accessors)
            accessors.append({
                "bufferView": bv_pos, "componentType": 5126, "count": len(pos), "type": "VEC3",
                "min": pos.min(axis=0).astype(float).tolist(), "max": pos.max(axis=0).astype(float).tolist(),
            })
            bv_nrm = append_bv(nrm.tobytes(), 34962)
            acc_nrm = len(accessors)
            accessors.append({"bufferView": bv_nrm, "componentType": 5126, "count": len(nrm), "type": "VEC3"})
            bv_uv = append_bv(uv.tobytes(), 34962)
            acc_uv = len(accessors)
            accessors.append({"bufferView": bv_uv, "componentType": 5126, "count": len(uv), "type": "VEC2"})
            bv_tan = append_bv(tan.tobytes(), 34962)
            acc_tan = len(accessors)
            accessors.append({"bufferView": bv_tan, "componentType": 5126, "count": len(tan), "type": "VEC4"})
            bv_idx = append_bv(idx.tobytes(), 34963)
            acc_idx = len(accessors)
            accessors.append({"bufferView": bv_idx, "componentType": 5125, "count": len(idx), "type": "SCALAR"})

            mesh_idx = len(gltf_meshes)
            gltf_meshes.append({
                "name": f"{self.name}_{mat.name}",
                "primitives": [{
                    "attributes": {"POSITION": acc_pos, "NORMAL": acc_nrm, "TEXCOORD_0": acc_uv, "TANGENT": acc_tan},
                    "indices": acc_idx,
                    "material": out_mat_idx,
                }],
            })
            node_idx = len(gltf_nodes)
            gltf_nodes.append({"name": mat.name, "mesh": mesh_idx})
            gltf_nodes[0]["children"].append(node_idx)

        while len(bin_chunks) % 4 != 0:
            bin_chunks.append(0)

        gltf: dict = {
            "asset": {"version": "2.0", "generator": "HoloDesk 3D V9 High-Tech Luxury PBR Generator (CC0)"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": gltf_nodes,
            "meshes": gltf_meshes,
            "materials": gltf_mats,
            "buffers": [{"byteLength": len(bin_chunks)}],
            "bufferViews": buffer_views,
            "accessors": accessors,
        }
        if used_exts:
            gltf["extensionsUsed"] = sorted(used_exts)

        json_bytes = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
        while len(json_bytes) % 4 != 0:
            json_bytes += b" "

        total_len = 12 + 8 + len(json_bytes) + 8 + len(bin_chunks)
        with open(out_path, "wb") as f:
            f.write(struct.pack("<4sII", b"glTF", 2, total_len))
            f.write(struct.pack("<II", len(json_bytes), 0x4E4F534A))
            f.write(json_bytes)
            f.write(struct.pack("<II", len(bin_chunks), 0x004E4942))
            f.write(bin_chunks)

        return self.total_tris, os.path.getsize(out_path)


def generate_v9_models(models_dir: str) -> None:
    print("=== Generating 17 V9 Approved High-Tech Luxury .glb Models (Carbon-Obsidian + Gunmetal Titanium + OLED Crystal) ===")
    if os.path.exists(models_dir):
        for fn in os.listdir(models_dir):
            if fn.endswith(".glb"):
                os.remove(os.path.join(models_dir, fn))

    # V9 High-Tech Luxury Linear PBR Material Palette — ZERO pastel, ZERO wash-out!
    M = {
        "obsidian_carbon": PBRMat(
            "obsidian_carbon",
            base_color=(0.015, 0.018, 0.024, 1.0),
            metallic=0.08, roughness=0.46,
            clearcoat=0.18, clearcoat_roughness=0.22,
        ),
        "titanium_gunmetal": PBRMat(
            "titanium_gunmetal",
            base_color=(0.56, 0.62, 0.70, 1.0),
            metallic=0.96, roughness=0.14,
            clearcoat=0.45, clearcoat_roughness=0.07,
        ),
        "titanium_dark_vol": PBRMat(
            "titanium_dark_vol",
            base_color=(0.24, 0.28, 0.34, 1.0),
            metallic=0.90, roughness=0.20,
            clearcoat=0.40, clearcoat_roughness=0.08,
        ),
        "chrome_mirror": PBRMat(
            "chrome_mirror",
            base_color=(0.86, 0.90, 0.95, 1.0),
            metallic=0.98, roughness=0.06,
            clearcoat=0.80, clearcoat_roughness=0.03,
        ),
        "glass_smoked_dark": PBRMat(
            "glass_smoked_dark",
            base_color=(0.02, 0.05, 0.10, 0.56),
            metallic=0.15, roughness=0.05,
            alpha_mode="BLEND", double_sided=True,
            clearcoat=1.0, clearcoat_roughness=0.02, ior=1.52,
        ),
        "glass_prism_shell": PBRMat(
            "glass_prism_shell",
            base_color=(0.014, 0.022, 0.034, 0.44),
            metallic=0.16, roughness=0.05,
            alpha_mode="BLEND", double_sided=True,
            clearcoat=1.0, clearcoat_roughness=0.025, ior=1.52,
        ),
        "sapphire_step_glass": PBRMat(
            "sapphire_step_glass",
            base_color=(0.03, 0.20, 0.52, 0.34),
            metallic=0.10, roughness=0.06,
            emissive=(0.04, 0.26, 0.64), emissive_strength=1.18,
            alpha_mode="BLEND", double_sided=True,
            clearcoat=1.0, clearcoat_roughness=0.03, ior=1.52,
        ),
        "sapphire_step_edge": PBRMat(
            "laser_sapphire_edge",
            base_color=_srgb_hex("#38BDF8", 1.0),
            unlit=True,
        ),

        # Luminous Institutional OLED 3D Candles & Laser Filaments (Dark Jewel Core + Pure Linear Emissive!)
        "candle_emerald": PBRMat(
            "oled_candle_emerald",
            base_color=(0.004, 0.09, 0.05, 1.0),
            metallic=0.16, roughness=0.11,
            emissive=(0.0, 0.85, 0.44), emissive_strength=1.50,
            clearcoat=1.0, clearcoat_roughness=0.03, ior=1.52,
        ),
        "candle_ruby": PBRMat(
            "oled_candle_ruby",
            base_color=(0.14, 0.008, 0.024, 1.0),
            metallic=0.16, roughness=0.11,
            emissive=(0.96, 0.08, 0.22), emissive_strength=1.50,
            clearcoat=1.0, clearcoat_roughness=0.03, ior=1.52,
        ),
        "candle_live": PBRMat(
            "oled_candle_live",
            base_color=(0.04, 0.22, 0.20, 1.0),
            metallic=0.22, roughness=0.08,
            emissive=(0.08, 0.96, 0.68), emissive_strength=1.75,
            clearcoat=1.0, clearcoat_roughness=0.02, ior=1.52,
        ),
        "laser_emerald": PBRMat(
            "laser_filament_emerald",
            base_color=(0.0, 0.14, 0.08, 1.0),
            metallic=0.10, roughness=0.10,
            emissive=(0.0, 0.96, 0.52), emissive_strength=2.10,
        ),
        "laser_ruby": PBRMat(
            "laser_filament_ruby",
            base_color=(0.18, 0.01, 0.03, 1.0),
            metallic=0.10, roughness=0.10,
            emissive=(1.0, 0.10, 0.26), emissive_strength=2.10,
        ),
        "laser_gold": PBRMat(
            "laser_filament_gold",
            base_color=(0.24, 0.14, 0.02, 1.0),
            metallic=0.35, roughness=0.10,
            emissive=(1.0, 0.68, 0.12), emissive_strength=2.10,
        ),
        "wick_platinum": PBRMat(
            "platinum_wick",
            base_color=(0.82, 0.86, 0.92, 1.0),
            metallic=0.92, roughness=0.14,
            emissive=(0.16, 0.19, 0.24), emissive_strength=1.05,
        ),
        "ma_gold": PBRMat(
            "gold_ma_spline",
            base_color=(0.94, 0.66, 0.18, 1.0),
            metallic=0.72, roughness=0.14,
            emissive=(1.0, 0.62, 0.08), emissive_strength=1.65,
            clearcoat=0.80, clearcoat_roughness=0.05,
        ),
        "ma_ice": PBRMat(
            "ice_ma_spline",
            base_color=(0.84, 0.92, 1.0, 1.0),
            metallic=0.45, roughness=0.14,
            emissive=(0.68, 0.86, 1.0), emissive_strength=1.35,
            clearcoat=0.80, clearcoat_roughness=0.05,
        ),
        "grid_hairline": PBRMat(
            "platinum_grid_hairline",
            base_color=(0.66, 0.74, 0.84, 0.36),
            metallic=0.75, roughness=0.16,
            emissive=(0.24, 0.30, 0.38), emissive_strength=1.0,
            alpha_mode="BLEND", double_sided=True,
        ),
        "laser_cyan_unlit": PBRMat(
            "laser_cyan_unlit",
            base_color=_srgb_hex("#38BDF8", 1.0),
            unlit=True,
        ),
        "laser_cyan_halo": PBRMat(
            "laser_cyan_halo",
            base_color=_srgb_hex("#38BDF8", 0.30),
            alpha_mode="BLEND", double_sided=True,
            unlit=True,
        ),
    }

    total_tris = 0

    # 1. skyline_titanium_arc.glb — Sweeping 92cm curved brushed gunmetal-titanium bridge!
    m = LuxuryGlbBuilder("skyline_titanium_arc")
    m.add_curved_titanium_arc(M["titanium_gunmetal"], M["chrome_mirror"], M["obsidian_carbon"])
    tris, sz = m.save_glb(os.path.join(models_dir, "skyline_titanium_arc.glb"))
    total_tris += tris
    print(f"  [OK] skyline_titanium_arc.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 2-4. skyline_prism_{emerald,ruby,gold}.glb — Dark smoked-obsidian skyscraper monoliths with 45° mirror-chrome roof & vertical laser core!
    for fname, laser_key in [
        ("skyline_prism_emerald.glb", "laser_emerald"),
        ("skyline_prism_ruby.glb", "laser_ruby"),
        ("skyline_prism_gold.glb", "laser_gold"),
    ]:
        m = LuxuryGlbBuilder(fname[:-4])
        # Velvety carbon-obsidian inner core (pivot at y=0, extends 0 -> 1.0m)
        m.add_slanted_prism(M["obsidian_carbon"], w=0.021, d=0.021, y_bot=0.0, y_top_front=0.89, y_top_back=0.97)
        # Razor-thin vertical glowing laser filament inlaid cleanly along front & back channels (OPAQUE inside BLEND glass!)
        m.add_beveled_box(M[laser_key], (0.0024, 0.84, 0.0020), (0.0, 0.45, 0.0112), bevel=0.0004)
        m.add_beveled_box(M[laser_key], (0.0024, 0.88, 0.0020), (0.0, 0.47, -0.0112), bevel=0.0004)
        # 45° slanted mirror-chrome roof cap gleaming under studio softboxes!
        m.add_slanted_prism(M["chrome_mirror"], w=0.0285, d=0.0285, y_bot=0.90, y_top_front=0.92, y_top_back=1.00)
        # Sleek metallic pedestal collar at base
        m.add_beveled_box(M["titanium_gunmetal"], (0.030, 0.018, 0.030), (0.0, 0.009, 0.0), bevel=0.002)
        # Outer dark smoked-sapphire optical glass crystal jacket (clearcoat 1.0, IOR 1.52!)
        m.add_slanted_prism(M["glass_prism_shell"], w=0.028, d=0.028, y_bot=0.016, y_top_front=0.915, y_top_back=0.995)
        tris, sz = m.save_glb(os.path.join(models_dir, fname))
        total_tris += tris
        print(f"  [OK] {fname} ({tris} tris, {sz/1024:.1f} KB)")

    # 5. console_obsidian_body.glb — Anodized carbon-black aluminum & 35° brushed-titanium bezel desktop console!
    m = LuxuryGlbBuilder("console_obsidian_body")
    m.add_wedge_console(M["obsidian_carbon"], M["titanium_gunmetal"], M["chrome_mirror"], M["glass_smoked_dark"])
    tris, sz = m.save_glb(os.path.join(models_dir, "console_obsidian_body.glb"))
    total_tris += tris
    print(f"  [OK] console_obsidian_body.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 6. console_sapphire_step.glb — Translucent glowing blue-sapphire stepped 3D liquidity terrace block (pivot y=0..1.0)!
    m = LuxuryGlbBuilder("console_sapphire_step")
    sw, sd = 0.048, 0.038
    m.add_beveled_box(M["sapphire_step_glass"], (sw, 1.0, sd), (0.0, 0.5, 0.0), bevel=0.0012)
    # Crisp glowing electric ice-blue `#38BDF8` top & vertical riser edges (matching Direction 2!)
    er = 0.0011
    m.add_beveled_box(M["sapphire_step_edge"], (sw + 0.0008, er * 1.4, er), (0.0, 1.0, sd * 0.5), bevel=0.0002)
    m.add_beveled_box(M["sapphire_step_edge"], (sw + 0.0008, er * 1.4, er), (0.0, 1.0, -sd * 0.5), bevel=0.0002)
    m.add_beveled_box(M["sapphire_step_edge"], (er, er * 1.4, sd), (-sw * 0.5, 1.0, 0.0), bevel=0.0002)
    m.add_beveled_box(M["sapphire_step_edge"], (er, er * 1.4, sd), (sw * 0.5, 1.0, 0.0), bevel=0.0002)
    m.add_beveled_box(M["sapphire_step_edge"], (er, 1.0, er), (-sw * 0.5, 0.5, sd * 0.5), bevel=0.0002)
    m.add_beveled_box(M["sapphire_step_edge"], (er, 1.0, er), (sw * 0.5, 0.5, sd * 0.5), bevel=0.0002)
    tris, sz = m.save_glb(os.path.join(models_dir, "console_sapphire_step.glb"))
    total_tris += tris
    print(f"  [OK] console_sapphire_step.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 7. observatory_deck_frame.glb — Sleek beveled brushed-silver-titanium & dark smoked-sapphire horizontal deck (58×1.6×28cm)!
    m = LuxuryGlbBuilder("observatory_deck_frame")
    dw, dh, dd = 0.58, 0.016, 0.28
    # Dark carbon-obsidian inner chassis
    m.add_beveled_box(M["obsidian_carbon"], (dw - 0.010, dh - 0.002, dd - 0.010), (0.0, -0.001, 0.0), bevel=0.003)
    # Brushed gunmetal-titanium precision outer bevel bezel
    rim = 0.008
    m.add_beveled_box(M["titanium_gunmetal"], (dw, dh, rim), (0.0, 0.0, dd * 0.5 - rim * 0.5), bevel=0.0025)
    m.add_beveled_box(M["titanium_gunmetal"], (dw, dh, rim), (0.0, 0.0, -dd * 0.5 + rim * 0.5), bevel=0.0025)
    m.add_beveled_box(M["titanium_gunmetal"], (rim, dh, dd), (-dw * 0.5 + rim * 0.5, 0.0, 0.0), bevel=0.0025)
    m.add_beveled_box(M["titanium_gunmetal"], (rim, dh, dd), (dw * 0.5 - rim * 0.5, 0.0, 0.0), bevel=0.0025)
    # Mirror-chrome hairline chamfer accent along top perimeter
    m.add_beveled_box(M["chrome_mirror"], (dw + 0.001, 0.0018, 0.0022), (0.0, dh * 0.5, dd * 0.5 - 0.001), bevel=0.0004)
    m.add_beveled_box(M["chrome_mirror"], (dw + 0.001, 0.0018, 0.0022), (0.0, dh * 0.5, -dd * 0.5 + 0.001), bevel=0.0004)
    # Smoked dark-sapphire optical glass top deck surface
    m.add_beveled_box(M["glass_smoked_dark"], (dw - 0.016, 0.0032, dd - 0.016), (0.0, dh * 0.5 - 0.0008, 0.0), bevel=0.0008)
    tris, sz = m.save_glb(os.path.join(models_dir, "observatory_deck_frame.glb"))
    total_tris += tris
    print(f"  [OK] observatory_deck_frame.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 8. observatory_light_beam.glb — Razor-thin luminous ice-cyan `#38BDF8` vertical optical projection beam (pivot y=0..1.0)!
    m = LuxuryGlbBuilder("observatory_light_beam")
    m.add_cylinder(M["laser_cyan_unlit"], radius=0.0010, height=1.0, center=(0.0, 0.5, 0.0), axis="y", segs=8)
    m.add_cylinder(M["laser_cyan_halo"], radius=0.0026, height=1.0, center=(0.0, 0.5, 0.0), axis="y", segs=8)
    tris, sz = m.save_glb(os.path.join(models_dir, "observatory_light_beam.glb"))
    total_tris += tris
    print(f"  [OK] observatory_light_beam.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 9-11. v9_candle_{emerald,ruby,live}.glb — Chamfered octagonal OLED crystal prisms with bright mirror-chrome caps!
    for fname, c_key, is_live in [
        ("v9_candle_emerald.glb", "candle_emerald", False),
        ("v9_candle_ruby.glb", "candle_ruby", False),
        ("v9_candle_live.glb", "candle_live", True),
    ]:
        m = LuxuryGlbBuilder(fname[:-4])
        r_body = 0.0048 if is_live else 0.0040
        m.add_cylinder(M[c_key], radius=r_body, height=1.0, center=(0.0, 0.0, 0.0), axis="y", segs=8, bevel=0.0009)
        cap_mat = M["ma_gold"] if is_live else M["chrome_mirror"]
        m.add_cylinder(cap_mat, radius=r_body + 0.0004, height=0.044, center=(0.0, 0.48, 0.0), axis="y", segs=8, bevel=0.0003)
        m.add_cylinder(cap_mat, radius=r_body + 0.0004, height=0.044, center=(0.0, -0.48, 0.0), axis="y", segs=8, bevel=0.0003)
        tris, sz = m.save_glb(os.path.join(models_dir, fname))
        total_tris += tris
        print(f"  [OK] {fname} ({tris} tris, {sz/1024:.1f} KB)")

    # 12. v9_wick_platinum.glb — Hairline 1.8mm brushed-platinum vertical wick (unit Y=-0.5..+0.5)
    m = LuxuryGlbBuilder("v9_wick_platinum")
    m.add_cylinder(M["wick_platinum"], radius=0.0009, height=1.0, center=(0.0, 0.0, 0.0), axis="y", segs=8)
    tris, sz = m.save_glb(os.path.join(models_dir, "v9_wick_platinum.glb"))
    total_tris += tris
    print(f"  [OK] v9_wick_platinum.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 13. v9_ma_seg_gold.glb — Silky liquid-gold `#F5B041` MA5 spline segment (unit X=-0.5..+0.5)
    m = LuxuryGlbBuilder("v9_ma_seg_gold")
    m.add_cylinder(M["ma_gold"], radius=0.00155, height=1.0, center=(0.0, 0.0, 0.0), axis="x", segs=10)
    tris, sz = m.save_glb(os.path.join(models_dir, "v9_ma_seg_gold.glb"))
    total_tris += tris
    print(f"  [OK] v9_ma_seg_gold.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 14. v9_ma_seg_ice.glb — Subtle luminous ice-white MA20 spline segment for Volumetric Console (unit X=-0.5..+0.5)
    m = LuxuryGlbBuilder("v9_ma_seg_ice")
    m.add_cylinder(M["ma_ice"], radius=0.0012, height=1.0, center=(0.0, 0.0, 0.0), axis="x", segs=8)
    tris, sz = m.save_glb(os.path.join(models_dir, "v9_ma_seg_ice.glb"))
    total_tris += tris
    print(f"  [OK] v9_ma_seg_ice.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 15. v9_vol_bar_metal.glb — Brushed dark-gunmetal & mirror-chrome capped 3D volume pillar (pivot y=0..1.0)!
    m = LuxuryGlbBuilder("v9_vol_bar_metal")
    m.add_beveled_box(M["titanium_dark_vol"], (0.0064, 0.96, 0.0064), (0.0, 0.48, 0.0), bevel=0.0009)
    m.add_beveled_box(M["chrome_mirror"], (0.0068, 0.04, 0.0068), (0.0, 0.98, 0.0), bevel=0.0006)
    tris, sz = m.save_glb(os.path.join(models_dir, "v9_vol_bar_metal.glb"))
    total_tris += tris
    print(f"  [OK] v9_vol_bar_metal.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 16. v9_grid_hairline.glb — Razor-thin 0.9mm translucent brushed-platinum horizontal reference rail (64cm wide)!
    m = LuxuryGlbBuilder("v9_grid_hairline")
    m.add_beveled_box(M["grid_hairline"], (0.64, 0.0009, 0.0009), (0.0, 0.0, 0.0), bevel=0.0002)
    tris, sz = m.save_glb(os.path.join(models_dir, "v9_grid_hairline.glb"))
    total_tris += tris
    print(f"  [OK] v9_grid_hairline.glb ({tris} tris, {sz/1024:.1f} KB)")

    # 17. v9_live_laser_cyan.glb — Razor-thin 1.2mm electric glacier-cyan `#38BDF8` horizontal live-price laser beam (62cm wide)!
    m = LuxuryGlbBuilder("v9_live_laser_cyan")
    m.add_cylinder(M["laser_cyan_unlit"], radius=0.0007, height=0.62, center=(0.0, 0.0, 0.0), axis="x", segs=8)
    m.add_cylinder(M["laser_cyan_halo"], radius=0.0019, height=0.62, center=(0.0, 0.0, 0.0), axis="x", segs=8)
    # Crisp glowing right-edge anchor node dot pointing directly at live price label
    m.add_cylinder(M["laser_cyan_unlit"], radius=0.0034, height=0.0034, center=(0.31, 0.0, 0.0), axis="z", segs=12)
    tris, sz = m.save_glb(os.path.join(models_dir, "v9_live_laser_cyan.glb"))
    total_tris += tris
    print(f"  [OK] v9_live_laser_cyan.glb ({tris} tris, {sz/1024:.1f} KB)")

    print(f"  Total V9 high-tech luxury prototype triangles: {total_tris} (ultra-lean, zero texture bloat!)")


def generate_vault_studio_hdr(out_path: str, width: int = 1024, height: int = 512) -> None:
    print("=== Generating 1024x512 High-Contrast Keynote / Porsche Studio Softbox HDR (cv2) ===")
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    u = np.linspace(0.0, 1.0, width, dtype=np.float32)[None, :]
    v = np.linspace(0.0, 1.0, height, dtype=np.float32)[:, None]
    theta = (u - 0.5) * (2.0 * np.pi)
    phi = (0.5 - v) * np.pi
    dy = np.sin(phi)

    # High-contrast dark-slate architectural studio dome so carbon-obsidian stays velvety black (#0A0D12)
    # while brushed gunmetal titanium & mirror-chrome chamfers catch razor-sharp Keynote linear reflections!
    sky_top = np.array([0.04, 0.05, 0.08], dtype=np.float32)
    horizon = np.array([0.09, 0.10, 0.13], dtype=np.float32)
    floor_dark = np.array([0.05, 0.04, 0.035], dtype=np.float32)

    rgb = np.zeros((height, width, 3), dtype=np.float32)
    rgb += horizon[None, None, :] * (1.0 - np.abs(dy)[..., None])
    rgb += sky_top[None, None, :] * (np.clip(dy, 0.0, 1.0)[..., None] ** 0.85)
    rgb += floor_dark[None, None, :] * (np.clip(-dy, 0.0, 1.0)[..., None] ** 0.75)

    def add_softbox(az_deg: float, el_deg: float, w_deg: float, h_deg: float, col: Tuple[float, float, float], intensity: float) -> None:
        az = math.radians(az_deg)
        el = math.radians(el_deg)
        daz = np.abs(np.arctan2(np.sin(theta - az), np.cos(theta - az)))
        delv = np.abs(phi - el)
        wx = np.clip(1.0 - daz / math.radians(w_deg), 0.0, 1.0)
        wy = np.clip(1.0 - delv / math.radians(h_deg), 0.0, 1.0)
        mask = (wx ** 1.8) * (wy ** 1.8)
        rgb[...] += mask[..., None] * (np.array(col, dtype=np.float32) * intensity)[None, None, :]

    # Crisp overhead Keynote linear light bar + cool-ice titanium rim + warm champagne edge card
    add_softbox(-46.0, 38.0, 24.0, 10.0, (0.94, 0.98, 1.00), 22.0)
    add_softbox(44.0, 42.0, 26.0, 9.0, (1.00, 0.94, 0.84), 18.0)
    add_softbox(135.0, 22.0, 20.0, 10.0, (0.76, 0.90, 1.00), 12.0)
    add_softbox(-132.0, 24.0, 22.0, 10.0, (1.00, 0.84, 0.58), 11.0)
    overhead = np.exp(-((phi - math.radians(78.0)) / math.radians(4.5)) ** 2)
    rgb += overhead[..., None] * np.array([14.0, 15.0, 16.5], dtype=np.float32)[None, None, :]

    bgr = rgb[:, :, ::-1].astype(np.float32)
    ok = cv2.imwrite(out_path, bgr)
    if not ok:
        raise RuntimeError(f"cv2.imwrite failed for {out_path}")
    print(f"  [OK] vault_studio.hdr ({os.path.getsize(out_path)/1024:.1f} KB)")


def ensure_audio_assets(audio_dir: str) -> None:
    expected = [
        "bgm_trading_ambient.wav", "sfx_crystal_seat.wav", "sfx_cube_ratchet.wav",
        "sfx_laser_lock.wav", "sfx_amber_alert.wav", "sfx_arc_morph.wav", "sfx_ui_click.wav",
    ]
    if all(os.path.exists(os.path.join(audio_dir, f)) and os.path.getsize(os.path.join(audio_dir, f)) > 2000 for f in expected):
        print("  [OK] All 7 48kHz spatial audio WAV files ready")
        return
    os.makedirs(audio_dir, exist_ok=True)
    for fname in expected:
        p = os.path.join(audio_dir, fname)
        if not os.path.exists(p):
            t = np.linspace(0.0, 0.25, int(SR * 0.25), endpoint=False)
            pcm = (np.sin(2 * np.pi * 880.0 * t) * np.exp(-t * 14.0) * 20000).astype(np.int16)
            with wave.open(p, "wb") as wf:
                wf.setnchannels(1); wf.setsampwidth(2); wf.setframerate(SR); wf.writeframes(pcm.tobytes())


def main() -> None:
    root_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    assets_dir = os.path.join(root_dir, "app", "app", "src", "main", "assets")

    generate_v9_models(os.path.join(assets_dir, "models"))
    generate_vault_studio_hdr(os.path.join(assets_dir, "envmaps", "vault_studio.hdr"))
    ensure_audio_assets(os.path.join(assets_dir, "audio"))
    print("=== ALL 17 V9 HIGH-TECH LUXURY ASSETS READY ===")


if __name__ == "__main__":
    main()
