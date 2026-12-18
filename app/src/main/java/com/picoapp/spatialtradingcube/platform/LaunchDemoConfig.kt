package com.picoapp.spatialtradingcube.platform

/**
 * Lightweight startup intent configuration holder for deterministic multi-state
 * PICO Emulator verification (`--es demo_mode <mode>`).
 *
 * Supported V11 1990s Wall Street Retro Exchange Hall `demo_mode` values:
 * - `""` / `"skyline"` / `"hall"` : Default `HighTechMode.NYSE_1994_HALL` (Grand 1990s NYSE Trading Floor + Big Board + 18-symbol 3D K-Line)
 * - `"console"` / `"desk"`        : `HighTechMode.TICKER_DESK` (Specialist CRT Terminal Desk Row + Ticker Tape)
 * - `"observatory"` / `"gallery"` : `HighTechMode.BIG_BOARD_GALLERY` (Big Board Colonnade Gallery + Trading Pit)
 * - Legacy Shared Space aliases (`"row"`, `"intel"`) preserved cleanly.
 */
object LaunchDemoConfig {
    @Volatile
    var initialDemoMode: String = ""

    @Volatile
    var initialDemoTheme: String = ""
}
