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
import com.picoapp.spatialtradingcube.core.TradingStoreRegistry
import com.picoapp.spatialtradingcube.platform.LaunchDemoConfig
import com.picoapp.spatialtradingcube.scene.TradingSceneMath
import com.picoapp.spatialtradingcube.scene.TradingStageController
import com.picoapp.spatialtradingcube.ui.TradingControlPanel
import com.picoapp.spatialtradingcube.ui.V12Cn2006LedBigBoard
import com.picoapp.spatialtradingcube.ui.V9RightPriceAxis
import com.picoapp.spatialtradingcube.ui.V9TopLiveHeader
import kotlinx.coroutines.launch

private val NativeOrnamentPillStyle = AttachmentPanelStyle(
    backgroundMaterial = Material.Regular,
    cornerRadius = 38.dp,
    highlight = MaterialHighlight.Automatic,
)

private val FramelessHudStyle = AttachmentPanelStyle(
    backgroundMaterial = Material.None,
    cornerRadius = 0.dp,
    highlight = MaterialHighlight.Hidden,
)

/**
 * V12 Photorealistic ~2006 Chinese Securities Brokerage Hall (Full Space, on-demand):
 * - Far Layer (`z = -3.48m`): Wall-mounted 18-symbol pitch-black red/green LED Big Board fitted flush
 *   inside the brushed-aluminum hall housing; every row is gaze-clickable to project its 3D K-line forward.
 * - Mid Foreground Layer (`y = 1.15m, z = -1.26m`): Low-hovering 44-candle Red-Up/Green-Down 3D K-line
 *   with compact black LED header & 4-level right price axis, leaving 100% of the Big Board unobstructed.
 * - Near Hand Layer (`y = 0.87m, z = -0.84m`): Sleek native PICO OS 6 Material.Regular ornament control bar
 *   (`营业部大厅 / 前排看盘座 / 夜间大屏 / 切标的 / 归位 / 多窗口`).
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

    var ledBigBoardEntity by remember { mutableStateOf<Entity?>(null) }
    var headerEntity by remember { mutableStateOf<Entity?>(null) }
    var priceAxisEntity by remember { mutableStateOf<Entity?>(null) }

    LaunchedEffect(upperLimbManager) {
        runCatching {
            upperLimbManager.setUpperLimbRenderMode(UpperLimbRenderMode.Visible)
        }
    }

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

    val activeSlot = state.activeSlot() ?: fallbackSlot(0, "000001.SH", "上证指数", "CN")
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
            AttachmentPanel(id = PANEL_CN2006_LED_BIG_BOARD, style = FramelessHudStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V12Cn2006LedBigBoard(
                        slots = state.vaultSlots,
                        activeSlotIndex = activeSlot.slotIndex,
                        onSelectSlot = { idx -> store.dispatch(TradingAction.SelectSlot(idx)) },
                    )
                }
            }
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
        },
        update = { _, _ ->
            stageController.syncState(state)
            audioController.syncState(state)

            val showHud = !state.privacyMask
            ledBigBoardEntity?.enabled = showHud
            headerEntity?.enabled = showHud
            priceAxisEntity?.enabled = showHud
        },
    ) { content, attachments ->
        val initialState = store.state.value
        val initialShow = !initialState.privacyMask

        // 1. Initialize V12 CN2006 Brokerage Hall ECS Stage first
        stageController.initialize(content, initialState)
        audioController.initialize(content)
        audioController.startBgm()

        // 2. Giant Wall-Mounted Black LED Big Board flush inside the elevated 5.20m x 1.58m brushed-aluminum frame!
        // 1920dp x 560dp at scale 2.593 -> ~4.98m x 1.45m, centered at y = 2.60m on front wall (z = -3.44m)
        attachments.entity(PANEL_CN2006_LED_BIG_BOARD)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.0f, 2.60f, -3.44f)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(2.593f, 2.593f, 1.0f)
            }
            panel.enabled = initialShow
            stageController.attachStaticWorldPanel(panel)
            ledBigBoardEntity = panel
        }

        // 3. Sleek Native Material.Regular Foreground Control Bar (low hand-height, never blocks K-line or LED wall)
        attachments.entity(PANEL_TRADING_CONTROL)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.0f, 0.86f, -0.88f)
                eulerAngles = EulerAngles(-20f, 0f, 0f)
                scaleVector = Vector3(0.56f, 0.56f, 0.56f)
            }
            stageController.attachStaticWorldPanel(panel)
        }

        // 4. Compact Black-LED Telemetry Header hovering right above the low 3D K-line cluster
        attachments.entity(PANEL_V9_HEADER)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.0f, 1.31f, -1.36f)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(0.60f, 0.60f, 0.60f)
            }
            panel.enabled = initialShow
            stageController.attachHudPanel(panel)
            headerEntity = panel
        }

        // 5. Compact 4-Level Price Axis hugging right edge of the low 3D K-line cluster
        attachments.entity(PANEL_V9_PRICE_AXIS)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.335f, 1.125f, -1.36f)
                eulerAngles = EulerAngles(0f, -6f, 0f)
                scaleVector = Vector3(0.64f, 0.64f, 0.64f)
            }
            panel.enabled = initialShow
            stageController.attachHudPanel(panel)
            priceAxisEntity = panel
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

private const val PANEL_CN2006_LED_BIG_BOARD = "holodesk_v12_cn2006_led_big_board"
private const val PANEL_TRADING_CONTROL = "holodesk_v9_control_bar"
private const val PANEL_V9_HEADER = "holodesk_v9_top_live_header"
private const val PANEL_V9_PRICE_AXIS = "holodesk_v9_right_price_axis"
