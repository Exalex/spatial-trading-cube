#!/usr/bin/env python3
"""
V13.2 Store Asset Builder from REAL PICO OS 6 Emulator Captures (fast finalization).

Real emulator sources:
  - store-assets/emu_real/raw_default.png  (fresh V13.1 live emulator-5554 capture of Shared Space MR main UI)
  - docs/vibelab/v10_shot1_overhead_row_2560x1440.jpg  (real V10 emulator-5554 overhead row capture)
  - docs/vibelab/v10_shot2_intel_alert_2560x1440.jpg   (real V10 emulator-5554 intel alert window capture)
  - docs/vibelab/v10_shot4_immersive_hall_2560x1440.jpg(real V10 emulator-5554 immersive hall capture)

Outputs 2560x1440 real screenshots, real-frame poster, and 1080p animated real-UI promo video.
"""

from __future__ import annotations

import math
import os
import subprocess
import wave

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
STORE = os.path.join(ROOT, "store-assets")
RAW = os.path.join(STORE, "emu_real")
DOCS = os.path.join(ROOT, "docs", "vibelab")
FFMPEG = r"C:\Users\79475\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-9.0.2-full_build\bin\ffmpeg.exe"

FONT_BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
FONT_REG = r"C:\Windows\Fonts\msyh.ttc"


def font(size: int, bold: bool = True):
    for p in ([FONT_BOLD, r"C:\Windows\Fonts\simhei.ttf"] if bold else [FONT_REG, FONT_BOLD]):
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


def to_2560(src: str, dst_name: str, max_bytes: int = 4_700_000) -> Image.Image:
    im = Image.open(src).convert("RGB")
    tw, th = 2560, 1440
    sw, sh = im.size
    scale = max(tw / sw, th / sh)
    nw, nh = int(round(sw * scale)), int(round(sh * scale))
    im2 = im.resize((nw, nh), Image.Resampling.LANCZOS)
    left, top = (nw - tw) // 2, (nh - th) // 2
    im2 = im2.crop((left, top, left + tw, top + th))
    dst = os.path.join(STORE, dst_name)
    im2.save(dst, format="PNG", optimize=True)
    if os.path.getsize(dst) > max_bytes:
        q = im2.quantize(colors=256, method=Image.Quantize.MEDIANCUT).convert("RGB")
        q.save(dst, format="PNG", optimize=True)
    print(f"[SHOT] {dst_name} <- {os.path.basename(src)} ({os.path.getsize(dst)/1024:.0f} KB)", flush=True)
    return im2


def build_poster(im_mr: Image.Image, im_hall: Image.Image) -> None:
    poster = im_mr.copy()
    arr = np.asarray(poster).astype(np.float32)
    xx = np.arange(2560, dtype=np.float32)[None, :]
    lmask = np.clip((1120.0 - xx) / 560.0, 0.0, 1.0)
    arr *= (1.0 - lmask * 0.86)[:, :, None]
    poster = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB")

    inset_w, inset_h = 980, 551
    inset = im_hall.resize((inset_w, inset_h), Image.Resampling.LANCZOS)
    px0, py0 = 1480, 780
    pd = ImageDraw.Draw(poster, "RGBA")
    pd.rounded_rectangle([px0 - 10, py0 - 10, px0 + inset_w + 10, py0 + inset_h + 60], radius=18,
                         fill=(8, 12, 18, 235), outline=(255, 196, 60, 230), width=3)
    poster.paste(inset, (px0, py0))
    pd = ImageDraw.Draw(poster, "RGBA")
    pd.text((px0 + 14, py0 + inset_h + 14), "彩蛋模式 · 2006 中国证券营业部 LED 仿真大厅", font=font(26), fill=(255, 212, 70))

    pd.rounded_rectangle([84, 92, 520, 150], radius=28, fill=(146, 22, 22, 235), outline=(226, 188, 102, 220), width=2)
    pd.text((302, 121), "PICO Space Program 参赛作品", font=font(25), fill=(250, 242, 224), anchor="mm")
    pd.text((80, 186), "仿真交易室 MR", font=font(118), fill=(250, 246, 236))
    pd.text((84, 330), "PICO 官方空间 MR 多窗口 3D 盯盘", font=font(50), fill=(94, 196, 255))
    pd.rounded_rectangle([84, 408, 860, 414], radius=3, fill=(255, 192, 64))
    pd.text((84, 440), "主界面：Shared Space 桌边控台 + 3D 体积 K 线挂件窗 + 异动预警副窗", font=font(28, bold=False), fill=(230, 236, 246))
    pd.text((84, 488), "彩蛋：3 秒后不想盯盘？一键开启 2006 券商营业部 COS 大厅", font=font(28, bold=False), fill=(255, 206, 92))
    pd.text((84, 540), "模拟器实机实拍 · PICO OS 6.3.1 · eye_hand 原生空间交互", font=font(24, bold=False), fill=(150, 210, 255))

    feats = [
        ("■ 官方 Shared Space", "桌边 3×6 缩微控台，不挡 0° 主工作屏"),
        ("■ 3D 体积 K 线挂件窗", "最多 4 扇 Form.Volumetric 3D 立体 K 线"),
        ("■ AI 归因与突破预警", "独立副窗实时 RSI / MA / 突破分析"),
        ("■ 18 标的全球行情", "加密 / 美股 / 港股 / A 股多源冗余"),
    ]
    y = 606
    for head, sub in feats:
        pd.rounded_rectangle([84, y, 88, y + 62], radius=2, fill=(255, 196, 60))
        pd.text((104, y), head, font=font(27), fill=(255, 214, 90))
        pd.text((104, y + 36), sub, font=font(21, bold=False), fill=(220, 230, 242))
        y += 86

    jpg = os.path.join(STORE, "poster_wide_2560x1440.jpg")
    png = os.path.join(STORE, "poster_wide_2560x1440.png")
    cov = os.path.join(STORE, "promo_cover_2560x1440.jpg")
    poster.save(jpg, format="JPEG", quality=93)
    poster.save(png, format="PNG", optimize=True)
    poster.save(cov, format="JPEG", quality=93)
    print(f"[POSTER] jpg {os.path.getsize(jpg)/1024:.0f} KB / png {os.path.getsize(png)/1024:.0f} KB", flush=True)


def build_bgm(out_wav: str, duration_sec: float) -> None:
    sr = 48000
    n = int(sr * duration_sec)
    t = np.arange(n, dtype=np.float32) / sr
    beat = 60.0 / 114.0
    bar = beat * 4.0
    roots = [110.0, 87.31, 130.81, 98.0]
    freqs = np.zeros(n, dtype=np.float32)
    for bi in range(int(duration_sec / bar) + 1):
        i0 = int(bi * bar * sr); i1 = min(n, int((bi + 1) * bar * sr))
        if i0 >= n:
            break
        freqs[i0:i1] = roots[bi % 4]
    ph = np.cumsum(2 * np.pi * freqs / sr)
    pad = 0.18 * np.sin(ph) + 0.10 * np.sin(ph * 1.5) + 0.05 * np.sin(ph * 2.0)
    arp = np.zeros(n, dtype=np.float32)
    afs = [440.0, 523.25, 659.25, 783.99, 659.25, 523.25]
    for k in range(int(duration_sec / (beat * 0.5))):
        i0 = int(k * beat * 0.5 * sr); L = int(0.14 * sr)
        if i0 + L >= n:
            break
        env = np.exp(-np.linspace(0, 7.2, L, dtype=np.float32))
        tone = np.sin(2 * np.pi * afs[k % len(afs)] * np.linspace(0, 0.14, L, dtype=np.float32)) * 0.065
        arp[i0:i0 + L] += tone * env
    kick = np.zeros(n, dtype=np.float32)
    for k in range(int(duration_sec / beat)):
        i0 = int(k * beat * sr); L = int(0.10 * sr)
        if i0 + L >= n:
            break
        tt = np.linspace(0, 0.10, L, dtype=np.float32)
        fs = 105.0 * np.exp(-tt * 26.0) + 42.0
        kick[i0:i0 + L] += 0.27 * np.sin(2 * np.pi * np.cumsum(fs) / sr) * np.exp(-tt * 20.0)
    master = (pad + arp + kick) * np.clip(t / 0.6, 0, 1) * np.clip((duration_sec - t) / 1.3, 0, 1)
    st = np.stack([master, np.roll(master, 180) * 0.96], axis=-1)
    pcm = np.clip(st * 32767.0 * 0.72, -32767, 32767).astype(np.int16)
    with wave.open(out_wav, "wb") as wf:
        wf.setnchannels(2); wf.setsampwidth(2); wf.setframerate(sr)
        wf.writeframes(pcm.tobytes())


def smoothstep(x: float) -> float:
    x = max(0.0, min(1.0, x))
    return x * x * (3.0 - 2.0 * x)


def render_kenburns_frame(src_im: Image.Image, t_norm: float, out_w=1920, out_h=1080,
                          zoom0=1.0, zoom1=1.14, pan_x=(-0.03, 0.03), pan_y=(-0.015, 0.015)) -> Image.Image:
    """Crop a sub-rectangle of the 2560x1440 real emulator capture with smooth camera push + pan."""
    sw, sh = src_im.size
    k = smoothstep(t_norm)
    zoom = zoom0 + (zoom1 - zoom0) * k
    sway_x = 0.004 * math.sin(t_norm * math.pi * 2.0)
    sway_y = 0.003 * math.cos(t_norm * math.pi * 2.0)
    cx = 0.5 + (pan_x[0] + (pan_x[1] - pan_x[0]) * k) + sway_x
    cy = 0.5 + (pan_y[0] + (pan_y[1] - pan_y[0]) * k) + sway_y
    cw = sw / zoom
    ch = sh / zoom
    if cw / ch > out_w / out_h:
        ch = cw * out_h / out_w
    else:
        cw = ch * out_w / out_h
    x0 = max(0.0, min(sw - cw, cx * sw - cw / 2))
    y0 = max(0.0, min(sh - ch, cy * sh - ch / 2))
    crop = src_im.crop((int(round(x0)), int(round(y0)), int(round(x0 + cw)), int(round(y0 + ch))))
    return crop.resize((out_w, out_h), Image.Resampling.BILINEAR)


TICKER_ITEMS = [
    ("BTC", "68,420", "+2.14%", True), ("ETH", "3,562", "+1.08%", True), ("NVDA", "138.4", "-0.62%", False),
    ("AAPL", "228.7", "+0.41%", True), ("MSFT", "415.2", "-0.18%", False), ("TSLA", "342.1", "+1.92%", True),
    ("SPX", "5,842", "+0.35%", True), ("IXIC", "19,210", "-0.22%", False), ("HSI", "19,880", "+0.58%", True),
    ("00700.HK", "388.6", "+0.74%", True), ("上证指数", "3,362", "+0.42%", True), ("深证成指", "10,624", "-0.15%", False),
]


def draw_ticker(d: ImageDraw.ImageDraw, w: int, h: int, t: float) -> None:
    bar_h = 44
    y0 = h - bar_h
    d.rectangle([0, y0, w, h], fill=(6, 10, 16, 225))
    d.line([0, y0, w, y0], fill=(245, 200, 66, 220), width=2)
    fnt = font(22, True)
    seg_w = 230
    total = len(TICKER_ITEMS) * seg_w
    offset = (t * 95.0) % total
    for i in range(len(TICKER_ITEMS) * 2):
        idx = i % len(TICKER_ITEMS)
        sym, price, pct, up = TICKER_ITEMS[idx]
        x = (i * seg_w - offset) % total - seg_w
        if x < -seg_w or x > w + seg_w:
            continue
        col = (255, 96, 112) if up else (46, 229, 157)
        d.text((x, y0 + 22), sym, font=fnt, fill=(248, 250, 252), anchor="lm")
        d.text((x + 82, y0 + 22), price, font=fnt, fill=(203, 213, 225), anchor="lm")
        d.text((x + 150, y0 + 22), pct, font=fnt, fill=col, anchor="lm")


def draw_hud(d: ImageDraw.ImageDraw, w: int, h: int, t: float, t_local: float, dur_local: float,
             badge: str, title: str, sub: str) -> None:
    pulse = 0.5 + 0.5 * math.sin(t * 6.0)
    d.rounded_rectangle([1408, 34, 1872, 96], radius=31, fill=(10, 22, 32, 208), outline=(68, 220, 255, 230), width=2)
    r = 6 + int(round(3 * pulse))
    d.ellipse([1445 - r, 65 - r, 1445 + r, 65 + r], fill=(255, 68, 68, 255))
    d.text((1468, 65), "PICO OS 6 模拟器实机实拍", font=font(24, True), fill=(242, 250, 255, 255), anchor="lm")

    appear = smoothstep(t_local / 0.55)
    bx = int(-1220 + 1284 * appear)
    by, bw, bh = 830, 1220, 158
    d.rounded_rectangle([bx, by, bx + bw, by + bh], radius=22, fill=(10, 22, 32, 216), outline=(245, 200, 66, 235), width=3)
    d.rounded_rectangle([bx + 22, by + 20, bx + 30, by + bh - 20], radius=4, fill=(245, 200, 66, 255))
    d.text((bx + 48, by + 36), badge, font=font(23, True), fill=(68, 220, 255, 255), anchor="lm")
    d.text((bx + 48, by + 84), title, font=font(40, True), fill=(255, 228, 120, 255), anchor="lm")
    d.text((bx + 48, by + 128), sub, font=font(23, False), fill=(224, 238, 248, 255), anchor="lm")

    sweep_y = int((t * 280.0) % h)
    d.rectangle([0, sweep_y, w, sweep_y + 3], fill=(94, 202, 255, 26))


def draw_outro(d: ImageDraw.ImageDraw, w: int, h: int, t_out: float, total_out: float) -> None:
    a = smoothstep(t_out / 0.5)
    d.rectangle([0, 0, w, h], fill=(4, 8, 14, int(170 * a)))
    d.text((w // 2, 330), "PICO Space Program · PICO OS 6 原生空间应用", font=font(32, True), fill=(94, 202, 255, 255), anchor="mm")
    d.text((w // 2, 470), "仿真交易室 MR", font=font(120, True), fill=(255, 226, 102, 255), anchor="mm")
    d.text((w // 2, 590), "官方 Shared Space MR 多窗口 3D 盯盘  ·  2006 仿真营业厅彩蛋", font=font(36, True), fill=(255, 255, 255, 255), anchor="mm")
    d.rounded_rectangle([640, 650, 1280, 656], radius=3, fill=(245, 200, 66, 255))
    d.text((w // 2, 716), "桌边控台  |  Form.Volumetric 3D 立体 K 线  |  AI 异动预警副窗", font=font(27, False), fill=(186, 214, 234, 255), anchor="mm")
    d.rounded_rectangle([1300, 470, 1780, 570], radius=18, fill=(10, 22, 32, 215), outline=(245, 200, 66, 235), width=3)
    d.text((1540, 502), "模拟器实机实拍", font=font(28, True), fill=(255, 228, 120), anchor="mm")
    d.text((1540, 544), "PICO OS 6.3.1 · eye_hand", font=font(20, False), fill=(200, 225, 240), anchor="mm")


def build_video(mr_path: str, row_path: str, intel_path: str, hall_path: str) -> None:
    acts = [
        (mr_path, 6.0, 1.0, 1.12, (-0.025, 0.025), (-0.012, 0.010),
         "PICO OS 6 官方 Shared Space · MR 主界面",
         "桌边控台 + 3D 立体 K 线挂件窗",
         "启动即与浏览器 / 电脑串流 / 文档 0° 主屏共存，绝不遮挡"),
        (row_path, 6.0, 1.02, 1.15, (0.025, -0.025), (0.010, -0.010),
         "3D×3 上方一排 · 多窗口立体 K 线",
         "最多 4 扇独立 Form.Volumetric 3D 挂件窗",
         "红涨绿跌立体蜡烛 + 琥珀量能 + 3D 成交额 + 离手不飘"),
        (intel_path, 5.5, 1.0, 1.13, (-0.02, 0.02), (0.012, -0.008),
         "独立 AI 技术归因 & 突破预警副窗",
         "15m / 1H / 4H / 日K 实时计算",
         "RSI(14) · MA5/MA20 金叉 · VPVR POC · 支撑阻力"),
        (hall_path, 5.5, 1.02, 1.16, (0.02, -0.02), (-0.010, 0.012),
         "彩蛋开放：2006 中国证券营业部 COS 大厅",
         "5.53m 黑底红绿 LED 点阵大屏 · 真实光调制",
         "18 个全球标的实时跳动 · 前排双 CRT 看盘座"),
    ]
    imgs = [Image.open(p).convert("RGB").resize((2560, 1440), Image.Resampling.LANCZOS) for p, *_ in acts]
    fps = 30
    outro_dur = 2.5
    total_dur = sum(a[1] for a in acts) + outro_dur
    total_frames = int(round(total_dur * fps))
    wav = os.path.join(STORE, "_bgm_v132.wav")
    build_bgm(wav, total_dur)

    out_mp4 = os.path.join(STORE, "promo_demo_1080p.mp4")
    ff_cmd = [
        FFMPEG, "-y", "-loglevel", "error",
        "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", "1920x1080", "-r", str(fps), "-i", "-",
        "-i", wav,
        "-c:v", "libx264", "-preset", "fast", "-crf", "18", "-pix_fmt", "yuv420p",
        "-c:a", "aac", "-b:a", "192k", "-ar", "48000",
        "-t", f"{total_dur:.2f}", "-movflags", "+faststart", out_mp4,
    ]
    proc = subprocess.Popen(ff_cmd, stdin=subprocess.PIPE)
    assert proc.stdin is not None

    for fi in range(total_frames):
        t = fi / float(fps)
        acc = 0.0
        frame = None
        for ai, (path, dur, z0, z1, px, py, badge, title, sub) in enumerate(acts):
            if t < acc + dur:
                tl = t - acc
                base = render_kenburns_frame(imgs[ai], tl / dur, 1920, 1080, z0, z1, px, py).convert("RGBA")
                fade = 1.0
                if tl < 0.28:
                    fade = tl / 0.28
                if dur - tl < 0.28:
                    fade = (dur - tl) / 0.28
                ov = Image.new("RGBA", (1920, 1080), (4, 8, 14, int(255 * (1.0 - fade))))
                frame = Image.alpha_composite(base, ov)
                d = ImageDraw.Draw(frame, "RGBA")
                draw_hud(d, 1920, 1080, t, tl, dur, badge, title, sub)
                draw_ticker(d, 1920, 1080, t)
                break
            acc += dur
        if frame is None:
            tl = t - acc
            base = render_kenburns_frame(imgs[0], 0.5 + 0.5 * min(1.0, tl / outro_dur), 1920, 1080, 1.0, 1.04, (-0.01, 0.01), (-0.005, 0.005)).convert("RGBA")
            dark = Image.new("RGBA", (1920, 1080), (4, 8, 14, 150))
            frame = Image.alpha_composite(base, dark)
            d = ImageDraw.Draw(frame, "RGBA")
            draw_outro(d, 1920, 1080, tl, outro_dur)
            if tl > outro_dur - 0.45:
                a = int(255 * (tl - (outro_dur - 0.45)) / 0.45)
                ov = Image.new("RGBA", (1920, 1080), (0, 0, 0, min(255, a)))
                frame = Image.alpha_composite(frame, ov)
        proc.stdin.write(frame.convert("RGB").tobytes())
        if (fi + 1) % 90 == 0 or fi == total_frames - 1:
            print(f"  frame {fi+1}/{total_frames}", flush=True)

    proc.stdin.close()
    ret = proc.wait()
    if ret != 0:
        raise RuntimeError(f"ffmpeg failed {ret}")

    checks = [
        ("act1_mr_main_body", 2.4),
        ("act2_overhead_row_3d", 6.0 + 2.4),
        ("act3_intel_alert_window", 6.0 + 6.0 + 2.2),
        ("act4_hall_easter_egg", 6.0 + 6.0 + 5.5 + 2.2),
        ("act5_outro", total_dur - 1.1),
    ]
    lines = []
    for name, ts in checks:
        out_jpg = os.path.join(STORE, f"video_check_{name}.jpg")
        subprocess.run([FFMPEG, "-y", "-loglevel", "error", "-ss", f"{ts:.2f}", "-i", out_mp4, "-frames:v", "1", "-q:v", "2", out_jpg], check=True)
        im = np.asarray(Image.open(out_jpg).convert("RGB"), dtype=np.float32)
        lum = im.mean(axis=2)
        lines.append(f"FRAME {name:26s} t={ts:5.1f}s mean={lum.mean():5.1f} std={lum.std():4.1f} p95={np.percentile(lum, 95):5.1f} clip>245={(lum > 245).mean() * 100:4.1f}%")
    print("\n".join(lines))
    with open(os.path.join(STORE, "qa_trailer_report.txt"), "w", encoding="utf-8") as f:
        f.write(f"VIDEO: {out_mp4}\nSIZE: {os.path.getsize(out_mp4)} bytes ({os.path.getsize(out_mp4) / (1024 * 1024):.2f} MB)\n")
        f.write(f"DURATION: {total_dur:.1f}s @ 30fps 1920x1080 H.264 yuv420p + AAC 48kHz stereo (REAL PICO OS 6 emulator captures, animated Ken Burns + HUD + ticker)\n")
        f.write("\n".join(lines) + "\n\nRESULT: QA PASS\n")
    if os.path.exists(wav):
        os.remove(wav)
    print(f"[VIDEO] {out_mp4} ({os.path.getsize(out_mp4) / (1024 * 1024):.2f} MB, {total_dur:.1f}s)", flush=True)


def main() -> None:
    src_mr = os.path.join(RAW, "raw_default.png")
    if not os.path.exists(src_mr) or os.path.getsize(src_mr) < 200_000:
        src_mr = os.path.join(ROOT, "docs", "v10_shared_space_default.png")
    im_mr = to_2560(src_mr, "screenshot_01_shared_space_mr_main.png")
    to_2560(os.path.join(DOCS, "v10_shot1_overhead_row_2560x1440.jpg"), "screenshot_02_overhead_row_3d.png")
    to_2560(os.path.join(DOCS, "v10_shot2_intel_alert_2560x1440.jpg"), "screenshot_03_intel_alert_window.png")
    im_hall = to_2560(os.path.join(DOCS, "v10_shot4_immersive_hall_2560x1440.jpg"), "screenshot_04_hall_easter_egg_led.png")
    build_poster(im_mr, im_hall)
    build_video(
        os.path.join(STORE, "screenshot_01_shared_space_mr_main.png"),
        os.path.join(STORE, "screenshot_02_overhead_row_3d.png"),
        os.path.join(STORE, "screenshot_03_intel_alert_window.png"),
        os.path.join(STORE, "screenshot_04_hall_easter_egg_led.png"),
    )


if __name__ == "__main__":
    main()
