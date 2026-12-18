#!/usr/bin/env python3
"""
V12.1 Photorealistic ~2006 Chinese Securities Brokerage Trading Hall Asset Generator
for Project 05 (HoloDesk 3D - PICO OS 6 / Spatial SDK 6.3.4).

Rebuilt after visual/material diagnosis:
  * True architectural scale (ceiling 3.92m, 9.2m wide hall, LED Big Board mounted HIGH at
    y=1.86..3.34m so foreground 3D K-line never blocks a single row and "抬头看大屏" feels authentic)
  * Real 3D geometry for recessed louvered fluorescent coffers aligned to the 600mm ceiling grid
  * Wainscoting dado + institutional service counter windows with crisp Chinese signage along
    front wall below the board (综合业务 / 开户咨询 / 行情服务 / 投资教育)
  * In-FOV columns with granite plinth & red/blue stripes (x=±2.15), blue-grey perforated steel
    waiting benches facing the LED board, side-wall beige CRT self-service kiosks, wall clock,
    potted ficus, ceiling red slogan banners, modular LED cabinet seams
  * High-dynamic-range 32-bit indoor HDR (bright fluorescent coffers vs dark ceiling for real
    glossy tile & CRT specular reflections rather than chalky flat IBL)
  * Detailed V12.1 "前排看盘座" oak-laminate brokerage counter (twin glowing CRT monitors,
    magnetic-card keyboard, notebook, teacup, brass desk plaque)
"""

from __future__ import annotations

import io
import json
import math
import os
import struct
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont


# ---------------------------------------------------------------------------
# Color & Texture Helpers
# ---------------------------------------------------------------------------

def _srgb_hex(hex_str: str, alpha: float = 1.0) -> Tuple[float, float, float, float]:
    h = hex_str.lstrip("#")
    r, g, b = (int(h[0:2], 16) / 255.0, int(h[2:4], 16) / 255.0, int(h[4:6], 16) / 255.0)

    def to_lin(c: float) -> float:
        return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4

    return (to_lin(r), to_lin(g), to_lin(b), alpha)


def _img_to_png_bytes(img: Image.Image) -> bytes:
    buf = io.BytesIO()
    img.save(buf, format="PNG", optimize=True)
    return buf.getvalue()


def _height_to_normal(height: np.ndarray, strength: float = 2.0) -> Image.Image:
    h = height.astype(np.float32)
    gx = cv2.Sobel(h, cv2.CV_32F, 1, 0, ksize=3) * strength
    gy = cv2.Sobel(h, cv2.CV_32F, 0, 1, ksize=3) * strength
    nx, ny, nz = -gx, -gy, np.ones_like(h)
    norm = np.sqrt(nx * nx + ny * ny + nz * nz) + 1e-6
    r = np.clip((nx / norm * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    g = np.clip((ny / norm * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    b = np.clip((nz / norm * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    return Image.fromarray(np.stack([r, g, b], axis=-1), mode="RGB")


def _make_orm(ao: np.ndarray, roughness: np.ndarray, metallic: np.ndarray) -> Image.Image:
    r = np.clip(ao * 255.0, 0, 255).astype(np.uint8)
    g = np.clip(roughness * 255.0, 0, 255).astype(np.uint8)
    b = np.clip(metallic * 255.0, 0, 255).astype(np.uint8)
    return Image.fromarray(np.stack([r, g, b], axis=-1), mode="RGB")


def _load_cn_font(size: int, bold: bool = True) -> ImageFont.FreeTypeFont:
    candidates = (
        [r"C:\Windows\Fonts\msyhbd.ttc", r"C:\Windows\Fonts\simhei.ttf", r"C:\Windows\Fonts\msyh.ttc"]
        if bold
        else [r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf", r"C:\Windows\Fonts\simsun.ttc"]
    )
    for path in candidates:
        if os.path.exists(path):
            try:
                return ImageFont.truetype(path, size)
            except Exception:
                pass
    return ImageFont.load_default()


def _fbm_noise(h: int, w: int, seed: int = 42, octaves: int = 4) -> np.ndarray:
    rng = np.random.default_rng(seed)
    acc = np.zeros((h, w), dtype=np.float32)
    amp = 0.5
    total = 0.0
    for k in range(octaves):
        gh = max(4, h // (2 ** (octaves - k + 1)))
        gw = max(4, w // (2 ** (octaves - k + 1)))
        grid = rng.random((gh, gw), dtype=np.float32)
        up = cv2.resize(grid, (w, h), interpolation=cv2.INTER_CUBIC)
        acc += up * amp
        total += amp
        amp *= 0.5
    acc /= max(total, 1e-6)
    return np.clip(acc, 0.0, 1.0)


# ---------------------------------------------------------------------------
# Procedural High-Realism PBR Textures (Mid-2000s Chinese Brokerage)
# ---------------------------------------------------------------------------

def gen_ceramic_floor_textures(size: int = 1024) -> Tuple[bytes, bytes, bytes]:
    """600x600mm pale warm-grey polished ceramic floor tiles with fine dark terrazzo speckles."""
    fbm = _fbm_noise(size, size, seed=101, octaves=5)
    fine = _fbm_noise(size, size, seed=202, octaves=3)
    rng = np.random.default_rng(203)
    speck = (rng.random((size, size)) > 0.994).astype(np.float32)
    speck = cv2.GaussianBlur(speck, (3, 3), 0.6)

    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    vein = np.sin((xx * 0.015 + yy * 0.009) + fbm * 4.0) * 0.5 + 0.5
    vein = np.power(vein, 4.0) * 0.055

    base_r = np.full((size, size), 172.0, dtype=np.float32)
    base_g = np.full((size, size), 169.0, dtype=np.float32)
    base_b = np.full((size, size), 160.0, dtype=np.float32)

    half = size // 2
    tile_tint = [(1.005, 1.005, 1.005), (0.988, 0.992, 0.996), (0.994, 0.989, 0.982), (1.013, 1.007, 0.996)]
    for ty in range(2):
        for tx in range(2):
            tr, tg, tb = tile_tint[ty * 2 + tx]
            y0, y1 = ty * half, (ty + 1) * half
            x0, x1 = tx * half, (tx + 1) * half
            base_r[y0:y1, x0:x1] *= tr
            base_g[y0:y1, x0:x1] *= tg
            base_b[y0:y1, x0:x1] *= tb

    mod = (fbm - 0.5) * 14.0 + (fine - 0.5) * 6.0 - vein * 26.0 - speck * 32.0
    r = np.clip(base_r + mod, 0, 255)
    g = np.clip(base_g + mod * 0.97, 0, 255)
    b = np.clip(base_b + mod * 0.93, 0, 255)

    # Realistic 2mm grout groove
    grout = np.zeros((size, size), dtype=np.float32)
    gw = 3
    grout[:gw, :] = 1.0; grout[-gw:, :] = 1.0
    grout[:, :gw] = 1.0; grout[:, -gw:] = 1.0
    grout[half - gw : half + gw, :] = 1.0
    grout[:, half - gw : half + gw] = 1.0
    grout = cv2.GaussianBlur(grout, (5, 5), 1.0)

    r = r * (1.0 - grout * 0.48) + 72.0 * (grout * 0.48)
    g = g * (1.0 - grout * 0.48) + 69.0 * (grout * 0.48)
    b = b * (1.0 - grout * 0.48) + 64.0 * (grout * 0.48)

    albedo = Image.fromarray(np.stack([r, g, b], axis=-1).astype(np.uint8), mode="RGB")
    height = 1.0 - grout * 0.90 + (fbm - 0.5) * 0.03
    normal = _height_to_normal(height, strength=3.2)
    ao = np.clip(1.0 - grout * 0.42, 0.45, 1.0)
    rough = np.clip(0.15 + (fbm - 0.5) * 0.06 + speck * 0.25 + grout * 0.72, 0.10, 0.92)
    metal = np.full((size, size), 0.02, dtype=np.float32)
    orm = _make_orm(ao, rough, metal)
    return _img_to_png_bytes(albedo), _img_to_png_bytes(normal), _img_to_png_bytes(orm)


def gen_ceiling_grid_textures(size: int = 512) -> Tuple[bytes, bytes, bytes]:
    """600x600mm matte mineral-fiber acoustic ceiling tile with aluminum T-bar grid."""
    fbm = _fbm_noise(size, size, seed=303, octaves=4)
    rng = np.random.default_rng(304)
    pores = (rng.random((size, size)) > 0.978).astype(np.float32)
    pores = cv2.GaussianBlur(pores, (3, 3), 0.7)

    base = 194.0 + (fbm - 0.5) * 10.0 - pores * 46.0
    r = base * 1.00
    g = base * 0.995
    b = base * 0.985

    bar = np.zeros((size, size), dtype=np.float32)
    bw = 9
    bar[:bw, :] = 1.0; bar[-bw:, :] = 1.0
    bar[:, :bw] = 1.0; bar[:, -bw:] = 1.0

    crease = np.zeros((size, size), dtype=np.float32)
    crease[bw : bw + 7, :] = 1.0; crease[-bw - 7 : -bw, :] = 1.0
    crease[:, bw : bw + 7] = 1.0; crease[:, -bw - 7 : -bw] = 1.0
    crease = cv2.GaussianBlur(crease, (7, 7), 1.8)

    r = r * (1.0 - crease * 0.22)
    g = g * (1.0 - crease * 0.22)
    b = b * (1.0 - crease * 0.22)
    r = r * (1.0 - bar) + 168.0 * bar
    g = g * (1.0 - bar) + 172.0 * bar
    b = b * (1.0 - bar) + 176.0 * bar

    albedo = Image.fromarray(np.clip(np.stack([r, g, b], axis=-1), 0, 255).astype(np.uint8), mode="RGB")
    height = 0.5 + bar * 0.35 - crease * 0.28 - pores * 0.22
    normal = _height_to_normal(height, strength=2.6)
    ao = np.clip(1.0 - crease * 0.32 - pores * 0.20, 0.5, 1.0)
    rough = np.clip(0.88 - bar * 0.48 + (fbm - 0.5) * 0.05, 0.30, 0.95)
    metal = np.clip(bar * 0.58, 0.0, 0.65)
    orm = _make_orm(ao, rough, metal)
    return _img_to_png_bytes(albedo), _img_to_png_bytes(normal), _img_to_png_bytes(orm)


def gen_fluorescent_fixture_textures(size: int = 512) -> Tuple[bytes, bytes]:
    """Classic 3-tube parabolic-louvered fluorescent ceiling fixture (Albedo + Emissive)."""
    albedo = Image.new("RGB", (size, size), (214, 220, 226))
    emissive = Image.new("RGB", (size, size), (0, 0, 0))
    da = ImageDraw.Draw(albedo)
    de = ImageDraw.Draw(emissive)

    # Outer aluminum trim bezel
    da.rectangle([0, 0, size - 1, size - 1], fill=(172, 176, 182))
    pad = 26
    da.rectangle([pad, pad, size - pad, size - pad], fill=(206, 212, 218))

    inner_w = size - 2 * pad
    tube_w = inner_w // 3
    for i in range(3):
        x0 = pad + i * tube_w + 12
        x1 = pad + (i + 1) * tube_w - 12
        da.rectangle([x0, pad + 8, x1, size - pad - 8], fill=(244, 249, 255))
        de.rectangle([x0 + 6, pad + 10, x1 - 6, size - pad - 10], fill=(228, 238, 250))
        cx = (x0 + x1) // 2
        de.rectangle([cx - 14, pad + 10, cx + 14, size - pad - 10], fill=(255, 255, 255))

    # Parabolic cross louvers (grid of thin specular blades)
    for k in range(1, 7):
        y = pad + int((size - 2 * pad) * k / 7)
        da.rectangle([pad, y - 5, size - pad, y + 5], fill=(150, 156, 164))
        de.rectangle([pad, y - 4, size - pad, y + 4], fill=(14, 16, 20))
    for i in range(1, 3):
        x = pad + i * tube_w
        da.rectangle([x - 6, pad, x + 6, size - pad], fill=(142, 148, 156))
        de.rectangle([x - 5, pad, x + 5, size - pad], fill=(12, 14, 18))

    emissive = emissive.filter(ImageFilter.GaussianBlur(radius=3.5))
    return _img_to_png_bytes(albedo), _img_to_png_bytes(emissive)


def gen_wall_plaster_textures(w: int = 1024, h: int = 512) -> Tuple[bytes, bytes, bytes]:
    """Institutional matte warm-ivory plaster wall with subtle panel seams (tiled horizontally)."""
    fbm = _fbm_noise(h, w, seed=405, octaves=4)
    base = 208.0 + (fbm - 0.5) * 10.0
    r = np.clip(base * 1.00, 0, 255)
    g = np.clip(base * 0.985, 0, 255)
    b = np.clip(base * 0.945, 0, 255)

    # Subtle vertical architectural panel seam every 1/4 width
    seam = np.zeros((h, w), dtype=np.float32)
    for k in range(1, 4):
        x = int(w * k / 4)
        seam[:, x - 2 : x + 2] = 1.0
    seam = cv2.GaussianBlur(seam, (5, 5), 1.0)
    r *= (1.0 - seam * 0.12)
    g *= (1.0 - seam * 0.12)
    b *= (1.0 - seam * 0.12)

    albedo = Image.fromarray(np.clip(np.stack([r, g, b], axis=-1), 0, 255).astype(np.uint8), mode="RGB")
    normal = _height_to_normal(fbm * 0.35 - seam * 0.28, strength=1.4)
    ao = np.clip(1.0 - seam * 0.18, 0.7, 1.0)
    rough = np.clip(0.84 + (fbm - 0.5) * 0.06, 0.76, 0.92)
    metal = np.full((h, w), 0.01, dtype=np.float32)
    orm = _make_orm(ao, rough, metal)
    return _img_to_png_bytes(albedo), _img_to_png_bytes(normal), _img_to_png_bytes(orm)


def gen_column_stripe_textures(w: int = 512, h: int = 1024) -> Tuple[bytes, bytes, bytes]:
    """Iconic 2006 Chinese brokerage square pillar: warm ivory paint + crimson & navy trim stripes + stainless kickplate."""
    fbm = _fbm_noise(h, w, seed=506, octaves=4)
    yy = np.linspace(0.0, 1.0, h, dtype=np.float32)[:, None]
    ao_v = 1.0 - 0.22 * np.exp(-yy / 0.07) - 0.20 * np.exp(-(1.0 - yy) / 0.09)

    r = (214.0 + (fbm - 0.5) * 8.0) * ao_v
    g = (210.0 + (fbm - 0.5) * 8.0) * ao_v
    b = (198.0 + (fbm - 0.5) * 7.0) * ao_v
    rough = np.full((h, w), 0.72, dtype=np.float32)
    metal = np.full((h, w), 0.02, dtype=np.float32)
    height = fbm * 0.2

    def paint_band(y0_f: float, y1_f: float, rgb: Tuple[float, float, float], rgh: float = 0.34, mtl: float = 0.10):
        y0, y1 = int(h * y0_f), int(h * y1_f)
        r[y0:y1, :] = rgb[0]
        g[y0:y1, :] = rgb[1]
        b[y0:y1, :] = rgb[2]
        rough[y0:y1, :] = rgh
        metal[y0:y1, :] = mtl
        height[y0:y1, :] = 0.75

    # Classic 2006 brokerage pillar stripes
    paint_band(0.15, 0.195, (22.0, 52.0, 102.0))
    paint_band(0.208, 0.228, (158.0, 26.0, 28.0))
    paint_band(0.655, 0.675, (158.0, 26.0, 28.0))
    paint_band(0.688, 0.725, (22.0, 52.0, 102.0))
    paint_band(0.92, 1.00, (116.0, 120.0, 126.0), rgh=0.28, mtl=0.84)

    albedo = Image.fromarray(np.clip(np.stack([r, g, b], axis=-1), 0, 255).astype(np.uint8), mode="RGB")
    normal = _height_to_normal(height, strength=2.2)
    ao = np.broadcast_to(ao_v, (h, w)).copy()
    orm = _make_orm(ao, rough, metal)
    return _img_to_png_bytes(albedo), _img_to_png_bytes(normal), _img_to_png_bytes(orm)


def gen_header_signage_texture(w: int = 2048, h: int = 320) -> Tuple[bytes, bytes]:
    """
    Crisp front-wall Chinese brokerage fascia mounted ABOVE the giant LED Big Board:
    Left: sculpted deep crimson/gold relief '财源证券 · 证券交易大厅'
    Right: classic red velvet-like banner with crisp white lettering '股市有风险  入市需谨慎'
    """
    img = Image.new("RGB", (w, h), (198, 191, 178))
    draw = ImageDraw.Draw(img)

    noise = (_fbm_noise(h, w, seed=607, octaves=3) - 0.5) * 10.0
    arr = np.clip(np.asarray(img, dtype=np.float32) + noise[:, :, None], 0, 255).astype(np.uint8)
    img = Image.fromarray(arr, mode="RGB")
    draw = ImageDraw.Draw(img)
    em = Image.new("RGB", (w, h), (0, 0, 0))
    de = ImageDraw.Draw(em)

    # Stainless trim rail along bottom
    draw.rectangle([0, h - 16, w, h - 10], fill=(160, 164, 170))
    draw.rectangle([0, h - 10, w, h], fill=(92, 88, 82))

    f_title = _load_cn_font(118, bold=True)
    f_sub = _load_cn_font(44, bold=True)
    f_warn = _load_cn_font(74, bold=True)

    # Left-center: sculpted red title with dark bevel & subtle gold rim
    title = "证券交易大厅"
    tx, ty = 128, 36
    draw.text((tx + 6, ty + 7), title, font=f_title, fill=(74, 62, 54))
    draw.text((tx + 3, ty + 3), title, font=f_title, fill=(212, 178, 98))
    draw.text((tx, ty), title, font=f_title, fill=(146, 22, 22))
    # Small vintage sub-caption
    draw.rectangle([tx + 4, ty + 146, tx + 620, ty + 152], fill=(146, 22, 22))
    draw.text((tx + 8, ty + 160), "财源证券 · 人民路营业部", font=f_sub, fill=(96, 34, 28))

    # Right-center: red fabric banner with gold border & grommets
    bx0, by0, bx1, by1 = 980, 50, 1940, 262
    draw.rectangle([bx0 + 8, by0 + 10, bx1 + 8, by1 + 10], fill=(108, 100, 92))
    draw.rectangle([bx0, by0, bx1, by1], fill=(142, 16, 18), outline=(224, 186, 98), width=6)
    draw.rectangle([bx0 + 12, by0 + 12, bx1 - 12, by1 - 12], outline=(176, 38, 38), width=2)
    # Corner grommets
    for gx in (bx0 + 20, bx1 - 20):
        for gy in (by0 + 20, by1 - 20):
            draw.ellipse([gx - 7, gy - 7, gx + 7, gy + 7], fill=(196, 186, 160), outline=(72, 24, 24), width=2)
    de.rectangle([bx0 + 6, by0 + 6, bx1 - 6, by1 - 6], fill=(34, 3, 3))

    warn = "股市有风险  入市需谨慎"
    bbox = draw.textbbox((0, 0), warn, font=f_warn)
    ww, wh = bbox[2] - bbox[0], bbox[3] - bbox[1]
    wx = bx0 + (bx1 - bx0 - ww) // 2
    wy = by0 + (by1 - by0 - wh) // 2 - 8
    draw.text((wx + 3, wy + 3), warn, font=f_warn, fill=(78, 6, 6))
    draw.text((wx, wy), warn, font=f_warn, fill=(250, 242, 224))
    de.text((wx, wy), warn, font=f_warn, fill=(80, 68, 52))

    return _img_to_png_bytes(img), _img_to_png_bytes(em)


def gen_wall_clock_texture(size: int = 512) -> bytes:
    """Vintage round office quartz wall clock."""
    img = Image.new("RGB", (size, size), (236, 235, 230))
    d = ImageDraw.Draw(img)
    cx, cy = size // 2, size // 2
    r_outer = size // 2 - 14
    d.ellipse([cx - r_outer, cy - r_outer, cx + r_outer, cy + r_outer], fill=(246, 245, 240), outline=(64, 68, 74), width=14)
    d.ellipse([cx - r_outer + 18, cy - r_outer + 18, cx + r_outer - 18, cy + r_outer - 18], outline=(176, 178, 182), width=2)
    for m in range(60):
        ang = math.radians(m * 6 - 90)
        is_hr = (m % 5 == 0)
        r0 = r_outer - (40 if is_hr else 26)
        r1 = r_outer - 16
        d.line(
            [(cx + math.cos(ang) * r0, cy + math.sin(ang) * r0), (cx + math.cos(ang) * r1, cy + math.sin(ang) * r1)],
            fill=(26, 28, 32),
            width=6 if is_hr else 2,
        )
    f_num = _load_cn_font(42, bold=True)
    for h in range(1, 13):
        ang = math.radians(h * 30 - 90)
        rn = r_outer - 70
        txt = str(h)
        bb = d.textbbox((0, 0), txt, font=f_num)
        tw, th = bb[2] - bb[0], bb[3] - bb[1]
        d.text((cx + math.cos(ang) * rn - tw / 2, cy + math.sin(ang) * rn - th / 2 - 4), txt, font=f_num, fill=(22, 24, 28))
    for ang_deg, length, width, col in [
        (9 * 30 + 41 * 0.5 - 90, r_outer * 0.50, 11, (24, 26, 30)),
        (41 * 6 - 90, r_outer * 0.72, 7, (34, 36, 40)),
        (28 * 6 - 90, r_outer * 0.80, 3, (194, 30, 30)),
    ]:
        a = math.radians(ang_deg)
        d.line([(cx - math.cos(a) * 18, cy - math.sin(a) * 18), (cx + math.cos(a) * length, cy + math.sin(a) * length)], fill=col, width=width)
    d.ellipse([cx - 10, cy - 10, cx + 10, cy + 10], fill=(194, 30, 30))
    return _img_to_png_bytes(img)


def gen_notice_board_texture(title: str, lines: List[str], w: int = 512, h: int = 512, accent: Tuple[int, int, int] = (158, 26, 26)) -> bytes:
    """Authentic red-header framed brokerage notice / 投资者教育 poster board."""
    img = Image.new("RGB", (w, h), (232, 228, 218))
    d = ImageDraw.Draw(img)
    d.rectangle([10, 10, w - 10, h - 10], fill=(242, 240, 234), outline=(118, 122, 128), width=6)
    d.rectangle([18, 18, w - 18, int(h * 0.22)], fill=accent)
    f_t = _load_cn_font(40, bold=True)
    bb = d.textbbox((0, 0), title, font=f_t)
    tw, th = bb[2] - bb[0], bb[3] - bb[1]
    d.text(((w - tw) // 2, 18 + (int(h * 0.22) - 18 - th) // 2 - 6), title, font=f_t, fill=(250, 244, 226))

    f_body = _load_cn_font(24, bold=False)
    y = int(h * 0.26)
    for ln in lines:
        d.text((34, y), ln, font=f_body, fill=(34, 36, 40))
        y += 42
    d.line([(30, h - 64), (w - 30, h - 64)], fill=(182, 184, 188), width=2)
    f_foot = _load_cn_font(19, bold=True)
    d.text((34, h - 52), "营业部大厅 · 公开行情只读展示", font=f_foot, fill=(152, 34, 34))
    return _img_to_png_bytes(img)


def gen_service_window_sign(title: str, sub: str, w: int = 512, h: int = 160) -> bytes:
    """Red-over-ivory service counter window header plaque ('综合业务' / '开户咨询' etc.)."""
    img = Image.new("RGB", (w, h), (238, 234, 226))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, w - 1, h - 1], fill=(152, 22, 24), outline=(214, 178, 96), width=5)
    f_big = _load_cn_font(78, bold=True)
    f_sm = _load_cn_font(26, bold=False)
    bb = d.textbbox((0, 0), title, font=f_big)
    tw, th = bb[2] - bb[0], bb[3] - bb[1]
    d.text(((w - tw) // 2, (h - th) // 2 - 18), title, font=f_big, fill=(250, 242, 222))
    bb2 = d.textbbox((0, 0), sub, font=f_sm)
    d.text(((w - (bb2[2] - bb2[0])) // 2, h - 38), sub, font=f_sm, fill=(238, 206, 138))
    return _img_to_png_bytes(img)


def gen_crt_stock_screen_texture(variant: int = 0, size: int = 512) -> Tuple[bytes, bytes]:
    """
    Classic ~2006 Chinese Qianlong / Dazhihui CRT terminal screen:
    pitch-black glass, yellow/white intraday curve, red/green 5-level order book, bottom ticker.
    """
    img = Image.new("RGB", (size, size), (5, 7, 9))
    d = ImageDraw.Draw(img)

    d.rectangle([0, 0, size, 40], fill=(18, 22, 28))
    f_hd = _load_cn_font(22, bold=True)
    f_sm = _load_cn_font(16, bold=False)
    headers = [
        "000001 上证指数  实时分时",
        "600519 个股行情  五档盘口",
        "NVDA  美股实时行情  分时",
        "00700 腾讯控股  盘中走势",
    ]
    pcts = ["+2.18%", "+2.42%", "+3.15%", "-0.64%"]
    hd_cols = [(248, 72, 68), (248, 72, 68), (248, 72, 68), (42, 214, 96)]
    d.text((14, 8), headers[variant % len(headers)], font=f_hd, fill=(242, 202, 58))
    bb = d.textbbox((0, 0), pcts[variant % len(pcts)], font=f_hd)
    d.text((size - (bb[2] - bb[0]) - 12, 8), pcts[variant % len(pcts)], font=f_hd, fill=hd_cols[variant % 4])

    # Main intraday chart
    gx0, gy0, gx1, gy1 = 16, 50, 344, 354
    d.rectangle([gx0, gy0, gx1, gy1], outline=(116, 34, 34), width=2)
    for k in range(1, 4):
        yy = gy0 + (gy1 - gy0) * k // 4
        col = (148, 46, 46) if k == 2 else (64, 28, 28)
        d.line([(gx0, yy), (gx1, yy)], fill=col, width=1)
    for k in range(1, 4):
        xx = gx0 + (gx1 - gx0) * k // 4
        d.line([(xx, gy0), (xx, gy1)], fill=(64, 28, 28), width=1)

    pts_w, pts_y = [], []
    n_pts = 70
    for i in range(n_pts):
        u = i / (n_pts - 1)
        x = gx0 + 6 + u * (gx1 - gx0 - 12)
        wave1 = math.sin(u * 9.0 + variant * 1.2) * 0.16 + math.sin(u * 23.0 + variant * 0.7) * 0.045
        trend = (0.32 * u - 0.10) if variant in (0, 2) else (0.18 * u - 0.16 if variant == 1 else -0.05 * u + 0.04)
        y_w = gy1 - (0.47 + trend + wave1) * (gy1 - gy0 - 16)
        y_avg = gy1 - (0.45 + trend * 0.85 + math.sin(u * 4.2 + variant) * 0.065) * (gy1 - gy0 - 16)
        pts_w.append((x, max(gy0 + 8, min(gy1 - 8, y_w))))
        pts_y.append((x, max(gy0 + 8, min(gy1 - 8, y_avg))))
    d.line(pts_y, fill=(235, 198, 52), width=2)
    d.line(pts_w, fill=(238, 242, 248), width=2)

    # Volume histogram
    vy0, vy1 = 366, 494
    d.rectangle([gx0, vy0, gx1, vy1], outline=(98, 30, 30), width=2)
    for i in range(46):
        x = gx0 + 6 + i * ((gx1 - gx0 - 14) / 46.0)
        h_bar = 12 + int((math.sin(i * 0.85 + variant * 1.5) * 0.5 + 0.5) * 96)
        col = (236, 64, 60) if (i % 3 != 0) else (42, 212, 96)
        d.rectangle([x, vy1 - h_bar, x + 4, vy1 - 2], fill=col)

    # Five-level order book
    rx0 = 352
    d.rectangle([rx0, 50, size - 12, 494], outline=(98, 30, 30), width=2)
    y_cur = 60
    base_p = [33.85, 168.40, 142.60, 412.20][variant % 4]
    for idx, lbl in enumerate(["卖五", "卖四", "卖三", "卖二", "卖一"]):
        d.text((rx0 + 8, y_cur), lbl, font=f_sm, fill=(202, 208, 216))
        d.text((rx0 + 52, y_cur), f"{base_p + (5 - idx) * 0.02:.2f}", font=f_sm, fill=(246, 74, 70))
        d.text((rx0 + 112, y_cur), f"{90 + idx * 42}", font=f_sm, fill=(238, 198, 56))
        y_cur += 32
    d.line([(rx0 + 4, y_cur + 4), (size - 16, y_cur + 4)], fill=(124, 44, 44), width=2)
    y_cur += 14
    for idx, lbl in enumerate(["买一", "买二", "买三", "买四", "买五"]):
        d.text((rx0 + 8, y_cur), lbl, font=f_sm, fill=(202, 208, 216))
        d.text((rx0 + 52, y_cur), f"{base_p - (idx + 1) * 0.02:.2f}", font=f_sm, fill=(44, 222, 100))
        d.text((rx0 + 112, y_cur), f"{180 + idx * 52}", font=f_sm, fill=(238, 198, 56))
        y_cur += 32
    d.text((rx0 + 8, 434), "委比 +31.6%", font=f_sm, fill=(246, 74, 70))
    d.text((rx0 + 8, 462), "量比   1.74", font=f_sm, fill=(238, 198, 56))

    arr = np.asarray(img, dtype=np.float32)
    arr[::2, :, :] *= 0.88
    out = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), mode="RGB")
    em = Image.fromarray(np.clip(arr * 0.85, 0, 255).astype(np.uint8), mode="RGB")
    return _img_to_png_bytes(out), _img_to_png_bytes(em)


def gen_led_backplate_texture(size: int = 512) -> bytes:
    """Pitch-black LED dot-matrix backing with fine physical module seams."""
    arr = np.full((size, size, 3), 5, dtype=np.uint8)
    arr[::4, :, :] = 11
    arr[:, ::4, :] = 11
    # Subtle cabinet seam lines
    arr[::size // 2, :, :] = 18
    arr[:, ::size // 2, :] = 18
    return _img_to_png_bytes(Image.fromarray(arr, mode="RGB"))


def gen_perforated_chair_textures(size: int = 512) -> Tuple[bytes, bytes, bytes]:
    """Classic 2006 Chinese brokerage perforated blue-grey steel waiting bench."""
    fbm = _fbm_noise(size, size, seed=708, octaves=3)
    yy, xx = np.mgrid[0:size, 0:size]
    gx = (xx % 20) - 10
    gy = (yy % 20) - 10
    dist = np.sqrt(gx * gx + gy * gy)
    hole = np.clip(1.0 - (dist - 3.6) / 1.5, 0.0, 1.0)
    margin = 36
    mask = np.ones((size, size), dtype=np.float32)
    mask[:margin, :] = 0.0; mask[-margin:, :] = 0.0; mask[:, :margin] = 0.0; mask[:, -margin:] = 0.0
    hole *= mask

    r = (54.0 + (fbm - 0.5) * 10.0) * (1.0 - hole * 0.72)
    g = (78.0 + (fbm - 0.5) * 10.0) * (1.0 - hole * 0.72)
    b = (102.0 + (fbm - 0.5) * 10.0) * (1.0 - hole * 0.72)
    albedo = Image.fromarray(np.clip(np.stack([r, g, b], axis=-1), 0, 255).astype(np.uint8), mode="RGB")
    normal = _height_to_normal(1.0 - hole * 0.85, strength=3.5)
    ao = np.clip(1.0 - hole * 0.55, 0.35, 1.0)
    rough = np.clip(0.36 + hole * 0.45, 0.24, 0.90)
    metal = np.clip(0.70 - hole * 0.45, 0.15, 0.78)
    orm = _make_orm(ao, rough, metal)
    return _img_to_png_bytes(albedo), _img_to_png_bytes(normal), _img_to_png_bytes(orm)


def gen_oak_desk_textures(w: int = 1024, h: int = 512) -> Tuple[bytes, bytes, bytes]:
    """Authentic ~2006 brokerage counter light oak wood laminate + edge trim."""
    fbm = _fbm_noise(h, w, seed=809, octaves=5)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    rings = np.sin((yy * 0.14 + fbm * 10.0) + np.sin(xx * 0.008) * 2.4) * 0.5 + 0.5
    grain = np.power(rings, 1.8) * 0.62 + fbm * 0.38

    r = 138.0 + grain * 48.0
    g = 102.0 + grain * 38.0
    b = 64.0 + grain * 24.0
    albedo = Image.fromarray(np.clip(np.stack([r, g, b], axis=-1), 0, 255).astype(np.uint8), mode="RGB")
    normal = _height_to_normal(grain * 0.5, strength=1.5)
    ao = np.ones((h, w), dtype=np.float32) * 0.94
    rough = np.clip(0.40 + (1.0 - grain) * 0.18, 0.30, 0.68)
    metal = np.full((h, w), 0.02, dtype=np.float32)
    orm = _make_orm(ao, rough, metal)
    return _img_to_png_bytes(albedo), _img_to_png_bytes(normal), _img_to_png_bytes(orm)


def gen_retro_keyboard_texture(w: int = 512, h: int = 256) -> bytes:
    """Vintage 2006 beige mechanical keyboard layout + magnetic card reader slot."""
    img = Image.new("RGB", (w, h), (206, 200, 186))
    d = ImageDraw.Draw(img)
    d.rectangle([8, 8, w - 8, h - 8], outline=(158, 152, 138), width=4)
    d.rectangle([w - 160, 14, w - 18, 42], fill=(58, 56, 52), outline=(134, 128, 116), width=2)
    d.rectangle([w - 152, 24, w - 26, 30], fill=(18, 18, 20))
    for i in range(3):
        d.ellipse([w - 220 + i * 16, 22, w - 210 + i * 16, 32], fill=(68, 214, 92) if i == 0 else (90, 96, 88))
    for row in range(5):
        y0 = 54 + row * 38
        y1 = y0 + 30
        cols = 14 if row < 4 else 8
        for c in range(cols):
            x0 = 18 + c * (34 if row < 4 else 58)
            x1 = x0 + (28 if row < 4 else 50)
            if x1 > w - 18:
                break
            col = (222, 216, 204) if (0 < c < cols - 1) else (184, 178, 166)
            d.rectangle([x0, y0, x1, y1], fill=col, outline=(132, 126, 114), width=2)
    return _img_to_png_bytes(img)


def gen_notebook_texture(size: int = 256) -> bytes:
    img = Image.new("RGB", (size, size), (242, 240, 232))
    d = ImageDraw.Draw(img)
    for i in range(12):
        y = 14 + i * 20
        d.rectangle([4, y, 22, y + 6], fill=(56, 60, 66))
    for i in range(10):
        y = 32 + i * 22
        d.line([(30, y), (size - 12, y)], fill=(176, 194, 214), width=1)
    d.line([(42, 48), (112, 46), (168, 50)], fill=(48, 86, 168), width=2)
    d.line([(42, 70), (138, 69), (195, 72)], fill=(48, 86, 168), width=2)
    d.line([(42, 92), (96, 91)], fill=(182, 42, 42), width=2)
    return _img_to_png_bytes(img)


# ---------------------------------------------------------------------------
# Textured PBR glTF 2.0 (.glb) Builder
# ---------------------------------------------------------------------------

@dataclass
class TexPBRMat:
    name: str
    base_color: Tuple[float, float, float, float] = (1.0, 1.0, 1.0, 1.0)
    metallic: float = 0.0
    roughness: float = 0.5
    emissive: Tuple[float, float, float] = (0.0, 0.0, 0.0)
    emissive_strength: float = 1.0
    clearcoat: float = 0.0
    clearcoat_roughness: float = 0.1
    double_sided: bool = False
    base_color_png: Optional[bytes] = None
    normal_png: Optional[bytes] = None
    orm_png: Optional[bytes] = None
    emissive_png: Optional[bytes] = None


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


class TexturedGlbBuilder:
    def __init__(self, name: str) -> None:
        self.name = name
        self.materials: List[TexPBRMat] = []
        self.mat_map: Dict[str, int] = {}
        self.buckets: Dict[int, List[Tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]]] = {}
        self.total_tris = 0

    def _mat_idx(self, mat: TexPBRMat) -> int:
        if mat.name not in self.mat_map:
            self.mat_map[mat.name] = len(self.materials)
            self.materials.append(mat)
        return self.mat_map[mat.name]

    def add_mesh(self, mat: TexPBRMat, pos: np.ndarray, nrm: np.ndarray, uv: np.ndarray, idx: np.ndarray) -> None:
        m = self._mat_idx(mat)
        self.buckets.setdefault(m, []).append((
            np.asarray(pos, dtype=np.float32),
            np.asarray(nrm, dtype=np.float32),
            np.asarray(uv, dtype=np.float32),
            np.asarray(idx, dtype=np.uint32),
        ))
        self.total_tris += len(idx) // 3

    def add_quad(
        self,
        mat: TexPBRMat,
        p0: Tuple[float, float, float],
        p1: Tuple[float, float, float],
        p2: Tuple[float, float, float],
        p3: Tuple[float, float, float],
        uv_scale: Tuple[float, float] = (1.0, 1.0),
        uv_origin: Tuple[float, float] = (0.0, 0.0),
    ) -> None:
        """CCW quad: p0=bottom-left, p1=bottom-right, p2=top-right, p3=top-left."""
        v0, v1, v2, v3 = [np.array(p, dtype=np.float32) for p in (p0, p1, p2, p3)]
        n = np.cross(v1 - v0, v2 - v0)
        nl = float(np.linalg.norm(n))
        n = n / nl if nl > 1e-7 else np.array([0.0, 1.0, 0.0], dtype=np.float32)
        su, sv = uv_scale
        u0, v0o = uv_origin
        uvs = np.array(
            [(u0, v0o + sv), (u0 + su, v0o + sv), (u0 + su, v0o), (u0, v0o)],
            dtype=np.float32,
        )
        pos = np.array([v0, v1, v2, v3], dtype=np.float32)
        nrm = np.array([n, n, n, n], dtype=np.float32)
        idx = np.array([0, 1, 2, 0, 2, 3], dtype=np.uint32)
        self.add_mesh(mat, pos, nrm, uvs, idx)

    def add_box(
        self,
        mat: TexPBRMat,
        size: Tuple[float, float, float],
        center: Tuple[float, float, float],
        uv_repeat_per_m: float = 0.0,
        yaw_deg: float = 0.0,
        pitch_deg: float = 0.0,
    ) -> None:
        sx, sy, sz = size
        hx, hy, hz = sx * 0.5, sy * 0.5, sz * 0.5
        cx, cy, cz = center
        ry = math.radians(yaw_deg)
        rx = math.radians(pitch_deg)
        cy_, sy_ = math.cos(ry), math.sin(ry)
        cx_, sx_ = math.cos(rx), math.sin(rx)

        def xf(pt: Tuple[float, float, float]) -> Tuple[float, float, float]:
            x, y, z = pt
            y1 = y * cx_ - z * sx_
            z1 = y * sx_ + z * cx_
            x2 = x * cy_ + z1 * sy_
            z2 = -x * sy_ + z1 * cy_
            return (cx + x2, cy + y1, cz + z2)

        def uvs(w_m: float, h_m: float) -> Tuple[float, float]:
            if uv_repeat_per_m > 0.0:
                return (w_m * uv_repeat_per_m, h_m * uv_repeat_per_m)
            return (1.0, 1.0)

        self.add_quad(mat, xf((-hx, -hy, hz)), xf((hx, -hy, hz)), xf((hx, hy, hz)), xf((-hx, hy, hz)), uvs(sx, sy))
        self.add_quad(mat, xf((hx, -hy, -hz)), xf((-hx, -hy, -hz)), xf((-hx, hy, -hz)), xf((hx, hy, -hz)), uvs(sx, sy))
        self.add_quad(mat, xf((hx, -hy, hz)), xf((hx, -hy, -hz)), xf((hx, hy, -hz)), xf((hx, hy, hz)), uvs(sz, sy))
        self.add_quad(mat, xf((-hx, -hy, -hz)), xf((-hx, -hy, hz)), xf((-hx, hy, hz)), xf((-hx, hy, -hz)), uvs(sz, sy))
        self.add_quad(mat, xf((-hx, hy, hz)), xf((hx, hy, hz)), xf((hx, hy, -hz)), xf((-hx, hy, -hz)), uvs(sx, sz))
        self.add_quad(mat, xf((-hx, -hy, -hz)), xf((hx, -hy, -hz)), xf((hx, -hy, hz)), xf((-hx, -hy, hz)), uvs(sx, sz))

    def add_cylinder(
        self,
        mat: TexPBRMat,
        radius: float,
        height: float,
        center: Tuple[float, float, float],
        axis: str = "y",
        segs: int = 16,
        radius_top: Optional[float] = None,
    ) -> None:
        cx, cy, cz = center
        hh = height * 0.5
        rt = radius if radius_top is None else radius_top
        pos, nrm, uv, idx = [], [], [], []

        def to_world(a: float, b: float, c: float) -> Tuple[float, float, float]:
            if axis == "y":
                return (cx + a, cy + c, cz + b)
            elif axis == "z":
                return (cx + a, cy + b, cz + c)
            return (cx + c, cy + b, cz + a)

        def to_nrm(a: float, b: float) -> Tuple[float, float, float]:
            if axis == "y":
                return (a, 0.0, b)
            elif axis == "z":
                return (a, b, 0.0)
            return (0.0, b, a)

        for i in range(segs + 1):
            ang = 2.0 * math.pi * i / segs
            ca, sa = math.cos(ang), math.sin(ang)
            pos.append(to_world(ca * radius, sa * radius, -hh))
            nrm.append(to_nrm(ca, sa))
            uv.append((i / segs, 1.0))
            pos.append(to_world(ca * rt, sa * rt, hh))
            nrm.append(to_nrm(ca, sa))
            uv.append((i / segs, 0.0))
        for i in range(segs):
            b0 = i * 2
            if axis == "y":
                idx.extend([b0, b0 + 1, b0 + 2, b0 + 2, b0 + 1, b0 + 3])
            else:
                idx.extend([b0, b0 + 2, b0 + 1, b0 + 2, b0 + 3, b0 + 1])

        for cap_sign in (-1.0, 1.0):
            base_v = len(pos)
            cn = (0.0, cap_sign, 0.0) if axis == "y" else ((0.0, 0.0, cap_sign) if axis == "z" else (cap_sign, 0.0, 0.0))
            pos.append(to_world(0.0, 0.0, cap_sign * hh))
            nrm.append(cn)
            uv.append((0.5, 0.5))
            cap_r = radius if cap_sign < 0 else rt
            for i in range(segs + 1):
                ang = 2.0 * math.pi * i / segs
                ca, sa = math.cos(ang), math.sin(ang)
                pos.append(to_world(ca * cap_r, sa * cap_r, cap_sign * hh))
                nrm.append(cn)
                uv.append((0.5 + ca * 0.5, 0.5 - sa * 0.5))
            for i in range(segs):
                v1 = base_v + 1 + i
                v2 = base_v + 2 + i
                if (cap_sign > 0 and axis != "y") or (cap_sign < 0 and axis == "y"):
                    idx.extend([base_v, v1, v2])
                else:
                    idx.extend([base_v, v2, v1])

        self.add_mesh(mat, np.array(pos), np.array(nrm), np.array(uv), np.array(idx))

    def export_glb(self, out_path: str) -> Tuple[int, int]:
        os.makedirs(os.path.dirname(out_path), exist_ok=True)
        bin_chunks = bytearray()
        buffer_views: List[dict] = []
        accessors: List[dict] = []
        gltf_mats: List[dict] = []
        gltf_meshes: List[dict] = []
        gltf_nodes: List[dict] = [{"name": self.name, "children": []}]
        images: List[dict] = []
        textures: List[dict] = []
        samplers: List[dict] = [{"magFilter": 9729, "minFilter": 9987, "wrapS": 10497, "wrapT": 10497}]
        used_exts = set()

        def append_bv(raw: bytes, target: Optional[int] = None) -> int:
            while len(bin_chunks) % 4 != 0:
                bin_chunks.append(0)
            off = len(bin_chunks)
            bin_chunks.extend(raw)
            bv: dict = {"buffer": 0, "byteOffset": off, "byteLength": len(raw)}
            if target is not None:
                bv["target"] = target
            buffer_views.append(bv)
            return len(buffer_views) - 1

        def add_png_texture(png_bytes: bytes) -> int:
            bv = append_bv(png_bytes, target=None)
            images.append({"bufferView": bv, "mimeType": "image/png"})
            tex_idx = len(textures)
            textures.append({"sampler": 0, "source": len(images) - 1})
            return tex_idx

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
                "metallicFactor": 1.0 if mat.orm_png is not None else round(mat.metallic, 4),
                "roughnessFactor": 1.0 if mat.orm_png is not None else round(mat.roughness, 4),
            }
            if mat.base_color_png is not None:
                pbr["baseColorTexture"] = {"index": add_png_texture(mat.base_color_png)}
            md: dict = {"name": mat.name, "pbrMetallicRoughness": pbr}
            if mat.normal_png is not None:
                md["normalTexture"] = {"index": add_png_texture(mat.normal_png), "scale": 1.0}
            if mat.orm_png is not None:
                orm_tex = add_png_texture(mat.orm_png)
                pbr["metallicRoughnessTexture"] = {"index": orm_tex}
                md["occlusionTexture"] = {"index": orm_tex, "strength": 0.9}

            exts: dict = {}
            if mat.emissive_png is not None:
                md["emissiveTexture"] = {"index": add_png_texture(mat.emissive_png)}
                md["emissiveFactor"] = [1.0, 1.0, 1.0]
            elif any(e > 1e-4 for e in mat.emissive):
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
            "asset": {"version": "2.0", "generator": "HoloDesk 3D V12.1 CN2006 Brokerage Hall PBR Generator"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": gltf_nodes,
            "meshes": gltf_meshes,
            "materials": gltf_mats,
            "buffers": [{"byteLength": len(bin_chunks)}],
            "bufferViews": buffer_views,
            "accessors": accessors,
        }
        if images:
            gltf["images"] = images
            gltf["textures"] = textures
            gltf["samplers"] = samplers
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


# ---------------------------------------------------------------------------
# Architectural Builders (V12.1)
# ---------------------------------------------------------------------------

def _add_waiting_chair_bank(
    b: TexturedGlbBuilder,
    seat_mat: TexPBRMat,
    chrome_mat: TexPBRMat,
    beam_mat: TexPBRMat,
    x_center: float,
    z_pos: float,
    seats: int = 4,
    yaw_deg: float = 0.0,
) -> None:
    """Classic ~2006 Chinese brokerage perforated blue-grey steel waiting bench facing the big board (-Z)."""
    rad = math.radians(yaw_deg)
    cr, sr = math.cos(rad), math.sin(rad)

    def xf(lx: float, ly: float, lz: float) -> Tuple[float, float, float]:
        return (x_center + lx * cr + lz * sr, ly, z_pos - lx * sr + lz * cr)

    pitch = 0.52
    total_len = seats * pitch
    # Heavy steel underframe
    b.add_box(beam_mat, (total_len - 0.10, 0.055, 0.065), xf(0.0, 0.335, 0.0), yaw_deg=yaw_deg)
    for lx in (-total_len * 0.36, total_len * 0.36):
        b.add_box(beam_mat, (0.065, 0.045, 0.48), xf(lx, 0.022, 0.0), yaw_deg=yaw_deg)
        b.add_box(beam_mat, (0.065, 0.32, 0.065), xf(lx, 0.18, 0.0), yaw_deg=yaw_deg)

    for i in range(seats):
        lx = -total_len * 0.5 + pitch * (i + 0.5)
        # Seat pan (facing -Z so seat extends toward -Z and backrest is on +Z)
        b.add_box(seat_mat, (0.45, 0.032, 0.44), xf(lx, 0.405, -0.02), yaw_deg=yaw_deg, pitch_deg=-4.0)
        # Backrest tilted gently rearward (+Z)
        b.add_box(seat_mat, (0.45, 0.42, 0.032), xf(lx, 0.64, 0.19), yaw_deg=yaw_deg, pitch_deg=8.0)
        # Chrome side brackets
        b.add_box(chrome_mat, (0.024, 0.024, 0.34), xf(lx - 0.225, 0.39, 0.0), yaw_deg=yaw_deg)
        b.add_box(chrome_mat, (0.024, 0.024, 0.34), xf(lx + 0.225, 0.39, 0.0), yaw_deg=yaw_deg)
    # Shared chrome armrests
    for k in range(seats + 1):
        lx = -total_len * 0.5 + k * pitch
        b.add_box(chrome_mat, (0.030, 0.026, 0.34), xf(lx, 0.57, 0.02), yaw_deg=yaw_deg)
        b.add_box(chrome_mat, (0.026, 0.17, 0.026), xf(lx, 0.485, -0.12), yaw_deg=yaw_deg)


def _add_crt_kiosk(
    b: TexturedGlbBuilder,
    body_mat: TexPBRMat,
    dark_mat: TexPBRMat,
    chrome_mat: TexPBRMat,
    screen_mat: TexPBRMat,
    x: float,
    z: float,
    yaw_deg: float = 0.0,
) -> None:
    """Classic ~2006 Chinese brokerage beige self-service CRT order/query terminal on steel pedestal."""
    rad = math.radians(yaw_deg)
    cr, sr = math.cos(rad), math.sin(rad)

    def xf(lx: float, ly: float, lz: float) -> Tuple[float, float, float]:
        return (x + lx * cr + lz * sr, ly, z - lx * sr + lz * cr)

    # Pedestal cabinet
    b.add_box(body_mat, (0.48, 0.88, 0.42), xf(0.0, 0.44, 0.0), yaw_deg=yaw_deg)
    b.add_box(dark_mat, (0.46, 0.08, 0.40), xf(0.0, 0.04, 0.0), yaw_deg=yaw_deg)
    # Slanted keyboard & magnetic-card reader shelf
    b.add_box(body_mat, (0.52, 0.07, 0.26), xf(0.0, 0.90, 0.26), yaw_deg=yaw_deg)
    b.add_box(chrome_mat, (0.36, 0.022, 0.14), xf(0.0, 0.945, 0.27), yaw_deg=yaw_deg)
    b.add_box(dark_mat, (0.14, 0.018, 0.05), xf(-0.14, 0.956, 0.28), yaw_deg=yaw_deg)
    # CRT hood
    b.add_box(body_mat, (0.48, 0.50, 0.40), xf(0.0, 1.24, -0.02), yaw_deg=yaw_deg)
    b.add_box(dark_mat, (0.40, 0.34, 0.045), xf(0.0, 1.25, 0.185), yaw_deg=yaw_deg)
    # Glowing CRT screen facing local +Z
    hw, hh = 0.16, 0.125
    sy0, sy1 = 1.25 - hh, 1.25 + hh
    b.add_quad(
        screen_mat,
        xf(-hw, sy0, 0.212),
        xf(hw, sy0, 0.212),
        xf(hw, sy1, 0.212),
        xf(-hw, sy1, 0.212),
    )


def _add_potted_plant(
    b: TexturedGlbBuilder,
    pot_mat: TexPBRMat,
    soil_mat: TexPBRMat,
    leaf_mat: TexPBRMat,
    x: float,
    z: float,
    scale: float = 1.0,
) -> None:
    """Vintage office terracotta ceramic planter with layered broad-leaf ficus for 2006 brokerage corner."""
    s = scale
    # Tapered ceramic pot and saucer
    b.add_cylinder(pot_mat, radius=0.18 * s, height=0.05 * s, center=(x, 0.025 * s, z), segs=14, radius_top=0.19 * s)
    b.add_cylinder(pot_mat, radius=0.14 * s, height=0.32 * s, center=(x, 0.20 * s, z), segs=14, radius_top=0.18 * s)
    b.add_cylinder(soil_mat, radius=0.165 * s, height=0.02 * s, center=(x, 0.355 * s, z), segs=12)
    # Woody central stems
    b.add_cylinder(soil_mat, radius=0.026 * s, height=0.58 * s, center=(x, 0.64 * s, z), segs=8, radius_top=0.016 * s)
    # Layered foliage clusters (angled flat boxes simulating ficus leaves)
    rng = np.random.default_rng(77)
    for k in range(18):
        ang = k * 2.39996
        rad = (0.10 + (k % 4) * 0.07) * s
        ly = (0.68 + (k % 5) * 0.115) * s
        lx = x + math.cos(ang) * rad
        lz = z + math.sin(ang) * rad
        b.add_box(
            leaf_mat,
            ((0.20 + 0.04 * (k % 3)) * s, 0.016 * s, (0.16 + 0.04 * (k % 2)) * s),
            (lx, ly, lz),
            yaw_deg=float(math.degrees(ang) + (k % 3) * 18),
            pitch_deg=20.0 + (k % 4) * 10.0,
        )


def build_cn2006_brokerage_hall(models_dir: str) -> Tuple[int, int]:
    b = TexturedGlbBuilder("cn2006_brokerage_hall")

    fl_alb, fl_nrm, fl_orm = gen_ceramic_floor_textures(1024)
    ceil_alb, ceil_nrm, ceil_orm = gen_ceiling_grid_textures(512)
    fix_alb, fix_em = gen_fluorescent_fixture_textures(512)
    wall_alb, wall_nrm, wall_orm = gen_wall_plaster_textures(1024, 512)
    col_alb, col_nrm, col_orm = gen_column_stripe_textures(512, 1024)
    sign_alb, sign_em = gen_header_signage_texture(2048, 320)
    clock_png = gen_wall_clock_texture(512)
    notice_a = gen_notice_board_texture(
        "投资者教育专栏",
        ["1. 沪深A股交易时间 9:30-15:00", "2. 港股与恒生指数同步看板", "3. 美股核心指数与龙头行情", "4. 大屏眼控点选切换3D K线", "5. 市场有风险 投资须谨慎"],
    )
    notice_b = gen_notice_board_texture(
        "营业部业务公告",
        ["• 18 标的全球公开行情展示", "• 支持 15m / 1H / 4H / 日K 切换", "• 异动预警空间定向声光提醒", "• 本终端仅作行情可视化展示", "• 不办理任何证券委托下单"],
        accent=(28, 64, 118),
    )
    win_s1 = gen_service_window_sign("综合业务", "开户 · 资料变更")
    win_s2 = gen_service_window_sign("开户咨询", "投资者适当性服务")
    win_s3 = gen_service_window_sign("行情服务", "实时资讯 · 业务查询")
    win_s4 = gen_service_window_sign("风险提示", "理性投资 · 价值投资")
    chair_alb, chair_nrm, chair_orm = gen_perforated_chair_textures(512)
    kiosk_scr0, kiosk_em0 = gen_crt_stock_screen_texture(variant=0, size=512)
    kiosk_scr1, kiosk_em1 = gen_crt_stock_screen_texture(variant=1, size=512)
    led_back_png = gen_led_backplate_texture(512)

    m_floor = TexPBRMat("cn2006_ceramic_floor", base_color_png=fl_alb, normal_png=fl_nrm, orm_png=fl_orm, clearcoat=0.62, clearcoat_roughness=0.10)
    m_ceiling = TexPBRMat("cn2006_acoustic_ceiling", base_color_png=ceil_alb, normal_png=ceil_nrm, orm_png=ceil_orm)
    m_light_panel = TexPBRMat("cn2006_fluorescent_bank", base_color_png=fix_alb, emissive_png=fix_em, emissive_strength=1.85, roughness=0.32, metallic=0.16)
    m_wall = TexPBRMat("cn2006_wall_plaster", base_color_png=wall_alb, normal_png=wall_nrm, orm_png=wall_orm)
    m_wainscot = TexPBRMat("cn2006_wainscot", base_color=_srgb_hex("#7A3530"), metallic=0.04, roughness=0.48, clearcoat=0.12)
    m_dado_trim = TexPBRMat("cn2006_dado_rail", base_color=_srgb_hex("#3E2117"), metallic=0.06, roughness=0.42)
    m_column = TexPBRMat("cn2006_striped_column", base_color_png=col_alb, normal_png=col_nrm, orm_png=col_orm)
    m_granite = TexPBRMat("cn2006_granite_plinth", base_color=_srgb_hex("#2B2D30"), metallic=0.10, roughness=0.24, clearcoat=0.45)
    m_sign = TexPBRMat("cn2006_header_sign", base_color_png=sign_alb, emissive_png=sign_em, emissive_strength=1.05, roughness=0.56)
    m_aluminum = TexPBRMat("cn2006_brushed_aluminum", base_color=_srgb_hex("#8C9298"), metallic=0.88, roughness=0.28)
    m_alum_trim = TexPBRMat("cn2006_ceiling_trim", base_color=_srgb_hex("#B6BCC2"), metallic=0.75, roughness=0.34)
    m_dark_bezel = TexPBRMat("cn2006_led_inner_bezel", base_color=_srgb_hex("#101214"), metallic=0.30, roughness=0.55)
    m_led_back = TexPBRMat("cn2006_led_backplate", base_color_png=led_back_png, metallic=0.04, roughness=0.88)
    m_led_red_trim = TexPBRMat("cn2006_red_led_trim", base_color=_srgb_hex("#4A0808"), emissive=_srgb_hex("#E01A14"), emissive_strength=1.45, roughness=0.35)
    m_clock = TexPBRMat("cn2006_wall_clock", base_color_png=clock_png, roughness=0.18, clearcoat=0.72, clearcoat_roughness=0.05)
    m_notice_a = TexPBRMat("cn2006_notice_left", base_color_png=notice_a, roughness=0.22, clearcoat=0.55, clearcoat_roughness=0.08)
    m_notice_b = TexPBRMat("cn2006_notice_right", base_color_png=notice_b, roughness=0.22, clearcoat=0.55, clearcoat_roughness=0.08)
    m_win_s1 = TexPBRMat("cn2006_win_sign_1", base_color_png=win_s1, roughness=0.38)
    m_win_s2 = TexPBRMat("cn2006_win_sign_2", base_color_png=win_s2, roughness=0.38)
    m_win_s3 = TexPBRMat("cn2006_win_sign_3", base_color_png=win_s3, roughness=0.38)
    m_win_s4 = TexPBRMat("cn2006_win_sign_4", base_color_png=win_s4, roughness=0.38)
    m_counter = TexPBRMat("cn2006_service_counter", base_color=_srgb_hex("#D4CEBE"), metallic=0.04, roughness=0.36, clearcoat=0.28)
    m_counter_top = TexPBRMat("cn2006_counter_stone", base_color=_srgb_hex("#5E615C"), metallic=0.08, roughness=0.20, clearcoat=0.50)
    m_glass = TexPBRMat("cn2006_tinted_glass", base_color=(0.22, 0.32, 0.36, 0.26), metallic=0.1, roughness=0.06, clearcoat=0.85, double_sided=True)
    m_chair = TexPBRMat("cn2006_chair_steel", base_color_png=chair_alb, normal_png=chair_nrm, orm_png=chair_orm)
    m_chrome = TexPBRMat("cn2006_chrome_tube", base_color=_srgb_hex("#C2C8D0"), metallic=0.92, roughness=0.16)
    m_beam = TexPBRMat("cn2006_charcoal_steel", base_color=_srgb_hex("#24282E"), metallic=0.62, roughness=0.44)
    m_kiosk_body = TexPBRMat("cn2006_kiosk_beige", base_color=_srgb_hex("#CBC4B4"), metallic=0.05, roughness=0.52)
    m_kiosk_scr0 = TexPBRMat("cn2006_kiosk_screen_a", base_color_png=kiosk_scr0, emissive_png=kiosk_em0, emissive_strength=1.55, roughness=0.16, clearcoat=0.72)
    m_kiosk_scr1 = TexPBRMat("cn2006_kiosk_screen_b", base_color_png=kiosk_scr1, emissive_png=kiosk_em1, emissive_strength=1.55, roughness=0.16, clearcoat=0.72)
    m_pot = TexPBRMat("cn2006_terracotta_pot", base_color=_srgb_hex("#8E4A32"), metallic=0.02, roughness=0.62)
    m_soil = TexPBRMat("cn2006_soil_bark", base_color=_srgb_hex("#2E2118"), roughness=0.90)
    m_leaf = TexPBRMat("cn2006_ficus_leaf", base_color=_srgb_hex("#1F4D2A"), roughness=0.52, double_sided=True)

    W_HALF = 4.4
    Z_FRONT = -3.60
    Z_BACK = 4.00
    H_CEIL = 3.92
    CEIL_TILE = 0.60

    # 1. Glossy 600mm pale-grey ceramic tile floor
    b.add_quad(
        m_floor,
        (-W_HALF, 0.0, Z_BACK), (W_HALF, 0.0, Z_BACK), (W_HALF, 0.0, Z_FRONT), (-W_HALF, 0.0, Z_FRONT),
        uv_scale=((2 * W_HALF) / 1.2, (Z_BACK - Z_FRONT) / 1.2),
    )

    # 2. Acoustic 600mm grid ceiling aligned to tile coordinates
    b.add_quad(
        m_ceiling,
        (-W_HALF, H_CEIL, Z_FRONT), (W_HALF, H_CEIL, Z_FRONT), (W_HALF, H_CEIL, Z_BACK), (-W_HALF, H_CEIL, Z_BACK),
        uv_scale=((2 * W_HALF) / CEIL_TILE, (Z_BACK - Z_FRONT) / CEIL_TILE),
    )

    # 3. 12 TRUE 3D RECESSED FLUORESCENT COFFERS aligned to 1.2m x 0.6m grid modules (2 tiles wide x 1 tile deep)
    ceil_origin_z = Z_FRONT
    for ix in range(3):
        cx = -2.40 + ix * 2.40  # centered over 1.2m aligned modules
        for iz in range(4):
            cz = ceil_origin_z + 0.60 + iz * 1.80  # -3.0, -1.2, +0.6, +2.4
            # Outer drop bezel frame (4 slim aluminum rails protruding slightly below ceiling)
            b.add_box(m_alum_trim, (1.24, 0.045, 0.045), (cx, H_CEIL - 0.022, cz - 0.305))
            b.add_box(m_alum_trim, (1.24, 0.045, 0.045), (cx, H_CEIL - 0.022, cz + 0.305))
            b.add_box(m_alum_trim, (0.045, 0.045, 0.66), (cx - 0.605, H_CEIL - 0.022, cz))
            b.add_box(m_alum_trim, (0.045, 0.045, 0.66), (cx + 0.605, H_CEIL - 0.022, cz))
            # Glowing recessed diffuser face slightly below ceiling
            b.add_quad(
                m_light_panel,
                (cx - 0.58, H_CEIL - 0.018, cz - 0.28),
                (cx + 0.58, H_CEIL - 0.018, cz - 0.28),
                (cx + 0.58, H_CEIL - 0.018, cz + 0.28),
                (cx - 0.58, H_CEIL - 0.018, cz + 0.28),
            )

    # 4. Perimeter walls (upper plaster + lower 1.05m classic dado wainscot + dark stone skirting)
    dado_h = 1.06
    def add_wall_strip(p0, p1, y0, y1, mat, uv_s):
        b.add_quad(mat, (p0[0], y0, p0[1]), (p1[0], y0, p1[1]), (p1[0], y1, p1[1]), (p0[0], y1, p0[1]), uv_scale=uv_s)

    # Front wall
    add_wall_strip((-W_HALF, Z_FRONT), (W_HALF, Z_FRONT), dado_h, H_CEIL, m_wall, (3.5, 1.6))
    b.add_box(m_wainscot, (2 * W_HALF, dado_h, 0.09), (0.0, dado_h * 0.5, Z_FRONT + 0.045))
    b.add_box(m_dado_trim, (2 * W_HALF, 0.075, 0.14), (0.0, dado_h, Z_FRONT + 0.07))
    b.add_box(m_granite, (2 * W_HALF, 0.14, 0.11), (0.0, 0.07, Z_FRONT + 0.055))
    # Back wall
    add_wall_strip((W_HALF, Z_BACK), (-W_HALF, Z_BACK), dado_h, H_CEIL, m_wall, (3.5, 1.6))
    b.add_box(m_wainscot, (2 * W_HALF, dado_h, 0.09), (0.0, dado_h * 0.5, Z_BACK - 0.045))
    # Left wall
    add_wall_strip((-W_HALF, Z_BACK), (-W_HALF, Z_FRONT), dado_h, H_CEIL, m_wall, (3.2, 1.6))
    b.add_box(m_wainscot, (0.09, dado_h, Z_BACK - Z_FRONT), (-W_HALF + 0.045, dado_h * 0.5, (Z_BACK + Z_FRONT) * 0.5))
    b.add_box(m_dado_trim, (0.14, 0.075, Z_BACK - Z_FRONT), (-W_HALF + 0.07, dado_h, (Z_BACK + Z_FRONT) * 0.5))
    # Right wall
    add_wall_strip((W_HALF, Z_FRONT), (W_HALF, Z_BACK), dado_h, H_CEIL, m_wall, (3.2, 1.6))
    b.add_box(m_wainscot, (0.09, dado_h, Z_BACK - Z_FRONT), (W_HALF - 0.045, dado_h * 0.5, (Z_BACK + Z_FRONT) * 0.5))
    b.add_box(m_dado_trim, (0.14, 0.075, Z_BACK - Z_FRONT), (W_HALF - 0.07, dado_h, (Z_BACK + Z_FRONT) * 0.5))

    # Ceiling cove drop beam above front wall
    b.add_box(m_wall, (2 * W_HALF, 0.16, 0.34), (0.0, H_CEIL - 0.08, Z_FRONT + 0.17))

    # 5. Four iconic striped institutional columns INSIDE FOV (x = ±2.18, z = -1.55 and z = +1.30)
    for px in (-2.18, 2.18):
        for pz in (-1.55, 1.30):
            b.add_box(m_granite, (0.48, 0.16, 0.48), (px, 0.08, pz))
            b.add_box(m_column, (0.42, H_CEIL - 0.16, 0.42), (px, 0.16 + (H_CEIL - 0.16) * 0.5, pz))
            b.add_box(m_alum_trim, (0.46, 0.06, 0.46), (px, H_CEIL - 0.03, pz))

    # 6. GIANT FRONT-WALL LED BIG BOARD HOUSING (MOUNTED HIGH: center y=2.60, width 5.20m x height 1.56m)
    # Inner screen opening = 4.98m x 1.45m -> matches Compose 1920x560dp panel scaled 2.593x
    board_w, board_h = 5.90, 1.80
    board_y = 2.52
    frame_t = 0.085
    frame_d = 0.14
    board_z = Z_FRONT + 0.075

    # Pitch-black modular LED backplate
    b.add_quad(
        m_led_back,
        (-board_w * 0.5 + 0.042, board_y - board_h * 0.5 + 0.042, board_z + 0.014),
        (board_w * 0.5 - 0.042, board_y - board_h * 0.5 + 0.042, board_z + 0.014),
        (board_w * 0.5 - 0.042, board_y + board_h * 0.5 - 0.042, board_z + 0.014),
        (-board_w * 0.5 + 0.042, board_y + board_h * 0.5 - 0.042, board_z + 0.014),
        uv_scale=(6.0, 2.0),
    )
    # Brushed aluminum outer 4 bezel bars
    b.add_box(m_aluminum, (board_w, frame_t, frame_d), (0.0, board_y + board_h * 0.5 - frame_t * 0.5, board_z + 0.04))
    b.add_box(m_aluminum, (board_w, frame_t, frame_d), (0.0, board_y - board_h * 0.5 + frame_t * 0.5, board_z + 0.04))
    b.add_box(m_aluminum, (frame_t, board_h - frame_t * 2, frame_d), (-board_w * 0.5 + frame_t * 0.5, board_y, board_z + 0.04))
    b.add_box(m_aluminum, (frame_t, board_h - frame_t * 2, frame_d), (board_w * 0.5 - frame_t * 0.5, board_y, board_z + 0.04))
    # Inner recessed dark bezel + red LED perimeter accent strip on bottom bar
    inner_w, inner_h = board_w - frame_t * 2, board_h - frame_t * 2
    b.add_box(m_dark_bezel, (inner_w, 0.028, 0.07), (0.0, board_y + inner_h * 0.5 - 0.014, board_z + 0.055))
    b.add_box(m_dark_bezel, (inner_w, 0.028, 0.07), (0.0, board_y - inner_h * 0.5 + 0.014, board_z + 0.055))
    b.add_box(m_led_red_trim, (inner_w * 0.94, 0.016, 0.02), (0.0, board_y - board_h * 0.5 - 0.012, board_z + 0.10))
    # Two vertical modular cabinet seams (3-panel classic LED wall feel)
    for sx in (-0.86, 0.86):
        b.add_box(m_dark_bezel, (0.026, inner_h - 0.04, 0.03), (sx, board_y, board_z + 0.036))

    # 7. CRISP CHINESE FASCIA ABOVE BOARD: "证券交易大厅" + Red Banner "股市有风险 入市需谨慎"
    # Spans y=3.40..3.86, x in [-2.40, +2.40]
    b.add_quad(
        m_sign,
        (-2.40, 3.42, Z_FRONT + 0.04),
        (2.40, 3.42, Z_FRONT + 0.04),
        (2.40, 3.88, Z_FRONT + 0.04),
        (-2.40, 3.88, Z_FRONT + 0.04),
    )

    # 8. WALL CLOCK mounted clearly visible left of the board on front wall
    clock_x, clock_y, clock_z = -3.38, 2.72, Z_FRONT + 0.06
    b.add_cylinder(m_aluminum, radius=0.24, height=0.06, center=(clock_x, clock_y, clock_z), axis="z", segs=24)
    b.add_cylinder(m_clock, radius=0.215, height=0.014, center=(clock_x, clock_y, clock_z + 0.034), axis="z", segs=24)

    # 9. FRONT-WALL INSTITUTIONAL NOTICE BOARDS (left & right of board, visible in wide FOV)
    b.add_box(m_aluminum, (0.64, 0.86, 0.03), (-3.55, 2.12, Z_FRONT + 0.06))
    b.add_quad(m_notice_a, (-3.85, 1.72, Z_FRONT + 0.082), (-3.25, 1.72, Z_FRONT + 0.082), (-3.25, 2.52, Z_FRONT + 0.082), (-3.85, 2.52, Z_FRONT + 0.082))
    b.add_box(m_aluminum, (0.64, 0.86, 0.03), (3.55, 2.12, Z_FRONT + 0.06))
    b.add_quad(m_notice_b, (3.25, 1.72, Z_FRONT + 0.082), (3.85, 1.72, Z_FRONT + 0.082), (3.85, 2.52, Z_FRONT + 0.082), (3.25, 2.52, Z_FRONT + 0.082))

    # 10. CLASSIC BROKERAGE SERVICE COUNTER WINDOWS ALONG LOWER FRONT WALL (y=0..1.10, z=-3.05)
    # Real 2006 brokerages had glass-fronted service counters under the big board with red-header signs!
    counter_z = -3.02
    counter_w = 5.40
    # Lower cabinet & grey-green stone ledge
    b.add_box(m_counter, (counter_w, 0.96, 0.52), (0.0, 0.48, counter_z))
    b.add_box(m_counter_top, (counter_w + 0.10, 0.055, 0.62), (0.0, 0.985, counter_z + 0.04))
    # 4 service window partitions + header signs + tinted glass upper panes
    win_centers = [-1.95, -0.65, 0.65, 1.95]
    win_mats = [m_win_s1, m_win_s2, m_win_s3, m_win_s4]
    for wx, wmat in zip(win_centers, win_mats):
        # Header plaque above window
        b.add_box(m_aluminum, (1.12, 0.18, 0.04), (wx, 1.48, counter_z + 0.10))
        b.add_quad(
            wmat,
            (wx - 0.54, 1.40, counter_z + 0.124),
            (wx + 0.54, 1.40, counter_z + 0.124),
            (wx + 0.54, 1.56, counter_z + 0.124),
            (wx - 0.54, 1.56, counter_z + 0.124),
        )
        # Window sill & vertical aluminum mullions
        b.add_box(m_aluminum, (1.16, 0.035, 0.04), (wx, 1.015, counter_z + 0.10))
        b.add_box(m_glass, (1.12, 0.34, 0.016), (wx, 1.20, counter_z + 0.10))
    for mx in (-2.58, -1.30, 0.0, 1.30, 2.58):
        b.add_box(m_aluminum, (0.05, 0.62, 0.05), (mx, 1.22, counter_z + 0.10))
    # Brushed stainless top rail above windows
    b.add_box(m_aluminum, (counter_w + 0.06, 0.04, 0.06), (0.0, 1.66, counter_z + 0.10))

    # 11. PERFORATED BLUE-GREY STEEL WAITING BENCHES (visible midground flanking center aisle)
    _add_waiting_chair_bank(b, m_chair, m_chrome, m_beam, x_center=-1.42, z_pos=-2.25, seats=3, yaw_deg=0.0)
    _add_waiting_chair_bank(b, m_chair, m_chrome, m_beam, x_center=1.42, z_pos=-2.25, seats=3, yaw_deg=0.0)
    _add_waiting_chair_bank(b, m_chair, m_chrome, m_beam, x_center=-1.42, z_pos=-1.42, seats=2, yaw_deg=0.0)
    _add_waiting_chair_bank(b, m_chair, m_chrome, m_beam, x_center=1.42, z_pos=-1.42, seats=2, yaw_deg=0.0)

    # 12. SELF-SERVICE BEIGE CRT KIOSKS along the inner wall pillars (angled inward, visible in peripheral FOV)
    _add_crt_kiosk(b, m_kiosk_body, m_beam, m_chrome, m_kiosk_scr0, x=-2.86, z=-2.68, yaw_deg=26.0)
    _add_crt_kiosk(b, m_kiosk_body, m_beam, m_chrome, m_kiosk_scr1, x=-2.86, z=-2.02, yaw_deg=26.0)
    _add_crt_kiosk(b, m_kiosk_body, m_beam, m_chrome, m_kiosk_scr1, x=2.86, z=-2.68, yaw_deg=-26.0)
    _add_crt_kiosk(b, m_kiosk_body, m_beam, m_chrome, m_kiosk_scr0, x=2.86, z=-2.02, yaw_deg=-26.0)

    # 13. Potted ficus plants flanking the service counter / board corners
    _add_potted_plant(b, m_pot, m_soil, m_leaf, x=-2.66, z=-3.16, scale=1.08)
    _add_potted_plant(b, m_pot, m_soil, m_leaf, x=2.66, z=-3.16, scale=1.08)

    out_path = os.path.join(models_dir, "cn2006_brokerage_hall.glb")
    return b.export_glb(out_path)


def _add_vintage_crt(
    b: TexturedGlbBuilder,
    beige_mat: TexPBRMat,
    dark_mat: TexPBRMat,
    screen_mat: TexPBRMat,
    x: float,
    y_base: float,
    z: float,
    yaw_deg: float,
    scale: float = 1.0,
) -> None:
    """Authentic ~2006 beige 17-inch CRT monitor angled cleanly toward the viewer."""
    s = scale
    rad = math.radians(yaw_deg)
    cr, sr = math.cos(rad), math.sin(rad)

    def xf(lx: float, ly: float, lz: float) -> Tuple[float, float, float]:
        return (x + lx * cr + lz * sr, y_base + ly, z - lx * sr + lz * cr)

    # Swivel pedestal base
    b.add_box(beige_mat, (0.28 * s, 0.032 * s, 0.24 * s), xf(0, 0.016 * s, 0), yaw_deg=yaw_deg)
    b.add_box(dark_mat, (0.14 * s, 0.045 * s, 0.14 * s), xf(0, 0.052 * s, 0), yaw_deg=yaw_deg)
    # Front CRT bezel body
    cy = 0.245 * s
    b.add_box(beige_mat, (0.40 * s, 0.35 * s, 0.20 * s), xf(0, cy, 0), yaw_deg=yaw_deg)
    # Tapered rear cathode-tube housing
    b.add_box(beige_mat, (0.30 * s, 0.26 * s, 0.19 * s), xf(0, cy + 0.01 * s, -0.17 * s), yaw_deg=yaw_deg)
    # Inner dark bezel frame
    b.add_box(dark_mat, (0.34 * s, 0.27 * s, 0.025 * s), xf(0, cy + 0.012 * s, 0.095 * s), yaw_deg=yaw_deg)

    # Glowing CRT screen quad on local +Z face
    hw, hh = 0.156 * s, 0.122 * s
    sy_c = cy + 0.012 * s
    sz = 0.112 * s
    b.add_quad(
        screen_mat,
        xf(-hw, sy_c - hh, sz),
        xf(hw, sy_c - hh, sz),
        xf(hw, sy_c + hh, sz),
        xf(-hw, sy_c + hh, sz),
    )


def build_cn2006_trader_desk(models_dir: str) -> Tuple[int, int]:
    """Mode 2 ('前排看盘座') authentic oak-laminate brokerage desk with twin glowing beige CRTs, keyboard & tea mug."""
    b = TexturedGlbBuilder("cn2006_trader_desk")

    oak_alb, oak_nrm, oak_orm = gen_oak_desk_textures(1024, 512)
    kbd_png = gen_retro_keyboard_texture(512, 256)
    note_png = gen_notebook_texture(256)
    crt0_alb, crt0_em = gen_crt_stock_screen_texture(variant=0, size=512)
    crt1_alb, crt1_em = gen_crt_stock_screen_texture(variant=2, size=512)

    m_oak = TexPBRMat("cn2006_oak_top", base_color_png=oak_alb, normal_png=oak_nrm, orm_png=oak_orm, clearcoat=0.26, clearcoat_roughness=0.22)
    m_steel = TexPBRMat("cn2006_desk_steel", base_color=_srgb_hex("#3F454D"), metallic=0.70, roughness=0.40)
    m_beige = TexPBRMat("cn2006_crt_beige", base_color=_srgb_hex("#CDC6B6"), metallic=0.04, roughness=0.52)
    m_dark = TexPBRMat("cn2006_crt_dark", base_color=_srgb_hex("#181B1F"), metallic=0.12, roughness=0.60)
    m_kbd = TexPBRMat("cn2006_retro_keyboard", base_color_png=kbd_png, roughness=0.58)
    m_note = TexPBRMat("cn2006_notebook", base_color_png=note_png, roughness=0.82)
    m_pen = TexPBRMat("cn2006_blue_pen", base_color=_srgb_hex("#2255B8"), metallic=0.16, roughness=0.26)
    m_ceramic = TexPBRMat("cn2006_white_mug", base_color=_srgb_hex("#EFECE6"), metallic=0.02, roughness=0.14, clearcoat=0.78, clearcoat_roughness=0.05)
    m_tea = TexPBRMat("cn2006_green_tea", base_color=_srgb_hex("#8D7832"), metallic=0.0, roughness=0.08, clearcoat=0.84)
    m_brass = TexPBRMat("cn2006_desk_brass_plaque", base_color=_srgb_hex("#C8A04A"), metallic=0.90, roughness=0.22)
    m_crt0 = TexPBRMat("cn2006_crt_screen_left", base_color_png=crt0_alb, emissive_png=crt0_em, emissive_strength=1.65, roughness=0.14, clearcoat=0.80)
    m_crt1 = TexPBRMat("cn2006_crt_screen_right", base_color_png=crt1_alb, emissive_png=crt1_em, emissive_strength=1.65, roughness=0.14, clearcoat=0.80)

    top_y = 0.74
    desk_w, desk_d = 2.08, 0.66

    # Light-oak laminate tabletop + protective dark laminate edge trim
    b.add_box(m_oak, (desk_w, 0.040, desk_d), (0.0, top_y - 0.020, 0.0))
    b.add_box(m_steel, (desk_w + 0.02, 0.016, desk_d + 0.02), (0.0, top_y - 0.046, 0.0))
    # Steel frame legs + modesty panel + footrest bar
    for lx in (-desk_w * 0.46, desk_w * 0.46):
        b.add_box(m_steel, (0.055, top_y - 0.05, 0.54), (lx, (top_y - 0.05) * 0.5, 0.0))
    b.add_box(m_steel, (desk_w - 0.14, 0.45, 0.032), (0.0, top_y - 0.29, -0.22))
    b.add_box(m_steel, (desk_w - 0.18, 0.032, 0.032), (0.0, 0.14, 0.22))

    # Retro beige mechanical keyboard with magnetic card reader
    b.add_box(m_beige, (0.45, 0.028, 0.175), (0.0, top_y + 0.014, 0.12), pitch_deg=5.0)
    b.add_quad(
        m_kbd,
        (-0.215, top_y + 0.024, 0.20),
        (0.215, top_y + 0.024, 0.20),
        (0.215, top_y + 0.038, 0.044),
        (-0.215, top_y + 0.038, 0.044),
    )

    # Left spiral notebook + blue ballpoint pen + brass desk nameplate ("中户室 018")
    b.add_box(m_beige, (0.016, 0.014, 0.19), (-0.45, top_y + 0.007, 0.14), yaw_deg=11.0)
    b.add_quad(
        m_note,
        (-0.52, top_y + 0.016, 0.225),
        (-0.36, top_y + 0.016, 0.205),
        (-0.38, top_y + 0.016, 0.035),
        (-0.54, top_y + 0.016, 0.055),
    )
    b.add_cylinder(m_pen, radius=0.005, height=0.145, center=(-0.39, top_y + 0.022, 0.12), axis="z", segs=8)
    # Small brass nameplate at front-left
    b.add_box(m_brass, (0.22, 0.048, 0.014), (-0.22, top_y + 0.024, 0.285), pitch_deg=-18.0)

    # Right vintage white ceramic teacup + green tea surface + handle
    mug_x, mug_z = 0.42, 0.13
    b.add_cylinder(m_ceramic, radius=0.042, height=0.095, center=(mug_x, top_y + 0.048, mug_z), axis="y", segs=18)
    b.add_cylinder(m_tea, radius=0.036, height=0.006, center=(mug_x, top_y + 0.094, mug_z), axis="y", segs=16)
    b.add_box(m_ceramic, (0.028, 0.052, 0.014), (mug_x + 0.050, top_y + 0.048, mug_z))

    # Twin angled vintage beige CRT monitors on outer left & right flanks (central 1.1m open for K-line!)
    _add_vintage_crt(b, m_beige, m_dark, m_crt0, x=-0.80, y_base=top_y, z=-0.08, yaw_deg=28.0, scale=1.06)
    _add_vintage_crt(b, m_beige, m_dark, m_crt1, x=0.80, y_base=top_y, z=-0.08, yaw_deg=-28.0, scale=1.06)

    out_path = os.path.join(models_dir, "cn2006_trader_desk.glb")
    return b.export_glb(out_path)


# ---------------------------------------------------------------------------
# High-Contrast Indoor 32-bit HDR IBL Generator
# ---------------------------------------------------------------------------

def generate_cn2006_hdr(envmaps_dir: str) -> str:
    """
    1024x512 32-bit float equirectangular HDR calibrated for Filament PBR:
    - Dark institutional ceiling (0.03) punctuated by intense cool-white fluorescent troughs (14..26)
      so glossy ceramic floor and CRT glass catch authentic bright specular streaks
    - Soft warm-cream wall bounce & concrete floor dropoff
    - Subtle red/green LED Big Board reflection glow toward front wall
    """
    os.makedirs(envmaps_dir, exist_ok=True)
    w, h = 1024, 512
    u = np.linspace(0.0, 1.0, w, dtype=np.float32)[None, :]
    v = np.linspace(0.0, 1.0, h, dtype=np.float32)[:, None]

    # Base dark-moody institutional interior
    r = np.full((h, w), 0.14, dtype=np.float32)
    g = np.full((h, w), 0.15, dtype=np.float32)
    b = np.full((h, w), 0.155, dtype=np.float32)

    # Ceiling region (v < 0.45)
    ceil_mask = np.clip((0.44 - v) / 0.44, 0.0, 1.0)
    r = r * (1.0 - ceil_mask * 0.55) + 0.06 * (ceil_mask * 0.55)
    g = g * (1.0 - ceil_mask * 0.55) + 0.065 * (ceil_mask * 0.55)
    b = b * (1.0 - ceil_mask * 0.55) + 0.07 * (ceil_mask * 0.55)

    # Horizon wall band (v ~ 0.42..0.58): muted warm cream bounce
    wall_b = np.exp(-((v - 0.50) ** 2) / (2.0 * 0.06 * 0.06))
    r += wall_b * 0.26
    g += wall_b * 0.25
    b += wall_b * 0.23

    # Floor region (v > 0.56): darker glossy tile reflections
    floor_mask = np.clip((v - 0.56) / 0.44, 0.0, 1.0)
    r = r * (1.0 - floor_mask * 0.60) + 0.035 * (floor_mask * 0.60)
    g = g * (1.0 - floor_mask * 0.60) + 0.035 * (floor_mask * 0.60)
    b = b * (1.0 - floor_mask * 0.60) + 0.032 * (floor_mask * 0.60)

    # Crisp intense overhead fluorescent troughs (3x2 grid in upper hemisphere)
    for uc in (0.16, 0.50, 0.84):
        for vc in (0.14, 0.28):
            du = np.minimum(np.abs(u - uc), 1.0 - np.abs(u - uc))
            dv = np.minimum(np.abs(v - vc), 1.0 - np.abs(v - vc))
            # Elongated strip-like coffer
            spot = np.exp(-(du * du) / (2.0 * 0.055 * 0.055) - (dv * dv) / (2.0 * 0.018 * 0.018))
            r += spot * 18.5
            g += spot * 20.5
            b += spot * 22.0

    # Subtle red & green Big Board bounce near front horizon (u ~ 0.50, v ~ 0.45)
    du_f = np.minimum(np.abs(u - 0.50), 1.0 - np.abs(u - 0.50))
    dv_f = np.abs(v - 0.45)
    red_glow = np.exp(-((du_f - 0.10) ** 2) / (2.0 * 0.10 * 0.10) - (dv_f ** 2) / (2.0 * 0.07 * 0.07))
    grn_glow = np.exp(-((du_f + 0.10) ** 2) / (2.0 * 0.10 * 0.10) - (dv_f ** 2) / (2.0 * 0.07 * 0.07))
    r += red_glow * 0.55
    g += grn_glow * 0.42

    bgr = np.stack([b, g, r], axis=-1).astype(np.float32)
    out_path = os.path.join(envmaps_dir, "cn2006_brokerage.hdr")
    cv2.imwrite(out_path, bgr)
    return out_path


def main() -> None:
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    assets_dir = os.path.join(root, "app", "app", "src", "main", "assets")
    models_dir = os.path.join(assets_dir, "models")
    envmaps_dir = os.path.join(assets_dir, "envmaps")
    os.makedirs(models_dir, exist_ok=True)
    os.makedirs(envmaps_dir, exist_ok=True)

    t1, s1 = build_cn2006_brokerage_hall(models_dir)
    print(f"  cn2006_brokerage_hall.glb: {t1} tris, {s1 / 1024:.1f} KB")

    t2, s2 = build_cn2006_trader_desk(models_dir)
    print(f"  cn2006_trader_desk.glb:    {t2} tris, {s2 / 1024:.1f} KB")

    hdr_path = generate_cn2006_hdr(envmaps_dir)
    print(f"  cn2006_brokerage.hdr:      {os.path.getsize(hdr_path) / 1024:.1f} KB")


if __name__ == "__main__":
    main()
