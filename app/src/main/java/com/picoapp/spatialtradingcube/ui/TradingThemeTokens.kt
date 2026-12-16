package com.picoapp.spatialtradingcube.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import java.util.Locale
import kotlin.math.abs

/**
 * V5 Institutional Luxury Palette & `pico-spatial-craft` Native Glass Tokens.
 *
 * Dual-surface craft:
 * 1. Native `Material.Regular` Ornament Dock / Whisper Banner -> Daytime high-contrast deep
 *    charcoal `#141824` ink & solid dark-obsidian active CTA pills (`height >= 64.dp`, `spatialHoverEffect()`).
 * 2. 3-Layer Titanium-Glass K-Line Monoliths -> 90% Architectural Smoked Graphite Glass
 *    (`#0B1018` -> `#0D131D`, hairline `#38E2E8F0` silver-platinum Fresnel edge) + 10% TradingView Pro
 *    muted institutional signal colors (`#26A69A` Teal / `#EF5350` Coral / `#E5C07B` Champagne Gold).
 */
object TradingColors {
    // --- Native Material.Regular Ornament Surface (Daytime High-Contrast Ink) ---
    val InkPrimary = Color(0xFF141824)
    val InkSecondary = Color(0xFF3E485C)
    val InkMuted = Color(0xFF566278)

    val ActiveCtaSurface = Color(0xFF121824)
    val ActiveCtaAmberSurface = Color(0xFF6B3E00)
    val OnDarkSurface = Color(0xFFF1F5F9)

    val SubtleChipFill = Color(0x20141824)
    val SubtleChipBorder = Color(0x3A141824)

    val DeepEmerald = Color(0xFF0E6B5D)
    val DeepEmeraldBg = Color(0x220E6B5D)
    val DeepAmber = Color(0xFF8A5A12)
    val DeepAmberBg = Color(0x248A5A12)
    val DeepCrimson = Color(0xFFB32D3A)
    val DeepCrimsonBg = Color(0x22B32D3A)
    val DeepSapphire = Color(0xFF1E4E79)
    val DeepSapphireBg = Color(0x221E4E79)

    val SparklineAmber = Color(0xFFD99B38)
    val SparklineAmberGlow = Color(0x4DE5C07B)

    // --- V5 Institutional Smoked-Glass K-Line Monolith Palette (90% Smoked Glass / 10% Muted Signal) ---
    val MonolithGlassTop = Color(0xC20B1018)
    val MonolithGlassBottom = Color(0xD60D131D)
    val MonolithBorderPlatinum = Color(0x42E2E8F0)
    val MonolithSpecularTop = Color(0x70F1F5F9)
    val MonolithGridHairline = Color(0x16FFFFFF)

    val MonolithTextPrimary = Color(0xFFF1F5F9)   // Anti-glare off-white (never pure #FFFFFF)
    val MonolithTextSilver = Color(0xFF94A3B8)    // Cool silver axis ticks & secondary labels
    val MonolithTextMuted = Color(0xFF64748B)

    // TradingView Pro Refined Institutional Signal Colors (ZERO garish neon green/red)
    val TealBull = Color(0xFF26A69A)
    val TealBullBg = Color(0x2E26A69A)
    val CoralBear = Color(0xFFEF5350)
    val CoralBearBg = Color(0x2EEF5350)

    val Ma5Gold = Color(0xFFE5C07B)       // Champagne Gold
    val Ma10Silver = Color(0xFF94A3B8)    // Cool Silver
    val Ma20Lavender = Color(0xFFA78BFA)  // Muted Lavender

    val VolTeal = Color(0x3D26A69A)       // 24% alpha translucent volume bar
    val VolCoral = Color(0x3DEF5350)      // 24% alpha translucent volume bar
}

/**
 * `eye_hand`-compliant PICO OS 6 Spatial Ornament Pill Button (`height >= 64.dp`, `spatialHoverEffect()`).
 */
@Composable
fun VaultOrnamentPill(
    label: String,
    active: Boolean = false,
    accentSurface: Color = TradingColors.ActiveCtaSurface,
    height: Dp = 64.dp,
    fontSize: TextUnit = 16.sp,
    horizontalPadding: Dp = 16.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(32.dp)
    val bgColor = if (active) accentSurface else TradingColors.SubtleChipFill
    val borderColor = if (active) accentSurface else TradingColors.SubtleChipBorder
    val textColor = if (active) TradingColors.OnDarkSurface else TradingColors.InkPrimary

    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(bgColor)
            .border(width = if (active) 1.5.dp else 1.dp, color = borderColor, shape = shape)
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Monospace tabular price formatter preventing jitter on live updates */
fun formatSpatialPrice(price: Double?): String {
    if (price == null || !price.isFinite()) return "--"
    return when {
        price >= 1000.0 -> String.format(Locale.US, "%,.2f", price)
        price >= 10.0 -> String.format(Locale.US, "%.2f", price)
        else -> String.format(Locale.US, "%.4f", price)
    }
}

/** Currency-aware price formatter for Crypto / US / HK / CN assets */
fun formatMarketPrice(price: Double?, marketTag: String): String {
    if (price == null || !price.isFinite()) return "--"
    val prefix = when (marketTag.uppercase()) {
        "HK" -> "HK$"
        "CN" -> "¥"
        else -> "$"
    }
    return "$prefix${formatSpatialPrice(price)}"
}

/** Compact volume formatter (e.g. 1.24M, 428.5K) */
fun formatCompactVolume(vol: Double): String {
    if (!vol.isFinite() || vol <= 0.0) return "--"
    val a = abs(vol)
    return when {
        a >= 1_000_000_000.0 -> String.format(Locale.US, "%.2fB", a / 1_000_000_000.0)
        a >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", a / 1_000_000.0)
        a >= 1_000.0 -> String.format(Locale.US, "%.1fK", a / 1_000.0)
        else -> String.format(Locale.US, "%.1f", a)
    }
}

/** Shared monospace font family for tabular numeric readouts */
val SpatialMonoFamily: FontFamily = FontFamily.Monospace
