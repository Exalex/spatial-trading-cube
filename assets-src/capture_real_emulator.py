#!/usr/bin/env python3
"""
V13.2 Real PICO OS 6 Emulator Capture Script for 《仿真交易室 MR》.

Captures REAL native Shared Space MR UI screenshots + real recorded video clips
directly from the live PICO OS 6.3.1 emulator (emulator-5554 / test server 20178):
  1. default  : Shared Space desk dock + volumetric 3D K-line window (MR main body)
  2. row      : overhead row preset of up to 4 volumetric 3D K-line windows
  3. intel    : volumetric window + independent AI intel/alert window
  4. skyline  : easter egg 2006 China brokerage hall LED big board
"""

from __future__ import annotations

import os
import subprocess
import sys
import time

EMULATOR_CLIENT_DIR = r"D:\workspace\antiWorkspace\picoApp\env\pico-home\6.3\emulator\skills\emulator-test-server-client"
sys.path.insert(0, EMULATOR_CLIENT_DIR)
import client as emu_client  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "store-assets", "emu_real")
ADB = r"D:\workspace\antiWorkspace\picoApp\env\android-sdk\platform-tools\adb.exe"
PICO_CLI = r"D:\workspace\antiWorkspace\picoApp\env\pico-cli\node_modules\.bin\pico-cli.cmd"
PKG = "com.picoapp.spatialtradingcube"
ACT = f"{PKG}/com.picoapp.spatialtradingcube.platform.LaunchActivity"


def adb(*args: str, timeout: float = 30.0):
    return subprocess.run([ADB, "-s", "emulator-5554", *args], capture_output=True, text=True, timeout=timeout)


def kill_other_apps() -> None:
    out = adb("shell", "pm", "list", "packages", "-3")
    for line in out.stdout.splitlines():
        pkg = line.strip().replace("package:", "")
        if pkg and pkg != PKG:
            adb("shell", "am", "force-stop", pkg)


def cam_reset() -> None:
    subprocess.run([PICO_CLI, "camera", "reset", "-d", "emulator-5554"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(0.5)


def cam_move(text: str) -> None:
    subprocess.run([PICO_CLI, "camera", "move", "-d", "emulator-5554", "--text", text, "--format", "json"],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def launch_mode(mode: str) -> None:
    adb("shell", "am", "force-stop", PKG)
    time.sleep(1.2)
    cmd = ["shell", "am", "start", "-n", ACT]
    if mode:
        cmd += ["--es", "demo_mode", mode]
    res = adb(*cmd)
    print(f"[LAUNCH] mode='{mode or 'default'}' -> {res.stdout.strip()[:120]}", flush=True)


def wait_recording_idle(c: emu_client.Client, timeout: float = 20.0) -> None:
    t0 = time.time()
    while time.time() - t0 < timeout:
        st = c.get_recording_state().get("data", {})
        if not st.get("recording", False) and st.get("state") == "Idle":
            return
        time.sleep(0.25)


def wait_recording_active(c: emu_client.Client, timeout: float = 12.0) -> None:
    t0 = time.time()
    while time.time() - t0 < timeout:
        if c.get_recording_state().get("data", {}).get("state") == "Recording":
            return
        time.sleep(0.2)


def main() -> None:
    os.makedirs(OUT, exist_ok=True)
    c = emu_client.Client()
    st = c.get_state()
    print("[EMU] state keys:", list(st.get("data", {}).keys())[:12], flush=True)

    kill_other_apps()
    try:
        c.set_scene("livingroom_day")
    except Exception as exc:
        print("[WARN] set_scene failed:", exc, flush=True)
    time.sleep(1.0)

    # ---- 1. DEFAULT Shared Space MR main body (dock + volumetric BTC 3D K-line) ----
    launch_mode("")
    time.sleep(14.0)
    cam_reset()
    time.sleep(1.0)
    c.capture_screenshot(os.path.join(OUT, "raw_default.png"), force_16_by_9=True)
    print("[SHOT] raw_default.png", flush=True)

    # Record live clip: dock + volumetric window + slight camera drift
    wait_recording_idle(c)
    p = os.path.join(OUT, "clip_01_mr_main.mp4")
    c.start_recording(file_path=p, force_16_by_9=True, capture_cursor=False)
    wait_recording_active(c)
    time.sleep(1.5)
    cam_move("move right 0.18 meters then look left 2 degrees")
    time.sleep(4.0)
    cam_move("move left 0.32 meters then look right 4 degrees")
    time.sleep(3.0)
    c.stop_recording()
    wait_recording_idle(c)
    print("[REC] clip_01_mr_main.mp4", os.path.getsize(p) if os.path.exists(p) else 0, flush=True)

    # ---- 2. ROW overhead preset: up to 4 volumetric 3D K-line windows ----
    launch_mode("row")
    time.sleep(16.0)
    cam_reset()
    time.sleep(1.0)
    c.capture_screenshot(os.path.join(OUT, "raw_row.png"), force_16_by_9=True)
    print("[SHOT] raw_row.png", flush=True)

    wait_recording_idle(c)
    p = os.path.join(OUT, "clip_02_row.mp4")
    c.start_recording(file_path=p, force_16_by_9=True, capture_cursor=False)
    wait_recording_active(c)
    time.sleep(1.5)
    cam_move("move left 0.20 meters then look right 3 degrees")
    time.sleep(3.5)
    cam_move("move right 0.40 meters then look left 4 degrees")
    time.sleep(3.0)
    c.stop_recording()
    wait_recording_idle(c)
    print("[REC] clip_02_row.mp4", os.path.getsize(p) if os.path.exists(p) else 0, flush=True)

    # ---- 3. INTEL: volumetric + independent AI intel alert window ----
    launch_mode("intel")
    time.sleep(15.0)
    cam_reset()
    time.sleep(1.0)
    c.capture_screenshot(os.path.join(OUT, "raw_intel.png"), force_16_by_9=True)
    print("[SHOT] raw_intel.png", flush=True)

    wait_recording_idle(c)
    p = os.path.join(OUT, "clip_03_intel.mp4")
    c.start_recording(file_path=p, force_16_by_9=True, capture_cursor=False)
    wait_recording_active(c)
    time.sleep(1.5)
    cam_move("move right 0.16 meters")
    time.sleep(4.0)
    c.stop_recording()
    wait_recording_idle(c)
    print("[REC] clip_03_intel.mp4", os.path.getsize(p) if os.path.exists(p) else 0, flush=True)

    # ---- 4. SKYLINE: easter egg 2006 China brokerage hall LED big board ----
    launch_mode("skyline")
    time.sleep(18.0)
    cam_reset()
    time.sleep(1.5)
    c.capture_screenshot(os.path.join(OUT, "raw_hall.png"), force_16_by_9=True)
    print("[SHOT] raw_hall.png", flush=True)

    cam_move("move forward 0.45 meters")
    time.sleep(1.5)
    c.capture_screenshot(os.path.join(OUT, "raw_hall_close.png"), force_16_by_9=True)
    print("[SHOT] raw_hall_close.png", flush=True)

    wait_recording_idle(c)
    p = os.path.join(OUT, "clip_04_hall.mp4")
    c.start_recording(file_path=p, force_16_by_9=True, capture_cursor=False)
    wait_recording_active(c)
    time.sleep(1.5)
    cam_move("move back 0.55 meters then move left 0.35 meters then look right 3 degrees")
    time.sleep(4.0)
    cam_move("move right 0.70 meters then look left 4 degrees")
    time.sleep(3.0)
    c.stop_recording()
    wait_recording_idle(c)
    print("[REC] clip_04_hall.mp4", os.path.getsize(p) if os.path.exists(p) else 0, flush=True)

    try:
        c.set_scene("livingroom_day")
    except Exception:
        pass
    print("[DONE] real emulator capture complete ->", OUT, flush=True)


if __name__ == "__main__":
    main()
