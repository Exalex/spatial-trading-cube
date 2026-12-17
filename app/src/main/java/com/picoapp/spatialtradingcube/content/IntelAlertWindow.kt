package com.picoapp.spatialtradingcube.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_ZH
import com.picoapp.spatialtradingcube.contract.SpatialContainerIds
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.core.TradingStoreRegistry
import com.picoapp.spatialtradingcube.ui.SpatialMonoFamily
import com.picoapp.spatialtradingcube.ui.TradingColors
import com.picoapp.spatialtradingcube.ui.formatMarketPrice
import com.picoapp.spatialtradingcube.ui.shortTickerLabel
import java.util.Locale

private val IntelDarkCard = Color(0xEB0A0F18)
private val IntelEmerald = Color(0xFF2EE59D)
private val IntelRuby = Color(0xFFFF6B81)
private val IntelGold = Color(0xFFF5B041)
private val IntelCyan = Color(0xFF38BDF8)
private val IntelLight = Color(0xFFF8FAFC)
private val IntelSilver = Color(0xFFCBD5E1)

/**
 * V10 Independent AI Technical Attribution & Breakout Price Alert Window (`Form.Planar`).
 *
 * Displays real-time RSI(14), MA5/MA20 crossover structure, 20-bar support/resistance, VPVR POC,
 * volume spike ratio, 3 factual Chinese attribution bullets, quick ±1% breakout alert buttons,
 * a 10-second amber-halo + spatial chime breakout demo trigger, and active alert rule management.
 */
@Composable
fun IntelAlertWindow() {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val store = remember(context) { TradingStoreRegistry.get(context) }
    val state by store.state.collectAsState()

    val slot = state.activeSlot()
    val symbol = slot?.symbol ?: "BTC-USDT"
    val marketTag = slot?.marketTag ?: "CRYPTO"
    val report = state.technicalSignals[symbol]
    val symbolRules = state.alertRules.filter { it.symbol == symbol }.takeLast(3)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Header + Close
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${shortTickerLabel(symbol)} · 技术结构与异动预警",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TradingColors.InkPrimary,
                    maxLines = 1,
                )
                Text(
                    text = "周期 ${state.selectedTimeframe.labelZh} · 实时 60 根 K 线统计",
                    fontSize = 11.5.sp,
                    color = TradingColors.InkSecondary,
                    maxLines = 1,
                )
            }

            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(TradingColors.SubtleChipFill)
                    .border(0.8.dp, TradingColors.SubtleChipBorder, RoundedCornerShape(10.dp))
                    .spatialHoverEffect()
                    .clickable(role = Role.Button) {
                        store.dispatch(TradingAction.SetIntelWindowOpen(false))
                        runCatching {
                            navigator.closeWindowContainer(SpatialContainerIds.INTEL_ALERT_WINDOW, "intel")
                        }
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "收起",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = TradingColors.InkPrimary,
                )
            }
        }

        // 2. Technical Metrics Dark Obsidian Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(IntelDarkCard)
                .border(1.dp, Color(0x44CBD5E1), RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = report?.trendBadgeZh ?: "多周期结构统计中",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = IntelGold,
                )
                Text(
                    text = report?.maCrossSignalZh ?: "MA5/MA20 观察",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = IntelCyan,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricCell(
                    label = "RSI(14)",
                    value = String.format(Locale.US, "%.1f", report?.rsi14 ?: 50.0),
                    valueColor = when {
                        (report?.rsi14 ?: 50.0) >= 70.0 -> IntelRuby
                        (report?.rsi14 ?: 50.0) <= 30.0 -> IntelEmerald
                        else -> IntelLight
                    },
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = "量能倍数",
                    value = String.format(Locale.US, "%.2fx", report?.volumeSpikeRatio ?: 1.0),
                    valueColor = if ((report?.volumeSpikeRatio ?: 1.0) >= 1.8) IntelGold else IntelLight,
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = "VPVR POC",
                    value = formatMarketPrice(report?.pocPrice ?: slot?.price, marketTag),
                    valueColor = IntelCyan,
                    modifier = Modifier.weight(1.2f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricCell(
                    label = "20根支撑",
                    value = formatMarketPrice(report?.supportPrice, marketTag),
                    valueColor = IntelEmerald,
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = "20根阻力",
                    value = formatMarketPrice(report?.resistancePrice, marketTag),
                    valueColor = IntelRuby,
                    modifier = Modifier.weight(1f),
                )
            }

            // 3 Factual Attribution Bullets
            val bullets = state.activeBrief?.takeIf { it.symbol == symbol }?.bullets
                ?: report?.summaryBullets
                ?: listOf("正在同步实时 K 线结构指标…")
            bullets.take(3).forEach { bullet ->
                Text(
                    text = "• $bullet",
                    fontSize = 11.5.sp,
                    color = IntelSilver,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 3. Quick Price Breakout Alert & Demo Pulse Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IntelPillBtn(
                label = "+1% 突破线",
                bg = Color(0xFF0A3327),
                border = IntelEmerald,
                textColor = IntelEmerald,
                modifier = Modifier.weight(1f),
                onClick = { store.dispatch(TradingAction.AddQuickPriceAlert(symbol, 0.01)) },
            )
            IntelPillBtn(
                label = "-1% 跌破线",
                bg = Color(0xFF380D18),
                border = IntelRuby,
                textColor = IntelRuby,
                modifier = Modifier.weight(1f),
                onClick = { store.dispatch(TradingAction.AddQuickPriceAlert(symbol, -0.01)) },
            )
            IntelPillBtn(
                label = "演练光环+音效",
                bg = Color(0xFF3B2508),
                border = IntelGold,
                textColor = IntelGold,
                modifier = Modifier.weight(1.2f),
                onClick = { store.dispatch(TradingAction.TriggerSymbolBreakoutDemo(symbol)) },
            )
        }

        // 4. Active Rules for Current Symbol
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "已设预警线 (${symbolRules.size})",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = TradingColors.InkSecondary,
            )
            if (symbolRules.isEmpty()) {
                Text(
                    text = "点击上方「+1% / -1%」为 ${shortTickerLabel(symbol)} 快速添加空间突破预警线",
                    fontSize = 11.5.sp,
                    color = TradingColors.InkMuted,
                )
            } else {
                symbolRules.forEach { rule ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(IntelDarkCard)
                            .border(0.7.dp, Color(0x3894A3B8), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${rule.label.ifBlank { rule.triggerType.name }} · ${formatMarketPrice(rule.targetValue, marketTag)}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = SpatialMonoFamily,
                            color = IntelLight,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x44FF6B81))
                                .spatialHoverEffect()
                                .clickable(role = Role.Button) {
                                    store.dispatch(TradingAction.RemoveLaserAlert(rule.ruleId))
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "删除",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = IntelRuby,
                            )
                        }
                    }
                }
            }
        }

        // 5. Mandatory Compliance Footer
        Text(
            text = COMPLIANCE_DISCLAIMER_ZH,
            fontSize = 10.5.sp,
            color = TradingColors.InkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x66172030))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = IntelSilver,
            maxLines = 1,
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = SpatialMonoFamily,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun IntelPillBtn(
    label: String,
    bg: Color,
    border: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
