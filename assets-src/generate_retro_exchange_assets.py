#!/usr/bin/env python3
"""
V11 Procedural CC0 1990s Wall Street Retro Exchange Hall Asset Generator for Project 05:
- 6 PBR `.glb` models (room shell, NYSE specialist podium, specialist CRT desk,
  1990s CRT monitor, octagonal trading pit, grand Big Board gallery frame)
- 1024x512 warm tungsten/brass/emerald `retro_exchange.hdr` studio IBL

All meshes are generated procedurally with numpy + the project's zero-bloat
glTF 2.0 builder so zero third-party textures or models are required.
"""

from __future__ import annotations

import math
import os
import sys
from typing import List, Tuple

import cv2
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from generate_trading_assets import LuxuryGlbBuilder, PBRMat, _srgb_hex


def _uv_sphere(builder: LuxuryGlbBuilder, mat: PBRMat, radius: float, center: Tuple[float, float, float], seg_u: int = 12, seg_v: int = 8) -> None:
    cx, cy, cz = center
    pos, nrm, uv, idx = [], [], [], []
    for v in range(seg_v + 1):
        phi = math.pi * (v / seg_v)
        sp = math.sin(phi)
        cp = math.cos(phi)
        for u in range(seg_u + 1):
            theta = 2.0 * math.pi * (u / seg_u)
            nx = sp * math.cos(theta)
            ny = cp
            nz = sp * math.sin(theta)
            pos.append((cx + nx * radius, cy + ny * radius, cz + nz * radius))
            nrm.append((nx, ny, nz))
            uv.append((u / seg_u, v / seg_v))
    for v in range(seg_v):
        for u in range(seg_u):
            a = v * (seg_u + 1) + u
            b = a + seg_u + 1
            idx.extend([a, b, a + 1, a + 1, b, b + 1])
    builder.add_mesh(mat, np.array(pos, dtype=np.float32), np.array(nrm, dtype=np.float32), np.array(uv, dtype=np.float32), np.array(idx, dtype=np.uint32))


def _oct_prism(builder: LuxuryGlbBuilder, mat: PBRMat, radius: float, height: float, center: Tuple[float, float, float] = (0.0, 0.0, 0.0), axis: str = "y", segs: int = 8, rot_deg: float = 22.5) -> None:
    cx, cy, cz = center
    hh = height * 0.5
    pts_b, pts_t = [], []
    for i in range(segs):
        ang = math.radians(rot_deg + i * 360.0 / segs)
        dx = math.cos(ang) * radius
        dy = math.sin(ang) * radius
        if axis == "y":
            pts_b.append((cx + dx, cy - hh, cz + dy))
            pts_t.append((cx + dx, cy + hh, cz + dy))
        elif axis == "z":
            pts_b.append((cx + dx, cy + dy, cz - hh))
            pts_t.append((cx + dx, cy + dy, cz + hh))
        else:
            pts_b.append((cx - hh, cy + dy, cz + dx))
            pts_t.append((cx + hh, cy + dy, cz + dx))
    pos, nrm, uv, idx = [], [], [], []

    def add_quad(p0, p1, p2, p3):
        builder._add_quad(pos, nrm, uv, idx, p0, p1, p2, p3)

    for i in range(segs):
        j = (i + 1) % segs
        if axis == "y":
            add_quad(pts_b[i], pts_b[j], pts_t[j], pts_t[i])
        elif axis == "z":
            add_quad(pts_b[j], pts_b[i], pts_t[i], pts_t[j])
        else:
            add_quad(pts_b[i], pts_b[j], pts_t[j], pts_t[i])
    # Caps as triangle fans
    center_b = (cx, cy - hh, cz) if axis == "y" else ((cx, cy, cz - hh) if axis == "z" else (cx - hh, cy, cz))
    center_t = (cx, cy + hh, cz) if axis == "y" else ((cx, cy, cz + hh) if axis == "z" else (cx + hh, cy, cz))
    for i in range(segs):
        j = (i + 1) % segs
        if axis == "y":
            builder._add_tri(pos, nrm, uv, idx, center_t, pts_t[j], pts_t[i])
            builder._add_tri(pos, nrm, uv, idx, center_b, pts_b[i], pts_b[j])
        elif axis == "z":
            builder._add_tri(pos, nrm, uv, idx, center_t, pts_t[i], pts_t[j])
            builder._add_tri(pos, nrm, uv, idx, center_b, pts_b[j], pts_b[i])
        else:
            builder._add_tri(pos, nrm, uv, idx, center_t, pts_t[i], pts_t[j])
            builder._add_tri(pos, nrm, uv, idx, center_b, pts_b[j], pts_b[i])
    builder.add_mesh(mat, np.array(pos, dtype=np.float32), np.array(nrm, dtype=np.float32), np.array(uv, dtype=np.float32), np.array(idx, dtype=np.uint32))


def _fluted_column(builder: LuxuryGlbBuilder, marble: PBRMat, wood: PBRMat, brass: PBRMat, x: float, z: float, height: float = 2.78, radius: float = 0.16) -> None:
    # Plinth
    builder.add_beveled_box(wood, (0.46, 0.16, 0.46), (x, 0.08, z), bevel=0.02)
    builder.add_beveled_box(brass, (0.40, 0.035, 0.40), (x, 0.175, z), bevel=0.008)
    # Base torus/cylinder rings
    builder.add_cylinder(brass, radius=radius * 1.18, height=0.07, center=(x, 0.23, z), segs=12, bevel=0.015)
    builder.add_cylinder(marble, radius=radius * 1.06, height=0.06, center=(x, 0.29, z), segs=12, bevel=0.01)
    # Shaft
    shaft_h = height - 0.62
    builder.add_cylinder(marble, radius=radius, height=shaft_h, center=(x, 0.32 + shaft_h * 0.5, z), segs=12, bevel=0.015)
    # Brass vertical flute inlays (8 thin strips around shaft)
    for k in range(8):
        ang = (k / 8.0) * 2.0 * math.pi
        ix = x + math.cos(ang) * (radius + 0.004)
        iz = z + math.sin(ang) * (radius + 0.004)
        builder.add_beveled_box(brass, (0.012, shaft_h * 0.92, 0.012), (ix, 0.32 + shaft_h * 0.5, iz), bevel=0.003)
    # Capital
    top_y = 0.32 + shaft_h
    builder.add_cylinder(brass, radius=radius * 1.15, height=0.06, center=(x, top_y + 0.03, z), segs=12, bevel=0.012)
    builder.add_cylinder(wood, radius=radius * 1.32, height=0.10, center=(x, top_y + 0.11, z), segs=8, bevel=0.02)
    builder.add_beveled_box(brass, (0.46, 0.045, 0.46), (x, top_y + 0.185, z), bevel=0.01)


def _pendant_lamp(builder: LuxuryGlbBuilder, brass: PBRMat, glow: PBRMat, x: float, z: float, ceiling_y: float = 3.38) -> None:
    builder.add_cylinder(brass, radius=0.014, height=0.46, center=(x, ceiling_y - 0.23, z), segs=6)
    builder.add_cylinder(brass, radius=0.13, height=0.035, center=(x, ceiling_y - 0.46, z), segs=12, bevel=0.01)
    _uv_sphere(builder, glow, radius=0.085, center=(x, ceiling_y - 0.58, z), seg_u=10, seg_v=6)
    builder.add_cylinder(brass, radius=0.045, height=0.03, center=(x, ceiling_y - 0.495, z), segs=8)


def _wall_framed_window(builder: LuxuryGlbBuilder, wood: PBRMat, brass: PBRMat, green_glow: PBRMat, amber_glow: PBRMat, side: int, z: float) -> None:
    """Tall neoclassical arched amber/green frosted window framed with walnut & brass on left/right walls."""
    x_wall = side * 3.02
    y_c = 1.95
    w_frame = 0.10
    # Frame border
    builder.add_beveled_box(wood, (w_frame, 1.58, 0.86), (x_wall, y_c, z), bevel=0.02)
    builder.add_beveled_box(brass, (0.035, 1.42, 0.06), (x_wall - side * 0.05, y_c, z - 0.38), bevel=0.008)
    builder.add_beveled_box(brass, (0.035, 1.42, 0.06), (x_wall - side * 0.05, y_c, z + 0.38), bevel=0.008)
    # Warm frosted glass panes (3 panes with brass mullions)
    pane_x = x_wall - side * 0.045
    builder.add_beveled_box(amber_glow, (0.02, 0.42, 0.66), (pane_x, y_c + 0.48, z), bevel=0.005)
    builder.add_beveled_box(amber_glow, (0.02, 0.42, 0.66), (pane_x, y_c - 0.02, z), bevel=0.005)
    builder.add_beveled_box(green_glow, (0.02, 0.40, 0.66), (pane_x, y_c - 0.50, z), bevel=0.005)
    builder.add_beveled_box(brass, (0.045, 0.035, 0.74), (x_wall - side * 0.055, y_c + 0.24, z), bevel=0.006)
    builder.add_beveled_box(brass, (0.045, 0.035, 0.74), (x_wall - side * 0.055, y_c - 0.26, z), bevel=0.006)
    builder.add_beveled_box(brass, (0.045, 1.38, 0.03), (x_wall - side * 0.055, y_c, z), bevel=0.006)
    # Window sill
    builder.add_beveled_box(wood, (0.16, 0.07, 1.02), (x_wall - side * 0.07, y_c - 0.83, z), bevel=0.015)


def build_exchange_shell(models_dir: str) -> Tuple[int, int]:
    b = LuxuryGlbBuilder("retro_exchange_shell")
    cream = PBRMat("retro_cream_plaster", _srgb_hex("#E0CFAF"), metallic=0.02, roughness=0.86)
    stone = PBRMat("retro_warm_stone", _srgb_hex("#B9A582"), metallic=0.02, roughness=0.68)
    terrazzo_dark = PBRMat("retro_terrazzo_dark", _srgb_hex("#28322C"), metallic=0.08, roughness=0.30, clearcoat=0.30, clearcoat_roughness=0.18)
    terrazzo_cream = PBRMat("retro_terrazzo_cream", _srgb_hex("#D2C4A6"), metallic=0.05, roughness=0.32, clearcoat=0.25, clearcoat_roughness=0.18)
    mahogany = PBRMat("retro_mahogany", _srgb_hex("#4E2614"), metallic=0.05, roughness=0.40, clearcoat=0.32, clearcoat_roughness=0.14)
    walnut = PBRMat("retro_walnut", _srgb_hex("#2C160C"), metallic=0.05, roughness=0.50, clearcoat=0.18, clearcoat_roughness=0.2)
    green_marble = PBRMat("retro_green_marble", _srgb_hex("#214A3C"), metallic=0.06, roughness=0.24, clearcoat=0.55, clearcoat_roughness=0.08)
    brass = PBRMat("retro_antique_brass", _srgb_hex("#C99B45"), metallic=0.92, roughness=0.22, clearcoat=0.30, clearcoat_roughness=0.1)
    gold = PBRMat("retro_polished_gold", _srgb_hex("#E8BB55"), metallic=0.96, roughness=0.18)
    felt = PBRMat("retro_felt_green", _srgb_hex("#1E4A33"), metallic=0.0, roughness=0.92)
    iron = PBRMat("retro_cast_iron", _srgb_hex("#1C1D20"), metallic=0.72, roughness=0.44)
    globe_glow = PBRMat("retro_lamp_glow", _srgb_hex("#FFE1A8"), metallic=0.0, roughness=0.35, emissive=(1.0, 0.80, 0.48), emissive_strength=1.9)
    amber_glow = PBRMat("retro_window_amber", _srgb_hex("#FFC777"), metallic=0.0, roughness=0.45, emissive=(1.0, 0.66, 0.26), emissive_strength=0.85, unlit=True)
    green_glow = PBRMat("retro_window_green", _srgb_hex("#75D9A6"), metallic=0.0, roughness=0.45, emissive=(0.24, 0.84, 0.56), emissive_strength=0.65, unlit=True)
    board_green = PBRMat("retro_board_emerald", _srgb_hex("#082116"), metallic=0.05, roughness=0.35, emissive=(0.02, 0.16, 0.09), emissive_strength=0.6, unlit=True)

    # ---------------- FLOOR ----------------
    # Large base terrazzo subfloor
    b.add_beveled_box(terrazzo_dark, (6.5, 0.06, 6.4), (0.0, -0.035, -0.15), bevel=0.01)
    # Checkerboard terrazzo tiles inside main floor area (8 x 8 tiles, 0.74m each)
    tile = 0.74
    gap = 0.016
    for ix in range(8):
        for iz in range(8):
            cx = (ix - 3.5) * tile
            cz = -0.15 + (iz - 3.5) * tile
            if abs(cx) < 3.05 and -3.05 < cz < 2.85:
                mat = terrazzo_dark if (ix + iz) % 2 == 0 else terrazzo_cream
                b.add_beveled_box(mat, (tile - gap, 0.012, tile - gap), (cx, 0.004, cz), bevel=0.002)
    # Brass inlaid perimeter border around main floor center
    for z_line in (-2.62, 2.32):
        b.add_beveled_box(brass, (5.24, 0.014, 0.05), (0.0, 0.008, z_line), bevel=0.003)
    for x_line in (-2.62, 2.62):
        b.add_beveled_box(brass, (0.05, 0.014, 4.94), (x_line, 0.008, -0.15), bevel=0.003)

    # ---------------- CEILING ----------------
    # Cream ceiling slab
    b.add_beveled_box(cream, (6.5, 0.10, 6.4), (0.0, 3.44, -0.15), bevel=0.01)
    # Dark walnut coffer beams grid
    beam_ys = 3.34
    for x in (-2.9, -1.9, -0.95, 0.0, 0.95, 1.9, 2.9):
        b.add_beveled_box(walnut, (0.14, 0.14, 6.1), (x, beam_ys, -0.15), bevel=0.015)
    for z in (-2.7, -1.8, -0.9, 0.0, 0.9, 1.8, 2.7):
        b.add_beveled_box(walnut, (6.2, 0.14, 0.14), (0.0, beam_ys, z), bevel=0.015)
    # Crown molding strips
    b.add_beveled_box(brass, (6.2, 0.03, 0.08), (0.0, 3.30, -2.96), bevel=0.008)
    b.add_beveled_box(brass, (6.2, 0.03, 0.08), (0.0, 3.30, 2.72), bevel=0.008)
    b.add_beveled_box(brass, (0.08, 0.03, 5.8), (-3.03, 3.30, -0.12), bevel=0.008)
    b.add_beveled_box(brass, (0.08, 0.03, 5.8), (3.03, 3.30, -0.12), bevel=0.008)

    # ---------------- WALLS ----------------
    def build_wall_with_wainscot(center, size, axis: str):
        cx, cy, cz = center
        sx, sy, sz = size
        # Upper cream plaster wall
        upper_h = sy - 1.02
        b.add_beveled_box(cream, (sx, upper_h, sz), (cx, 1.02 + upper_h * 0.5, cz), bevel=0.01)
        # Brushed mahogany wainscoting lower 1.0m
        b.add_beveled_box(mahogany, (sx + (0.04 if axis == "x" else 0.0), 0.96, sz + (0.04 if axis == "z" else 0.0)), (cx, 0.50, cz), bevel=0.012)
        # Dark walnut baseboard
        b.add_beveled_box(walnut, (sx + (0.07 if axis == "x" else 0.0), 0.14, sz + (0.07 if axis == "z" else 0.0)), (cx, 0.07, cz), bevel=0.01)
        # Brass chair rail at y=1.01
        if axis == "x":
            b.add_beveled_box(brass, (sx + 0.05, 0.045, 0.06), (cx, 1.005, cz + (0.045 if cz < 0 else -0.045)), bevel=0.01)
            # Wainscot vertical raised panel frames
            span = sz
            count = 5 if span > 5.0 else 3
            for i in range(count):
                pz = cz - span * 0.42 + (i / max(1, count - 1)) * span * 0.84
                b.add_beveled_box(walnut, (0.62, 0.64, 0.05), (cx + (px_offset(span, i, count)), 0.55, cz + (0.055 if cz < 0 else -0.055)), bevel=0.012)
                b.add_beveled_box(mahogany, (0.50, 0.52, 0.06), (cx + (px_offset(span, i, count)), 0.55, cz + (0.060 if cz < 0 else -0.060)), bevel=0.01)
        else:
            b.add_beveled_box(brass, (0.06, 0.045, sz + 0.05), (cx - (0.045 if cx > 0 else -0.045), 1.005, cz), bevel=0.01)
            span = sz
            count = 4
            for i in range(count):
                pz = cz - span * 0.40 + (i / max(1, count - 1)) * span * 0.80
                b.add_beveled_box(mahogany, (0.05, 0.64, 0.58), (cx - (0.045 if cx > 0 else -0.045), 0.55, pz), bevel=0.012)

    def px_offset(span, i, count):
        return 0.0

    # Front wall (behind Big Board) z = -3.02
    build_wall_with_wainscot((0.0, 1.72, -3.04), (6.5, 3.44, 0.12), "x")
    # Front wall horizontal raised panels fixed x positions
    for i in range(5):
        fx = -2.4 + i * 1.2
        b.add_beveled_box(mahogany, (0.78, 0.66, 0.06), (fx, 0.54, -2.965), bevel=0.015)
        b.add_beveled_box(walnut, (0.90, 0.78, 0.04), (fx, 0.54, -2.99), bevel=0.012)
    # Front wall fluted pilasters + upper gallery fascia
    for px in (-2.35, -1.15, 1.15, 2.35):
        b.add_cylinder(green_marble, radius=0.13, height=2.2, center=(px, 2.10, -2.90), segs=10, bevel=0.02)
        b.add_beveled_box(brass, (0.32, 0.08, 0.26), (px, 1.03, -2.88), bevel=0.015)
        b.add_beveled_box(brass, (0.36, 0.10, 0.30), (px, 3.21, -2.88), bevel=0.02)
    b.add_beveled_box(mahogany, (6.1, 0.28, 0.24), (0.0, 3.04, -2.84), bevel=0.025)
    b.add_beveled_box(brass, (6.14, 0.04, 0.28), (0.0, 2.90, -2.84), bevel=0.01)

    # Back wall z = +2.72 (behind user)
    build_wall_with_wainscot((0.0, 1.72, 2.74), (6.5, 3.44, 0.12), "x")
    # Back wall balcony rail
    b.add_beveled_box(mahogany, (6.0, 0.22, 0.22), (0.0, 2.78, 2.62), bevel=0.02)
    b.add_cylinder(brass, radius=0.022, height=5.7, center=(0.0, 3.16, 2.52), axis="x", segs=8)
    for i in range(15):
        bx = -2.8 + i * 0.4
        b.add_cylinder(brass, radius=0.012, height=0.36, center=(bx, 2.98, 2.52), segs=6)

    # Side walls x = -3.12 and +3.12
    for side in (-1, 1):
        x = side * 3.12
        b.add_beveled_box(cream, (0.12, 2.42, 6.0), (x, 2.23, -0.12), bevel=0.01)
        b.add_beveled_box(mahogany, (0.16, 0.98, 6.0), (x, 0.50, -0.12), bevel=0.012)
        b.add_beveled_box(walnut, (0.20, 0.14, 6.0), (x, 0.07, -0.12), bevel=0.01)
        b.add_beveled_box(brass, (0.10, 0.045, 6.0), (x - side * 0.05, 1.005, -0.12), bevel=0.01)
        # Raised wainscot panels
        for i in range(4):
            pz = -2.2 + i * 1.35
            b.add_beveled_box(walnut, (0.06, 0.76, 1.02), (x - side * 0.075, 0.54, pz), bevel=0.014)
            b.add_beveled_box(mahogany, (0.07, 0.62, 0.88), (x - side * 0.082, 0.54, pz), bevel=0.012)
        # Side wall arched lit windows
        for wz in (-1.55, 0.05, 1.65):
            _wall_framed_window(b, walnut, brass, green_glow, amber_glow, side, wz)
        # Side gallery rail
        b.add_cylinder(brass, radius=0.020, height=4.8, center=(side * 2.90, 2.90, 0.0), axis="z", segs=8)
        for i in range(11):
            pz = -2.3 + i * 0.45
            b.add_cylinder(brass, radius=0.011, height=0.35, center=(side * 2.90, 2.72, pz), segs=6)

    # ---------------- COLUMNS ----------------
    for cx in (-2.62, 2.62):
        for cz in (-2.15, -0.65, 0.85, 2.05):
            _fluted_column(b, green_marble, walnut, brass, cx, cz)

    # ---------------- BIG BOARD FRAME (Mode 1 baseline, covered by grand frame in gallery) ----------------
    # Backing board recessed on front wall
    b.add_beveled_box(board_green, (2.88, 0.78, 0.06), (0.0, 2.20, -2.92), bevel=0.015)
    # Ornate walnut + brass outer frame
    b.add_beveled_box(walnut, (3.10, 0.10, 0.18), (0.0, 2.64, -2.90), bevel=0.02)
    b.add_beveled_box(walnut, (3.10, 0.10, 0.18), (0.0, 1.76, -2.90), bevel=0.02)
    b.add_beveled_box(walnut, (0.10, 0.92, 0.18), (-1.52, 2.20, -2.90), bevel=0.02)
    b.add_beveled_box(walnut, (0.10, 0.92, 0.18), (1.52, 2.20, -2.90), bevel=0.02)
    b.add_beveled_box(brass, (3.12, 0.032, 0.20), (0.0, 2.63, -2.89), bevel=0.008)
    b.add_beveled_box(brass, (3.12, 0.032, 0.20), (0.0, 1.77, -2.89), bevel=0.008)
    b.add_beveled_box(brass, (0.032, 0.88, 0.20), (-1.50, 2.20, -2.89), bevel=0.008)
    b.add_beveled_box(brass, (0.032, 0.88, 0.20), (1.50, 2.20, -2.89), bevel=0.008)
    # Classical crest pediment above Big Board
    b.add_beveled_box(mahogany, (1.55, 0.16, 0.20), (0.0, 2.79, -2.90), bevel=0.025)
    b.add_beveled_box(brass, (1.62, 0.036, 0.22), (0.0, 2.72, -2.89), bevel=0.01)
    b.add_beveled_box(brass, (1.15, 0.028, 0.22), (0.0, 2.87, -2.89), bevel=0.008)

    # ---------------- PENDANT CHANDELIER LAMPS ----------------
    for lx in (-1.55, 0.0, 1.55):
        for lz in (-1.65, 0.25):
            _pendant_lamp(b, brass, globe_glow, lx, lz)

    tris, sz = b.save_glb(os.path.join(models_dir, "retro_exchange_shell.glb"))
    return tris, sz


def build_nyse_podium(models_dir: str) -> Tuple[int, int]:
    b = LuxuryGlbBuilder("retro_nyse_podium")
    mahogany = PBRMat("retro_mahogany", _srgb_hex("#4E2614"), metallic=0.05, roughness=0.40, clearcoat=0.32, clearcoat_roughness=0.14)
    walnut = PBRMat("retro_walnut", _srgb_hex("#2C160C"), metallic=0.05, roughness=0.50)
    brass = PBRMat("retro_antique_brass", _srgb_hex("#C99B45"), metallic=0.92, roughness=0.22)
    green_marble = PBRMat("retro_green_marble", _srgb_hex("#214A3C"), metallic=0.06, roughness=0.24, clearcoat=0.55, clearcoat_roughness=0.08)
    felt = PBRMat("retro_felt_green", _srgb_hex("#1E4A33"), metallic=0.0, roughness=0.92)
    iron = PBRMat("retro_cast_iron", _srgb_hex("#1C1D20"), metallic=0.72, roughness=0.44)
    glow = PBRMat("retro_lamp_glow", _srgb_hex("#FFE1A8"), metallic=0.0, roughness=0.35, emissive=(1.0, 0.80, 0.48), emissive_strength=1.9)

    # Stepped octagonal mahogany podium
    _oct_prism(b, walnut, radius=1.62, height=0.07, center=(0.0, 0.035, 0.0), segs=8)
    _oct_prism(b, mahogany, radius=1.46, height=0.18, center=(0.0, 0.15, 0.0), segs=8)
    _oct_prism(b, brass, radius=1.34, height=0.03, center=(0.0, 0.255, 0.0), segs=8)
    _oct_prism(b, mahogany, radius=1.26, height=0.14, center=(0.0, 0.34, 0.0), segs=8)
    _oct_prism(b, brass, radius=1.16, height=0.03, center=(0.0, 0.425, 0.0), segs=8)
    # Central specialist column & desk top
    b.add_cylinder(walnut, radius=0.52, height=0.42, center=(0.0, 0.62, 0.0), segs=8, bevel=0.03)
    b.add_cylinder(mahogany, radius=0.70, height=0.10, center=(0.0, 0.86, 0.0), segs=12, bevel=0.025)
    b.add_cylinder(brass, radius=0.72, height=0.032, center=(0.0, 0.925, 0.0), segs=12, bevel=0.008)
    b.add_cylinder(felt, radius=0.62, height=0.022, center=(0.0, 0.945, 0.0), segs=12, bevel=0.006)
    b.add_cylinder(green_marble, radius=0.22, height=0.24, center=(0.0, 1.065, 0.0), segs=8, bevel=0.03)
    b.add_cylinder(brass, radius=0.25, height=0.035, center=(0.0, 1.20, 0.0), segs=8, bevel=0.01)

    # Brass perimeter rail around podium (8 posts + octagonal top rails)
    rail_r = 1.22
    rail_y = 1.02
    post_pts = []
    for i in range(8):
        ang = math.radians(22.5 + i * 45.0)
        px, pz = math.cos(ang) * rail_r, math.sin(ang) * rail_r
        post_pts.append((px, pz))
        b.add_cylinder(brass, radius=0.022, height=0.68, center=(px, 0.68, pz), segs=8, bevel=0.005)
        _uv_sphere(b, brass, radius=0.038, center=(px, rail_y + 0.02, pz), seg_u=8, seg_v=6)
    for i in range(8):
        p0 = post_pts[i]
        p1 = post_pts[(i + 1) % 8]
        dx, dz = p1[0] - p0[0], p1[1] - p0[1]
        length = math.hypot(dx, dz)
        yaw = math.degrees(math.atan2(dz, dx))
        # Approx straight segment as thin beveled box? Use cylinder rotated via mesh helper by directly adding cylinder along X then transform not supported; use thin boxes rotated? Simpler use cylinders aligned via custom mesh.
        _segment_cylinder(b, brass, (p0[0], rail_y, p0[1]), (p1[0], rail_y, p1[1]), radius=0.022, segs=8)

    # Two warm banker desk lamps on podium corners
    for sx in (-0.56, 0.56):
        b.add_cylinder(brass, radius=0.055, height=0.03, center=(sx, 0.965, 0.30), segs=10)
        b.add_cylinder(brass, radius=0.014, height=0.22, center=(sx, 1.08, 0.30), segs=6)
        _uv_sphere(b, glow, radius=0.055, center=(sx, 1.20, 0.30), seg_u=8, seg_v=6)
    tris, sz = b.save_glb(os.path.join(models_dir, "retro_nyse_podium.glb"))
    return tris, sz


def _segment_cylinder(b: LuxuryGlbBuilder, mat: PBRMat, p0: Tuple[float, float, float], p1: Tuple[float, float, float], radius: float = 0.02, segs: int = 8) -> None:
    a = np.array(p0, dtype=np.float64)
    c = np.array(p1, dtype=np.float64)
    d = c - a
    length = float(np.linalg.norm(d))
    if length < 1e-6:
        return
    axis = d / length
    up_ref = np.array([0.0, 1.0, 0.0]) if abs(axis[1]) < 0.92 else np.array([1.0, 0.0, 0.0])
    u = np.cross(axis, up_ref)
    u = u / np.linalg.norm(u)
    v = np.cross(axis, u)
    pos, nrm, uv, idx = [], [], [], []
    ring0, ring1 = [], []
    for i in range(segs):
        ang = 2.0 * math.pi * i / segs
        off = u * math.cos(ang) * radius + v * math.sin(ang) * radius
        n = u * math.cos(ang) + v * math.sin(ang)
        ring0.append(len(pos)); pos.append(tuple(a + off)); nrm.append(tuple(n)); uv.append((i / segs, 0.0))
        ring1.append(len(pos)); pos.append(tuple(c + off)); nrm.append(tuple(n)); uv.append((i / segs, 1.0))
    for i in range(segs):
        j = (i + 1) % segs
        idx.extend([ring0[i], ring0[j], ring1[j], ring0[i], ring1[j], ring1[i]])
    # Caps
    c0 = len(pos); pos.append(tuple(a)); nrm.append(tuple(-axis)); uv.append((0.5, 0.5))
    c1 = len(pos); pos.append(tuple(c)); nrm.append(tuple(axis)); uv.append((0.5, 0.5))
    for i in range(segs):
        j = (i + 1) % segs
        idx.extend([c0, ring0[j], ring0[i]])
        idx.extend([c1, ring1[i], ring1[j]])
    b.add_mesh(mat, np.array(pos, dtype=np.float32), np.array(nrm, dtype=np.float32), np.array(uv, dtype=np.float32), np.array(idx, dtype=np.uint32))


def build_specialist_desk(models_dir: str) -> Tuple[int, int]:
    b = LuxuryGlbBuilder("retro_specialist_desk")
    mahogany = PBRMat("retro_mahogany", _srgb_hex("#4E2614"), metallic=0.05, roughness=0.40, clearcoat=0.32, clearcoat_roughness=0.14)
    walnut = PBRMat("retro_walnut", _srgb_hex("#2C160C"), metallic=0.05, roughness=0.50)
    brass = PBRMat("retro_antique_brass", _srgb_hex("#C99B45"), metallic=0.92, roughness=0.22)
    felt = PBRMat("retro_felt_green", _srgb_hex("#1E4A33"), metallic=0.0, roughness=0.92)
    leather = PBRMat("retro_leather_oxblood", _srgb_hex("#6E1D1D"), metallic=0.02, roughness=0.55)
    paper = PBRMat("retro_ticker_paper", _srgb_hex("#F2E9CF"), metallic=0.0, roughness=0.7)
    glow = PBRMat("retro_lamp_glow", _srgb_hex("#FFE1A8"), metallic=0.0, roughness=0.35, emissive=(1.0, 0.80, 0.48), emissive_strength=1.8)
    beige = PBRMat("retro_crt_beige", _srgb_hex("#C8BFA8"), metallic=0.02, roughness=0.62)

    width, depth = 2.65, 0.72
    top_y = 0.93
    # Main cabinet body (paneled front toward +Z)
    b.add_beveled_box(mahogany, (width, 0.78, depth * 0.82), (0.0, 0.54, 0.0), bevel=0.02)
    b.add_beveled_box(walnut, (width + 0.06, 0.10, depth * 0.88), (0.0, 0.08, 0.0), bevel=0.02)
    # Front paneled wainscot + brass pulls (front is +Z)
    for i in range(4):
        px = -0.98 + i * 0.653
        b.add_beveled_box(walnut, (0.58, 0.56, 0.05), (px, 0.52, depth * 0.41 + 0.03), bevel=0.015)
        b.add_beveled_box(mahogany, (0.48, 0.46, 0.06), (px, 0.52, depth * 0.41 + 0.035), bevel=0.012)
        b.add_beveled_box(brass, (0.14, 0.032, 0.03), (px, 0.60, depth * 0.41 + 0.07), bevel=0.008)
    # Desk top slab + brass trim + green leather blotter
    b.add_beveled_box(mahogany, (width + 0.10, 0.09, depth + 0.06), (0.0, top_y, 0.0), bevel=0.02)
    b.add_beveled_box(brass, (width + 0.12, 0.028, depth + 0.08), (0.0, top_y - 0.045, 0.0), bevel=0.008)
    b.add_beveled_box(felt, (1.25, 0.018, 0.42), (0.0, top_y + 0.05, 0.06), bevel=0.006)
    # Rear monitor riser shelf
    b.add_beveled_box(walnut, (width - 0.06, 0.12, 0.22), (0.0, top_y + 0.09, -0.24), bevel=0.015)
    b.add_beveled_box(brass, (width - 0.04, 0.025, 0.24), (0.0, top_y + 0.155, -0.24), bevel=0.006)
    # Ticker tape spool and paper ribbon drooping over front edge
    b.add_cylinder(brass, radius=0.09, height=0.04, center=(-1.02, top_y + 0.22, -0.22), axis="x", segs=10, bevel=0.008)
    b.add_cylinder(paper, radius=0.075, height=0.12, center=(-1.02, top_y + 0.22, -0.22), axis="x", segs=10)
    b.add_beveled_box(paper, (0.14, 0.015, 0.48), (-1.02, top_y + 0.06, 0.02), bevel=0.003)
    b.add_beveled_box(paper, (0.14, 0.32, 0.012), (-1.02, top_y - 0.10, depth * 0.47 + 0.01), bevel=0.002)
    # Classic banker lamp on left rear (green shade + glowing bulb)
    b.add_cylinder(brass, radius=0.055, height=0.03, center=(-1.16, top_y + 0.07, 0.22), segs=10)
    b.add_cylinder(brass, radius=0.014, height=0.24, center=(-1.16, top_y + 0.18, 0.22), segs=6)
    b.add_cylinder(felt, radius=0.11, height=0.07, center=(-1.16, top_y + 0.30, 0.20), axis="z", segs=12, bevel=0.01)
    _uv_sphere(b, glow, radius=0.04, center=(-1.16, top_y + 0.28, 0.20), seg_u=8, seg_v=6)
    # Rotary phone block & beige ledger stacks on right
    b.add_beveled_box(beige, (0.22, 0.11, 0.18), (1.10, top_y + 0.10, 0.18), bevel=0.02)
    b.add_beveled_box(walnut, (0.20, 0.05, 0.06), (1.10, top_y + 0.18, 0.18), bevel=0.012)
    b.add_beveled_box(paper, (0.30, 0.05, 0.22), (0.86, top_y + 0.07, 0.15), bevel=0.006)
    # Brass footrail
    b.add_cylinder(brass, radius=0.022, height=width - 0.2, center=(0.0, 0.16, depth * 0.5 + 0.11), axis="x", segs=8)
    for sx in (-1.0, 1.0):
        b.add_cylinder(brass, radius=0.018, height=0.16, center=(sx, 0.12, depth * 0.5 + 0.08), segs=6)

    # Red oxblood leather specialist chair behind desk (z=-0.62) for depth
    b.add_cylinder(brass, radius=0.07, height=0.36, center=(0.0, 0.24, -0.62), segs=8)
    b.add_cylinder(leather, radius=0.27, height=0.10, center=(0.0, 0.52, -0.62), segs=12, bevel=0.03)
    b.add_beveled_box(leather, (0.50, 0.58, 0.11), (0.0, 0.86, -0.86), bevel=0.035)
    tris, sz = b.save_glb(os.path.join(models_dir, "retro_specialist_desk.glb"))
    return tris, sz


def build_crt_monitor(models_dir: str) -> Tuple[int, int]:
    b = LuxuryGlbBuilder("retro_crt_monitor")
    beige = PBRMat("retro_crt_beige", _srgb_hex("#CFC6AE"), metallic=0.02, roughness=0.58)
    charcoal = PBRMat("retro_crt_charcoal", _srgb_hex("#2C2A26"), metallic=0.10, roughness=0.55)
    screen_off = PBRMat("retro_crt_screen_dim", _srgb_hex("#0B2A1C"), metallic=0.12, roughness=0.18, emissive=(0.05, 0.42, 0.25), emissive_strength=0.85, unlit=True)
    screen_amber = PBRMat("retro_crt_screen_amber", _srgb_hex("#FFB000"), unlit=True, emissive=(1.0, 0.62, 0.0), emissive_strength=1.2)
    led = PBRMat("retro_crt_led_green", _srgb_hex("#58FF96"), unlit=True)

    # Monitor ~0.44m wide × 0.36m tall × 0.36m deep, pivot at base center (0,0,0), screen facing +Z
    # Tilted base wedge
    b.add_beveled_box(charcoal, (0.32, 0.045, 0.28), (0.0, 0.022, 0.0), bevel=0.012)
    b.add_beveled_box(charcoal, (0.24, 0.04, 0.22), (0.0, 0.062, -0.01), bevel=0.01)
    # Front beige bezel frame around screen
    center_y = 0.255
    b.add_beveled_box(beige, (0.45, 0.37, 0.16), (0.0, center_y, 0.045), bevel=0.025)
    # Deep recess frame inner border (4 dark bars around screen)
    scr_w, scr_h = 0.34, 0.25
    b.add_beveled_box(charcoal, (scr_w + 0.035, scr_h + 0.035, 0.03), (0.0, center_y + 0.005, 0.122), bevel=0.006)
    b.add_beveled_box(screen_off, (scr_w, scr_h, 0.012), (0.0, center_y + 0.005, 0.136), bevel=0.006)
    # Top amber phosphor highlight line & left green status strip inside screen (gives 90s CRT feel from afar)
    b.add_beveled_box(screen_amber, (scr_w * 0.78, 0.014, 0.008), (-0.015, center_y + 0.088, 0.143), bevel=0.002)
    b.add_beveled_box(led, (0.030, 0.018, 0.010), (-0.145, center_y - 0.085, 0.143), bevel=0.003)
    # Rear charcoal CRT tube housing
    b.add_beveled_box(charcoal, (0.34, 0.28, 0.20), (0.0, center_y, -0.12), bevel=0.025)
    b.add_beveled_box(charcoal, (0.24, 0.18, 0.10), (0.0, center_y, -0.25), bevel=0.02)
    # Vent ribs on top
    for i in range(6):
        b.add_beveled_box(charcoal, (0.26, 0.012, 0.018), (0.0, center_y + 0.192, -0.07 - i * 0.034), bevel=0.003)
    # Front bezel knobs + power LED
    for kx in (0.16, 0.195):
        b.add_cylinder(charcoal, radius=0.012, height=0.014, center=(kx, center_y - 0.155, 0.13), axis="z", segs=8)
    b.add_cylinder(led, radius=0.009, height=0.012, center=(0.12, center_y - 0.155, 0.13), axis="z", segs=8)

    tris, sz = b.save_glb(os.path.join(models_dir, "retro_crt_monitor.glb"))
    return tris, sz


def build_trading_pit(models_dir: str) -> Tuple[int, int]:
    b = LuxuryGlbBuilder("retro_trading_pit")
    mahogany = PBRMat("retro_mahogany", _srgb_hex("#4E2614"), metallic=0.05, roughness=0.40, clearcoat=0.32, clearcoat_roughness=0.14)
    walnut = PBRMat("retro_walnut", _srgb_hex("#2C160C"), metallic=0.05, roughness=0.50)
    brass = PBRMat("retro_antique_brass", _srgb_hex("#C99B45"), metallic=0.92, roughness=0.22)
    marble = PBRMat("retro_green_marble", _srgb_hex("#214A3C"), metallic=0.06, roughness=0.24, clearcoat=0.55, clearcoat_roughness=0.08)
    felt = PBRMat("retro_felt_green", _srgb_hex("#1E4A33"), metallic=0.0, roughness=0.92)

    # Raised octagonal trading pit ring (outer radius 1.55m, open inner floor radius 0.95m) centered at origin
    _oct_prism(b, walnut, radius=1.58, height=0.07, center=(0.0, 0.035, 0.0), segs=8)
    _oct_prism(b, mahogany, radius=1.44, height=0.20, center=(0.0, 0.16, 0.0), segs=8)
    _oct_prism(b, brass, radius=1.36, height=0.03, center=(0.0, 0.275, 0.0), segs=8)
    _oct_prism(b, mahogany, radius=1.28, height=0.18, center=(0.0, 0.37, 0.0), segs=8)
    _oct_prism(b, brass, radius=1.20, height=0.03, center=(0.0, 0.475, 0.0), segs=8)
    _oct_prism(b, felt, radius=1.16, height=0.02, center=(0.0, 0.495, 0.0), segs=8)
    _oct_prism(b, marble, radius=1.02, height=0.04, center=(0.0, 0.50, 0.0), segs=12)

    # Brass railing around outer rim (8 slanted posts + rails)
    rail_r = 1.30
    pts = []
    for i in range(8):
        ang = math.radians(22.5 + i * 45.0)
        px, pz = math.cos(ang) * rail_r, math.sin(ang) * rail_r
        pts.append((px, pz))
        b.add_cylinder(brass, radius=0.022, height=0.68, center=(px, 0.82, pz), segs=8, bevel=0.004)
        _uv_sphere(b, brass, radius=0.036, center=(px, 1.16, pz), seg_u=8, seg_v=6)
    for i in range(8):
        p0, p1 = pts[i], pts[(i + 1) % 8]
        _segment_cylinder(b, brass, (p0[0], 1.10, p0[1]), (p1[0], 1.10, p1[1]), radius=0.022, segs=8)
        _segment_cylinder(b, brass, (p0[0], 0.78, p0[1]), (p1[0], 0.78, p1[1]), radius=0.014, segs=8)

    # 8 brass inlay corner plaques
    for i in range(8):
        ang = math.radians(i * 45.0)
        px, pz = math.cos(ang) * 1.42, math.sin(ang) * 1.42
        b.add_beveled_box(brass, (0.16, 0.08, 0.02), (px, 0.18, pz), bevel=0.004)

    tris, sz = b.save_glb(os.path.join(models_dir, "retro_trading_pit.glb"))
    return tris, sz


def build_big_board_grand_frame(models_dir: str) -> Tuple[int, int]:
    b = LuxuryGlbBuilder("retro_big_board_frame")
    mahogany = PBRMat("retro_mahogany", _srgb_hex("#4E2614"), metallic=0.05, roughness=0.40, clearcoat=0.32, clearcoat_roughness=0.14)
    walnut = PBRMat("retro_walnut", _srgb_hex("#2C160C"), metallic=0.05, roughness=0.50)
    brass = PBRMat("retro_antique_brass", _srgb_hex("#C99B45"), metallic=0.92, roughness=0.22)
    gold = PBRMat("retro_polished_gold", _srgb_hex("#E8BB55"), metallic=0.96, roughness=0.18)
    marble = PBRMat("retro_green_marble", _srgb_hex("#214A3C"), metallic=0.06, roughness=0.24, clearcoat=0.55, clearcoat_roughness=0.08)

    # Grand classical Big Board frame (3.45m x 1.05m) mounted on front wall around z=0 local
    w, h = 3.45, 1.00
    b.add_beveled_box(walnut, (w + 0.16, h + 0.16, 0.20), (0.0, 0.0, 0.0), bevel=0.03)
    b.add_beveled_box(mahogany, (w, h, 0.22), (0.0, 0.0, 0.02), bevel=0.025)
    # Brass inner mat frame
    b.add_beveled_box(brass, (w - 0.12, 0.045, 0.24), (0.0, h * 0.5 - 0.05, 0.04), bevel=0.01)
    b.add_beveled_box(brass, (w - 0.12, 0.045, 0.24), (0.0, -h * 0.5 + 0.05, 0.04), bevel=0.01)
    b.add_beveled_box(brass, (0.045, h - 0.08, 0.24), (-w * 0.5 + 0.06, 0.0, 0.04), bevel=0.01)
    b.add_beveled_box(brass, (0.045, h - 0.08, 0.24), (w * 0.5 - 0.06, 0.0, 0.04), bevel=0.01)
    # Flanking green-marble pilasters
    for sx in (-1, 1):
        px = sx * (w * 0.5 + 0.20)
        b.add_cylinder(marble, radius=0.11, height=1.22, center=(px, 0.0, 0.02), segs=10, bevel=0.02)
        b.add_beveled_box(gold, (0.28, 0.07, 0.26), (px, 0.64, 0.02), bevel=0.015)
        b.add_beveled_box(gold, (0.28, 0.07, 0.26), (px, -0.64, 0.02), bevel=0.015)
    # Stepped classical crown pediment
    b.add_beveled_box(mahogany, (1.95, 0.16, 0.24), (0.0, h * 0.5 + 0.16, 0.02), bevel=0.025)
    b.add_beveled_box(gold, (2.05, 0.045, 0.26), (0.0, h * 0.5 + 0.08, 0.03), bevel=0.012)
    b.add_beveled_box(gold, (1.35, 0.035, 0.26), (0.0, h * 0.5 + 0.26, 0.03), bevel=0.01)
    # Wing scroll ornaments
    for sx in (-1, 1):
        _uv_sphere(b, gold, radius=0.075, center=(sx * 1.08, h * 0.5 + 0.18, 0.04), seg_u=10, seg_v=6)
    # Dark emerald backing plate
    dark_green = PBRMat("retro_board_emerald", _srgb_hex("#082116"), unlit=True)
    b.add_beveled_box(dark_green, (w - 0.24, h - 0.22, 0.04), (0.0, 0.0, 0.14), bevel=0.01)

    tris, sz = b.save_glb(os.path.join(models_dir, "retro_big_board_frame.glb"))
    return tris, sz


def generate_retro_hdr(out_path: str, width: int = 1024, height: int = 512) -> None:
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    u = np.linspace(0.0, 1.0, width, dtype=np.float32)[None, :]
    v = np.linspace(0.0, 1.0, height, dtype=np.float32)[:, None]
    theta = (u - 0.5) * (2.0 * np.pi)
    phi = (0.5 - v) * np.pi
    dy = np.sin(phi)

    # Warm 1990s exchange interior: rich mahogany walls, cream coffered ceiling, green marble lower band
    ceiling = np.array([0.62, 0.52, 0.36], dtype=np.float32)
    walls = np.array([0.20, 0.11, 0.06], dtype=np.float32)
    lower = np.array([0.07, 0.14, 0.10], dtype=np.float32)

    rgb = np.zeros((height, width, 3), dtype=np.float32)
    up = np.clip(dy, 0.0, 1.0)[..., None]
    down = np.clip(-dy, 0.0, 1.0)[..., None]
    mid = (1.0 - np.abs(dy))[..., None]
    rgb += ceiling[None, None, :] * (up ** 0.6)
    rgb += walls[None, None, :] * mid
    rgb += lower[None, None, :] * (down ** 0.55)

    def add_softbox(az_deg: float, el_deg: float, w_deg: float, h_deg: float, col: Tuple[float, float, float], intensity: float) -> None:
        az = math.radians(az_deg)
        el = math.radians(el_deg)
        daz = np.abs(np.arctan2(np.sin(theta - az), np.cos(theta - az)))
        delv = np.abs(phi - el)
        wx = np.clip(1.0 - daz / math.radians(w_deg), 0.0, 1.0)
        wy = np.clip(1.0 - delv / math.radians(h_deg), 0.0, 1.0)
        mask = (wx ** 1.6) * (wy ** 1.6)
        rgb[...] += mask[..., None] * (np.array(col, dtype=np.float32) * intensity)[None, None, :]

    # 6 warm tungsten globe chandeliers near ceiling + front green/amber Big Board glow + side windows
    for az in (-150, -90, -30, 30, 90, 150):
        add_softbox(az, 58.0, 15.0, 9.0, (1.0, 0.80, 0.48), 16.0)
    # Front Big Board emerald-amber soft glow (az=-90 is forward -Z? HDR orientation approximate; symmetric enough)
    add_softbox(-90.0, 12.0, 34.0, 12.0, (0.28, 0.95, 0.62), 5.5)
    add_softbox(90.0, 14.0, 28.0, 12.0, (1.0, 0.72, 0.36), 5.0)
    add_softbox(-140.0, 22.0, 14.0, 18.0, (1.0, 0.74, 0.40), 7.0)
    add_softbox(140.0, 22.0, 14.0, 18.0, (1.0, 0.74, 0.40), 7.0)
    # Overhead warm coffer wash
    overhead = np.exp(-((phi - math.radians(76.0)) / math.radians(8.0)) ** 2)
    rgb += overhead[..., None] * np.array([8.0, 6.2, 3.8], dtype=np.float32)[None, None, :]

    bgr = rgb[:, :, ::-1].astype(np.float32)
    ok = cv2.imwrite(out_path, bgr)
    if not ok:
        raise RuntimeError(f"cv2.imwrite failed for {out_path}")
    print(f"  [OK] retro_exchange.hdr ({os.path.getsize(out_path)/1024:.1f} KB)")


def main() -> None:
    root_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    assets_dir = os.path.join(root_dir, "app", "app", "src", "main", "assets")
    models_dir = os.path.join(assets_dir, "models")
    env_dir = os.path.join(assets_dir, "envmaps")
    os.makedirs(models_dir, exist_ok=True)
    os.makedirs(env_dir, exist_ok=True)

    print("=== Generating 6 V11 1990s Wall Street Retro Exchange Hall PBR .glb Models ===")
    total_tris = 0
    for name, fn in [
        ("retro_exchange_shell.glb", build_exchange_shell),
        ("retro_nyse_podium.glb", build_nyse_podium),
        ("retro_specialist_desk.glb", build_specialist_desk),
        ("retro_crt_monitor.glb", build_crt_monitor),
        ("retro_trading_pit.glb", build_trading_pit),
        ("retro_big_board_frame.glb", build_big_board_grand_frame),
    ]:
        tris, sz = fn(models_dir)
        total_tris += tris
        print(f"  [OK] {name} ({tris} tris, {sz/1024:.1f} KB)")
    print(f"  Total V11 retro hall triangles: {total_tris}")

    generate_retro_hdr(os.path.join(env_dir, "retro_exchange.hdr"))
    print("=== ALL V11 RETRO EXCHANGE ASSETS READY ===")


if __name__ == "__main__":
    main()
