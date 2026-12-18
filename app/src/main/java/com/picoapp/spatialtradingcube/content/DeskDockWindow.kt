package com.picoapp.spatialtradingcube.content

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.StageStyle
import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_ZH
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.KlineTimeframe
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.SpatialContainerIds
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.core.TradingStoreRegistry
import com.picoapp.spatialtradingcube.platform.LaunchDemoConfig
import com.picoapp.spatialtradingcube.ui.SpatialMonoFamily
import com.picoapp.spatialtradingcube.ui.TradingColors
import com.picoapp.spatialtradingcube.ui.formatMarketPrice
import com.picoapp.spatialtradingcube.ui.shortTickerLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private val DockObsidianCard = Color(0xEB0A0F18)
private val DockObsidianSelected = Color(0xF5152033)
private val DockEmerald = Color(0xFF2EE59D)
private val DockRuby = Color(0xFFFF6B81)
private val DockGold = Color(0xFFF5B041)
private val DockCyan = Color(0xFF38BDF8)
private val DockTextLight = Color(0xFFF8FAFC)
private val DockTextSilver = Color(0xFFCBD5E1)

private object DeskDockBootGuard {
    val didInitialSpawn = AtomicBoolean(false)
}

/**
 * V10 Default Shared Space Window: Compact Desk-Edge Obsidian Control Dock.
 *
 * Designed for real multi-tasking in PICO OS 6 Shared Space:
 * - Never blocks the user's 0° main work window (browser / PC stream / docs).
 * - Spawns & manages up to 4 independent 3D Volumetric K-Line windows (`Form.Volumetric`)
 *   that users can drag overhead or along side walls with native PICO OS 6 grab bars.
 * - Includes one-tap "上方摆一排 (3D×3)" preset, multi-timeframe switching (`15m/1H/4H/1D`),
 *   independent AI Technical Attribution & Alert side window, and on-demand Full-Space Hall.
 */
@Composable
fun DeskDockWindow() {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { TradingStoreRegistry.get(context) }
    val state by store.state.collectAsState()

    val activeSlot = state.activeSlot()
    val activeSymbol = activeSlot?.symbol ?: "BTC-USDT"
    val openSymbols = state.openVolumetricSymbols
    val isActiveVolumetricOpen = activeSymbol in openSymbols

    val hasLiveFeed = state.vaultSlots.any { it.liveSource != LiveFeedSource.SIMULATED } ||
        state.klineSeries.values.any { it.liveSource != LiveFeedSource.SIMULATED }

    fun openSingleVolumetric(symbol: String) {
        val before = store.state.value.openVolumetricSymbols
        store.dispatch(TradingAction.OpenVolumetricWindow(symbol))
        val after = store.state.value.openVolumetricSymbols
        // Close any evicted symbol if max-4 LRU cap dropped one
        before.filter { it !in after }.forEach { evicted ->
            runCatching {
                navigator.closeWindowContainer(SpatialContainerIds.VOLUMETRIC_TICKER, evicted)
            }
        }
        val args = Bundle().apply {
            putString(SpatialContainerIds.EXTRA_SYMBOL, symbol)
        }
        runCatching {
            navigator.openWindowContainer(SpatialContainerIds.VOLUMETRIC_TICKER, symbol, args)
        }
    }

    fun closeSingleVolumetric(symbol: String) {
        store.dispatch(TradingAction.CloseVolumetricWindow(symbol))
        runCatching {
            navigator.closeWindowContainer(SpatialContainerIds.VOLUMETRIC_TICKER, symbol)
        }
    }

    fun openOverheadRowPreset() {
        val before = store.state.value.openVolumetricSymbols
        val preset = SpatialContainerIds.OVERHEAD_ROW_PRESET_SYMBOLS
        store.dispatch(TradingAction.SetOverheadRowPreset(preset))
        before.filter { it !in preset }.forEach { stale ->
            runCatching {
                navigator.closeWindowContainer(SpatialContainerIds.VOLUMETRIC_TICKER, stale)
            }
        }
        scope.launch {
            preset.forEachIndexed { idx, sym ->
                val args = Bundle().apply {
                    putString(SpatialContainerIds.EXTRA_SYMBOL, sym)
                    putInt(SpatialContainerIds.EXTRA_ROW_SLOT, idx)
                }
                runCatching {
                    navigator.openWindowContainer(SpatialContainerIds.VOLUMETRIC_TICKER, sym, args)
                }
                if (idx < preset.lastIndex) {
                    delay(420L)
                }
            }
        }
    }

    suspend fun enterImmersiveHall(demoMode: HighTechMode? = null) {
        if (demoMode != null) {
            store.dispatch(TradingAction.SetHighTechMode(demoMode))
        }
        store.dispatch(TradingAction.SetImmersiveHallActive(true))
        // Close Shared Space sub-windows so Full-Space Immersive Hall renders completely unobstructed
        store.state.value.openVolumetricSymbols.forEach { sym ->
            store.dispatch(TradingAction.CloseVolumetricWindow(sym))
        }
        runCatching { navigator.closeWindowContainer(SpatialContainerIds.VOLUMETRIC_TICKER) }
        if (store.state.value.intelWindowOpen) {
            store.dispatch(TradingAction.SetIntelWindowOpen(false))
            runCatching { navigator.closeWindowContainer(SpatialContainerIds.INTEL_ALERT_WINDOW) }
        }
        val result = runCatching {
            navigator.openStage(
                SpatialContainerIds.IMMERSIVE_HALL_STAGE,
                StageStyle.Mixed,
                Bundle(),
                UpperLimbRenderMode.Visible,
            )
        }.getOrNull()
        if (result is OpenStageResult.Allowed) {
            runCatching { navigator.closeWindowContainer() }
        }
    }

    // First-boot auto-spawn: wait briefly for default dock anchor registration, then spawn requested layout
    LaunchedEffect(Unit) {
        if (DeskDockBootGuard.didInitialSpawn.compareAndSet(false, true)) {
            delay(350L)
            val demoMode = HighTechMode.fromDemoKey(LaunchDemoConfig.initialDemoMode)
            if (demoMode != null) {
                enterImmersiveHall(demoMode)
            } else if (LaunchDemoConfig.initialDemoMode.equals("row", ignoreCase = true)) {
                openOverheadRowPreset()
            } else if (LaunchDemoConfig.initialDemoMode.equals("intel", ignoreCase = true)) {
                openSingleVolumetric("BTC-USDT")
                delay(420L)
                store.dispatch(TradingAction.SetIntelWindowOpen(true))
                runCatching {
                    navigator.openWindowContainer(SpatialContainerIds.INTEL_ALERT_WINDOW, "intel", Bundle())
                }
            } else {
                openSingleVolumetric("BTC-USDT")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 1. Header Bar: Brand + Live Status + Multi-Timeframe Selector (15m / 1H / 4H / 1D)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "HoloDesk 3D",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TradingColors.InkPrimary,
                    maxLines = 1,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (hasLiveFeed) TradingColors.DeepEmeraldBg else TradingColors.DeepAmberBg)
                        .border(
                            0.8.dp,
                            if (hasLiveFeed) TradingColors.DeepEmerald else TradingColors.DeepAmber,
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (hasLiveFeed) TradingColors.DeepEmerald else TradingColors.DeepAmber),
                    )
                    Text(
                        text = if (hasLiveFeed) "LIVE 腾讯·Gate 真实K线" else "SIM 实时仿真",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hasLiveFeed) TradingColors.DeepEmerald else TradingColors.DeepAmber,
                        maxLines = 1,
                    )
                }
            }

            // Multi-timeframe pills
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KlineTimeframe.entries.forEach { tf ->
                    val selected = state.selectedTimeframe == tf
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(shape)
                            .background(if (selected) TradingColors.ActiveCtaSurface else TradingColors.SubtleChipFill)
                            .border(
                                width = if (selected) 1.2.dp else 0.8.dp,
                                color = if (selected) DockGold else TradingColors.SubtleChipBorder,
                                shape = shape,
                            )
                            .spatialHoverEffect()
                            .clickable(role = Role.Button) {
                                store.dispatch(TradingAction.SetKlineTimeframe(tf))
                            }
                            .padding(horizontal = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tf.labelZh,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) DockGold else TradingColors.InkPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // 2. Primary Multi-Window Action Bar (eye_hand >= 48.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockActionButton(
                label = "上方摆一排 (3D×3)",
                highlighted = openSymbols.size >= 3,
                accentBg = Color(0xFF0E3A54),
                accentBorder = DockCyan,
                modifier = Modifier.weight(1.25f),
                onClick = { openOverheadRowPreset() },
            )

            DockActionButton(
                label = if (isActiveVolumetricOpen) "关 ${shortTickerLabel(activeSymbol)} 3D窗" else "+ 弹出 ${shortTickerLabel(activeSymbol)} 3D窗",
                highlighted = isActiveVolumetricOpen,
                accentBg = TradingColors.ActiveCtaSurface,
                accentBorder = DockGold,
                modifier = Modifier.weight(1.20f),
                onClick = {
                    if (isActiveVolumetricOpen) {
                        closeSingleVolumetric(activeSymbol)
                    } else {
                        openSingleVolumetric(activeSymbol)
                    }
                },
            )

            DockActionButton(
                label = if (state.intelWindowOpen) "收起异动预警窗" else "异动预警副窗",
                highlighted = state.intelWindowOpen,
                accentBg = TradingColors.ActiveCtaAmberSurface,
                accentBorder = DockGold,
                modifier = Modifier.weight(1.05f),
                onClick = {
                    val nextOpen = !state.intelWindowOpen
                    store.dispatch(TradingAction.SetIntelWindowOpen(nextOpen))
                    runCatching {
                        if (nextOpen) {
                            navigator.openWindowContainer(SpatialContainerIds.INTEL_ALERT_WINDOW, "intel", Bundle())
                        } else {
                            navigator.closeWindowContainer(SpatialContainerIds.INTEL_ALERT_WINDOW, "intel")
                        }
                    }
                },
            )

            DockActionButton(
                label = "营业部大屏大厅",
                highlighted = state.immersiveHallActive,
                accentBg = TradingColors.ActiveCtaSurface,
                accentBorder = DockEmerald,
                modifier = Modifier.weight(0.95f),
                onClick = {
                    scope.launch {
                        enterImmersiveHall()
                    }
                },
            )
        }

        // 3. Compact 3×6 Luxury Obsidian Watchlist Grid (18 Global Assets: Crypto / US Megacaps / US & HK & CN Indices)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val rows = state.vaultSlots.chunked(6)
            rows.forEach { rowSlots ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (col in 0 until 6) {
                        val slot = rowSlots.getOrNull(col)
                        if (slot != null) {
                            val isSelected = slot.slotIndex == state.activeSlotIndex
                            val is3dOpen = slot.symbol in openSymbols
                            DeskWatchlistTile(
                                slot = slot,
                                isSelected = isSelected,
                                is3dOpen = is3dOpen,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = {
                                    store.dispatch(TradingAction.SelectSlot(slot.slotIndex))
                                    openSingleVolumetric(slot.symbol)
                                },
                            )
                        } else {
                            Box(modifier = Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }

        // 4. Footer: Multi-Window Status & Mandatory Compliance Disclaimer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已开 ${openSymbols.size}/${SpatialContainerIds.MAX_VOLUMETRIC_WINDOWS} 扇 3D 体积窗 · 18 标的实时全览 · 捏底部系统条可拖至高处置顶",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = TradingColors.InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = COMPLIANCE_DISCLAIMER_ZH,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = TradingColors.InkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DockActionButton(
    label: String,
    highlighted: Boolean,
    accentBg: Color,
    accentBorder: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(shape)
            .background(if (highlighted) accentBg else DockObsidianCard)
            .border(
                width = if (highlighted) 1.5.dp else 0.9.dp,
                color = if (highlighted) accentBorder else Color(0x44CBD5E1),
                shape = shape,
            )
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = DockTextLight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DeskWatchlistTile(
    slot: VaultSlabState,
    isSelected: Boolean,
    is3dOpen: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val isUp = slot.change24hPct >= 0.0
    // V12: Unified Chinese Stock Market Convention (Red = Up, Green = Down)
    val signalColor = if (isUp) DockRuby else DockEmerald
    val shape = RoundedCornerShape(10.dp)
    val borderColor = when {
        isSelected -> DockGold
        is3dOpen -> DockCyan
        else -> Color(0x3894A3B8)
    }
    val pctText = String.format(Locale.US, "%s%.2f%%", if (isUp) "+" else "", slot.change24hPct)

    Box(
        modifier = modifier
            .clip(shape)
            .background(if (isSelected) DockObsidianSelected else DockObsidianCard)
            .border(width = if (isSelected || is3dOpen) 1.4.dp else 0.7.dp, color = borderColor, shape = shape)
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 5.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = shortTickerLabel(slot.symbol),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isSelected) DockGold else DockTextLight,
                    maxLines = 1,
                )
                if (is3dOpen) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0x4438BDF8))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "3D",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = DockCyan,
                            maxLines = 1,
                        )
                    }
                }
            }

            Text(
                text = if (slot.price > 0.0) formatMarketPrice(slot.price, slot.marketTag) else "--",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = SpatialMonoFamily,
                color = DockTextSilver,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = pctText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = SpatialMonoFamily,
                color = signalColor,
                maxLines = 1,
            )
        }

        // Bottom emerald / ruby LED accent hairline
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(2.5.dp)
                .background(if (isSelected) DockGold else signalColor.copy(alpha = 0.85f)),
        )
    }
}
