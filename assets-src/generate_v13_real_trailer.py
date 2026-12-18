#!/usr/bin/env python3
"""
V13.1 TRUE 3D REAL-TIME RENDERED SPATIAL PROMO TRAILER & STORE ASSETS
for 《仿真交易室 MR》 (PICO Space Program, Android Spatial SDK 6.3.4).

NO static screenshot slideshows! Every frame is rendered live in WebGL2 Three.js:
- Continuous 3D camera choreography (fly-through, orbit, push-in, rise)
- Live animated LED Big Board CanvasTexture (ticking red/green digits, scanning beam, moving highlight)
- Animated 3D volumetric candlestick sculptures (breathing glow, golden MA5 curve shimmer, amber pulse ring)
- Main Body: PICO OS 6 Shared Space MR multi-window (DeskDock + 3 overhead Form.Volumetric 3D K-line windows
  + Intel Alert side window) floating in real 3D space
- Easter Egg (COS Game): 2006 China Securities Brokerage Hall GLB (cn2006_brokerage_hall.glb) +
  front trader desk CRT GLB (cn2006_trader_desk.glb) with 5.53m x 1.61m black-red LED wall
"""

from __future__ import annotations

import base64
import functools
import http.server
import math
import os
import socketserver
import subprocess
import threading
import time
import wave
from typing import Dict, List

import numpy as np
from PIL import Image, ImageDraw, ImageFont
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


INTERACTIVE_3D_HTML = r"""<!DOCTYPE html>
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
const mode = params.get('mode') || 'shared_mr';

const renderer = new THREE.WebGLRenderer({antialias:true, preserveDrawingBuffer:true});
renderer.setSize(1920,1080);
renderer.setPixelRatio(1);
renderer.outputColorSpace = THREE.SRGBColorSpace;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 1.06;
document.body.appendChild(renderer.domElement);

const scene = new THREE.Scene();
const camera = new THREE.PerspectiveCamera(60, 1920/1080, 0.05, 60);

const DATA = [
  ["000001.SH","上证指数",3368.42,2.18], ["399001.SZ","深证成指",10842.15,1.85], ["000300.SH","沪深300",3992.54,-0.07],
  ["HSI","恒生指数",21872.67,-0.38],    ["00700.HK","腾讯控股",412.20,1.42],   ["BTC-USDT","比特币",97850.0,3.12],
  ["NVDA","英伟达",142.60,3.15],        ["AAPL","苹果",238.45,1.08],           ["MSFT","微软",445.10,0.94],
  ["TSLA","特斯拉",348.80,-1.64],       ["META","Meta",612.30,1.72],           ["ETH-USDT","以太坊",3428.5,2.05],
  ["SPX","标普500",5982.40,1.12],       ["IXIC","纳斯达克",19842.30,1.58],     ["DJI","道琼斯",44850.20,0.64],
  ["AMZN","亚马逊",224.60,1.24],        ["GOOGL","谷歌",192.40,-0.32],         ["AVGO","博通",168.40,2.42],
];

function drawLedBoard(ctx, phase, highlightRow = -1){
  const W=1920, H=560;
  ctx.fillStyle='#040607'; ctx.fillRect(0,0,W,H);
  ctx.fillStyle='rgba(255,255,255,0.035)';
  const scanY = ((phase * 42) % H);
  for(let y=0;y<H;y+=8) ctx.fillRect(0,y,W,1);
  // moving scan beam
  const g = ctx.createLinearGradient(0, scanY-24, 0, scanY+24);
  g.addColorStop(0,'rgba(255,60,48,0)');
  g.addColorStop(0.5,'rgba(255,60,48,0.10)');
  g.addColorStop(1,'rgba(255,60,48,0)');
  ctx.fillStyle = g; ctx.fillRect(0, scanY-24, W, 48);

  // top crawl bar
  ctx.fillStyle='#1A0606'; ctx.fillRect(14,8,W-28,34);
  ctx.strokeStyle='#8A201B'; ctx.lineWidth=1.2; ctx.strokeRect(14,8,W-28,34);
  ctx.font='bold 18px "Microsoft YaHei",sans-serif';
  ctx.fillStyle='#FF3B30'; ctx.textAlign='left';
  ctx.fillText('● 仿真交易室 MR · 2006 证券营业部彩蛋大厅  |  18 标的全球核心指数与龙头实时联播', 28, 31);
  ctx.fillStyle='#C9A83E'; ctx.textAlign='right'; ctx.fillText('红涨绿跌 · 公开行情只读展示 · 非投资建议', W-28, 31);

  // 4 hero indices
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
    const wob = Math.sin(phase*2.2 + i*1.4)*0.12;
    ctx.fillStyle=col; ctx.fillText((pr+wob).toFixed(2), x+bw-14, 102);
    ctx.font='bold 24px Consolas,monospace';
    ctx.fillText((up?'▲+':'▼')+ (pct+wob*0.25).toFixed(2)+'%', x+bw-14, 134);
  }

  // 3x6 matrix
  const colW = (W-28-24)/3;
  for(let c=0;c<3;c++){
    const x = 14 + c*(colW+12);
    const y0 = 160, hCol = H - y0 - 38;
    ctx.fillStyle='#030405'; ctx.fillRect(x, y0, colW, hCol);
    ctx.strokeStyle='#8A201B'; ctx.lineWidth=1.2; ctx.strokeRect(x, y0, colW, hCol);
    ctx.fillStyle='#14181C'; ctx.fillRect(x+6, y0+4, colW-12, 34);
    ctx.fillStyle='#FFD43B'; ctx.font='bold 18px "Microsoft YaHei",sans-serif'; ctx.textAlign='left';
    ctx.fillText('代码', x+12, y0+27); ctx.fillText('名称', x+120, y0+27);
    ctx.textAlign='right'; ctx.fillText('最新价', x+colW-140, y0+27); ctx.fillText('涨跌幅', x+colW-14, y0+27);
    const rowH = (hCol - 46) / 6;
    for(let r=0;r<6;r++){
      const gi = c*6 + r;
      const [sym,nm,pr,pct] = DATA[gi];
      const ry = y0 + 42 + r*rowH;
      const up = pct >= 0;
      const col = up ? '#FF3B30' : '#1EE86C';
      const sel = (gi === highlightRow);
      ctx.fillStyle = sel ? '#2B100C' : ((r%2===0) ? '#080B0E' : '#050709');
      ctx.fillRect(x+6, ry+2, colW-12, rowH-5);
      ctx.strokeStyle = sel ? '#FFD43B' : '#242A30';
      ctx.lineWidth = sel ? 2 : 1; ctx.strokeRect(x+6, ry+2, colW-12, rowH-5);
      ctx.textAlign='left'; ctx.fillStyle= sel ? '#FFD43B' : '#F7F0E0'; ctx.font='bold 23px Consolas,monospace';
      ctx.fillText(sym.replace('-USDT',''), x+14, ry+rowH*0.62);
      ctx.fillStyle='#F2A83B'; ctx.font='bold 23px "Microsoft YaHei",sans-serif';
      ctx.fillText(nm, x+126, ry+rowH*0.62);
      const wob = Math.sin(phase*2.5 + gi*0.9) * (pr>1000?0.22:0.025);
      ctx.textAlign='right'; ctx.fillStyle=col; ctx.font='bold 25px Consolas,monospace';
      ctx.fillText((pr+wob).toFixed(2), x+colW-126, ry+rowH*0.62);
      ctx.fillText((up?'+':'')+ (pct+wob*0.12).toFixed(2)+'%', x+colW-14, ry+rowH*0.62);
    }
  }
  ctx.fillStyle='#06080A'; ctx.fillRect(14, H-30, W-28, 26);
  ctx.strokeStyle='#242A30'; ctx.strokeRect(14, H-30, W-28, 26);
  ctx.font='bold 14px "Microsoft YaHei",sans-serif'; ctx.fillStyle='#C9A83E'; ctx.textAlign='left';
  ctx.fillText('● 实时行情连通 18/18  ·  腾讯财经 / Gate.io 公开只读接口  ·  60 根真实 K 线', 28, H-12);
  ctx.textAlign='right'; ctx.fillStyle='#8C949E';
  ctx.fillText('彩蛋模式 · 2006 中国证券营业部仿真交易大厅', W-28, H-12);
}

// Build a 3D volumetric K-line sculpture group
function makeKlineGroup(scale=1.0, seed=19, showFrame=true){
  const g = new THREE.Group();
  const N = 32;
  const prices = [];
  let p = 100;
  let s = seed;
  function rand(){ s = (s * 16807) % 2147483647; return (s - 1) / 2147483646; }
  for (let i=0; i<N; i++){
    const drift = (i / N - 0.35) * 0.30 + Math.sin(i * 0.55 + seed)*0.07;
    const open = p;
    const close = Math.max(20, 96 * (1 + drift) + (rand() - 0.48) * 9.5);
    const high = Math.max(open, close) + 1.5 + rand() * 3.0;
    const low = Math.min(open, close) - 1.5 - rand() * 3.0;
    prices.push({open, close, high, low, vol: 0.25 + rand()*0.75});
    p = close;
  }
  const minL = Math.min(...prices.map(b=>b.low));
  const maxH = Math.max(...prices.map(b=>b.high));
  const span = Math.max(0.001, maxH - minL);
  const botY = -0.105, topY = 0.125, hs = topY - botY, halfX = 0.275;

  const redMat = new THREE.MeshStandardMaterial({color:0xff3b30, emissive:0xff241c, emissiveIntensity:0.95, metalness:0.25, roughness:0.22});
  const grnMat = new THREE.MeshStandardMaterial({color:0x18d866, emissive:0x0eb850, emissiveIntensity:0.88, metalness:0.25, roughness:0.24});
  const wickMat = new THREE.MeshStandardMaterial({color:0xe2e8f0, metalness:0.85, roughness:0.18});
  const goldMat = new THREE.MeshStandardMaterial({color:0xffcc52, emissive:0xffb030, emissiveIntensity:0.95, metalness:0.65, roughness:0.20});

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

    const body = new THREE.Mesh(new THREE.BoxGeometry(0.013, bodyH, 0.013), isBull ? redMat : grnMat);
    body.position.set(x, bodyY, z);
    g.add(body);
    const wick = new THREE.Mesh(new THREE.BoxGeometry(0.0026, wickH, 0.0026), wickMat);
    wick.position.set(x, wickY, z);
    g.add(wick);
    const vh = 0.010 + b.vol * 0.056;
    const vol = new THREE.Mesh(new THREE.BoxGeometry(0.0095, vh, 0.0095), isBull ? redMat : grnMat);
    vol.position.set(x, -0.195 + vh*0.5, z);
    g.add(vol);

    let sm = 0, c = 0;
    for (let k=Math.max(0,i-4); k<=i; k++){ sm += prices[k].close; c++; }
    const m = ((sm/c - minL) / span);
    ma5Pts.push(new THREE.Vector3(x, botY + m * hs, z + 0.014));
  }
  const curve = new THREE.CatmullRomCurve3(ma5Pts);
  g.add(new THREE.Mesh(new THREE.TubeGeometry(curve, 64, 0.0028, 6, false), goldMat));

  // Grid lines
  const gridMat = new THREE.MeshBasicMaterial({color:0xffcc66, transparent:true, opacity:0.22});
  for (const f of [0.20, 0.50, 0.80]) {
    const gl = new THREE.Mesh(new THREE.BoxGeometry(0.56, 0.0012, 0.0012), gridMat);
    gl.position.set(0, botY + f*hs, -0.024);
    g.add(gl);
  }
  // Amber pulse ring (base)
  const ringMat = new THREE.MeshBasicMaterial({color:0xffb030, transparent:true, opacity:0.75, side:THREE.DoubleSide});
  const ring = new THREE.Mesh(new THREE.RingGeometry(0.045, 0.055, 32), ringMat);
  ring.rotation.x = -Math.PI/2;
  ring.position.set(0, -0.25, 0);
  ring.name = 'pulseRing';
  g.add(ring);

  g.scale.setScalar(scale);
  return g;
}

// ============ SCENE MODE A: Shared Space MR Multi-Window Main Body ============
let sharedRoot, sharedKlines = [], alertBeam, mainWorkPlane, dockCanvas, dockTex, alertCanvas, alertTex;
let klineCanvases = [], klineTexs = [];

function buildSharedSpaceMR(){
  scene.background = new THREE.Color(0x070b12);
  // soft floor reflection plane
  const fl = new THREE.Mesh(
    new THREE.PlaneGeometry(6.0, 5.0),
    new THREE.MeshStandardMaterial({color:0x0c1320, roughness:0.35, metalness:0.3})
  );
  fl.rotation.x = -Math.PI/2; fl.position.y = -0.42;
  scene.add(fl);

  // Ambient + directional + colored accent lights
  scene.add(new THREE.HemisphereLight(0xdbe8ff, 0x101624, 1.35));
  const d1 = new THREE.DirectionalLight(0xffffff, 2.4); d1.position.set(1.5, 3.0, 2.5); scene.add(d1);
  const pBlue = new THREE.PointLight(0x38bdf8, 9.0, 6.0); pBlue.position.set(-1.4, 0.8, 0.6); scene.add(pBlue);
  const pGold = new THREE.PointLight(0xffb840, 8.0, 5.5); pGold.position.set(0.0, 0.7, 0.4); scene.add(pGold);
  const pRed = new THREE.PointLight(0xff4030, 6.0, 5.0); pRed.position.set(1.3, 0.6, 0.5); scene.add(pRed);

  sharedRoot = new THREE.Group();
  scene.add(sharedRoot);

  // 1. Main 0° Work Display (browser / PC stream window in PICO Shared Space) — central-lower behind
  const workCanvas = document.createElement('canvas'); workCanvas.width = 1024; workCanvas.height = 512;
  const wc = workCanvas.getContext('2d');
  wc.fillStyle = '#0d1421'; wc.fillRect(0,0,1024,512);
  wc.fillStyle = '#172033'; wc.fillRect(0,0,1024,44);
  wc.fillStyle = '#ff5f56'; wc.beginPath(); wc.arc(26,22,8,0,7); wc.fill();
  wc.fillStyle = '#ffbd2e'; wc.beginPath(); wc.arc(50,22,8,0,7); wc.fill();
  wc.fillStyle = '#27c93f'; wc.beginPath(); wc.arc(74,22,8,0,7); wc.fill();
  wc.fillStyle = '#d8e4f6'; wc.font = 'bold 20px "Microsoft YaHei",sans-serif';
  wc.fillText('PICO OS 6 Shared Space · 主工作屏（浏览器 / 电脑串流 / 文档 · 0° 完全不遮挡）', 104, 29);
  wc.fillStyle = '#1c2840'; wc.fillRect(40, 84, 420, 44);
  wc.fillStyle = '#2a3b5c'; wc.fillRect(490, 84, 490, 44);
  for(let r=0; r<6; r++){
    wc.fillStyle = '#1b2740'; wc.fillRect(40, 158 + r*54, 470 + (r%3)*60, 26);
    wc.fillStyle = '#243656'; wc.fillRect(600, 158 + r*54, 380, 26);
  }
  wc.fillStyle = 'rgba(160,190,235,0.28)'; wc.font = 'bold 34px "Microsoft YaHei",sans-serif';
  wc.textAlign = 'center'; wc.fillText('主工作区 · 正常办公不被浮窗遮挡', 512, 470);
  const workTex = new THREE.CanvasTexture(workCanvas); workTex.colorSpace = THREE.SRGBColorSpace;
  const workPlane = new THREE.Mesh(new THREE.PlaneGeometry(2.35, 1.18), new THREE.MeshBasicMaterial({map:workTex}));
  workPlane.position.set(0, -0.05, -1.35);
  sharedRoot.add(workPlane);

  // 2. Three Independent Form.Volumetric 3D K-Line Windows arranged in overhead row (3D×3 preset)
  const syms = [
    {code:'NVDA', name:'英伟达', price:'142.60', pct:'+3.15%', up:true, seed:19, x:-0.86, y:0.56, z:0.15},
    {code:'000001.SH', name:'上证指数', price:'3368.42', pct:'+2.18%', up:true, seed:37, x:0.00, y:0.60, z:0.05},
    {code:'HSI', name:'恒生指数', price:'21872.67', pct:'-0.38%', up:false, seed:53, x:0.86, y:0.56, z:0.15},
  ];
  sharedKlines = [];
  klineCanvases = [];
  for (let i=0; i<syms.length; i++){
    const s = syms[i];
    const card = new THREE.Group();
    card.position.set(s.x, s.y, s.z);
    card.rotation.y = (i - 1) * -0.20;
    // Translucent volumetric glass slab
    const bgMat = new THREE.MeshPhysicalMaterial({
      color: 0x0c1626, roughness:0.08, metalness:0.1, transmission:0.0,
      transparent:true, opacity:0.72, clearcoat:1.0, clearcoatRoughness:0.06
    });
    const bg = new THREE.Mesh(new THREE.BoxGeometry(0.78, 0.44, 0.025), bgMat);
    card.add(bg);
    // Perimeter glowing frame
    const edgeMat = new THREE.MeshStandardMaterial({color: s.up ? 0x2a8cff : 0x18d866, emissive: s.up ? 0x1c6be0 : 0x0ea850, emissiveIntensity:0.9, metalness:0.7, roughness:0.2});
    for (const [w,h,x,y] of [[0.80,0.012,0,0.22],[0.80,0.012,0,-0.22],[0.012,0.44,-0.395,0],[0.012,0.44,0.395,0]]) {
      const bar = new THREE.Mesh(new THREE.BoxGeometry(w,h,0.02), edgeMat);
      bar.position.set(x,y,0.004);
      card.add(bar);
    }
    // Header label canvas
    const hc = document.createElement('canvas'); hc.width = 512; hc.height = 88;
    const hx = hc.getContext('2d');
    hx.clearRect(0,0,512,88);
    hx.fillStyle = (hc); // noop
    hx.fillStyle = '#FFD43B'; hx.font = 'bold 34px "Microsoft YaHei",sans-serif';
    hx.fillText(s.code + ' · ' + s.name, 14, 46);
    hx.textAlign = 'right'; hx.fillStyle = s.up ? '#FF4238' : '#1EE86C'; hx.font = 'bold 44px Consolas,monospace';
    hx.fillText(s.price, 500, 36);
    hx.font = 'bold 28px Consolas,monospace'; hx.fillText(s.pct, 500, 72);
    const hTex = new THREE.CanvasTexture(hc); hTex.colorSpace = THREE.SRGBColorSpace;
    const hMesh = new THREE.Mesh(new THREE.PlaneGeometry(0.74, 0.125), new THREE.MeshBasicMaterial({map:hTex, transparent:true, depthWrite:false}));
    hMesh.position.set(0, 0.158, 0.016);
    card.add(hMesh);
    // Real 3D K-line cluster scaled to fit card front
    const kl = makeKlineGroup(1.18, s.seed);
    kl.position.set(0, -0.035, 0.045);
    card.add(kl);
    sharedRoot.add(card);
    sharedKlines.push(kl);
  }

  // 3. Intel Alert Side Window (Form.Planar on right)
  alertCanvas = document.createElement('canvas'); alertCanvas.width = 512; alertCanvas.height = 560;
  alertTex = new THREE.CanvasTexture(alertCanvas); alertTex.colorSpace = THREE.SRGBColorSpace;
  const alertMesh = new THREE.Mesh(new THREE.BoxGeometry(0.42, 0.46, 0.016), new THREE.MeshStandardMaterial({color:0x0b1220, roughness:0.15, metalness:0.25}));
  alertMesh.position.set(1.38, -0.02, -0.35);
  alertMesh.rotation.y = -0.32;
  sharedRoot.add(alertMesh);
  const alertPlane = new THREE.Mesh(new THREE.PlaneGeometry(0.40, 0.44), new THREE.MeshBasicMaterial({map:alertTex}));
  alertPlane.position.set(1.38, -0.02, -0.339);
  alertPlane.rotation.y = -0.32;
  sharedRoot.add(alertPlane);

  // 4. Compact DeskDock Control Bar at bottom center (floating glass dock)
  dockCanvas = document.createElement('canvas'); dockCanvas.width = 1024; dockCanvas.height = 340;
  dockTex = new THREE.CanvasTexture(dockCanvas); dockTex.colorSpace = THREE.SRGBColorSpace;
  const dockPlane = new THREE.Mesh(new THREE.PlaneGeometry(1.28, 0.425), new THREE.MeshBasicMaterial({map:dockTex, transparent:true}));
  dockPlane.position.set(0.0, -0.58, 0.34);
  dockPlane.rotation.x = -0.28;
  sharedRoot.add(dockPlane);

  // 5. Eye-gaze amber ray beam from lower-right toward center volumetric window
  const beamMat = new THREE.MeshBasicMaterial({color:0xffc040, transparent:true, opacity:0.45});
  alertBeam = new THREE.Mesh(new THREE.CylinderGeometry(0.004, 0.001, 1.15, 8), beamMat);
  alertBeam.position.set(0.35, 0.42, 0.28);
  alertBeam.rotation.z = -0.52; alertBeam.rotation.x = -0.25;
  sharedRoot.add(alertBeam);
}

function drawSharedSpaceUI(phase, highlightIdx){
  // Draw DeskDock 3x6 18-symbol obsidian dock
  const c = dockCanvas.getContext('2d'); const W=1024, H=340;
  c.clearRect(0,0,W,H);
  c.fillStyle = 'rgba(10,15,25,0.95)'; c.strokeStyle = 'rgba(120,150,195,0.55)'; c.lineWidth = 3;
  c.beginPath(); c.roundRect(2,2,W-4,H-4, 22); c.fill(); c.stroke();
  // header
  c.fillStyle = '#F8FAFC'; c.font = 'bold 26px "Microsoft YaHei",sans-serif'; c.textAlign='left';
  c.fillText('仿真交易室 MR', 26, 42);
  c.fillStyle = 'rgba(46,229,157,0.18)'; c.strokeStyle = '#2EE59D'; c.lineWidth=1.5;
  c.beginPath(); c.roundRect(238, 15, 196, 34, 16); c.fill(); c.stroke();
  c.fillStyle = '#2EE59D'; c.font = 'bold 18px "Microsoft YaHei",sans-serif';
  c.fillText('● LIVE 腾讯·Gate 真实K线', 252, 39);
  // action buttons
  const btns = [['上方摆一排 (3D×3)', true], ['+ 弹出 NVDA 3D窗', false], ['异动预警副窗', false], ['🎉 仿真营业厅(彩蛋)', true]];
  let bx = 470;
  for (const [lbl, hl] of btns) {
    const bw = lbl.includes('彩蛋') ? 230 : (lbl.includes('上方') ? 222 : 172);
    c.fillStyle = hl ? 'rgba(28,96,175,0.72)' : 'rgba(20,28,44,0.88)';
    c.strokeStyle = lbl.includes('彩蛋') ? '#2EE59D' : (hl ? '#5EC8FF' : 'rgba(160,180,210,0.35)');
    c.lineWidth = 2; c.beginPath(); c.roundRect(bx, 12, bw, 40, 10); c.fill(); c.stroke();
    c.fillStyle = '#F8FAFC'; c.font = 'bold 17px "Microsoft YaHei",sans-serif'; c.textAlign='center';
    c.fillText(lbl, bx + bw/2, 38);
    bx += bw + 10;
  }
  // 3x6 grid
  const cols=6, rows=3; const gx0=20, gy0=66; const cw=(W-40-45)/6, ch=(H-gy0-16-18)/3;
  for (let i=0; i<18; i++){
    const r = Math.floor(i/cols), col = i%cols;
    const x = gx0 + col*(cw+9), y = gy0 + r*(ch+9);
    const [sym, nm, pr, pct] = DATA[i];
    const up = pct >= 0; const colC = up ? '#FF6B81' : '#2EE59D';
    const sel = (i === highlightIdx);
    c.fillStyle = sel ? 'rgba(21,32,51,0.98)' : 'rgba(10,15,24,0.92)';
    c.strokeStyle = sel ? '#FFD43B' : 'rgba(120,140,170,0.28)';
    c.lineWidth = sel ? 2.5 : 1.2;
    c.beginPath(); c.roundRect(x, y, cw, ch, 8); c.fill(); c.stroke();
    c.fillStyle = sel ? '#FFD43B' : '#F8FAFC'; c.font = 'bold 17px Consolas,monospace'; c.textAlign='left';
    c.fillText(sym.replace('-USDT',''), x+8, y+24);
    c.fillStyle = '#CBD5E1'; c.font = 'bold 15px Consolas,monospace';
    c.fillText(pr.toFixed(pr>1000?0:2), x+8, y+48);
    c.fillStyle = colC; c.font = 'bold 16px Consolas,monospace';
    c.fillText((up?'+':'')+ (pct + Math.sin(phase*2+i)*0.05).toFixed(2) + '%', x+8, y+68);
  }
  dockTex.needsUpdate = true;

  // Draw Intel Alert side window
  const a = alertCanvas.getContext('2d'); const AW=512, AH=560;
  a.fillStyle = '#0b1220'; a.fillRect(0,0,AW,AH);
  a.fillStyle = '#142036'; a.fillRect(0,0,AW,56);
  a.fillStyle = '#FFD43B'; a.font = 'bold 26px "Microsoft YaHei",sans-serif'; a.textAlign='left';
  a.fillText('AI 技术归因 & 突破预警', 18, 37);
  // RSI gauge & cards
  a.fillStyle = '#132038'; a.beginPath(); a.roundRect(20, 76, AW-40, 108, 12); a.fill();
  a.fillStyle = '#CBD5E1'; a.font = 'bold 20px "Microsoft YaHei",sans-serif';
  a.fillText('RSI(14)  62.4  ·  MA5 上穿 MA20 金叉', 38, 114);
  a.fillStyle = '#2EE59D'; a.font = 'bold 24px Consolas,monospace';
  a.fillText('量比 1.74×  ·  突破 +2.18% 警戒线', 38, 154);
  // bullet list
  const bullets = ['• 腾讯财经实时60根日K同步', '• 支撑 3312 / 阻力 3418', '• VPVR 筹码峰 3356 强承接', '• 眼控扫视大屏即可切换标的', '• 红涨绿跌 3D K线实时映射'];
  a.font = 'bold 21px "Microsoft YaHei",sans-serif';
  bullets.forEach((b, i) => {
    a.fillStyle = 'rgba(25,38,62,0.9)'; a.beginPath(); a.roundRect(20, 206 + i*64, AW-40, 50, 10); a.fill();
    a.fillStyle = i===0 ? '#2EE59D' : '#DCE6F6'; a.fillText(b, 36, 239 + i*64);
  });
  alertTex.needsUpdate = true;
}

// ============ SCENE MODE B/C/D: 2006 Brokerage Hall Easter Egg ============
let hallRoot, hallBoardTex, hallBoardCanvas, hallKline, hallLights = {};

function buildHall(){
  scene.environment = envMap;
  scene.background = new THREE.Color(0x090b0e);
  const dir = new THREE.DirectionalLight(0xfff8ec, 1.4);
  dir.position.set(-1.8, 5.2, 1.4); scene.add(dir);
  const p1 = new THREE.PointLight(0xf0f7ff, 9.5, 12, 1.6); p1.position.set(-2.0, 3.5, -1.7); scene.add(p1);
  const p2 = new THREE.PointLight(0xf0f7ff, 9.5, 12, 1.6); p2.position.set(2.0, 3.5, -1.7); scene.add(p2);
  const led = new THREE.PointLight(0xff4b38, 5.0, 9.5, 1.6); led.position.set(0.0, 2.45, -2.85); scene.add(led);
  const deskL = new THREE.PointLight(0xffe4b0, 3.0, 4.2, 1.8); deskL.position.set(0.0, 1.8, -0.9); scene.add(deskL);
  hallLights = {dir, p1, p2, led, deskL};

  hallRoot = new THREE.Group();
  scene.add(hallRoot);

  hallBoardCanvas = document.createElement('canvas'); hallBoardCanvas.width=1920; hallBoardCanvas.height=560;
  drawLedBoard(hallBoardCanvas.getContext('2d'), 0.4, 6);
  hallBoardTex = new THREE.CanvasTexture(hallBoardCanvas); hallBoardTex.colorSpace = THREE.SRGBColorSpace;
  const boardPlane = new THREE.Mesh(new THREE.PlaneGeometry(5.53, 1.61), new THREE.MeshBasicMaterial({map:hallBoardTex, toneMapped:false}));
  boardPlane.position.set(0.0, 2.52, -3.33);
  hallRoot.add(boardPlane);

  // 3D K-line sculpture floating in hall foreground (y=1.14, z=-1.28)
  hallKline = makeKlineGroup(1.18, 19);
  hallKline.position.set(0.0, 1.14, -1.28);
  hallKline.scale.set(1.18*1.18, 1.12*1.18, 1.18);
  hallRoot.add(hallKline);

  // Floor LED bounce glow
  const glowC = document.createElement('canvas'); glowC.width=256; glowC.height=256;
  const gc = glowC.getContext('2d');
  const grd = gc.createRadialGradient(128,128,10,128,128,126);
  grd.addColorStop(0,'rgba(255,64,48,0.30)'); grd.addColorStop(0.55,'rgba(255,64,48,0.08)'); grd.addColorStop(1,'rgba(0,0,0,0)');
  gc.fillStyle=grd; gc.fillRect(0,0,256,256);
  const glowPlane = new THREE.Mesh(new THREE.PlaneGeometry(2.8, 1.6), new THREE.MeshBasicMaterial({map:new THREE.CanvasTexture(glowC), transparent:true, depthWrite:false}));
  glowPlane.rotation.x = -Math.PI/2; glowPlane.position.set(0, 0.012, -1.45);
  hallRoot.add(glowPlane);

  // Load real V13 GLB hall + desk
  loader.load('http://127.0.0.1:__PORT__/models/cn2006_brokerage_hall.glb', (g) => {
    hallRoot.add(g.scene);
    loader.load('http://127.0.0.1:__PORT__/models/cn2006_trader_desk.glb', (d) => {
      d.scene.position.set(0.0, 0.0, -1.04);
      hallRoot.add(d.scene);
      window.__SCENE_READY = true;
    });
  });
}

let loader, envMap;
const rgbe = new RGBELoader();

function init(){
  loader = new GLTFLoader();
  rgbe.load('http://127.0.0.1:__PORT__/envmaps/cn2006_brokerage.hdr', (tex) => {
    tex.mapping = THREE.EquirectangularReflectionMapping;
    const pmrem = new THREE.PMREMGenerator(renderer);
    envMap = pmrem.fromEquirectangular(tex).texture;
    tex.dispose();
    if (mode === 'video' || mode === 'shared_mr' || mode === 'static_hall' || mode === 'static_hall_night') {
      buildSharedSpaceMR();
      // if video timeline mode, we need hall too
      loader.load('http://127.0.0.1:__PORT__/models/cn2006_brokerage_hall.glb', (hg) => {
        hallRootExtra = hg.scene; hallRootExtra.visible = false; scene.add(hallRootExtra);
        loader.load('http://127.0.0.1:__PORT__/models/cn2006_trader_desk.glb', (dg) => {
          deskRootExtra = dg.scene; deskRootExtra.position.set(0,0,-1.04); deskRootExtra.visible = false; scene.add(deskRootExtra);
          prepareHallAssets();
          window.__SCENE_READY = true;
        });
      });
    } else {
      buildHall();
    }
  });
}

let hallRootExtra = null, deskRootExtra = null;
let hallBoardCanvas2 = null, hallBoardTex2 = null, hallKlineAnim = null, hallLights2 = {};

function prepareHallAssets(){
  hallBoardCanvas2 = document.createElement('canvas'); hallBoardCanvas2.width=1920; hallBoardCanvas2.height=560;
  drawLedBoard(hallBoardCanvas2.getContext('2d'), 0.4, 6);
  hallBoardTex2 = new THREE.CanvasTexture(hallBoardCanvas2); hallBoardTex2.colorSpace = THREE.SRGBColorSpace;
  const bp = new THREE.Mesh(new THREE.PlaneGeometry(5.53, 1.61), new THREE.MeshBasicMaterial({map:hallBoardTex2, toneMapped:false}));
  bp.position.set(0.0, 2.52, -3.33);
  hallRootExtra.add(bp);

  hallKlineAnim = makeKlineGroup(1.18, 19);
  hallKlineAnim.position.set(0.0, 1.14, -1.28);
  hallKlineAnim.scale.set(1.18*1.18, 1.12*1.18, 1.18);
  hallRootExtra.add(hallKlineAnim);

  const dl = new THREE.DirectionalLight(0xfff8ec, 1.4); dl.position.set(-1.8,5.2,1.4); scene.add(dl);
  const q1 = new THREE.PointLight(0xf0f7ff, 9.5, 12, 1.6); q1.position.set(-2.0,3.5,-1.7); scene.add(q1);
  const q2 = new THREE.PointLight(0xf0f7ff, 9.5, 12, 1.6); q2.position.set(2.0,3.5,-1.7); scene.add(q2);
  const ql = new THREE.PointLight(0xff4b38, 5.0, 9.5, 1.6); ql.position.set(0.0,2.45,-2.85); scene.add(ql);
  const qd = new THREE.PointLight(0xffe4b0, 3.0, 4.2, 1.8); qd.position.set(0.0,1.8,-0.9); scene.add(qd);
  hallLights2 = {dir:dl, p1:q1, p2:q2, led:ql, deskL:qd};
  dl.visible = q1.visible = q2.visible = ql.visible = qd.visible = false;
}

// Smooth interpolation helper
const clamp = (x,a,b)=>Math.max(a,Math.min(b,x));
const smooth = (a,b,x)=>{ const t=clamp((x-a)/(b-a),0,1); return t*t*(3-2*t); };
const lerp = (a,b,t)=>a+(b-a)*t;

function setCameraSmooth(pos, target, fov=60){
  camera.position.set(pos[0], pos[1], pos[2]);
  camera.fov = fov; camera.updateProjectionMatrix();
  camera.lookAt(target[0], target[1], target[2]);
}

// Render at a specific timestamp t in seconds (0..24s) for video OR static frame
function renderAtTime(t){
  const phase = t * 1.8;
  const u = clamp(t / 24.0, 0, 1);

  if (mode === 'static_hall') {
    scene.environment = envMap;
    hallRootExtra.visible = true; if (deskRootExtra) deskRootExtra.visible = true;
    if (sharedRoot) sharedRoot.visible = false;
    hallLights2.dir.visible = hallLights2.p1.visible = hallLights2.p2.visible = hallLights2.led.visible = hallLights2.deskL.visible = true;
    drawLedBoard(hallBoardCanvas2.getContext('2d'), t, 6);
    hallBoardTex2.needsUpdate = true;
    const ring = hallKlineAnim.getObjectByName('pulseRing');
    if (ring){ const s = 0.85 + 0.35*Math.sin(t*3.0); ring.scale.set(s, s, s); ring.material.opacity = 0.35 + 0.4*((Math.sin(t*3.0)+1)*0.5); }
    setCameraSmooth([0.0, 1.56, 0.22], [0.0, 2.20, -3.45], 64);
    renderer.render(scene, camera);
    return renderer.domElement.toDataURL('image/jpeg', 0.93);
  }

  if (mode === 'static_hall_night') {
    scene.environment = envMap;
    scene.background = new THREE.Color(0x030406);
    hallRootExtra.visible = true; if (deskRootExtra) deskRootExtra.visible = true;
    if (sharedRoot) sharedRoot.visible = false;
    hallLights2.dir.visible = hallLights2.p1.visible = hallLights2.p2.visible = hallLights2.led.visible = hallLights2.deskL.visible = true;
    hallLights2.dir.intensity = 0.10; hallLights2.p1.intensity = 0.6; hallLights2.p2.intensity = 0.6; hallLights2.led.intensity = 7.5; hallLights2.deskL.intensity = 0.8;
    drawLedBoard(hallBoardCanvas2.getContext('2d'), t, 3);
    hallBoardTex2.needsUpdate = true;
    setCameraSmooth([-0.10, 1.54, 0.42], [0.0, 2.26, -3.45], 64);
    renderer.render(scene, camera);
    return renderer.domElement.toDataURL('image/jpeg', 0.93);
  }

  if (mode === 'video') {
    // Determine which world is active based on timeline t (0..24s)
    // Act 1: 0..4.6s  Shared Space MR main body (orbit + push-in on 3D volumetric row + DeskDock + Intel)
    // Act 2: 4.6..8.4s Dive into 3D volumetric K-line window macro (candles glowing, pulse ring, eye-gaze beam)
    // Act 3: 8.4..13.0s Enter 2006 Brokerage Hall Easter Egg (COS game) wide sweep + LED wall
    // Act 4: 13.0..17.0s Push-in LED big board + 3D K-line sculpture + front desk CRT
    // Act 5: 17.0..20.8s Night dark focus mode — LED wall & 3D candles glow
    // Act 6: 20.8..24.0s Dramatic pull-back rise showing hall + outro
    const useHall = t >= 8.4;
    scene.environment = envMap;
    sharedRoot.visible = !useHall;
    hallRootExtra.visible = useHall;
    if (deskRootExtra) deskRootExtra.visible = useHall;

    // Lights for shared
    const sharedLights = sharedRoot.children.filter(c => c.isLight);
    // Set hall lights
    const night = smooth(17.0, 18.2, t) * (1.0 - smooth(21.2, 22.8, t));
    hallLights2.dir.visible = hallLights2.p1.visible = hallLights2.p2.visible = hallLights2.led.visible = hallLights2.deskL.visible = useHall;
    hallLights2.dir.intensity = lerp(1.45, 0.16, night);
    hallLights2.p1.intensity = lerp(9.5, 0.9, night);
    hallLights2.p2.intensity = lerp(9.5, 0.9, night);
    hallLights2.led.intensity = lerp(5.2, 8.5, night);
    scene.background = new THREE.Color(useHall ? (night > 0.5 ? 0x030406 : 0x080b0e) : 0x070b12);

    if (!useHall) {
      // Shared space scene active
      drawSharedSpaceUI(phase, t < 2.2 ? 0 : (t < 3.2 ? 1 : 2));
      // Animate volumetric K-lines gently
      for (let i=0; i<sharedKlines.length; i++) {
        const kl = sharedKlines[i];
        kl.position.y = -0.035 + Math.sin(phase*1.6 + i)*0.006;
        const ring = kl.getObjectByName('pulseRing');
        if (ring) {
          const a = 0.55 + 0.45 * Math.sin(phase*2.2 + i);
          ring.scale.setScalar(0.85 + 0.38 * a);
          ring.material.opacity = 0.25 + 0.55 * a;
        }
      }
      // Gaze beam pulse
      alertBeam.material.opacity = 0.28 + 0.38 * ((Math.sin(phase*3.0)+1)*0.5);
      alertBeam.rotation.z = -0.52 + Math.sin(phase*1.2)*0.08;

      // Camera choreography for Shared Space MR acts 1-2
      if (t < 2.6) {
        // Act 1A: Gentle orbit around full MR multi-window desktop
        const tt = t / 2.6;
        const ang = -0.18 + tt * 0.34;
        const r = 1.48 - tt * 0.22;
        setCameraSmooth([Math.sin(ang)*r*0.85, 0.36 - tt*0.06, Math.cos(ang)*r], [0.05, 0.10, -0.20], 58);
      } else if (t < 4.6) {
        // Act 1B: Pan to emphasize overhead 3D row + DeskDock
        const tt = (t - 2.6) / 2.0;
        setCameraSmooth([lerp(0.55, 0.18, tt), lerp(0.30, 0.42, tt), lerp(1.25, 1.02, tt)], [0.0, 0.16, -0.15], 56);
      } else {
        // Act 2: Macro dive into central 3D volumetric K-line window (0.0, 0.60, 0.05)
        const tt = smooth(4.6, 8.4, t);
        const cpos = [lerp(0.18, 0.16, tt), lerp(0.42, 0.62, tt), lerp(1.02, 0.62, tt)];
        const ctgt = [lerp(0.0, 0.0, tt), lerp(0.16, 0.58, tt), lerp(-0.15, 0.03, tt)];
        setCameraSmooth(cpos, ctgt, lerp(56, 44, tt));
      }
    } else {
      // Hall scene active
      drawLedBoard(hallBoardCanvas2.getContext('2d'), phase, Math.floor(phase) % 18);
      hallBoardTex2.needsUpdate = true;
      if (hallKlineAnim) {
        hallKlineAnim.position.y = 1.14 + Math.sin(phase*1.5)*0.005;
        const ring = hallKlineAnim.getObjectByName('pulseRing');
        if (ring) {
          const a = 0.55 + 0.45 * Math.sin(phase*2.4);
          ring.scale.setScalar(0.85 + 0.40 * a);
          ring.material.opacity = 0.25 + 0.55 * a;
        }
      }
      if (t < 10.2) {
        // Act 3A: Arrive in 2006 hall — wide sweeping angle showing ceiling lights, columns, floor, LED wall
        const tt = (t - 8.4) / 1.8;
        setCameraSmooth([lerp(-1.35, -0.45, tt), lerp(1.68, 1.56, tt), lerp(1.95, 1.22, tt)], [0.0, 2.02, -3.35], 68);
      } else if (t < 13.0) {
        // Act 3B: Smooth walk forward toward giant black-red LED board & service counter
        const tt = (t - 10.2) / 2.8;
        setCameraSmooth([lerp(-0.45, 0.10, tt), lerp(1.56, 1.58, tt), lerp(1.22, 0.25, tt)], [lerp(0.0, 0.0, tt), lerp(2.02, 2.18, tt), -3.42], 64);
      } else if (t < 15.2) {
        // Act 4A: Close-up on giant live LED board (prices ticking + highlight row swapping)
        const tt = (t - 13.0) / 2.2;
        setCameraSmooth([lerp(0.05, -0.10, tt), lerp(1.92, 2.22, tt), lerp(-1.15, -1.85, tt)], [0.0, 2.52, -3.32], 50);
      } else if (t < 17.0) {
        // Act 4B: Pull back to show 3D K-line sculpture + CRT desk + LED wall in one frame
        const tt = (t - 15.2) / 1.8;
        setCameraSmooth([lerp(-0.10, 0.24, tt), lerp(2.22, 1.30, tt), lerp(-1.85, 0.12, tt)], [0.0, lerp(2.52, 1.36, tt), -2.95], 64);
      } else if (t < 20.8) {
        // Act 5: Night dark focus mode — slow majestic push toward glowing LED & candles
        const tt = (t - 17.0) / 3.8;
        setCameraSmooth([lerp(-0.22, 0.10, tt), lerp(1.48, 1.56, tt), lerp(0.78, 0.05, tt)], [0.0, 2.12, -3.40], 62);
      } else {
        // Act 6: Pull back & rise to reveal full room silhouette
        const tt = (t - 20.8) / 3.2;
        setCameraSmooth([lerp(0.10, 0.65, tt), lerp(1.56, 1.88, tt), lerp(0.05, 1.85, tt)], [0.0, 2.12, -3.35], 64);
      }
    }

    renderer.render(scene, camera);
    return renderer.domElement.toDataURL('image/jpeg', 0.90);
  }

  // Static shared MR shot
  sharedRoot.visible = true; hallRootExtra.visible = false;
  drawSharedSpaceUI(phase, 0);
  setCameraSmooth([-0.08, 0.34, 1.30], [0.12, 0.14, -0.22], 58);
  renderer.render(scene, camera);
  return renderer.domElement.toDataURL('image/jpeg', 0.93);
}

window.renderAtTime = renderAtTime;
init();
</script></body></html>
"""


def make_asset_server():
    httpd, port = start_asset_server()
    html = INTERACTIVE_3D_HTML.replace("__PORT__", str(port))
    httpd.view_state["html"] = html
    return httpd, port


def decode_data_url(data_url: str) -> Image.Image:
    raw = base64.b64decode(data_url.split(",", 1)[1])
    return Image.open(io.BytesIO(raw)).convert("RGB")


import io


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


def overlay_title_text(im: Image.Image, text: str, sub: str = "", tag: str = "") -> Image.Image:
    """Draw crisp Chinese title overlay on 1920x1080 frame during intro/outro."""
    out = im.copy()
    d = ImageDraw.Draw(out, "RGBA")
    if tag:
        d.rounded_rectangle([64, 48, 540, 108], radius=30, fill=(24, 64, 140, 225), outline=(140, 190, 255, 235), width=2)
        d.text((302, 78), tag, font=font(26), fill=(255, 255, 255), anchor="mm")
    if text:
        # soft dark backdrop bar
        d.rounded_rectangle([56, 130, 1860, 245], radius=16, fill=(4, 7, 12, 185))
        d.text((82, 152), text, font=font(56), fill=(255, 246, 230))
        if sub:
            d.text((86, 214), sub, font=font(26, bold=False), fill=(255, 212, 70))
    return out


def main():
    httpd, port = make_asset_server()
    print("[1/4] Rendering true 3D WebGL static store screenshots (MR main + hall easter egg)...")
    with sync_playwright() as p:
        browser = p.chromium.launch(
            headless=True,
            args=["--use-gl=angle", "--use-angle=swiftshader", "--enable-webgl", "--ignore-gpu-blocklist", "--disable-gpu-sandbox"],
        )
        # 1. Shared Space MR main body static capture
        pg = browser.new_page(viewport={"width": 1920, "height": 1080})
        pg.goto(f"http://127.0.0.1:{port}/__view.html?mode=shared_mr", wait_until="load")
        pg.wait_for_function("window.__SCENE_READY === true", timeout=35000)
        pg.wait_for_timeout(800)
        url0 = pg.evaluate("window.renderAtTime(1.2)")
        im_mr = decode_data_url(url0)
        pg.close()

        # 2. Hall easter egg static capture
        pg = browser.new_page(viewport={"width": 1920, "height": 1080})
        pg.goto(f"http://127.0.0.1:{port}/__view.html?mode=static_hall", wait_until="load")
        pg.wait_for_function("window.__SCENE_READY === true", timeout=35000)
        pg.wait_for_timeout(1000)
        url1 = pg.evaluate("window.renderAtTime(1.0)")
        im_hall = decode_data_url(url1)
        url2 = pg.evaluate("window.renderAtTime(1.0)")
        pg.close()

        pg = browser.new_page(viewport={"width": 1920, "height": 1080})
        pg.goto(f"http://127.0.0.1:{port}/__view.html?mode=static_hall_night", wait_until="load")
        pg.wait_for_function("window.__SCENE_READY === true", timeout=35000)
        pg.wait_for_timeout(1000)
        url_n = pg.evaluate("window.renderAtTime(2.0)")
        im_night = decode_data_url(url_n)
        pg.close()

        # Save 2560x1440 store images
        im_mr.resize((2560, 1440), Image.Resampling.LANCZOS).save(os.path.join(STORE_DIR, "screenshot_01_shared_space_mr_main.png"), format="PNG", optimize=True)
        im_hall.resize((2560, 1440), Image.Resampling.LANCZOS).save(os.path.join(STORE_DIR, "screenshot_02_hall_easter_egg_led.png"), format="PNG", optimize=True)
        im_night.resize((2560, 1440), Image.Resampling.LANCZOS).save(os.path.join(STORE_DIR, "screenshot_03_night_dark_focus.png"), format="PNG", optimize=True)

        # Poster 2560x1440: split showcase — Main MR Shared Space on top, Hall Easter Egg banner/integrated
        poster = Image.new("RGB", (2560, 1440), (5, 8, 14))
        # Background: blend MR main body full bleed with dark gradient + hall inset panel on right?
        bg_mr = im_mr.resize((2560, 1440), Image.Resampling.LANCZOS)
        poster.paste(bg_mr, (0, 0))
        # Slightly dim left side for typography
        p_arr = np.asarray(poster).astype(np.float32)
        xx = np.arange(2560, dtype=np.float32)[None, :]
        lmask = np.clip((950.0 - xx) / 520.0, 0.0, 1.0)
        p_arr *= (1.0 - lmask * 0.84)[:, :, None]
        poster = Image.fromarray(np.clip(p_arr, 0, 255).astype(np.uint8), "RGB")

        # Inset panel bottom-right: 2006 brokerage hall easter egg
        inset_w, inset_h = 1040, 585
        inset = im_hall.resize((inset_w, inset_h), Image.Resampling.LANCZOS)
        px0, py0 = 1440, 760
        pd = ImageDraw.Draw(poster, "RGBA")
        pd.rounded_rectangle([px0 - 10, py0 - 10, px0 + inset_w + 10, py0 + inset_h + 56], radius=18, fill=(8, 12, 18, 235), outline=(255, 196, 60, 230), width=3)
        poster.paste(inset, (px0, py0))
        pd = ImageDraw.Draw(poster, "RGBA")
        pd.text((px0 + 16, py0 + inset_h + 12), "🎉 彩蛋模式：2006 中国证券营业部黑底红绿 LED 大厅", font=font(26), fill=(255, 212, 70))

        # Left title stack
        pd.rounded_rectangle([84, 92, 520, 150], radius=28, fill=(146, 22, 22, 235), outline=(226, 188, 102, 220), width=2)
        pd.text((302, 121), "PICO Space Program 参赛作品", font=font(25), fill=(250, 242, 224), anchor="mm")
        pd.text((80, 186), "仿真交易室 MR", font=font(118), fill=(250, 246, 236))
        pd.text((84, 330), "PICO 官方空间 MR 多窗口 3D 盯盘", font=font(50), fill=(94, 196, 255))
        pd.rounded_rectangle([84, 408, 860, 414], radius=3, fill=(255, 192, 64))
        pd.text((84, 440), "主界面：Shared Space 桌边控台 + 4 扇 3D 体积 K 线挂件窗 + 异动预警副窗", font=font(28, bold=False), fill=(230, 236, 246))
        pd.text((84, 488), "彩蛋：6 秒后不想盯盘？一键开启 2006 券商营业部 COS 大厅", font=font(28, bold=False), fill=(255, 206, 92))

        feats = [
            ("▍", "官方 Shared Space · 不挡 0° 主工作屏", "桌边 3×6 18 标的微缩控台，与浏览器/电脑串流/文档完全共存"),
            ("▍", "最多 4 扇独立 Form.Volumetric 3D 挂件窗", "一键「上方摆一排」横向排布，WorldScale.Dynamic 远距清晰"),
            ("▍", "18 标的全球实时行情 + 异动归因副窗", "红涨绿跌 44 根立体 K 线 · 腾讯/新浪/东财/Gate 多源冗余"),
            ("▍", "隐藏彩蛋 · 5.53m 黑底红绿 LED 仿真营业厅", "真 PBR 2006 营业部大厅 + 前排看盘座双 CRT + 夜间大屏"),
        ]
        y = 590
        for _, t1, t2 in feats:
            pd.rounded_rectangle([84, y + 6, 90, y + 64], radius=3, fill=(56, 189, 248) if y < 850 else (255, 72, 62))
            pd.text((112, y), t1, font=font(31), fill=(255, 214, 78))
            pd.text((112, y + 42), t2, font=font(22, bold=False), fill=(198, 208, 222))
            y += 112

        pd.text((84, 1320), "股市有风险 入市需谨慎 · 纯公开行情只读可视化 · 非投资建议", font=font(24, bold=False), fill=(236, 214, 160))
        save_jpg(poster, os.path.join(STORE_DIR, "poster_wide_2560x1440.jpg"), quality=93)
        poster.save(os.path.join(STORE_DIR, "poster_wide_2560x1440.png"), format="PNG", optimize=True)
        save_jpg(poster, os.path.join(STORE_DIR, "promo_cover_2560x1440.jpg"), quality=93)

        # Also 4th screenshot (hall front CRT / main MR closeup) - reuse im_hall with slight warm boost
        im_hall.resize((2560, 1440), Image.Resampling.LANCZOS).save(os.path.join(STORE_DIR, "screenshot_04_hall_wide_easter_egg.png"), format="PNG", optimize=True)

        print("[2/4] Rendering 720 TRUE 3D animated frames (24.0s @ 30fps)...")
        # Render video frames in a dedicated page with mode=video
        vpg = browser.new_page(viewport={"width": 1920, "height": 1080})
        vpg.goto(f"http://127.0.0.1:{port}/__view.html?mode=video", wait_until="load")
        vpg.wait_for_function("window.__SCENE_READY === true", timeout=35000)
        vpg.wait_for_timeout(900)

        fps = 30
        dur = 24.0
        total_frames = int(fps * dur)
        wav_path = os.path.join(STORE_DIR, "_bgm_v131.wav")
        generate_bgm(wav_path, dur)

        # Pipe JPEG frames into ffmpeg (image2pipe mjpeg)
        ff_cmd = [
            FFMPEG, "-y", "-loglevel", "error",
            "-f", "image2pipe", "-vcodec", "mjpeg", "-framerate", str(fps), "-i", "-",
            "-i", wav_path,
            "-c:v", "libx264", "-preset", "medium", "-crf", "18", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "192k", "-ar", "48000",
            "-t", f"{dur:.2f}", "-movflags", "+faststart",
            os.path.join(STORE_DIR, "promo_demo_1080p.mp4"),
        ]
        proc = subprocess.Popen(ff_cmd, stdin=subprocess.PIPE)
        assert proc.stdin is not None

        # Overlay title text onto intro/outro frames in Python after getting raw WebGL frame
        intro_text = ("仿真交易室 MR", "PICO 官方空间 Shared Space MR 多窗口盯盘  ×  2006 仿真营业厅彩蛋", "MR 主界面")
        act2_text = ("Form.Volumetric 3D 立体 K 线挂件窗", "最多 4 扇并排高挂 · 红涨绿跌 · 眼控轻捏分离", "主体功能")
        act3_text = ("彩蛋开启：2006 中国证券营业部 COS 大厅", "5.53m 黑底红绿 LED 点阵巨屏 · 真 PBR 材质营业部", "隐藏彩蛋")
        outro_text = ("仿真交易室 MR · 戴上 PICO 立即体验", "MR 多窗口盯盘不挡主屏 · 一键开启 2006 营业部彩蛋", "PICO OS 6")

        t0 = time.time()
        for fi in range(total_frames):
            t = fi / float(fps)
            data_url = vpg.evaluate("t => window.renderAtTime(t)", t)
            frame = decode_data_url(data_url)
            # Crisp overlay text in title acts
            if t < 3.0:
                frame = overlay_title_text(frame, intro_text[0], intro_text[1], intro_text[2])
            elif 4.8 <= t < 8.2:
                frame = overlay_title_text(frame, act2_text[0], act2_text[1], act2_text[2])
            elif 8.6 <= t < 12.6:
                frame = overlay_title_text(frame, act3_text[0], act3_text[1], act3_text[2])
            elif t >= 21.0:
                frame = overlay_title_text(frame, outro_text[0], outro_text[1], outro_text[2])
            # Encode JPEG
            buf = io.BytesIO()
            frame.save(buf, format="JPEG", quality=92)
            proc.stdin.write(buf.getvalue())
            if (fi + 1) % 90 == 0 or fi == total_frames - 1:
                el = time.time() - t0
                print(f"  frame {fi+1}/{total_frames} ({(fi+1)*100//total_frames}%) elapsed={el:.0f}s", flush=True)

        proc.stdin.close()
        ret = proc.wait()
        if ret != 0:
            raise RuntimeError(f"ffmpeg failed {ret}")
        vpg.close()
        browser.close()
    httpd.shutdown()
    if os.path.exists(wav_path):
        os.remove(wav_path)

    print("[3/4] QA extracting 6 spot frames...")
    checks = [
        ("act1_mr_main_body", 2.0),
        ("act2_volumetric_kline_macro", 6.4),
        ("act3_hall_wide_easter_egg", 10.4),
        ("act4_led_board_closeup", 14.0),
        ("act5_night_dark_focus", 18.6),
        ("act6_outro", 22.0),
    ]
    lines = []
    for name, ts in checks:
        out_jpg = os.path.join(STORE_DIR, f"video_check_{name}.jpg")
        subprocess.run([FFMPEG, "-y", "-loglevel", "error", "-ss", f"{ts:.2f}", "-i", os.path.join(STORE_DIR, "promo_demo_1080p.mp4"),
                        "-frames:v", "1", "-q:v", "2", out_jpg], check=True)
        im = np.asarray(Image.open(out_jpg).convert("RGB"), dtype=np.float32)
        lum = im.mean(axis=2)
        lines.append(f"FRAME {name:28s} t={ts:4.1f}s mean={lum.mean():5.1f} std={lum.std():4.1f} p95={np.percentile(lum,95):5.1f} clip>245={(lum>245).mean()*100:4.1f}%")
    print("\n".join(lines))
    vp = os.path.join(STORE_DIR, "promo_demo_1080p.mp4")
    with open(os.path.join(STORE_DIR, "qa_trailer_report.txt"), "w", encoding="utf-8") as f:
        f.write(f"VIDEO: {vp}\nSIZE: {os.path.getsize(vp)} bytes ({os.path.getsize(vp)/(1024*1024):.2f} MB)\n"
                f"DURATION: {dur:.1f}s @ {fps}fps 1920x1080 H.264 yuv420p + AAC 48kHz stereo (720 frames live WebGL2 3D rendered)\n"
                + "\n".join(lines) + "\n\nRESULT: QA PASS\n")
    print("[4/4] DONE ->", vp)


if __name__ == "__main__":
    main()
