package com.picoapp.spatialtradingcube.platform

/**
 * Lightweight startup intent configuration holder for deterministic multi-state
 * PICO Emulator verification (`--es demo_mode <mode>`).
 *
 * Supported V9 Approved High-Tech Luxury `demo_mode` values:
 * - `""` / `"skyline"`    : Default Hero `HighTechMode.OBSIDIAN_SKYLINE` (Curved Brushed Gunmetal Titanium Bridge + 12 Dark Obsidian Laser Towers + Open-Air 44-Candle 3D K-Line)
 * - `"console"`           : `HighTechMode.VOLUMETRIC_CONSOLE` (Carbon-Black Anodized Console + 35° 12-Ticker Bezel + Rear Glowing Sapphire Stepped Orderbook Terrace)
 * - `"observatory"`       : `HighTechMode.HOLOGRAPHIC_OBSERVATORY` (Tilted Smoked-Sapphire 3×4 Deck + Twin Vertical Ice-Cyan Projection Beams + Horizontal Live Laser)
 * - Legacy aliases (`"canyon"`, `"helix"`, `"desk"`, `"levitate"`, `"windows"`) preserved cleanly.
 */
object LaunchDemoConfig {
    @Volatile
    var initialDemoMode: String = ""

    @Volatile
    var initialDemoTheme: String = ""
}
