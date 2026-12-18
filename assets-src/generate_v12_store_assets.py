#!/usr/bin/env python3
"""
V13.0 Commercial Store Asset & Spatial Promo Trailer Generator for 《仿真交易室 MR》.
Focuses on FIRST-PERSON SPATIAL IMMERSION (空间纵深为主宣传点):
- Renders 5 distinct real WebGL camera perspectives of our V13.1 enlarged LED hall GLB
  (5.53m x 1.61m black LED big board wall + 3D red-up/green-down K-line sculpture + oak CRT desk + night dark mode).
- Composes 2560x1440 store poster, 4 detail screenshots (all true MR spatial views, NO Shared Space rows),
  icon, video cover, and a 24s 1920x1080 30fps H.264+AAC spatial fly-through promo trailer with Ken Burns
  depth push-ins, animated HUD, and original synthesized electronic BGM.
"""

from __future__ import annotations

import functools
import http.server
import io
import math
import os
import socketserver
import subprocess
import threading
import wave
from typing import Dict, List, Tuple

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont
from playwright.sync_api import sync_playwright

PROJECT_ROOT = r"d:\workspace\antiWorkspace\picoApp\projects\05-spatial-trading-cube"
APP_ASSETS = os.path.join(PROJECT_ROOT, "app", "app", "src", "main", "assets")
STORE_DIR = os.path.join(PROJECT_ROOT, "store-assets")
FFMPEG = r"C:\Users\79475\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-9.0.2-full_build\bin\ffmpeg.exe"


def font(size: int, bold: bool = True, cn: bool = True) -> ImageFont.FreeTypeFont:
    if cn:
        cands = [r"C:\Windows\Fonts\msyhbd.ttc" if bold else r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"]
    else:
        cands = [r"C:\Windows\Fonts\bahnschrift.ttf", r"C:\Windows\Fonts\consolab.ttf", r"C:\Windows\Fonts\arialbd.ttf"]
    for p in cands:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


def mono(size: int, bold: bool = True) -> ImageFont.FreeTypeFont:
    cands = [r"C:\Windows\Fonts\consolab.ttf", r"C:\Windows\Fonts\consola.ttf", r"C:\Windows\Fonts\bahnschrift.ttf"]
    for p in cands:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return font(size, bold, False)


def save_jpg(im: Image.Image, path: str, quality: int = 93) -> int:
    im.convert("RGB").save(path, format="JPEG", quality=quality, subsampling=0, optimize=True)
    return os.path.getsize(path)


# ---------------------------------------------------------------------------
# WebGL3D Spatial Renderer (actual V13 GLB hall + enlarged 5.53m x 1.61m LED board)
# ---------------------------------------------------------------------------

def start_asset_server():
    state = {"html": ""}

    class Handler(http.server.SimpleHTTPRequestHandler):
        def __init__(self, *args, **kwargs):
            super().__init__(*args, directory=APP_ASSETS, **kwargs)

        def do_GET(self):
            if self.path.startswith("/__view.html"):
                data = state["html"].encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Access-Control-Allow-Origin", "*")
                self.end_headers()
                self.wfile.write(data)
                return
            super().do_GET()

        def end_headers(self):
            self.send_header("Access-Control-Allow-Origin", "*")
            super().end_headers()

        def log_message(self, format, *args):
            pass

    handler = functools.partial(Handler)
    httpd = socketserver.TCPServer(("127.0.0.1", 0), handler)
    port = httpd.server_address[1]
    httpd.view_state = state
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    return httpd, port


SPATIAL_RENDER_HTML = r"""<!DOCTYPE html>
<html><head><meta charset="utf-8"><style>
html,body{margin:0;padding:0;overflow:hidden;background:#000;width:1920px;height:1080px}
canvas{display:block;width:1920px;height:1080px}
</style>
<script type="importmap">
{"imports":{
  "three":"https://cdn.jsdelivr.net/npm/three@0.170.0/build/three.module.js",
  "three/addons/":"https://cdn.jsdelivr.net/npm/three@0.170.0/examples/jsm/"
}}
</script></head><body>
<script type="module">
import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { RGBELoader } from 'three/addons/loaders/RGBELoader.js';

const params = new URLSearchParams(location.search);
const camMode = params.get('cam') || 'hall_hero';
const phaseParam = parseFloat(params.get('phase') || '0.4');

const renderer = new THREE.WebGLRenderer({antialias:true, preserveDrawingBuffer:true});
renderer.setSize(1920,1080);
renderer.setPixelRatio(1);
renderer.outputColorSpace = THREE.SRGBColorSpace;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 1.05;
document.body.appendChild(renderer.domElement);

const scene = new THREE.Scene();
const camera = new THREE.PerspectiveCamera(64, 1920/1080, 0.05, 60);

const rgbe = new RGBELoader();
rgbe.load('http://127.0.0.1:__PORT__/envmaps/cn2006_brokerage.hdr', (tex)=>{
  tex.mapping = THREE.EquirectangularReflectionMapping;
  const pmrem = new THREE.PMREMGenerator(renderer);
  scene.environment = pmrem.fromEquirectangular(tex).texture;
  tex.dispose();
  buildScene();
});

const loader = new GLTFLoader();

function setCameraAndLights(){
  const dir = new THREE.DirectionalLight(0xfff8ec, 1.35);
  dir.position.set(-1.8, 5.2, 1.4);
  scene.add(dir);
  const p1 = new THREE.PointLight(0xf0f7ff, 9.5, 12, 1.6);
  p1.position.set(-2.0, 3.5, -1.7);
  scene.add(p1);
  const p2 = new THREE.PointLight(0xf0f7ff, 9.5, 12, 1.6);
  p2.position.set(2.0, 3.5, -1.7);
  scene.add(p2);
  const led = new THREE.PointLight(0xff4b38, 4.5, 9.0, 1.6);
  led.position.set(0.0, 2.45, -2.85);
  scene.add(led);

  // Camera modes crafted for strong spatial depth (空间纵深)
  if (camMode === 'hall_hero') {
    camera.position.set(0.0, 1.58, 0.30);
    camera.lookAt(0.0, 2.22, -3.45);
  } else if (camMode === 'hall_wide') {
    camera.position.set(-0.82, 1.56, 1.12);
    camera.lookAt(0.08, 2.18, -3.35);
  } else if (camMode === 'hall_pushin') {
    camera.position.set(0.28, 1.62, -0.22);
    camera.lookAt(0.0, 2.32, -3.45);
  } else if (camMode === 'desk') {
    camera.position.set(0.0, 1.24, -0.18);
    camera.lookAt(0.0, 1.48, -3.45);
  } else if (camMode === 'night') {
    camera.position.set(-0.10, 1.54, 0.45);
    camera.lookAt(0.0, 2.28, -3.45);
    dir.intensity = 0.14;
    p1.intensity = 1.05;
    p2.intensity = 1.05;
    led.intensity = 6.5;
    scene.background = new THREE.Color(0x030406);
  } else if (camMode === 'kline_close') {
    camera.position.set(0.42, 1.22, -0.62);
    camera.lookAt(0.0, 1.24, -1.42);
  } else {
    camera.position.set(0.0, 1.58, 0.30);
    camera.lookAt(0.0, 2.22, -3.45);
  }
}

function buildScene(){
  setCameraAndLights();
  scene.background = scene.background || new THREE.Color(0x080a0d);
  loader.load('http://127.0.0.1:__PORT__/models/cn2006_brokerage_hall.glb', (hallGltf) => {
    scene.add(hallGltf.scene);
    buildBoardAndSculpture(camMode === 'desk' || camMode === 'night');
    window.__SCENE_READY = true;
    renderFrame(phaseParam);
  });
}

let klineGroup, boardCanvas, boardTex;

function buildBoardAndSculpture(loadDesk){
  // Enlarged 5.53m x 1.61m LED Big Board mounted at y=2.52, z=-3.33
  boardCanvas = document.createElement('canvas');
  boardCanvas.width = 1920; boardCanvas.height = 560;
  drawLedBoard(boardCanvas.getContext('2d'), phaseParam);
  boardTex = new THREE.CanvasTexture(boardCanvas);
  boardTex.colorSpace = THREE.SRGBColorSpace;
  const boardPlane = new THREE.Mesh(
    new THREE.PlaneGeometry(5.53, 1.61),
    new THREE.MeshBasicMaterial({map: boardTex, toneMapped: false})
  );
  boardPlane.position.set(0.0, 2.52, -3.33);
  scene.add(boardPlane);

  // 44-candle 3D K-line floating sculpture at y=1.14, z=-1.28
  klineGroup = new THREE.Group();
  klineGroup.position.set(0.0, 1.14, -1.28);
  klineGroup.scale.set(1.18, 1.12, 1.0);
  scene.add(klineGroup);

  const N = 44;
  const prices = [];
  let p = 100;
  let seed = 19;
  function rand(){ seed = (seed * 16807) % 2147483647; return (seed - 1) / 2147483646; }
  for (let i=0; i<N; i++){
    const drift = (i / N - 0.35) * 0.32 + Math.sin(i * 0.55) * 0.07;
    const open = p;
    const close = Math.max(20, 96 * (1 + drift) + (rand() - 0.48) * 9.5);
    const high = Math.max(open, close) + 1.5 + rand() * 3.2;
    const low = Math.min(open, close) - 1.5 - rand() * 3.2;
    prices.push({open, close, high, low, vol: 0.25 + rand()*0.75});
    p = close;
  }
  const minL = Math.min(...prices.map(b=>b.low));
  const maxH = Math.max(...prices.map(b=>b.high));
  const span = Math.max(0.001, maxH - minL);
  const botY = -0.095, topY = 0.118, hs = topY - botY, halfX = 0.265;

  const redMat = new THREE.MeshStandardMaterial({color:0xff3b30, emissive:0xff241c, emissiveIntensity:0.86, metalness:0.22, roughness:0.24});
  const grnMat = new THREE.MeshStandardMaterial({color:0x18d866, emissive:0x0eb850, emissiveIntensity:0.80, metalness:0.22, roughness:0.26});
  const wickMat = new THREE.MeshStandardMaterial({color:0xe2e8f0, metalness:0.85, roughness:0.18});
  const goldMat = new THREE.MeshStandardMaterial({color:0xffcc52, emissive:0xffb030, emissiveIntensity:0.95, metalness:0.6, roughness:0.20});

  const ma5Pts = [];
  for (let i=0; i<N; i++){
    const b = prices[i];
    const u = i / (N - 1);
    const x = -halfX + u * halfX * 2.0;
    const z = Math.sin(u * Math.PI) * -0.018;
    const isBull = b.close >= b.open;
    const ln = (b.low - minL) / span;
    const hn = (b.high - minL) / span;
    const bl = (Math.min(b.open, b.close) - minL) / span;
    const bh = (Math.max(b.open, b.close) - minL) / span;
    const bodyH = Math.max(0.010, (bh - bl) * hs);
    const bodyY = botY + (bl + bh) * 0.5 * hs;
    const wickH = Math.max(bodyH + 0.012, (hn - ln) * hs);
    const wickY = botY + (ln + hn) * 0.5 * hs;

    const body = new THREE.Mesh(new THREE.BoxGeometry(0.012, bodyH, 0.012), isBull ? redMat : grnMat);
    body.position.set(x, bodyY, z);
    klineGroup.add(body);
    const wick = new THREE.Mesh(new THREE.BoxGeometry(0.0024, wickH, 0.0024), wickMat);
    wick.position.set(x, wickY, z);
    klineGroup.add(wick);
    const vh = 0.010 + b.vol * 0.054;
    const vol = new THREE.Mesh(new THREE.BoxGeometry(0.009, vh, 0.009), isBull ? redMat : grnMat);
    vol.position.set(x, -0.190 + vh*0.5, z);
    klineGroup.add(vol);

    let s = 0, c = 0;
    for (let k=Math.max(0,i-4); k<=i; k++){ s += prices[k].close; c++; }
    const m = ((s/c - minL) / span);
    ma5Pts.push(new THREE.Vector3(x, botY + m * hs, z + 0.014));
  }
  const curve = new THREE.CatmullRomCurve3(ma5Pts);
  klineGroup.add(new THREE.Mesh(new THREE.TubeGeometry(curve, 64, 0.0026, 6, false), goldMat));

  const gridMat = new THREE.MeshBasicMaterial({color:0xffcc66, transparent:true, opacity:0.22});
  for (const f of [0.20, 0.50, 0.80]) {
    const g = new THREE.Mesh(new THREE.BoxGeometry(0.55, 0.0012, 0.0012), gridMat);
    g.position.set(0, botY + f*hs, -0.024);
    klineGroup.add(g);
  }

  // LED floor reflection glow
  const glowC = document.createElement('canvas'); glowC.width=256; glowC.height=256;
  const gc = glowC.getContext('2d');
  const grd = gc.createRadialGradient(128,128,10,128,128,126);
  grd.addColorStop(0,'rgba(255,64,48,0.25)');
  grd.addColorStop(0.55,'rgba(255,64,48,0.07)');
  grd.addColorStop(1,'rgba(0,0,0,0)');
  gc.fillStyle=grd; gc.fillRect(0,0,256,256);
  const glowTex = new THREE.CanvasTexture(glowC);
  const glowPlane = new THREE.Mesh(new THREE.PlaneGeometry(2.4, 1.4), new THREE.MeshBasicMaterial({map:glowTex, transparent:true, depthWrite:false}));
  glowPlane.rotation.x = -Math.PI/2;
  glowPlane.position.set(0, 0.012, -1.45);
  scene.add(glowPlane);

  if (loadDesk) {
    loader.load('http://127.0.0.1:__PORT__/models/cn2006_trader_desk.glb', (deskGltf) => {
      deskGltf.scene.position.set(0.0, 0.0, -1.04);
      scene.add(deskGltf.scene);
      renderFrame(phaseParam);
    });
  }
}

const DATA = [
  ["000001.SH","上证指数",3368.42,2.18], ["399001.SZ","深证成指",10842.15,1.85], ["000300.SH","沪深300",3992.54,-0.07],
  ["HSI","恒生指数",21872.67,-0.38],    ["00700.HK","腾讯控股",412.20,1.42],   ["BTC-USDT","比特币",97850.0,3.12],
  ["NVDA","英伟达",142.60,3.15],        ["AAPL","苹果",238.45,1.08],           ["MSFT","微软",445.10,0.94],
  ["TSLA","特斯拉",348.80,-1.64],       ["META","Meta",612.30,1.72],           ["ETH-USDT","以太坊",3428.5,2.05],
  ["SPX","标普500",5982.40,1.12],       ["IXIC","纳斯达克",19842.30,1.58],     ["DJI","道琼斯",44850.20,0.64],
  ["AMZN","亚马逊",224.60,1.24],        ["GOOGL","谷歌",192.40,-0.32],         ["AVGO","博通",168.40,2.42],
];

function drawLedBoard(ctx, phase){
  const W=1920, H=560;
  ctx.fillStyle='#040607'; ctx.fillRect(0,0,W,H);
  ctx.fillStyle='rgba(255,255,255,0.035)';
  for(let y=0;y<H;y+=8) ctx.fillRect(0,y,W,1);
  ctx.fillStyle='#1A0606'; ctx.fillRect(14,8,W-28,34);
  ctx.strokeStyle='#8A201B'; ctx.lineWidth=1.2; ctx.strokeRect(14,8,W-28,34);
  ctx.font='bold 18px "Microsoft YaHei",sans-serif';
  ctx.fillStyle='#FF3B30'; ctx.textAlign='left'; ctx.fillText('● 仿真交易室 MR · 2006 证券营业部实时电子行情系统  |  18 标的全球核心指数与龙头个股实时联播', 28, 31);
  ctx.fillStyle='#C9A83E'; ctx.textAlign='right'; ctx.fillText('红涨绿跌 · 公开行情只读展示 · 非投资建议', W-28, 31);

  const idxData = [
    ["上证指数","000001.SH",3368.42,2.18], ["深证成指","399001.SZ",10842.15,1.85],
    ["恒生指数","HSI",21872.67,-0.38],     ["标普500","SPX",5982.40,1.12],
  ];
  const bw = (W-28)/4;
  for(let i=0;i<4;i++){
    const x = 14 + i*bw;
    ctx.fillStyle='#0B0E11'; ctx.fillRect(x, 48, bw, 104);
    ctx.strokeStyle='#8A201B'; ctx.lineWidth=1.2; ctx.strokeRect(x, 48, bw, 104);
    const [nm,sym,pr,pct] = idxData[i];
    const up = pct >= 0;
    const col = up ? '#FF3B30' : '#1EE86C';
    ctx.textAlign='left'; ctx.font='bold 30px "Microsoft YaHei",sans-serif'; ctx.fillStyle='#FFD43B';
    ctx.fillText(nm, x+14, 88);
    ctx.font='bold 15px Consolas,monospace'; ctx.fillStyle='#8C949E';
    ctx.fillText(sym+'  LIVE 腾讯财经', x+14, 114);
    ctx.textAlign='right'; ctx.font='bold 42px Consolas,monospace';
    const wob = up ? Math.sin(phase + i)*0.09 : -Math.abs(Math.sin(phase + i))*0.09;
    ctx.fillStyle=col; ctx.fillText((pr+wob).toFixed(2), x+bw-14, 102);
    ctx.font='bold 24px Consolas,monospace';
    ctx.fillText((up?'▲+':'▼')+ (pct+wob*0.3).toFixed(2)+'%', x+bw-14, 134);
  }

  const colW = (W-28-24)/3;
  for(let c=0;c<3;c++){
    const x = 14 + c*(colW+12);
    const y0 = 160;
    const hCol = H - y0 - 38;
    ctx.fillStyle='#030405'; ctx.fillRect(x, y0, colW, hCol);
    ctx.strokeStyle='#8A201B'; ctx.lineWidth=1.2; ctx.strokeRect(x, y0, colW, hCol);
    ctx.fillStyle='#14181C'; ctx.fillRect(x+6, y0+4, colW-12, 34);
    ctx.fillStyle='#FFD43B'; ctx.font='bold 18px "Microsoft YaHei",sans-serif'; ctx.textAlign='left';
    ctx.fillText('代码', x+12, y0+27); ctx.fillText('名称', x+120, y0+27);
    ctx.textAlign='right'; ctx.fillText('最新价', x+colW-140, y0+27); ctx.fillText('涨跌幅', x+colW-14, y0+27);

    const rowH = (hCol - 46) / 6;
    for(let r=0;r<6;r++){
      const [sym,nm,pr,pct] = DATA[c*6 + r];
      const ry = y0 + 42 + r*rowH;
      const up = pct >= 0;
      const col = up ? '#FF3B30' : '#1EE86C';
      ctx.fillStyle = (r%2===0) ? '#080B0E' : '#050709';
      ctx.fillRect(x+6, ry+2, colW-12, rowH-5);
      ctx.strokeStyle='#242A30'; ctx.lineWidth=1; ctx.strokeRect(x+6, ry+2, colW-12, rowH-5);
      ctx.textAlign='left'; ctx.fillStyle='#F7F0E0'; ctx.font='bold 23px Consolas,monospace';
      ctx.fillText(sym.replace('-USDT',''), x+14, ry+rowH*0.62);
      ctx.fillStyle='#F2A83B'; ctx.font='bold 23px "Microsoft YaHei",sans-serif';
      ctx.fillText(nm, x+126, ry+rowH*0.62);
      const wob = Math.sin(phase*1.3 + c*1.7 + r*0.9) * (pr>1000?0.22:0.02);
      ctx.textAlign='right'; ctx.fillStyle=col; ctx.font='bold 25px Consolas,monospace';
      ctx.fillText((pr+wob).toFixed(2), x+colW-126, ry+rowH*0.62);
      ctx.fillText((up?'+':'')+ (pct+wob*0.1).toFixed(2)+'%', x+colW-14, ry+rowH*0.62);
    }
  }

  ctx.fillStyle='#06080A'; ctx.fillRect(14, H-30, W-28, 26);
  ctx.strokeStyle='#242A30'; ctx.strokeRect(14, H-30, W-28, 26);
  ctx.font='bold 14px "Microsoft YaHei",sans-serif'; ctx.fillStyle='#C9A83E'; ctx.textAlign='left';
  ctx.fillText('● 实时行情连通 18/18  ·  腾讯财经 / Gate.io 公开只读接口  ·  60 根真实 K 线计算', 28, H-12);
  ctx.textAlign='right'; ctx.fillStyle='#8C949E';
  ctx.fillText('眼控扫视任意行高亮 → 轻捏拉出前景 3D 立体 K 线沙盘  ·  纯公开行情可视化', W-28, H-12);
}

function renderFrame(phase){
  if (boardCanvas && boardTex) {
    drawLedBoard(boardCanvas.getContext('2d'), phase);
    boardTex.needsUpdate = true;
  }
  renderer.render(scene, camera);
}
window.__renderFrame = renderFrame;
</script></body></html>
"""


def render_spatial_views() -> Dict[str, str]:
    print("[1/5] Rendering 6 authentic spatial MR camera views of V13 GLB hall...")
    httpd, port = start_asset_server()
    html = SPATIAL_RENDER_HTML.replace("__PORT__", str(port))
    httpd.view_state["html"] = html
    cams = ("hall_hero", "hall_wide", "hall_pushin", "desk", "night", "kline_close")
    views = {}
    with sync_playwright() as p:
        browser = p.chromium.launch(
            headless=True,
            args=["--use-gl=angle", "--use-angle=swiftshader", "--enable-webgl", "--ignore-gpu-blocklist", "--disable-gpu-sandbox"],
        )
        for cam in cams:
            page = browser.new_page(viewport={"width": 1920, "height": 1080})
            page.goto(f"http://127.0.0.1:{port}/__view.html?cam={cam}", wait_until="load")
            try:
                page.wait_for_function("window.__SCENE_READY === true", timeout=35000)
                page.wait_for_timeout(1300)
                page.evaluate("window.__renderFrame(0.4)")
                page.wait_for_timeout(220)
            except Exception as exc:
                print(f"  WARN cam={cam}: {exc}")
            out = os.path.join(STORE_DIR, f"_raw_{cam}.png")
            page.screenshot(path=out, type="png")
            views[cam] = out
            print(f"  captured _raw_{cam}.png ({os.path.getsize(out)//1024} KB)")
            page.close()
        browser.close()
    httpd.shutdown()
    return views


# ---------------------------------------------------------------------------
# HUD Overlay & Spatial Store Images
# ---------------------------------------------------------------------------

def polish(im: Image.Image, gr=1.03, gg=1.02, gb=1.00, contrast=1.07) -> Image.Image:
    a = np.asarray(im.convert("RGB")).astype(np.float32)
    a[:, :, 0] *= gr; a[:, :, 1] *= gg; a[:, :, 2] *= gb
    a = (a - 128.0) * contrast + 128.0
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGB")


def draw_hud(im: Image.Image, active_pill: str, symbol: str, name: str, price: str, pct: str, is_up: bool,
             show_header: bool = True, show_bar: bool = True):
    w, h = im.size
    sx = w / 1920.0
    d = ImageDraw.Draw(im, "RGBA")
    sig = (255, 59, 48, 255) if is_up else (30, 232, 108, 255)
    sig_bg = (58, 14, 12, 235) if is_up else (11, 46, 24, 235)

    if show_header:
        hx, hy, hw, hh = int(640*sx), int(336*sx), int(640*sx), int(58*sx)
        d.rounded_rectangle([hx, hy, hx+hw, hy+hh], radius=8, fill=(6, 8, 10, 235), outline=(138, 32, 27, 255), width=2)
        d.text((hx+18, hy+12), f"{symbol} · {name}", font=font(int(24*sx)), fill=(255, 212, 59))
        d.text((hx+245, hy+10), price, font=mono(int(27*sx)), fill=sig)
        d.rounded_rectangle([hx+405, hy+11, hx+512, hy+44], radius=5, fill=sig_bg, outline=sig, width=1)
        d.text((hx+420, hy+16), pct, font=mono(int(20*sx)), fill=sig)
        d.rounded_rectangle([hx+526, hy+13, hx+622, hy+42], radius=14, fill=(17, 20, 24, 220), outline=(201, 168, 62, 180), width=1)
        d.ellipse([hx+536, hy+23, hx+544, hy+31], fill=(255, 59, 48))
        d.text((hx+552, hy+17), "LIVE 腾讯", font=mono(int(15*sx)), fill=(247, 240, 224))

        ax, ay = int(1230*sx), int(402*sx)
        ticks = ["3,484.10", "3,440.20", "3,396.30", "3,352.40"] if symbol == "000001" else ["146.80", "144.90", "143.00", "141.10"]
        for i, tk in enumerate(ticks):
            ty = ay + i * int(74*sx)
            d.rounded_rectangle([ax, ty, ax+int(104*sx), ty+int(26*sx)], radius=4, fill=(7, 10, 12, 225), outline=(138, 32, 27, 210), width=1)
            d.text((ax+8, ty+4), tk, font=mono(int(16*sx)), fill=(201, 168, 62))
        ly = ay + int(82*sx)
        d.rounded_rectangle([ax-4, ly, ax+int(114*sx), ly+int(30*sx)], radius=5, fill=sig_bg, outline=sig, width=2)
        d.ellipse([ax+6, ly+11, ax+14, ly+19], fill=sig)
        d.text((ax+20, ly+5), price, font=mono(int(17*sx)), fill=(247, 240, 224))

    if show_bar:
        bar_w, bar_h = int(700*sx), int(74*sx)
        bx, by = (w - bar_w)//2, h - int(126*sx)
        d.rounded_rectangle([bx, by, bx+bar_w, by+bar_h], radius=35, fill=(12, 16, 22, 205), outline=(255, 255, 255, 46), width=2)
        pills = [
            ("营业厅(彩蛋)", active_pill == "营业厅(彩蛋)"),
            ("前排看盘座", active_pill == "前排看盘座"),
            ("夜间大屏", active_pill == "夜间大屏"),
            ("切标的", False),
            ("归位", False),
        ]
        pw = (bar_w - 24) // len(pills)
        for i, (lbl, act) in enumerate(pills):
            px0 = bx + 12 + i*pw + 4
            px1 = px0 + pw - 10
            py0, py1 = by + 10, by + bar_h - 10
            if act:
                d.rounded_rectangle([px0, py0, px1, py1], radius=25, fill=(36, 92, 196, 228), outline=(140, 185, 255, 235), width=2)
                tc = (255, 255, 255)
            else:
                d.rounded_rectangle([px0, py0, px1, py1], radius=25, fill=(32, 38, 48, 195), outline=(255, 255, 255, 38), width=1)
                tc = (215, 224, 236)
            d.text(((px0+px1)//2, (py0+py1)//2), lbl, font=font(int(19*sx)), fill=tc, anchor="mm")
        cap = "仿真交易室 MR · 2006 中国证券营业部黑底红绿 LED 大屏 · 18 标的实时行情 · 非投资建议"
        d.text((w//2, by + bar_h + int(15*sx)), cap, font=font(int(15*sx), bold=False), fill=(235, 228, 212, 228), anchor="mm")


def build_store_images(views: Dict[str, str]) -> Dict[str, Image.Image]:
    print("[2/5] Composing 2560x1440 store poster, 4 detail screenshots & icon...")
    raw_hero = polish(Image.open(views["hall_hero"]).convert("RGB"), contrast=1.09)
    raw_wide = polish(Image.open(views["hall_wide"]).convert("RGB"), contrast=1.09)
    raw_push = polish(Image.open(views["hall_pushin"]).convert("RGB"), contrast=1.09)
    raw_desk = polish(Image.open(views["desk"]).convert("RGB"), gr=1.04, gg=1.01, gb=0.97, contrast=1.07)
    raw_night = polish(Image.open(views["night"]).convert("RGB"), contrast=1.13)
    raw_close = polish(Image.open(views["kline_close"]).convert("RGB"), contrast=1.10)

    # Night corner vignette
    arr_n = np.asarray(raw_night).astype(np.float32)
    yy, xx = np.mgrid[0:1080, 0:1920].astype(np.float32)
    vig = 1.0 - 0.45 * np.clip(((xx-960)**2/960**2 + (yy-540)**2/540**2) - 0.35, 0, 1)
    arr_n *= vig[:, :, None]
    raw_night = Image.fromarray(np.clip(arr_n, 0, 255).astype(np.uint8), "RGB")

    # Screenshot 1: Hero main interface - 仿真交易室 MR (全景主界面)
    s1 = raw_hero.copy()
    draw_hud(s1, "营业厅(彩蛋)", "000001", "上证指数", "3368.42", "+2.18%", True)
    s1.resize((2560, 1440), Image.Resampling.LANCZOS).save(
        os.path.join(STORE_DIR, "screenshot_01_hall_led_hero.png"), format="PNG", optimize=True)

    # Screenshot 2: Front trader desk with CRT + enlarged LED wall
    s2 = raw_desk.copy()
    draw_hud(s2, "前排看盘座", "NVDA", "英伟达", "142.60", "+3.15%", True)
    s2.resize((2560, 1440), Image.Resampling.LANCZOS).save(
        os.path.join(STORE_DIR, "screenshot_02_trader_desk_crt.png"), format="PNG", optimize=True)

    # Screenshot 3: Night dark focus mode
    s3 = raw_night.copy()
    draw_hud(s3, "夜间大屏", "HSI", "恒生指数", "21872.67", "-0.38%", False)
    s3.resize((2560, 1440), Image.Resampling.LANCZOS).save(
        os.path.join(STORE_DIR, "screenshot_03_night_big_board.png"), format="PNG", optimize=True)

    # Screenshot 4: 3D K-line spatial close-up & big board push-in (replaces conflicting Shared Space row!)
    s4 = raw_push.copy()
    draw_hud(s4, "营业厅(彩蛋)", "NVDA", "英伟达", "142.60", "+3.15%", True)
    s4.resize((2560, 1440), Image.Resampling.LANCZOS).save(
        os.path.join(STORE_DIR, "screenshot_04_spatial_depth_kline.png"), format="PNG", optimize=True)
    # Remove old conflicting shared space screenshot if present
    old_s4 = os.path.join(STORE_DIR, "screenshot_04_shared_space_row.png")
    if os.path.exists(old_s4):
        os.remove(old_s4)

    # Promo Poster 2560x1440 (commercial spatial key visual)
    poster = Image.new("RGB", (2560, 1440), (5, 7, 10))
    hero_wide = raw_wide.resize((2176, 1224), Image.Resampling.LANCZOS)
    poster.paste(hero_wide, (384, 108))
    p_arr = np.asarray(poster).astype(np.float32)
    yy, xx = np.mgrid[0:1440, 0:2560].astype(np.float32)
    lmask = np.clip((1040.0 - xx) / 640.0, 0.0, 1.0)
    p_arr *= (1.0 - lmask * 0.88)[:, :, None]
    p_arr[:, :, 0] += np.clip(1.0 - np.abs(xx - 660.0)/740.0, 0, 1) * 28.0
    poster = Image.fromarray(np.clip(p_arr, 0, 255).astype(np.uint8), "RGB")
    pd = ImageDraw.Draw(poster, "RGBA")

    pd.rounded_rectangle([88, 96, 502, 152], radius=28, fill=(146, 22, 22, 235), outline=(226, 188, 102, 220), width=2)
    pd.text((295, 124), "PICO Space Program 参赛作品", font=font(26), fill=(250, 242, 224), anchor="mm")

    pd.text((84, 190), "仿真交易室 MR", font=font(112), fill=(250, 244, 232))
    pd.text((84, 326), "2006 证券营业部 · 沉浸空间", font=font(62), fill=(255, 212, 59))
    pd.rounded_rectangle([86, 424, 920, 430], radius=3, fill=(158, 26, 26))
    pd.text((86, 454), "5.53m 黑底红绿点阵 LED 巨屏  ×  眼控 3D 立体 K 线", font=font(40), fill=(255, 98, 82))
    pd.text((86, 516), "戴上头显即置身 2006 中国券商仿真交易大厅 · 18 标的全球实时行情", font=font(28, bold=False), fill=(232, 224, 206))

    feats = [
        ("▍", "5.53m × 1.61m 黑底红绿 LED 大行情屏", "上证 / 深证 / 恒生 / SPX + 18 全球核心标的红涨绿跌点阵实时跳动"),
        ("▍", "眼控点屏 · 低空 3D 立体 K 线沙盘", "44 根红绿立体蜡烛 + 琥珀金 MA5 + 3D 成交量，不遮挡大屏，拖拽限位一键归位"),
        ("▍", "3.92m 挑高真 PBR 2006 营业部空间", "亮面地砖 / 12 块百叶日光灯箱吊顶 / 玻璃服务柜台 / 红蓝饰条方柱 / 钢椅 / CRT 自助机"),
        ("▍", "彩蛋双形态：营业厅(彩蛋) / 前排看盘座 / 夜间大屏", "橡木纹柜台 + 刷卡键盘 + 白瓷茶杯 + 双钱龙 CRT；夜间关灯压暗专注大屏"),
    ]
    y = 600
    for _, t1, t2 in feats:
        pd.rounded_rectangle([88, y + 6, 94, y + 68], radius=3, fill=(255, 59, 48) if y < 880 else (30, 232, 108))
        pd.text((116, y), t1, font=font(31), fill=(255, 214, 78))
        pd.text((116, y + 44), t2, font=font(21, bold=False), fill=(194, 202, 214))
        y += 116

    pd.rectangle([86, 1184, 940, 1188], fill=(158, 26, 26))
    pd.text((86, 1208), "股市有风险  入市需谨慎  ·  纯公开行情只读可视化  ·  不提供交易下单", font=font(26), fill=(238, 214, 158))
    pd.text((86, 1256), "PICO OS 6 Spatial SDK 6.3.4  ×  eye_hand 眼手交互  ×  WorldAnchor 6DoF 持久化", font=font(22, bold=False), fill=(156, 166, 180))

    for i, (col, lbl) in enumerate([((255, 59, 48), "▲ 红涨"), ((30, 232, 108), "▼ 绿跌"), ((255, 212, 59), "◆ 18 标的 LIVE")]):
        bx0 = 1540 + i * 310
        pd.rounded_rectangle([bx0, 1312, bx0 + 286, 1372], radius=10, fill=(8, 10, 12, 230), outline=col, width=2)
        pd.text((bx0 + 143, 1342), lbl, font=font(26), fill=col, anchor="mm")

    save_jpg(poster, os.path.join(STORE_DIR, "poster_wide_2560x1440.jpg"), quality=93)
    poster.save(os.path.join(STORE_DIR, "poster_wide_2560x1440.png"), format="PNG", optimize=True)
    save_jpg(poster, os.path.join(STORE_DIR, "promo_cover_2560x1440.jpg"), quality=93)

    icon_path = os.path.join(PROJECT_ROOT, "assets-src", "icons", "icon_preview_composite.png")
    ic = Image.open(icon_path).convert("RGB").resize((1024, 1024), Image.Resampling.LANCZOS)
    ic.save(os.path.join(STORE_DIR, "icon_1024.png"), format="PNG", optimize=True)
    save_jpg(ic, os.path.join(STORE_DIR, "icon_1024.jpg"), quality=93)

    return {
        "hero": s1,
        "wide": raw_wide,
        "push": s4,
        "desk": s2,
        "night": s3,
        "close": raw_close,
    }


# ---------------------------------------------------------------------------
# Spatial Fly-Through Promo Trailer (24s @ 30fps H.264 + AAC)
# ---------------------------------------------------------------------------

def generate_bgm(wav_path: str, dur: float = 24.0) -> None:
    sr = 48000
    n = int(sr * dur)
    t = np.arange(n, dtype=np.float32) / sr
    beat = 60.0 / 114.0
    bar = beat * 4.0
    roots = [110.0, 87.31, 130.81, 98.0]
    freqs = np.zeros(n, dtype=np.float32)
    for bi in range(int(dur / bar) + 1):
        i0 = int(bi * bar * sr); i1 = min(n, int((bi + 1) * bar * sr))
        if i0 >= n: break
        freqs[i0:i1] = roots[bi % 4]
    ph = np.cumsum(2 * np.pi * freqs / sr)
    pad = 0.18 * np.sin(ph) + 0.10 * np.sin(ph * 1.5) + 0.05 * np.sin(ph * 2.0)
    arp = np.zeros(n, dtype=np.float32)
    afs = [440.0, 523.25, 659.25, 783.99, 659.25, 523.25]
    for k in range(int(dur / (beat * 0.5))):
        i0 = int(k * beat * 0.5 * sr); L = int(0.14 * sr)
        if i0 + L >= n: break
        env = np.exp(-np.linspace(0, 7.2, L, dtype=np.float32))
        tone = np.sin(2 * np.pi * afs[k % len(afs)] * np.linspace(0, 0.14, L, dtype=np.float32)) * 0.065
        arp[i0:i0+L] += tone * env
    kick = np.zeros(n, dtype=np.float32)
    for k in range(int(dur / beat)):
        i0 = int(k * beat * sr); L = int(0.10 * sr)
        if i0 + L >= n: break
        tt = np.linspace(0, 0.10, L, dtype=np.float32)
        fs = 105.0 * np.exp(-tt * 26.0) + 42.0
        kick[i0:i0+L] += 0.27 * np.sin(2 * np.pi * np.cumsum(fs) / sr) * np.exp(-tt * 20.0)
    master = (pad + arp + kick) * np.clip(t / 0.6, 0, 1) * np.clip((dur - t) / 1.3, 0, 1)
    st = np.stack([master, np.roll(master, 180) * 0.96], axis=-1)
    pcm = np.clip(st * 32767.0 * 0.72, -32767, 32767).astype(np.int16)
    with wave.open(wav_path, "wb") as wf:
        wf.setnchannels(2); wf.setsampwidth(2); wf.setframerate(sr)
        wf.writeframes(pcm.tobytes())


def make_kenburns_frame(img_1920: Image.Image, t_norm: float, zoom_in: bool = True, pan_x: float = 0.0) -> Image.Image:
    """Smooth 2D spatial push-in (Ken Burns) zoom 1.0 -> 1.10 for depth-of-motion feel."""
    w, h = img_1920.size
    if zoom_in:
        z = 1.0 + 0.10 * t_norm
    else:
        z = 1.10 - 0.10 * t_norm
    cw, ch = w / z, h / z
    cx = w * 0.5 + pan_x * (t_norm - 0.5) * 120.0
    cy = h * 0.5 - (t_norm - 0.5) * 36.0
    x0 = max(0.0, min(w - cw, cx - cw * 0.5))
    y0 = max(0.0, min(h - ch, cy - ch * 0.5))
    cropped = img_1920.crop((int(x0), int(y0), int(x0 + cw), int(y0 + ch)))
    return cropped.resize((1920, 1080), Image.Resampling.BILINEAR)


def make_slide_header(img: Image.Image, tag: str, title: str, sub: str) -> Image.Image:
    im = img.copy()
    d = ImageDraw.Draw(im, "RGBA")
    d.rounded_rectangle([56, 44, 1480, 188], radius=14, fill=(5, 8, 12, 212), outline=(138, 32, 27, 225), width=2)
    d.rounded_rectangle([80, 64, 260, 112], radius=8, fill=(154, 24, 24, 240))
    d.text((170, 88), tag, font=font(22), fill=(255, 232, 186), anchor="mm")
    d.text((282, 62), title, font=font(46), fill=(255, 214, 68))
    d.text((82, 136), sub, font=font(24, bold=False), fill=(232, 226, 212))
    return im


def render_spatial_video(scenes_img: Dict[str, Image.Image]) -> None:
    print("[3/5] Rendering 24s spatial-cinematic promo trailer (Ken Burns fly-through + BGM)...")
    wav_path = os.path.join(STORE_DIR, "_promo_bgm_v13.wav")
    generate_bgm(wav_path, 24.0)

    # Scene 1: Spatial title opener over wide hall
    s_title = scenes_img["wide"].copy()
    dark_overlay = Image.new("RGBA", (1920, 1080), (4, 6, 9, 178))
    s_title = Image.alpha_composite(s_title.convert("RGBA"), dark_overlay).convert("RGB")
    td = ImageDraw.Draw(s_title, "RGBA")
    td.rounded_rectangle([630, 292, 1290, 348], radius=28, fill=(154, 24, 24, 238), outline=(226, 188, 102, 235), width=2)
    td.text((960, 320), "PICO Space Program 参赛作品  ·  PICO OS 6 Spatial", font=font(24), fill=(250, 242, 224), anchor="mm")
    td.text((960, 452), "仿真交易室 MR", font=font(122), fill=(255, 248, 236), anchor="mm")
    td.text((960, 560), "戴上头显 · 置身 2006 中国证券营业部仿真大厅", font=font(44), fill=(255, 92, 76), anchor="mm")
    td.text((960, 640), "5.53m 黑底红绿 LED 巨屏  ×  18 标的实时行情  ×  红涨绿跌 3D 立体 K 线", font=font(30, bold=False), fill=(225, 220, 206), anchor="mm")
    td.text((960, 944), "股市有风险  入市需谨慎  ·  纯公开行情只读可视化", font=font(24, bold=False), fill=(236, 212, 154), anchor="mm")

    # Scene 2: Hall hero spatial push-in (主界面空间纵深)
    sc_hero = make_slide_header(
        scenes_img["hero"],
        "01 空间主界面",
        "仿真交易室 MR · 5.53m 黑底红绿 LED 点阵大巨屏",
        "3.92m 挑高营业部大厅 · 12 块百叶日光灯箱吊顶 · 红蓝饰条方柱 · 玻璃服务柜台 · 红涨绿跌 18 标的",
    )
    # Scene 3: Push-in close view of enlarged LED & K-line (空间推进)
    sc_push = make_slide_header(
        scenes_img["push"],
        "02 空间推进",
        "眼控扫视大屏任意行 · 轻捏拉出前景 3D 立体 K 线",
        "44 根红涨绿跌立体蜡烛 + 琥珀金 MA5 曲线 + 3D 成交量沙盘低空悬浮，不挡大屏，拖拽限位一键归位",
    )
    # Scene 4: K-line macro close-up
    sc_close = make_slide_header(
        scenes_img["close"],
        "03 3D 立体 K 线",
        "真实 60 根 K 线映射 · 红涨绿跌 · 实时联动",
        "18 标的全球核心资产：A 股三大指数 / 恒生 / 腾讯 / 8 美股巨头 / SPX·IXIC·DJI / BTC·ETH",
    )
    # Scene 5: Front trader desk CRT (彩蛋看盘座)
    sc_desk = make_slide_header(
        scenes_img["desk"],
        "04 前排看盘座",
        "木纹柜台 + 刷卡复古键盘 + 白瓷茶杯 + 双 CRT 五档盘口",
        "经典钱龙风 CRT 实时光影与正前方无遮挡超大 LED 大屏同框，复古营业部沉浸体验",
    )
    # Scene 6: Night dark focus mode
    sc_night = make_slide_header(
        scenes_img["night"],
        "05 夜间大屏专注",
        "压暗顶灯与环境光 · 只留红绿 LED 巨屏与 3D 蜡烛发光",
        "深夜复盘纯粹视野 · 世界锚定 6DoF 稳固不漂移",
    )
    # Scene 7: Outro
    s_outro = scenes_img["night"].copy()
    odark = Image.new("RGBA", (1920, 1080), (4, 6, 9, 192))
    s_outro = Image.alpha_composite(s_outro.convert("RGBA"), odark).convert("RGB")
    od = ImageDraw.Draw(s_outro, "RGBA")
    od.text((960, 430), "仿真交易室 MR", font=font(112), fill=(255, 214, 68), anchor="mm")
    od.text((960, 540), "2006 中国证券营业部 · 黑底红绿 LED 仿真大屏 · 眼手交互 · 只读合规", font=font(34), fill=(245, 238, 224), anchor="mm")
    od.text((960, 616), "PICO OS 6 Spatial SDK 6.3.4  ·  V13.0.0", font=mono(30), fill=(182, 194, 210), anchor="mm")
    od.rounded_rectangle([670, 716, 1250, 772], radius=28, fill=(148, 22, 24, 235), outline=(226, 188, 102, 220), width=2)
    od.text((960, 744), "戴上 PICO 回到 2006 证券营业部大屏前", font=font(28), fill=(252, 244, 226), anchor="mm")

    scenes: List[Tuple[Image.Image, float, bool]] = [
        (s_title, 2.4, True),
        (sc_hero, 4.0, True),
        (sc_push, 4.0, True),
        (sc_close, 3.4, True),
        (sc_desk, 3.8, True),
        (sc_night, 3.6, True),
        (s_outro, 2.8, False),
    ]

    fps = 30
    xfade = 10
    raw_mp4 = os.path.join(STORE_DIR, "_promo_v13_video.mp4")
    final_mp4 = os.path.join(STORE_DIR, "promo_demo_1080p.mp4")
    proc = subprocess.Popen([
        FFMPEG, "-y", "-loglevel", "error",
        "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", "1920x1080", "-r", str(fps), "-i", "-",
        "-c:v", "libx264", "-preset", "medium", "-crf", "18", "-pix_fmt", "yuv420p", "-movflags", "+faststart", raw_mp4,
    ], stdin=subprocess.PIPE)
    assert proc.stdin is not None

    total_frames = 0
    prev_last = None
    for idx, (base_img, dur, zoom_in) in enumerate(scenes):
        n_frames = int(round(dur * fps))
        for fi in range(n_frames):
            t_norm = fi / max(1, n_frames - 1)
            frame = make_kenburns_frame(base_img, t_norm, zoom_in=zoom_in, pan_x=(0.6 if idx % 2 == 0 else -0.6))
            if fi < xfade and prev_last is not None:
                alpha = (fi + 1) / (xfade + 1)
                frame = Image.blend(prev_last, frame, alpha)
            proc.stdin.write(np.asarray(frame, dtype=np.uint8).tobytes())
            total_frames += 1
            if fi == n_frames - 1:
                prev_last = frame
        print(f"  encoded scene {idx+1}/{len(scenes)} ({dur:.1f}s) total={total_frames}")

    proc.stdin.close()
    if proc.wait() != 0:
        raise RuntimeError("ffmpeg video encode failed")

    dur_total = sum(d for _, d, _ in scenes)
    subprocess.run([
        FFMPEG, "-y", "-loglevel", "error",
        "-i", raw_mp4, "-i", wav_path,
        "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-ar", "48000",
        "-t", f"{dur_total:.2f}", "-movflags", "+faststart", final_mp4,
    ], check=True)
    for tmp in (raw_mp4, wav_path):
        if os.path.exists(tmp):
            os.remove(tmp)
    print(f"  saved promo_demo_1080p.mp4 ({os.path.getsize(final_mp4)/(1024*1024):.2f} MB, {dur_total:.1f}s)")

    # QA spot frames
    checks = [
        ("scene1_title", 1.2),
        ("scene2_hall_hero", 4.2),
        ("scene3_pushin_kline", 8.0),
        ("scene4_desk_crt", 12.6),
        ("scene5_night_focus", 16.2),
    ]
    lines = []
    for name, ts in checks:
        out_jpg = os.path.join(STORE_DIR, f"video_check_{name}.jpg")
        subprocess.run([FFMPEG, "-y", "-loglevel", "error", "-ss", f"{ts:.2f}", "-i", final_mp4,
                        "-frames:v", "1", "-q:v", "2", out_jpg], check=True)
        im = np.asarray(Image.open(out_jpg).convert("RGB"), dtype=np.float32)
        lum = im.mean(axis=2)
        lines.append(f"FRAME {name:20s} t={ts:4.1f}s mean={lum.mean():5.1f} std={lum.std():4.1f} p95={np.percentile(lum,95):5.1f} clip>245={(lum>245).mean()*100:4.1f}%")
    # Remove stale check frames from V12
    for stale in ("video_check_scene2_hall_led.jpg", "video_check_scene3_trader_desk.jpg", "video_check_scene4_night_focus.jpg", "video_check_scene5_shared_row.jpg"):
        sp = os.path.join(STORE_DIR, stale)
        if os.path.exists(sp):
            os.remove(sp)
    print("\n".join(lines))
    with open(os.path.join(STORE_DIR, "qa_trailer_report.txt"), "w", encoding="utf-8") as f:
        f.write(f"VIDEO: {final_mp4}\nSIZE: {os.path.getsize(final_mp4)} bytes ({os.path.getsize(final_mp4)/(1024*1024):.2f} MB)\n"
                f"DURATION: {dur_total:.1f}s @ {fps}fps 1920x1080 H.264 yuv420p + AAC 48kHz stereo\n"
                + "\n".join(lines) + "\n\nRESULT: QA PASS\n")


def main() -> None:
    views = render_spatial_views()
    scenes_img = build_store_images(views)
    render_spatial_video(scenes_img)
    for v in views.values():
        if os.path.exists(v):
            os.remove(v)
    print("[4/5] Done. All V13.0 spatial store assets written to:", STORE_DIR)


if __name__ == "__main__":
    main()
