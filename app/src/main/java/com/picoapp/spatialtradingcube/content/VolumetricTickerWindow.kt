package com.picoapp.spatialtradingcube.content

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.AttachmentPanelStyle
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.MaterialHighlight
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.LiveFeedSource
import com.picoapp.spatialtradingcube.contract.SpatialContainerIds
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.V9StageLayout
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.contract.Vec3
import com.picoapp.spatialtradingcube.core.TradingStoreRegistry
import com.picoapp.spatialtradingcube.scene.VolumetricTickerController
import com.picoapp.spatialtradingcube.ui.V9RightPriceAxis
import com.picoapp.spatialtradingcube.ui.V9TopLiveHeader

private val VolumetricFramelessStyle = AttachmentPanelStyle(
    backgroundMaterial = Material.None,
    cornerRadius = 0.dp,
    highlight = MaterialHighlight.Hidden,
)

/**
 * V10 Standalone Shared Space 3D Volumetric K-Line Window (`Form.Volumetric`).
 *
 * Each spawned instance renders ONE ticker's open-air 3D K-line sculpture (centered at local `(0,0,0)`)
 * inside a native PICO OS 6 `Form.Volumetric` container with native system grab bar, `WorldScale.Dynamic`,
 * and `VolumeAlignment.Tilted` — allowing users to arrange 1 to 4 live 3D K-line sculptures side-by-side
 * overhead or along room walls without ever blocking their main 0° workspace.
 */
@Composable
fun VolumetricTickerWindow(bundle: Bundle) {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val symbol = remember(bundle) {
        bundle.getString(SpatialContainerIds.EXTRA_SYMBOL)?.takeIf { it.isNotBlank() } ?: "BTC-USDT"
    }

    val store = remember(context) { TradingStoreRegistry.get(context) }
    val state by store.state.collectAsState()
    val controller = remember(symbol, store) { VolumetricTickerController(symbol, store::dispatch) }

    LaunchedEffect(symbol) {
        controller.setSymbol(symbol)
    }

    DisposableEffect(controller) {
        onDispose {
            controller.dispose()
        }
    }

    val slot = state.vaultSlots.firstOrNull { it.symbol == symbol }
        ?: VaultSlabState(
            slotIndex = 0,
            symbol = symbol,
            displayName = symbol,
            marketTag = if (symbol.endsWith("-USDT")) "CRYPTO" else "US",
            price = 0.0,
            change24hPct = 0.0,
            liveSource = LiveFeedSource.SIMULATED,
        )
    val series = state.klineSeries[symbol]
    val bars = series?.bars?.takeLast(44).orEmpty()
    val livePrice = if (slot.price > 0.0) slot.price else bars.lastOrNull()?.close ?: 0.0
    val liveSource = series?.liveSource ?: slot.liveSource

    val highPrice = bars.maxOfOrNull { it.high } ?: (livePrice * 1.02)
    val lowPrice = bars.minOfOrNull { it.low } ?: (livePrice * 0.98)
    val span = (highPrice - lowPrice).coerceAtLeast(1e-6)
    val liveNormY = ((livePrice - lowPrice) / span).toFloat().coerceIn(0.05f, 0.95f)
    val axisLayout = V9StageLayout(
        headerPos = Vec3(0f, 0.185f, 0.02f),
        priceAxisPos = Vec3(0.292f, 0.025f, 0.01f),
        highPrice = highPrice,
        midHighPrice = lowPrice + span * 0.67,
        midLowPrice = lowPrice + span * 0.33,
        lowPrice = lowPrice,
        livePrice = livePrice,
        livePriceNormY = liveNormY,
        activeDeckCol = 0,
        activeDeckRow = 0,
    )

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel(id = VOL_PANEL_HEADER, style = VolumetricFramelessStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V9TopLiveHeader(
                        slot = slot,
                        livePrice = livePrice,
                        liveSource = liveSource,
                    )
                }
            }
            AttachmentPanel(id = VOL_PANEL_PRICE_AXIS, style = VolumetricFramelessStyle) {
                Box(modifier = Modifier.background(Color.Transparent)) {
                    V9RightPriceAxis(
                        layout = axisLayout,
                        marketTag = slot.marketTag,
                        isUp = slot.change24hPct >= 0.0,
                        mode = HighTechMode.HOLOGRAPHIC_OBSERVATORY,
                    )
                }
            }
            AttachmentPanel(id = VOL_PANEL_QUICK_ACTIONS, style = VolumetricFramelessStyle) {
                VolumetricQuickActionBar(
                    timeframeLabel = state.selectedTimeframe.labelZh,
                    onQuickAlert = {
                        store.dispatch(TradingAction.AddQuickPriceAlert(symbol, pctOffset = 0.01))
                        store.dispatch(TradingAction.TriggerSymbolBreakoutDemo(symbol))
                    },
                    onClose = {
                        store.dispatch(TradingAction.CloseVolumetricWindow(symbol))
                        runCatching {
                            navigator.closeWindowContainer(SpatialContainerIds.VOLUMETRIC_TICKER, symbol)
                        }
                    },
                )
            }
        },
        update = { _, _ ->
            controller.syncState(state)
        },
    ) { content, attachments ->
        attachments.entity(VOL_PANEL_HEADER)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.0f, 0.178f, 0.022f)
                eulerAngles = EulerAngles(0f, 0f, 0f)
                scaleVector = Vector3(0.78f, 0.78f, 0.78f)
            }
            content.addEntity(panel)
        }

        attachments.entity(VOL_PANEL_PRICE_AXIS)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.285f, 0.022f, 0.012f)
                eulerAngles = EulerAngles(0f, -6f, 0f)
                scaleVector = Vector3(0.76f, 0.76f, 0.76f)
            }
            content.addEntity(panel)
        }

        attachments.entity(VOL_PANEL_QUICK_ACTIONS)?.let { panel ->
            panel.components.get<TransformComponent>()?.apply {
                position = Vector3(0.0f, -0.188f, 0.048f)
                eulerAngles = EulerAngles(-10f, 0f, 0f)
                scaleVector = Vector3(0.78f, 0.78f, 0.78f)
            }
            content.addEntity(panel)
        }

        controller.initialize(content, store.state.value)
    }
}

@Composable
private fun VolumetricQuickActionBar(
    timeframeLabel: String,
    onQuickAlert: () -> Unit,
    onClose: () -> Unit,
) {
    val pillShape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .background(Color.Transparent)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .height(34.dp)
                .clip(pillShape)
                .background(Color(0xD80A111D))
                .border(0.8.dp, Color(0x6638BDF8), pillShape)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = timeframeLabel,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF38BDF8),
                maxLines = 1,
            )
        }

        Box(
            modifier = Modifier
                .height(34.dp)
                .clip(pillShape)
                .background(Color(0xE0261907))
                .border(1.dp, Color(0xCCF5B041), pillShape)
                .spatialHoverEffect()
                .clickable(role = Role.Button, onClick = onQuickAlert)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "+1% 突破预警",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF5B041),
                maxLines = 1,
            )
        }

        Box(
            modifier = Modifier
                .height(34.dp)
                .clip(pillShape)
                .background(Color(0xE02A0C14))
                .border(1.dp, Color(0xCCFF6B81), pillShape)
                .spatialHoverEffect()
                .clickable(role = Role.Button, onClick = onClose)
                .padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "× 关闭",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFF6B81),
                maxLines = 1,
            )
        }
    }
}

private const val VOL_PANEL_HEADER = "v10_vol_header"
private const val VOL_PANEL_PRICE_AXIS = "v10_vol_price_axis"
private const val VOL_PANEL_QUICK_ACTIONS = "v10_vol_quick_actions"
