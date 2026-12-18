package com.picoapp.spatialtradingcube.contract

/**
 * Pure-JVM Shared Kotlin Contracts for Project 05 (V4 Concept B):
 * HoloDesk 3D — 《黑曜石水晶数据宝库 · 12 槽位空间金融交易台》
 * PICO Space Pro (PICO OS 6 / Spatial SDK 6.3.4)
 *
 * Strictly read-only public market visualization & news aggregation contracts.
 * Zero exchange private keys, zero order execution commands.
 */

const val COMPLIANCE_DISCLAIMER_ZH: String =
    "纯行情可视化与财经资讯聚合工具 · 不提供交易下单 · 非投资建议"

const val COMPLIANCE_DISCLAIMER_EN: String =
    "Data visualization only, not financial advice."

/** Pure-JVM 3D vector for engine, anchors, persistence, and unit tests */
data class Vec3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
)

/** Pure-JVM quaternion */
data class Quat4(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val w: Float = 1f,
)

/** Spatial ergonomics & V4 Concept B 12-Slot Obsidian Crystal Vault constants */
object TradingConstants {
    const val SAFE_DISTANCE_MIN_M: Float = 0.65f
    const val SAFE_DISTANCE_MAX_M: Float = 2.50f
    const val DANGER_ZONE_M: Float = 0.55f
    const val DEFAULT_CUBE_SIZE_M: Float = 0.22f
    const val EXPANDED_ARC_WIDTH_M: Float = 0.90f
    const val DESK_CLEARANCE_M: Float = 0.04f
    const val WING_AZIMUTH_DEG: Float = 35f
    const val EYE_PITCH_DEG: Float = -8f

    // V11: 18-Slot Global Exchange Catalog (2 Crypto + 8 US Megacaps + 3 US Indices + 1 HK Stock + 1 HK Index + 3 A-Share Indices)
    const val VAULT_SLOT_COUNT: Int = 18
    const val VAULT_ROWS: Int = 2
    const val VAULT_COLS: Int = 6
    const val VAULT_COL_SPACING_M: Float = 0.100f
    const val VAULT_ROW_SPACING_M: Float = 0.104f
    const val VAULT_REAR_ELEVATION_M: Float = 0.026f
    const val VAULT_PULLOUT_LIFT_Y: Float = 0.22f
    const val SLAB_DOCKED_SCALE: Float = 1.00f
    const val SLAB_PULLED_SCALE: Float = 1.66f
    const val SLAB_WINDOW_SCALE: Float = 1.64f

    // V5.1 Architectural 3-Layer Z-Depth Titanium-Glass K-Line Monolith & 12-Slot Dock Coordinates
    val VAULT_DESK_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.31f, z = -1.06f)
    val VAULT_LEVITATE_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.39f, z = -1.08f)
    val VAULT_WINDOWS_DOCK_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.29f, z = -1.14f)

    // Single Hero Monolith (DESK_SCULPTURE / LEVITATING_HALO)
    val HERO_MONOLITH_POS: Vec3 = Vec3(x = 0.0f, y = 1.71f, z = -1.08f)
    const val HERO_MONOLITH_SCALE: Float = 1.0f

    // 3-Window Panoramic Curved Arc (FLOATING_WINDOWS): Left=NVDA(4), Center=BTC-USDT(0), Right=00700.HK(8)
    // Pulled slightly deeper & tighter so all 3 titanium frames + protruding VPVR fins fit cleanly inside 1920x1080!
    val WINDOW_LEFT_POS: Vec3 = Vec3(x = -0.54f, y = 1.67f, z = -1.14f)
    const val WINDOW_LEFT_YAW_DEG: Float = 26f
    val WINDOW_CENTER_POS: Vec3 = Vec3(x = 0.0f, y = 1.70f, z = -1.24f)
    const val WINDOW_CENTER_YAW_DEG: Float = 0f
    val WINDOW_RIGHT_POS: Vec3 = Vec3(x = 0.54f, y = 1.67f, z = -1.14f)
    const val WINDOW_RIGHT_YAW_DEG: Float = -26f

    // V8 Zero-Screen Pure-3D Sculpted Market Canyon + 48-Candle Crystal River + Helical Chronolith (preserved for compatibility)
    val CANYON_PLINTH_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.31f, z = -1.06f)
    val RIVER_CENTER_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.69f, z = -1.06f)
    val HELIX_CENTER_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.65f, z = -1.04f)
    const val SCULPTURE_CANDLE_COUNT: Int = 48
    const val CANYON_RIDGE_SEGMENTS: Int = 10

    // Main LED big board portrait framing (larger screen fill)
    const val LED_BOARD_WIDTH_M: Float = 5.53f
    const val LED_BOARD_HEIGHT_M: Float = 1.61f
    const val LED_BOARD_CENTER_Y: Float = 2.52f
    const val LED_BOARD_FRONT_Z: Float = -3.34f
    const val V9_CANDLE_COUNT: Int = 44
    const val V9_SAPPHIRE_STEP_COUNT: Int = 12
    val V9_SKYLINE_BRIDGE_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.36f, z = -1.08f)
    val V9_CONSOLE_BODY_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.31f, z = -1.04f)
    val V9_OBSERVATORY_DECK_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.31f, z = -1.02f)
    val V9_CHART_CENTER_ANCHOR: Vec3 = Vec3(x = 0.0f, y = 1.67f, z = -1.08f)
    const val V9_CHART_HALF_WIDTH_M: Float = 0.245f
    const val V9_CHART_BOTTOM_Y_OFFSET: Float = -0.155f
    const val V9_CHART_TOP_Y_OFFSET: Float = 0.165f

    // Exact Layer-0 -> Layer-1 -> Layer-2 Z-Depth offsets (preserved for legacy compatibility)
    const val MONOLITH_LAYER1_PANEL_Z_OFFSET_M: Float = 0.010f
    const val MONOLITH_LAYER1_PANEL_SCALE: Float = 1.06f
    const val MONOLITH_VPVR_BIN_COUNT: Int = 12

    // Backwards-compatible Dual-Wing & War-Room Arc anchors (verified by existing JVM tests)
    val LEFT_WING_ANCHOR: Vec3 = Vec3(x = -0.44f, y = 1.50f, z = -1.08f)
    val RIGHT_WING_ANCHOR: Vec3 = Vec3(x = 0.44f, y = 1.50f, z = -1.08f)
    val EXPANDED_ARC_ANCHOR: Vec3 = Vec3(x = -0.08f, y = 1.52f, z = -1.04f)

    // Eye-Gaze LOD timing thresholds (milliseconds)
    const val GAZE_PREWARM_MS: Long = 40L
    const val GAZE_HOVER_LIFT_MS: Long = 100L
    const val GAZE_TOOLTIP_LOCK_MS: Long = 150L
    const val GAZE_FOCUS_LOCK_MS: Long = 200L
    const val GAZE_AWAY_DECAY_MS: Long = 1500L

    // Ergonomic hit-target constraints @ 1.35m reference reading distance
    const val HIT_TARGET_REF_DIST_M: Float = 1.35f
    const val MIN_HIT_TARGET_MM_AT_REF: Float = 60f
    const val MIN_TARGET_SPACING_MM_AT_REF: Float = 16f

    // Ring buffer defaults (60 Z-slices × 80 bid/ask levels)
    const val RING_CAPACITY_FRAMES: Int = 60
    const val RING_LEVELS_PER_FRAME: Int = 80
    const val DEPTH_LEVELS_PER_SIDE: Int = 40
}

/** Canonical relative asset paths bundled into `app/app/src/main/assets/` (strict double-slash `asset://`) */
object AssetManifest {
    const val ASSET_URI_PREFIX: String = "asset://"
    const val STUDIO_HDR_ENVMAP: String = "envmaps/vault_studio.hdr"
    const val RETRO_EXCHANGE_HDR_ENVMAP: String = "envmaps/cn2006_brokerage.hdr"
    const val CN2006_BROKERAGE_HDR_ENVMAP: String = "envmaps/cn2006_brokerage.hdr"

    fun toAssetUri(relativePath: String): String =
        if (relativePath.startsWith(ASSET_URI_PREFIX)) relativePath else "$ASSET_URI_PREFIX$relativePath"

    object Models {
        // V6 `pico-spatial-craft` High-Poly CNC Titanium-Glass Monolith + Articulated L1 Hardware + Obsidian Dock
        const val VAULT_OBSIDIAN_CHASSIS = "models/vault_obsidian_chassis.glb"
        const val VAULT_SLOT_GLOW_CYAN = "models/vault_slot_glow_cyan.glb"
        const val VAULT_SLOT_GLOW_EMERALD = "models/vault_slot_glow_emerald.glb"
        const val VAULT_SLOT_GLOW_CRIMSON = "models/vault_slot_glow_crimson.glb"
        const val VAULT_SLOT_GLOW_GOLD = "models/vault_slot_glow_gold.glb"
        const val SLAB_OPTICAL_CRYSTAL = "models/slab_optical_crystal.glb"
        const val BLADE_TREND_TEAL = "models/blade_trend_teal.glb"
        const val BLADE_TREND_CORAL = "models/blade_trend_coral.glb"
        const val MONOLITH_TITANIUM_FRAME = "models/monolith_titanium_frame.glb"
        const val MONOLITH_CALIPER_WING = "models/monolith_caliper_wing.glb"
        const val PRICE_CALIPER_3D = "models/price_caliper_3d.glb"
        const val VPVR_FIN_SUPPORT = "models/vpvr_fin_support.glb"
        const val VPVR_FIN_RESIST = "models/vpvr_fin_resist.glb"
        const val VPVR_FIN_POC = "models/vpvr_fin_poc.glb"
        const val PRICE_LASER_HAIRLINE = "models/price_laser_hairline.glb"
        const val VAULT_PLATINUM_PLINTH = "models/vault_platinum_plinth.glb"
        const val SLOT_TETHER_BEAM = "models/slot_tether_beam.glb"

        // V7 Multi-Theme Spatial Art Showcase Assets (3 brand-new artistic themes alongside preserved V6!)
        // Theme 2: FRAMELESS_STRATA (无界光层)
        const val STRATA_LIGHT_BAR_TEAL = "models/strata_light_bar_teal.glb"
        const val STRATA_LIGHT_BAR_CORAL = "models/strata_light_bar_coral.glb"
        const val STRATA_MA_RIBBON_3D = "models/strata_ma_ribbon_3d.glb"
        const val STRATA_HORIZON_PLANE = "models/strata_horizon_plane.glb"
        // Theme 3: CRYSTAL_STRATUM (水晶地质)
        const val STRATUM_CRYSTAL_BLOCK = "models/stratum_crystal_block.glb"
        const val STRATUM_RIDGE_TEAL = "models/stratum_ridge_teal.glb"
        const val STRATUM_RIDGE_CORAL = "models/stratum_ridge_coral.glb"
        const val STRATUM_POC_VEIN_GOLD = "models/stratum_poc_vein_gold.glb"
        const val STRATUM_SIDE_RACK = "models/stratum_side_rack.glb"
        // Theme 4: MARKET_ASTROLABE (浑天弧仪)
        const val ASTROLABE_ARC_RAIL = "models/astrolabe_arc_rail.glb"
        const val ASTROLABE_DESK_DIAL = "models/astrolabe_desk_dial.glb"
        const val ASTROLABE_PRISM_CURSOR_TEAL = "models/astrolabe_prism_cursor_teal.glb"
        const val ASTROLABE_PRISM_CURSOR_CORAL = "models/astrolabe_prism_cursor_coral.glb"
        const val ASTROLABE_PRISM_CURSOR_GOLD = "models/astrolabe_prism_cursor_gold.glb"

        // V8 Zero-Screen Pure-3D Sculpted Market Canyon + 48-Candle Crystal River + Helical Chronolith
        const val CANYON_GLASS_PLINTH = "models/canyon_glass_plinth.glb"
        const val CANYON_RIDGE_TEAL = "models/canyon_ridge_teal.glb"
        const val CANYON_RIDGE_CORAL = "models/canyon_ridge_coral.glb"
        const val CANYON_RIDGE_GOLD = "models/canyon_ridge_gold.glb"
        const val SCULPT_CANDLE_TEAL = "models/sculpt_candle_teal.glb"
        const val SCULPT_CANDLE_CORAL = "models/sculpt_candle_coral.glb"
        const val SCULPT_CANDLE_LIVE = "models/sculpt_candle_live.glb"
        const val SCULPT_WICK_PLATINUM = "models/sculpt_wick_platinum.glb"
        const val SCULPT_MA_SEG_GOLD = "models/sculpt_ma_seg_gold.glb"
        const val SCULPT_VOL_ICICLE = "models/sculpt_vol_icicle.glb"
        const val SCULPT_VOL_AXIS = "models/sculpt_vol_axis.glb"
        const val SCULPT_POC_GLASS_PLANE = "models/sculpt_poc_glass_plane.glb"
        const val HELIX_SPINE_PLATINUM = "models/helix_spine_platinum.glb"
        const val HELIX_POC_DISC = "models/helix_poc_disc.glb"

        val V8_ALL: List<String> = listOf(
            CANYON_GLASS_PLINTH,
            CANYON_RIDGE_TEAL,
            CANYON_RIDGE_CORAL,
            CANYON_RIDGE_GOLD,
            SCULPT_CANDLE_TEAL,
            SCULPT_CANDLE_CORAL,
            SCULPT_CANDLE_LIVE,
            SCULPT_WICK_PLATINUM,
            SCULPT_MA_SEG_GOLD,
            SCULPT_VOL_ICICLE,
            SCULPT_VOL_AXIS,
            SCULPT_POC_GLASS_PLANE,
            HELIX_SPINE_PLATINUM,
            HELIX_POC_DISC,
        )

        // V9 Approved High-Tech Luxury Assets (Carbon-Obsidian, Brushed Gunmetal Titanium, Smoked Sapphire & OLED Crystal)
        const val SKYLINE_TITANIUM_ARC = "models/skyline_titanium_arc.glb"
        const val SKYLINE_PRISM_EMERALD = "models/skyline_prism_emerald.glb"
        const val SKYLINE_PRISM_RUBY = "models/skyline_prism_ruby.glb"
        const val SKYLINE_PRISM_GOLD = "models/skyline_prism_gold.glb"
        const val CONSOLE_OBSIDIAN_BODY = "models/console_obsidian_body.glb"
        const val CONSOLE_SAPPHIRE_STEP = "models/console_sapphire_step.glb"
        const val OBSERVATORY_DECK_FRAME = "models/observatory_deck_frame.glb"
        const val OBSERVATORY_LIGHT_BEAM = "models/observatory_light_beam.glb"
        const val V9_CANDLE_EMERALD = "models/v9_candle_emerald.glb"
        const val V9_CANDLE_RUBY = "models/v9_candle_ruby.glb"
        const val V9_CANDLE_LIVE = "models/v9_candle_live.glb"
        const val V9_WICK_PLATINUM = "models/v9_wick_platinum.glb"
        const val V9_MA_SEG_GOLD = "models/v9_ma_seg_gold.glb"
        const val V9_MA_SEG_ICE = "models/v9_ma_seg_ice.glb"
        const val V9_VOL_BAR_METAL = "models/v9_vol_bar_metal.glb"
        const val V9_GRID_HAIRLINE = "models/v9_grid_hairline.glb"
        const val V9_LIVE_LASER_CYAN = "models/v9_live_laser_cyan.glb"

        // V12 Photorealistic ~2006 Chinese Securities Brokerage Hall PBR GLBs (embedded Albedo/Normal/ORM/Emissive)
        const val CN2006_BROKERAGE_HALL = "models/cn2006_brokerage_hall.glb"
        const val CN2006_TRADER_DESK = "models/cn2006_trader_desk.glb"

        // Legacy V11 constants preserved for source compatibility
        const val RETRO_EXCHANGE_SHELL = CN2006_BROKERAGE_HALL
        const val RETRO_NYSE_PODIUM = CN2006_BROKERAGE_HALL
        const val RETRO_SPECIALIST_DESK = CN2006_TRADER_DESK
        const val RETRO_TRADING_PIT = CN2006_BROKERAGE_HALL
        const val RETRO_CRT_MONITOR = CN2006_TRADER_DESK
        const val RETRO_BIG_BOARD_FRAME = CN2006_BROKERAGE_HALL

        val V9_ALL: List<String> = listOf(
            SKYLINE_TITANIUM_ARC,
            SKYLINE_PRISM_EMERALD,
            SKYLINE_PRISM_RUBY,
            SKYLINE_PRISM_GOLD,
            CONSOLE_OBSIDIAN_BODY,
            CONSOLE_SAPPHIRE_STEP,
            OBSERVATORY_DECK_FRAME,
            OBSERVATORY_LIGHT_BEAM,
            V9_CANDLE_EMERALD,
            V9_CANDLE_RUBY,
            V9_CANDLE_LIVE,
            V9_WICK_PLATINUM,
            V9_MA_SEG_GOLD,
            V9_MA_SEG_ICE,
            V9_VOL_BAR_METAL,
            V9_GRID_HAIRLINE,
            V9_LIVE_LASER_CYAN,
            CN2006_BROKERAGE_HALL,
            CN2006_TRADER_DESK,
        )

        val ALL: List<String> = V9_ALL
    }

    object Audio {
        const val BGM_TRADING_AMBIENT = "audio/bgm_trading_ambient.wav"
        const val SFX_CRYSTAL_SEAT = "audio/sfx_crystal_seat.wav"
        const val SFX_CUBE_RATCHET = "audio/sfx_cube_ratchet.wav"
        const val SFX_LASER_LOCK = "audio/sfx_laser_lock.wav"
        const val SFX_AMBER_ALERT = "audio/sfx_amber_alert.wav"
        const val SFX_ARC_MORPH = "audio/sfx_arc_morph.wav"
        const val SFX_UI_CLICK = "audio/sfx_ui_click.wav"

        val ALL: List<String> = listOf(
            BGM_TRADING_AMBIENT,
            SFX_CRYSTAL_SEAT,
            SFX_CUBE_RATCHET,
            SFX_LASER_LOCK,
            SFX_AMBER_ALERT,
            SFX_ARC_MORPH,
            SFX_UI_CLICK,
        )
    }
}

/** V4/V7 Spatial Presentation Modes */
enum class VaultPresentationMode(
    val labelZh: String,
    val labelEn: String,
) {
    DESK_SCULPTURE("桌面摆件", "Desk Vault"),
    LEVITATING_HALO("腾空悬浮", "Levitating Halo"),
    FLOATING_WINDOWS("浮空窗阵", "Floating Gallery"),
}

/** V8 Zero-Screen Pure-3D Spatial Sculpture Modes */
enum class SculptureMode(
    val labelZh: String,
    val demoKey: String,
) {
    CANYON_RIVER("沙盘长河", "canyon"),
    HELICAL_TOWER("螺旋晶塔", "helix");

    companion object {
        fun fromDemoKey(key: String?): SculptureMode? {
            val normalized = key?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.demoKey == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/** Exact 3D world-space anchor coordinates for V8 frameless museum pin callouts (preserved for compatibility) */
data class SculpturePinAnchors(
    val liveTipPos: Vec3,
    val highPeakPos: Vec3,
    val lowTroughPos: Vec3,
    val highPrice: Double,
    val lowPrice: Double,
    val pocPrice: Double,
)

/** V13 Stage-first ~2006 Chinese Securities Brokerage Trading Room Modes */
enum class HighTechMode(
    val labelZh: String,
    val demoKey: String,
) {
    NYSE_1994_HALL("仿真营业厅", "skyline"),
    TICKER_DESK("前排看盘座", "console"),
    BIG_BOARD_GALLERY("夜间大屏", "observatory");

    companion object {
        fun fromDemoKey(key: String?): HighTechMode? {
            val normalized = key?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return when (normalized) {
                "skyline", "hall", "nyse", "retro", "brokerage", "cn2006", "nyse_1994_hall" -> NYSE_1994_HALL
                "console", "desk", "ticker", "crt", "ticker_desk" -> TICKER_DESK
                "observatory", "gallery", "board", "night", "dark", "focus", "big_board_gallery" -> BIG_BOARD_GALLERY
                else -> entries.firstOrNull { it.name.equals(normalized, ignoreCase = true) }
            }
        }
    }
}

/** V10 Multi-Timeframe Real OHLCV K-Line Granularity */
enum class KlineTimeframe(
    val code: String,
    val labelZh: String,
    val okxBar: String,
    val gateInterval: String,
    val tencentPeriod: String,
    val binanceInterval: String = "15m",
) {
    M15("15m", "15分", "15m", "15m", "day", "15m"),
    H1("1H", "1小时", "1H", "1h", "day", "1h"),
    H4("4H", "4小时", "4H", "4h", "week", "4h"),
    D1("1D", "日K", "1D", "1d", "day", "1d");

    companion object {
        fun fromCode(code: String?): KlineTimeframe =
            entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) } ?: M15
    }
}

/** V10 PICO OS 6 Shared Space Multi-Window & Full-Space Stage Container IDs */
object SpatialContainerIds {
    const val DOCK_WINDOW: String = "holodesk_desk_dock"
    const val VOLUMETRIC_TICKER: String = "holodesk_volumetric_ticker"
    const val INTEL_ALERT_WINDOW: String = "holodesk_intel_alert"
    const val IMMERSIVE_HALL_STAGE: String = "SpatialTradingStage"
    const val EXTRA_SYMBOL: String = "symbol"
    const val EXTRA_ROW_SLOT: String = "row_slot"
    const val MAX_VOLUMETRIC_WINDOWS: Int = 4
    val OVERHEAD_ROW_PRESET_SYMBOLS: List<String> = listOf("NVDA", "HSI", "SPX")
}

/** V10 Pure-JVM Real-Time Technical Structure & Attribution Report (strictly read-only, non-advisory) */
data class TechnicalSignalReport(
    val symbol: String,
    val timeframe: KlineTimeframe,
    val trendBadgeZh: String,
    val rsi14: Double,
    val maCrossSignalZh: String,
    val supportPrice: Double,
    val resistancePrice: Double,
    val pocPrice: Double,
    val volumeSpikeRatio: Double,
    val summaryBullets: List<String>,
    val disclaimer: String = COMPLIANCE_DISCLAIMER_ZH,
)

/**
 * Exact 3D world-space layout & 4-level price scale metrics shared between `TradingStageController`
 * and `@ui-interaction`'s frameless V9 HUD (`V9TopLiveHeader`, `V9RightPriceAxis`, interactive 12-asset decks).
 */
data class V9StageLayout(
    val headerPos: Vec3,
    val priceAxisPos: Vec3,
    val highPrice: Double,
    val midHighPrice: Double,
    val midLowPrice: Double,
    val lowPrice: Double,
    val livePrice: Double,
    val livePriceNormY: Float,
    val activeDeckCol: Int,
    val activeDeckRow: Int,
)

/** V7 Live-Switchable Spatial Art Themes (preserved for backwards compatibility) */
enum class SpatialArtTheme(
    val labelZh: String,
    val subtitleZh: String,
    val demoKey: String,
) {
    TITANIUM_VAULT("钛金匣", "CNC 工业黑曜石钛金终端", "titanium"),
    FRAMELESS_STRATA("无界光层", "极简无框光雕 × 12 浮空晶条", "strata"),
    CRYSTAL_STRATUM("水晶地质", "8cm 冰川水晶地质砖 × 侧翼黑胶架", "stratum"),
    MARKET_ASTROLABE("浑天弧仪", "瑞士钛金经纬弧轨 × 12 棱镜游标", "astrolabe");

    companion object {
        fun fromDemoKey(key: String?): SpatialArtTheme? {
            val normalized = key?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.demoKey == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/** Live public market data provenance */
enum class LiveFeedSource(val badgeZh: String) {
    LIVE_TENCENT("LIVE 腾讯"),
    LIVE_OKX("LIVE OKX"),
    LIVE_GATE("LIVE Gate"),
    LIVE_BINANCE("LIVE Binance"),
    LIVE_EASTMONEY("LIVE 东方财富"),
    LIVE_SINA("LIVE 新浪财经"),
    SIMULATED("SIM 仿真"),
}

/** Single real historical OHLCV K-line bar (from OKX, Gate.io, or Tencent Finance) */
data class RealKlineBar(
    val timestampMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val label: String = "",
)

/** Single horizontal Volume-by-Price (VPVR 筹码分布峰) bin driving Layer-2 3D translucent crystal fins */
data class VpvrBin(
    val priceLevel: Double,
    val normalizedVolume: Float, // 0f..1f
    val isAboveCurrentPrice: Boolean,
    val isPoc: Boolean,
)

/** Complete 60-bar real OHLCV K-line series with MA5/MA10/MA20 & 12-bin VPVR volume profile */
data class KlineSeriesData(
    val symbol: String,
    val timeframe: String, // e.g. "15m", "60D"
    val bars: List<RealKlineBar>,
    val ma5: List<Double?>,
    val ma10: List<Double?>,
    val ma20: List<Double?>,
    val vpvrBins: List<VpvrBin>,
    val liveSource: LiveFeedSource,
)

/** Single real-time public market quote from Tencent Finance or Binance */
data class LiveQuoteData(
    val symbol: String,
    val displayName: String,
    val price: Double,
    val prevClose: Double,
    val changePct: Double,
    val volume: Double,
    val source: LiveFeedSource,
    val bids: List<OrderBookLevel> = emptyList(),
    val asks: List<OrderBookLevel> = emptyList(),
)

/** Per-slot state for each of the 12 optical crystal data slabs in the Obsidian Vault */
data class VaultSlabState(
    val slotIndex: Int,
    val symbol: String,
    val displayName: String,
    val marketTag: String, // "CRYPTO" | "US" | "HK" | "CN"
    val price: Double,
    val change24hPct: Double,
    val liveSource: LiveFeedSource = LiveFeedSource.SIMULATED,
    val isPulledOut: Boolean = false,
    val customPos: Vec3? = null,
    val customRot: Quat4? = null,
    val anchorUuid: String? = null,
    val hasAlert: Boolean = false,
)

/** World-space 6DoF pose of the entire 12-slot Obsidian Crystal Vault */
data class VaultWorldPose(
    val pos: Vec3 = TradingConstants.VAULT_DESK_ANCHOR,
    val rot: Quat4 = Quat4(),
    val anchorUuid: String? = null,
)

/** 4 interactive 3D data dimensions (preserved for compatibility & slab relief views) */
enum class CubeFaceId(
    val index: Int,
    val labelZh: String,
    val labelEn: String,
) {
    ORDERBOOK_TERRAIN(0, "3D深度山脉", "3D Order Book"),
    CANDLES_3D(1, "立体K线量能", "3D Candles"),
    CAPITAL_FLOW(2, "资金流气泡", "Capital Flow"),
    LIQUIDATION_RADAR(3, "多空清算雷达", "Liquidation Radar");

    fun next(): CubeFaceId = entries[(index + 1) % entries.size]
    fun prev(): CubeFaceId = entries[(index - 1 + entries.size) % entries.size]
}

/** 8-state Blueprint 2.2(2) Spatial State Machine */
enum class CubeSpatialState {
    ANCHOR_INIT,
    PERIPHERAL_GUARD,
    GAZE_INSPECT,
    CUBE_ROTATE,
    LASER_ALERT_SET,
    EXPANDED_ARC,
    ALERT_PULSE_BLOOM,
    AI_BRIEF_OVERLAY,
}

/** Eye-Gaze adaptive LOD refresh mode */
enum class GazeLodMode(val targetFps: Int) {
    PERIPHERAL_30HZ(30),
    FOCUSED_90HZ(90),
}

/** Dual-Wing slot enum (preserved for backwards compatibility & directional audio) */
enum class WingSlot(val azimuthDeg: Float, val defaultAnchor: Vec3) {
    LEFT(-TradingConstants.WING_AZIMUTH_DEG, TradingConstants.LEFT_WING_ANCHOR),
    RIGHT(TradingConstants.WING_AZIMUTH_DEG, TradingConstants.RIGHT_WING_ANCHOR),
}

/** Commercial subscription tier */
enum class SubscriptionTier(
    val refreshIntervalMs: Long,
    val maxSymbols: Int,
    val dailyAiQuota: Int,
) {
    FREE(refreshIntervalMs = 1000L, maxSymbols = 3, dailyAiQuota = 3),
    PRO(refreshIntervalMs = 100L, maxSymbols = 18, dailyAiQuota = Int.MAX_VALUE),
    ELITE(refreshIntervalMs = 100L, maxSymbols = 18, dailyAiQuota = Int.MAX_VALUE),
}

/** On-demand anomaly injection types */
enum class AnomalyKind {
    BREAKOUT_SPIKE,
    FLASH_CRASH,
    WHALE_PULL,
    VOLUME_SURGE,
}

/** 3D Laser Alert Plane trigger types */
enum class AlertTriggerType {
    PRICE_CROSS_UP,
    PRICE_CROSS_DOWN,
    VOL_SPIKE,
    WHALE_PULL,
}

/** Single price/size level in L2 order book */
data class OrderBookLevel(
    val price: Double,
    val size: Double,
)

/** Detected whale liquidity wall metadata */
data class WhaleWallInfo(
    val side: String, // "bid" | "ask"
    val price: Double,
    val usdValue: Double,
)

/** 3D OHLCV candlestick bar */
data class Candle3D(
    val timestampMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val buyVolume: Double = volume * 0.5,
    val sellVolume: Double = volume * 0.5,
)

/** Cross-exchange capital flow & sector bubble */
data class SectorBubble3D(
    val id: String,
    val label: String,
    val exchange: String,
    val netFlowUsd: Double,
    val changePct: Double,
    val marketShare: Float, // 0f..1f
)

/** Long/Short leverage liquidation cluster */
data class LiquidationNode3D(
    val price: Double,
    val side: String, // "long" | "short"
    val usdVolume: Double,
    val leverageBand: String,
    val intensity: Float, // 0f..1f
)

/** Single 3D Order Book & Financial Relief snapshot */
data class OrderBookSnapshot3D(
    val symbol: String,
    val timestampMs: Long,
    val lastPrice: Double,
    val change24hPct: Double,
    val bids: List<OrderBookLevel>,
    val asks: List<OrderBookLevel>,
    val historyDepthSlices: FloatArray = FloatArray(0),
    val whaleWallDetected: WhaleWallInfo? = null,
    val volume24hUsd: Double = 0.0,
    val volume1mUsd: Double = 0.0,
    val avgVolume1mUsd: Double = 1.0,
    val spreadBps: Double = 0.5,
    val bidAskImbalance: Float = 0f, // -1f..+1f
    val candles: List<Candle3D> = emptyList(),
    val sectorBubbles: List<SectorBubble3D> = emptyList(),
    val liquidations: List<LiquidationNode3D> = emptyList(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OrderBookSnapshot3D) return false
        return symbol == other.symbol &&
            timestampMs == other.timestampMs &&
            lastPrice == other.lastPrice &&
            change24hPct == other.change24hPct &&
            bids == other.bids &&
            asks == other.asks &&
            historyDepthSlices.contentEquals(other.historyDepthSlices) &&
            whaleWallDetected == other.whaleWallDetected
    }

    override fun hashCode(): Int {
        var result = symbol.hashCode()
        result = 31 * result + timestampMs.hashCode()
        result = 31 * result + lastPrice.hashCode()
        result = 31 * result + historyDepthSlices.contentHashCode()
        return result
    }
}

/** Local 3D Laser Alert Plane rule */
data class SpatialAlertRule(
    val ruleId: String,
    val symbol: String,
    val triggerType: AlertTriggerType,
    val targetValue: Double,
    val laserPlaneColorHex: String = "#F59E0B",
    val enableSpatialAudio: Boolean = true,
    val autoInvokeDoubaoAI: Boolean = true,
    val enabled: Boolean = true,
    val cooldownMs: Long = 15_000L,
    val label: String = "",
    val createdAtMs: Long = 0L,
)

/** Emitted when a SpatialAlertRule triggers */
data class AlertTriggerEvent(
    val eventId: String,
    val rule: SpatialAlertRule,
    val symbol: String,
    val triggeredAtMs: Long,
    val currentPrice: Double,
    val previousPrice: Double,
    val triggerReason: String,
    val severity: String = "critical",
)

/** Doubao AI 10-second structured 3-bullet anomaly attribution */
data class AIAnomalyBrief(
    val briefId: String,
    val symbol: String,
    val triggeredAtMs: Long,
    val headline: String, // <= 18 Chinese characters
    val bullets: List<String>, // Exactly 3 factual bullets
    val sentimentScore: Float, // -1.0f .. +1.0f
    val sources: List<String>,
    val disclaimer: String = COMPLIANCE_DISCLAIMER_EN,
    val provider: String = "local_offline",
    val triggerType: AlertTriggerType? = null,
)

/** Voice follow-up Q&A response */
data class VoiceQAResponse(
    val qaId: String,
    val briefId: String?,
    val symbol: String,
    val question: String,
    val answerLines: List<String>,
    val citedMetrics: List<String>,
    val answeredAtMs: Long,
    val disclaimer: String = COMPLIANCE_DISCLAIMER_EN,
)

/** Spatial audio one-shot cue */
data class SpatialAudioCue(
    val sequenceId: Long,
    val assetPath: String,
    val worldPosition: Vec3? = null,
)

/** Raycasted/gaze-locked 3D data cell micro-quote */
data class GazeInspectCell(
    val wing: WingSlot,
    val symbol: String,
    val face: CubeFaceId,
    val priceLevel: Double,
    val side: String,
    val volume: Double,
    val usdValue: Double,
    val isWhaleWall: Boolean = false,
    val label: String = "",
)

/** Per-wing UI state (preserved for compatibility) */
data class WingCubeUiState(
    val wing: WingSlot,
    val symbol: String,
    val activeFace: CubeFaceId = CubeFaceId.ORDERBOOK_TERRAIN,
    val spatialState: CubeSpatialState = CubeSpatialState.PERIPHERAL_GUARD,
    val lodMode: GazeLodMode = GazeLodMode.PERIPHERAL_30HZ,
    val snapshot: OrderBookSnapshot3D? = null,
    val isGazeHovered: Boolean = false,
    val inspectCell: GazeInspectCell? = null,
    val activeAlert: AlertTriggerEvent? = null,
    val anchorPos: Vec3 = wing.defaultAnchor,
    val rotationStepSeq: Long = 0L,
)

/** Root immutable application UI state shared between Engine/Store, Vault ECS Stage, Audio, and Compose UI */
data class TradingUiState(
    val leftCube: WingCubeUiState = WingCubeUiState(
        wing = WingSlot.LEFT,
        symbol = "BTC-USDT",
        activeFace = CubeFaceId.CANDLES_3D,
        spatialState = CubeSpatialState.GAZE_INSPECT,
        lodMode = GazeLodMode.FOCUSED_90HZ,
    ),
    val rightCube: WingCubeUiState = WingCubeUiState(
        wing = WingSlot.RIGHT,
        symbol = "NVDA",
        activeFace = CubeFaceId.CAPITAL_FLOW,
        spatialState = CubeSpatialState.PERIPHERAL_GUARD,
        lodMode = GazeLodMode.PERIPHERAL_30HZ,
    ),
    val focusedWing: WingSlot = WingSlot.LEFT,
    val expandedArc: Boolean = false,
    val tier: SubscriptionTier = SubscriptionTier.PRO,
    val privacyMask: Boolean = false,
    val bgmEnabled: Boolean = true,
    val sfxEnabled: Boolean = true,
    val alertRules: List<SpatialAlertRule> = emptyList(),
    val activeBrief: AIAnomalyBrief? = null,
    val voiceQaHistory: List<VoiceQAResponse> = emptyList(),
    val freeAiQuotaRemaining: Int = 3,
    val ringBufferWrites: Long = 0L,
    val lastAudioCue: SpatialAudioCue? = null,
    val alertPulseSeq: Long = 0L,
    val alertPulseWing: WingSlot = WingSlot.LEFT,
    val feedConnected: Boolean = true,
    val feedLabel: String = "100ms L2 Sim",
    // V4 Concept B: 12-Slot Obsidian Crystal Data Vault state
    val presentationMode: VaultPresentationMode = VaultPresentationMode.DESK_SCULPTURE,
    val vaultSlots: List<VaultSlabState> = emptyList(),
    val activeSlotIndex: Int = 0,
    val vaultPose: VaultWorldPose = VaultWorldPose(),
    val liveFeedSummary: String = "LIVE 腾讯财经 · OKX 真实 60 根 K 线",
    val lastLiveSyncMs: Long = 0L,
    val slotSnapshots: Map<String, OrderBookSnapshot3D> = emptyMap(),
    val pullOutAnimSeq: Long = 0L,
    // V5 Institutional 60-Candle Real K-Line + 3-Window Panoramic Gallery state
    val klineSeries: Map<String, KlineSeriesData> = emptyMap(),
    val featuredWindowSlots: List<Int> = listOf(2, 0, 10), // Left=NVDA(2), Center=BTC-USDT(0), Right=SPX(10)
    // V7 Live-Switchable 4-Theme Spatial Art Direction (preserved for compatibility)
    val artTheme: SpatialArtTheme = SpatialArtTheme.TITANIUM_VAULT,
    // V8 Zero-Screen Pure-3D Spatial Sculpture Mode (preserved for compatibility)
    val sculptureMode: SculptureMode = SculptureMode.CANYON_RIVER,
    // V9 Approved High-Tech Luxury Spatial Terminal Mode
    val highTechMode: HighTechMode = HighTechMode.NYSE_1994_HALL,
    // V10 Shared Space Multi-Window & Technical Attribution State
    val selectedTimeframe: KlineTimeframe = KlineTimeframe.M15,
    val openVolumetricSymbols: List<String> = listOf("BTC-USDT"),
    val intelWindowOpen: Boolean = false,
    val immersiveHallActive: Boolean = false,
    val technicalSignals: Map<String, TechnicalSignalReport> = emptyMap(),
    val lastAlertSymbol: String? = null,
) {
    fun cubeFor(wing: WingSlot): WingCubeUiState =
        if (wing == WingSlot.LEFT) leftCube else rightCube

    fun activeSlot(): VaultSlabState? =
        vaultSlots.getOrNull(activeSlotIndex) ?: vaultSlots.firstOrNull()
}

/** Sealed unidirectional actions dispatched from 3D ECS taps/drags & Compose Spatial HUD */
sealed interface TradingAction {
    // Legacy & core cube/alert/AI actions (preserved for backwards compatibility)
    data class FocusWing(val wing: WingSlot) : TradingAction
    data class SetGazeState(
        val wing: WingSlot,
        val isGazing: Boolean,
        val nowMs: Long = System.currentTimeMillis(),
    ) : TradingAction
    data class RotateCubeFace(val wing: WingSlot, val forward: Boolean = true) : TradingAction
    data class SelectCubeFace(val wing: WingSlot, val face: CubeFaceId) : TradingAction
    data class SelectSymbol(val wing: WingSlot, val symbol: String) : TradingAction
    data class InspectCell(val cell: GazeInspectCell?) : TradingAction
    data class AddLaserAlert(
        val symbol: String,
        val targetPrice: Double,
        val triggerType: AlertTriggerType = AlertTriggerType.PRICE_CROSS_UP,
        val label: String = "",
    ) : TradingAction
    data class RemoveLaserAlert(val ruleId: String) : TradingAction
    data class ToggleLaserAlert(val ruleId: String) : TradingAction
    data class TriggerDemoAnomaly(val wing: WingSlot, val kind: AnomalyKind) : TradingAction
    data object ToggleExpandedArc : TradingAction
    data class SetTier(val tier: SubscriptionTier) : TradingAction
    data object TogglePrivacyMask : TradingAction
    data object ToggleAudioMute : TradingAction
    data class AskVoiceQuestion(val question: String) : TradingAction
    data object DismissAiBrief : TradingAction
    data class MarketTickReceived(
        val snapshot: OrderBookSnapshot3D,
        val ringWrites: Long,
    ) : TradingAction

    // V4/V5/V7/V8/V9 Spatial Modes, High-Tech Modes, Art Themes, Live Feeds & 6DoF Persistence actions
    data class SetPresentationMode(val mode: VaultPresentationMode) : TradingAction
    data class SetArtTheme(val theme: SpatialArtTheme) : TradingAction
    data class SetSculptureMode(val mode: SculptureMode) : TradingAction
    data class SetHighTechMode(val mode: HighTechMode) : TradingAction
    data class PullOutSlab(val slotIndex: Int) : TradingAction
    data class DockSlab(val slotIndex: Int) : TradingAction
    data object DockAllSlabs : TradingAction
    data class SelectSlot(val slotIndex: Int) : TradingAction
    data class CycleActiveSlot(val step: Int = 1) : TradingAction
    data class UpdateSlabPose(
        val slotIndex: Int,
        val pos: Vec3,
        val rot: Quat4 = Quat4(),
        val anchorUuid: String? = null,
    ) : TradingAction
    data class UpdateVaultPose(
        val pos: Vec3,
        val rot: Quat4 = Quat4(),
        val anchorUuid: String? = null,
    ) : TradingAction
    data object ResetAllPoses : TradingAction
    data class ApplyLiveFeedBatch(
        val updates: Map<String, LiveQuoteData>,
        val syncedAtMs: Long,
        val klineSeries: Map<String, KlineSeriesData> = emptyMap(),
    ) : TradingAction
    data class ApplyLiveKlineBatch(
        val series: Map<String, KlineSeriesData>,
        val syncedAtMs: Long,
    ) : TradingAction

    // V10 Shared Space Multi-Window, Multi-Timeframe & Quick Breakout Alert Actions
    data class SetKlineTimeframe(val timeframe: KlineTimeframe) : TradingAction
    data class OpenVolumetricWindow(val symbol: String) : TradingAction
    data class CloseVolumetricWindow(val symbol: String) : TradingAction
    data class SetOverheadRowPreset(
        val symbols: List<String> = SpatialContainerIds.OVERHEAD_ROW_PRESET_SYMBOLS,
    ) : TradingAction
    data class SetIntelWindowOpen(val open: Boolean) : TradingAction
    data class SetImmersiveHallActive(val active: Boolean) : TradingAction
    data class AddQuickPriceAlert(
        val symbol: String,
        val pctOffset: Double,
    ) : TradingAction
    data class TriggerSymbolBreakoutDemo(val symbol: String) : TradingAction
}
