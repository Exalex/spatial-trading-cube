package com.picoapp.spatialtradingcube.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.AttachmentPanelStyle
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.LocalStageUpperLimbRenderModelManager
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.MaterialHighlight
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.picoapp.spatialtradingcube.audio.SpatialAudioController
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.SpatialContainerIds
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.core.TradingStore
import com.picoapp.spatialtradingcube.core.TradingStoreRegistry
import com.picoapp.spatialtradingcube.platform.LaunchDemoConfig
import kotlinx.coroutines.launch
import com.picoapp.spatialtradingcube.scene.TradingSceneMath
import com.picoapp.spatialtradingcube.scene.TradingStageController
import com.picoapp.spatialtradingcube.ui.TradingControlPanel
import com.picoapp.spatialtradingcube.ui.V9ConsoleBezelTickerBar
import com.picoapp.spatialtradingcube.ui.V9ObservatoryDeckMatrix
import com.picoapp.spatialtradingcube.ui.V9RightPriceAxis
import com.picoapp.spatialtradingcube.ui.V9SkylineTowerLabels
import com.picoapp.spatialtradingcube.ui.V9TopLiveHeader

private val NativeOrnamentPillStyle = AttachmentPanelStyle(
    backgroundMaterial = Material.Regular,
    cornerRadius = 38.dp,
    highlight = MaterialHighlight.Automatic,
)

/**
 * Pure zero-window AttachmentPanel style (`Material.None`, `MaterialHighlight.Hidden`) for
 * V9 frameless top header, right 4-level price scale, and dark-obsidian interactive 12-asset decks.
 */
private val FramelessHudStyle = AttachmentPanelStyle(
    backgroundMaterial = Material.None,
    cornerRadius = 0.dp,
    highlight = MaterialHighlight.Hidden,
)

/**
 * V9 Approved High-Tech Luxury 3-Mode Spatial Stage:
 * - Default Hero (`OBSIDIAN_SKYLINE`): Curved brushed gunmetal-titanium bridge + 12 dark obsidian
 *   skyscraper prisms with left/right clickable tower labels + center open-air 44-candle 3D K-line.
 * - Mode 2 (`VOLUMETRIC_CONSOLE`): Low-profile carbon-obsidian aluminum console + 35° clickable
 *   12-tile front bezel + rear stepped sapphire 3D orderbook terrace + dual MA5/MA20 3D curves.
 * - Mode 3 (`HOLOGRAPHIC_OBSERVATORY`): Tilted `+16°` 3×4 smoked-sapphire interactive deck + twin
 *   vertical electric-cyan projection beams + horizontal live cyan laser beam + open-air 3D K-line.
 */
@Composable
fun HomeStage() {
    val context = LocalContext.current
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current
    val upperLimbManager = LocalStageUpperLimbRenderModelManager.current
    val navigator = LocalSpatialNavigator.current
    val coroutineScope = rememberCoroutineScope()

    val store = remember(context) {
        TradingStoreRegistry.get(context)
    }
    val state by store.state.collectAsState()

    val stageController = remember(store) { TradingStageController(store::dispatch) }
    val audioController = remember { SpatialAudioController() }

    var headerEntity by remember { mutableStateOf<Entity?>(null) }
    var priceAxisEntity by remember { mutableStateOf<Entity?>(null) }
    var skylineLeftEntity by remember { mutableStateOf<Entity?>(null) }
    var skylineRightEntity by remember { mutableStateOf<Entity?>(null) }
    var consoleBezelEntity by remember { mutableStateOf<Entity?>(null) }
    var observatoryDeckEntity by remember { mutableStateOf<Entity?>(null) }

    LaunchedEffect(upperLimbManager) {
        runCatching {
            upperLimbManager.setUpperLimbRenderMode(UpperLimbRenderMode.Visible)
        }
    }

    // Deterministic V9 demo_mode (`skyline` | `console` | `observatory`), preserving persisted mode when empty
    LaunchedEffect(store) {
        HighTechMode.fromDemoKey(LaunchDemoConfig.initialDemoMode)?.let { mode ->
            store.dispatch(TradingAction.SetHighTechMode(mode))
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioController.release()
            stageController.dispose()
        }
    }

    val activeSlot = state.activeSlot() ?: fallbackSlot(0, "BTC-USDT", "比特币", "CRYPTO")
    val activeSeries = state.klineSeries[activeSlot.symbol]
    val liveFallbackPrice = if (activeSlot.price > 0.0) {
        activeSlot.price
    } else {
        activeSeries?.bars?.lastOrNull()?.close ?: 0.0
    }
    val liveSource = activeSeries?.liveSource ?: activeSlot.liveSource
    val stageLayout = TradingSceneMath.computeV9StageLayout(
        series = activeSeries,
        mode = state.highTechMode,
        activeSlotIndex = activeSlot.slotIndex,
        liveFallbackPrice = liveFallbackPrice,
    )
    val leftWingSlots = state.vaultSlots.take(6)
    val rightWingSlots = state.vaultSlots.drop(6).take(6)

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectSpatialTapGesture(context, TargetEntity.any()) { tap ->
                    tap.targetEntity?.let { hit ->
                        stageController.handleTap(hit)
                    }
                }
            }
            .pointerInput(Unit) {
                detectSpatialDragGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any(),
                    onDragEnd = {
                        stageController.handleDragEnd()
                    },
                ) { drag ->
                    val dx = with(density) {
                        converter.dpToLength(drag.dragAmount.x.toDp(), LengthUnit.Meters)
                    }
                    val dy = with(density) {
                        -converter.dpToLength(drag.dragAmount.y.toDp(), LengthUnit.Meters)
                    }
                    val dz = with(density) {
                        converter.dpToLength(drag.dragAmount.z.toDp(), LengthUnit.Meters)
                    }
                    stageController.handleDragDelta(drag.targetEntity, dx, dy, dz)
                }
            },
        attachments = {
            AttachmentPanel(id = PANEL_TRADING_CONTROL, style = NativeOrnamentPillStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    TradingControlPanel(
                        state = state,
                        onAction = { action ->
                            if (action is TradingAction.ResetAllPoses) {
                                stageController.resetSculptureOffset()
                            }
                            store.dispatch(action)
                        },
                        onExitToSharedSpace = {
                            store.dispatch(TradingAction.SetImmersiveHallActive(false))
                            coroutineScope.launch {
                                runCatching { navigator.openWindowContainer(SpatialContainerIds.DOCK_WINDOW) }
                                runCatching { navigator.closeStage() }
                            }
                        },
                    )
                }
            }
            AttachmentPanel(id = PANEL_V9_HEADER, style = FramelessHudStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V9TopLiveHeader(
                        slot = activeSlot,
                        livePrice = stageLayout.livePrice,
                        liveSource = liveSource,
                    )
                }
            }
            AttachmentPanel(id = PANEL_V9_PRICE_AXIS, style = FramelessHudStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V9RightPriceAxis(
                        layout = stageLayout,
                        marketTag = activeSlot.marketTag,
                        isUp = activeSlot.change24hPct >= 0.0,
                        mode = state.highTechMode,
                    )
                }
            }
            AttachmentPanel(id = PANEL_V9_SKYLINE_LEFT, style = FramelessHudStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V9SkylineTowerLabels(
                        slots = leftWingSlots,
                        activeSlotIndex = activeSlot.slotIndex,
                        onSelectSlot = { idx -> store.dispatch(TradingAction.SelectSlot(idx)) },
                    )
                }
            }
            AttachmentPanel(id = PANEL_V9_SKYLINE_RIGHT, style = FramelessHudStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V9SkylineTowerLabels(
                        slots = rightWingSlots,
                        activeSlotIndex = activeSlot.slotIndex,
                        onSelectSlot = { idx -> store.dispatch(TradingAction.SelectSlot(idx)) },
                    )
                }
            }
            AttachmentPanel(id = PANEL_V9_CONSOLE_BEZEL, style = FramelessHudStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V9ConsoleBezelTickerBar(
                        slots = state.vaultSlots,
                        activeSlotIndex = activeSlot.slotIndex,
                        onSelectSlot = { idx -> store.dispatch(TradingAction.SelectSlot(idx)) },
                    )
                }
            }
            AttachmentPanel(id = PANEL_V9_OBSERVATORY_DECK, style = FramelessHudStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V9ObservatoryDeckMatrix(
                        slots = state.vaultSlots,
                        klineSeries = state.klineSeries,
                        activeSlotIndex = activeSlot.slotIndex,
                        onSelectSlot = { idx -> store.dispatch(TradingAction.SelectSlot(idx)) },
                    )
                }
            }
        },
        update = { _, _ ->
            stageController.syncState(state)
            audioController.syncState(state)

            val showHud = !state.privacyMask
            val mode = state.highTechMode

            headerEntity?.let { panel ->
                panel.enabled = showHud
                panel.components.get<TransformComponent>()?.apply {
                    position = Vector3(
                        stageLayout.headerPos.x,
                        stageLayout.headerPos.y,
                        stageLayout.headerPos.z,
                    )
                }
            }
            priceAxisEntity?.let { panel ->
                panel.enabled = showHud
                panel.components.get<TransformComponent>()?.apply {
                    position = Vector3(
                        stageLayout.priceAxisPos.x,
                        stageLayout.priceAxisPos.y,
                        stageLayout.priceAxisPos.z,
                    )
                }
            }

            // Strictly toggle mode-specific decks via ECS panelEntity.enabled (never collapse bounds to 0x0!)
            val isSkyline = showHud && mode == HighTechMode.OBSIDIAN_SKYLINE
            val isConsole = showHud && mode == HighTechMode.VOLUMETRIC_CONSOLE
            val isObservatory = showHud && mode == HighTechMode.HOLOGRAPHIC_OBSERVATORY

            skylineLeftEntity?.enabled = isSkyline
            skylineRightEntity?.enabled = isSkyline
            consoleBezelEntity?.enabled = isConsole
            observatoryDeckEntity?.enabled = isObservatory
        },
    ) { content, attachments ->
        val initialState = store.state.value
        val initialMode = initialState.highTechMode
        val initialShow = !initialState.privacyMask
        val initialLayout = TradingSceneMath.computeV9StageLayout(
            series = initialState.klineSeries[activeSlot.symbol],
            mode = initialMode,
            activeSlotIndex = activeSlot.slotIndex,
            liveFallbackPrice = liveFallbackPrice,
        )

        // 1. Initialize V9/V10 ECS Stage FIRST so `worldPlacedRoot` is mounted, then parent ALL HUD panels rigidly to it!
        stageController.initialize(content, initialState)
        audioController.initialize(content)
        audioController.startBgm()

        // 2. Sleek Native Material.Regular Foreground Bar (moves rigidly with worldPlacedRoot!)
        attachments.entity(PANEL_TRADING_CONTROL)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.0f, 1.176f, -1.00f)
                eulerAngles = EulerAngles(-12f, 0f, 0f)
                scaleVector = Vector3(0.74f, 0.74f, 0.74f)
            }
            stageController.attachHudPanel(panel)
        }

        // 3. Frameless Top Live Telemetry Header
        attachments.entity(PANEL_V9_HEADER)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(
                    initialLayout.headerPos.x,
                    initialLayout.headerPos.y,
                    initialLayout.headerPos.z,
                )
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(0.92f, 0.92f, 0.92f)
            }
            panel.enabled = initialShow
            stageController.attachHudPanel(panel)
            headerEntity = panel
        }

        // 4. Frameless Right-Edge 4-Level Price Axis + Dynamic Live Pill
        attachments.entity(PANEL_V9_PRICE_AXIS)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(
                    initialLayout.priceAxisPos.x,
                    initialLayout.priceAxisPos.y,
                    initialLayout.priceAxisPos.z,
                )
                eulerAngles = EulerAngles(0f, -6f, 0f)
                scaleVector = Vector3(0.96f, 0.96f, 0.96f)
            }
            panel.enabled = initialShow
            stageController.attachHudPanel(panel)
            priceAxisEntity = panel
        }

        // 5. Mode 1 (OBSIDIAN_SKYLINE) Left & Right 6-Tower Interactive Label Strips
        attachments.entity(PANEL_V9_SKYLINE_LEFT)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(-0.375f, 1.298f, -0.935f)
                eulerAngles = EulerAngles(-14f, 10f, 0f)
                scaleVector = Vector3(0.84f, 0.84f, 0.84f)
            }
            panel.enabled = initialShow && initialMode == HighTechMode.OBSIDIAN_SKYLINE
            stageController.attachHudPanel(panel)
            skylineLeftEntity = panel
        }
        attachments.entity(PANEL_V9_SKYLINE_RIGHT)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.375f, 1.298f, -0.935f)
                eulerAngles = EulerAngles(-14f, -10f, 0f)
                scaleVector = Vector3(0.84f, 0.84f, 0.84f)
            }
            panel.enabled = initialShow && initialMode == HighTechMode.OBSIDIAN_SKYLINE
            stageController.attachHudPanel(panel)
            skylineRightEntity = panel
        }

        // 6. Mode 2 (VOLUMETRIC_CONSOLE) 35° Angled Front Bezel 12-Tile Ticker Strip
        attachments.entity(PANEL_V9_CONSOLE_BEZEL)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.0f, 1.314f, -0.918f)
                eulerAngles = EulerAngles(-35f, 0f, 0f)
                scaleVector = Vector3(0.92f, 0.92f, 0.92f)
            }
            panel.enabled = initialShow && initialMode == HighTechMode.VOLUMETRIC_CONSOLE
            stageController.attachHudPanel(panel)
            consoleBezelEntity = panel
        }

        // 7. Mode 3 (HOLOGRAPHIC_OBSERVATORY) Tilted +16° 3×4 Smoked-Sapphire Crystal Deck Matrix
        attachments.entity(PANEL_V9_OBSERVATORY_DECK)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.0f, 1.324f, -1.016f)
                eulerAngles = EulerAngles(-74f, 0f, 0f)
                scaleVector = Vector3(0.90f, 0.90f, 0.90f)
            }
            panel.enabled = initialShow && initialMode == HighTechMode.HOLOGRAPHIC_OBSERVATORY
            stageController.attachHudPanel(panel)
            observatoryDeckEntity = panel
        }
    }
}

private fun fallbackSlot(
    slotIndex: Int,
    symbol: String,
    displayName: String,
    marketTag: String,
): VaultSlabState = VaultSlabState(
    slotIndex = slotIndex,
    symbol = symbol,
    displayName = displayName,
    marketTag = marketTag,
    price = 0.0,
    change24hPct = 0.0,
    liveSource = LiveFeedSource.SIMULATED,
    isPulledOut = true,
)

private const val PANEL_TRADING_CONTROL = "holodesk_v9_control_bar"
private const val PANEL_V9_HEADER = "holodesk_v9_top_live_header"
private const val PANEL_V9_PRICE_AXIS = "holodesk_v9_right_price_axis"
private const val PANEL_V9_SKYLINE_LEFT = "holodesk_v9_skyline_left_labels"
private const val PANEL_V9_SKYLINE_RIGHT = "holodesk_v9_skyline_right_labels"
private const val PANEL_V9_CONSOLE_BEZEL = "holodesk_v9_console_bezel_strip"
private const val PANEL_V9_OBSERVATORY_DECK = "holodesk_v9_observatory_deck_matrix"
