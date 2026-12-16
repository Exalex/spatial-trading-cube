package com.picoapp.spatialtradingcube.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.picoapp.spatialtradingcube.contract.AIAnomalyBrief
import com.picoapp.spatialtradingcube.contract.COMPLIANCE_DISCLAIMER_ZH
import com.picoapp.spatialtradingcube.contract.OrderBookSnapshot3D

/**
 * V4 Restraint Top-Center Whisper Banner (`540.dp × 118.dp`).
 *
 * ONLY enabled via ECS `panelEntity.enabled` when an anomaly brief is actively triggered
 * (NEVER a permanent side rectangle blocking the room!). Mounted cleanly at top-center
 * (`y = 1.88m, z = -1.16m`) on native PICO OS 6 `Material.Regular` frosted glass with
 * deep charcoal ink (`#141824`), compact Canvas sparkline, 1-line catalyst, dismiss button,
 * and mandatory read-only disclaimer.
 */
@Composable
fun AIAnomalyCardPanel(
    brief: AIAnomalyBrief?,
    snapshot: OrderBookSnapshot3D?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sparkPoints = buildWhisperSparkline(snapshot, brief?.sentimentScore ?: 0.6f)

    Box(
        modifier = modifier
            .width(600.dp)
            .height(118.dp)
            .background(Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (brief == null) {
            Text(
                text = "AI 异动雷达待命中",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = TradingColors.InkMuted,
            )
            return@Box
        }

        val primaryBullet = brief.bullets.firstOrNull()
            ?.replace(Regex("^【[^】]+】\\s*"), "")
            ?.trim()
            .orEmpty()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Compact Amber Breakout Sparkline Canvas
            Box(
                modifier = Modifier
                    .width(104.dp)
                    .height(74.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x1E141824))
                    .border(1.dp, TradingColors.DeepAmber.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                WhisperSparklineCanvas(
                    points = sparkPoints,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Center: Concise Headline + 1-Line Catalyst + Micro Compliance Disclaimer
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(TradingColors.DeepAmberBg)
                            .border(1.dp, TradingColors.DeepAmber.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "⚡ AI 异动 · ${brief.symbol.substringBefore("-")}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = TradingColors.DeepAmber,
                        )
                    }
                    Text(
                        text = brief.headline,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = TradingColors.InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = primaryBullet,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TradingColors.InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = COMPLIANCE_DISCLAIMER_ZH,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = TradingColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Right: Clean eye_hand Dismiss Pill
            Box(
                modifier = Modifier
                    .height(64.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(TradingColors.ActiveCtaSurface)
                    .spatialHoverEffect()
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "收起",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TradingColors.OnDarkSurface,
                )
            }
        }
    }
}

private fun buildWhisperSparkline(
    snapshot: OrderBookSnapshot3D?,
    sentimentScore: Float,
): List<Float> {
    val candles = snapshot?.candles.orEmpty()
    if (candles.size >= 6) {
        val recent = candles.takeLast(12).map { it.close }
        val minP = recent.minOrNull() ?: 0.0
        val maxP = recent.maxOrNull() ?: 1.0
        val span = (maxP - minP).coerceAtLeast(1e-6)
        val norm = recent.map { ((it - minP) / span).toFloat().coerceIn(0.14f, 0.88f) }
        val tail = if (sentimentScore >= 0f) 0.94f else 0.14f
        return norm.dropLast(1) + tail
    }
    return listOf(0.22f, 0.30f, 0.26f, 0.38f, 0.34f, 0.48f, 0.44f, 0.62f, 0.58f, 0.78f, 0.94f)
}

@Composable
private fun WhisperSparklineCanvas(
    points: List<Float>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 4f || h <= 4f || points.size < 2) return@Canvas

        val coords = points.mapIndexed { idx, v ->
            val x = w * (idx.toFloat() / (points.size - 1).toFloat())
            val y = h * (0.90f - v.coerceIn(0.08f, 0.95f) * 0.80f)
            Offset(x, y)
        }

        val area = Path().apply {
            moveTo(coords.first().x, h)
            coords.forEach { lineTo(it.x, it.y) }
            lineTo(coords.last().x, h)
            close()
        }
        drawPath(
            path = area,
            brush = Brush.verticalGradient(
                colors = listOf(TradingColors.SparklineAmberGlow, Color.Transparent),
                startY = 0f,
                endY = h,
            ),
        )

        val line = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
        }
        drawPath(
            path = line,
            color = TradingColors.SparklineAmber,
            style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        val end = coords.last()
        drawCircle(color = TradingColors.SparklineAmberGlow, radius = 6.5f, center = end)
        drawCircle(color = TradingColors.DeepAmber, radius = 3.0f, center = end)
    }
}
