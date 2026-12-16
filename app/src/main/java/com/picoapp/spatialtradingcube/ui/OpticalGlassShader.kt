package com.picoapp.spatialtradingcube.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * V7 4-Theme Android 15 AGSL `RuntimeShader` Optical Liquid-Glass.
 *
 * Strictly obeys ALL 3 `pico-spatial-craft` Anti-Black-Block Iron Rules:
 * 1. Premultiplied Alpha output: `return half4(col * alpha, alpha);`
 * 2. Single remembered `RuntimeShader` + single cached `ShaderBrush` inside `drawWithCache`
 *    (ONLY float uniforms update per frame; zero per-frame ShaderBrush allocation).
 * 3. Used strictly on fixed-size `AttachmentPanel`s (`540.dp × 340.dp`, visibility toggled via
 *    ECS `panelEntity.enabled` — never collapsed to `0×0`).
 *
 * Theme Modes (`iThemeMode`):
 * - `0.0` (`TITANIUM_VAULT`): Rich smoked sapphire-obsidian glass (`alpha 0.85–0.95`) that fully masks
 *   rear titanium cooling ribs while preserving specular optical sheen & metallic bevel reflections.
 * - `1.0` (`FRAMELESS_STRATA`): Ultra-clear frameless architectural glass (`alpha 0.35–0.47`) with
 *   luminous `1.2px` ice-platinum Fresnel edge & whisper-light skylight sheen.
 * - `2.0` (`CRYSTAL_STRATUM`): Ultra-translucent glacial crystal face (`alpha 0.22–0.38`, subtle
 *   header scrim `0.54` only in top `17%` for price readability) so 8cm deep interior 3D geological
 *   ridges & champagne-gold POC vein shine straight through the 60-candle K-line!
 * - `3.0` (`MARKET_ASTROLABE`): Warm smoked dark-platinum astronomical glass (`alpha 0.46–0.62`)
 *   with circular champagne-gold horology corner arcs & warm specular sweep.
 */
private const val OPTICAL_LIQUID_GLASS_AGSL: String = """
    uniform float2 iResolution;
    uniform float iTime;
    uniform float iCornerRadius;
    uniform float3 iAccent;
    uniform float iThemeMode;

    float sdRoundBox(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + float2(r, r);
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    float hashGrain(float2 p) {
        float3 p3 = fract(float3(p.xyx) * 0.1031);
        p3 += dot(p3, p3.yzx + 33.33);
        return fract((p3.x + p3.y) * p3.z);
    }

    half4 main(float2 fragCoord) {
        float2 halfSize = iResolution * 0.5;
        float2 p = fragCoord - halfSize;
        float2 b = max(halfSize - float2(1.5, 1.5), float2(8.0, 8.0));
        float r = min(iCornerRadius, min(b.x, b.y));
        float d = sdRoundBox(p, b, r);

        float inside = 1.0 - smoothstep(-1.2, 0.8, d);
        if (inside <= 0.001) {
            return half4(0.0, 0.0, 0.0, 0.0);
        }

        float2 uv = fragCoord / max(iResolution, float2(1.0, 1.0));
        float2 centered = uv - float2(0.5, 0.5);
        float edgeDist = abs(d);
        float rimHairline = exp(-edgeDist * 0.68);
        float rimInnerGlow = exp(-edgeDist * 0.085);
        float radialEdge = clamp(length(centered * float2(1.45, 1.55)), 0.0, 1.0);

        float diagCoord = uv.x * 0.78 + uv.y * 0.44;
        float sweepCenter = fract(iTime * 0.065) * 2.1 - 0.55;
        float sheenBand = exp(-pow((diagCoord - sweepCenter) * 6.8, 2.0));
        float secondarySheen = exp(-pow((diagCoord - (sweepCenter - 0.18)) * 14.0, 2.0)) * 0.45;
        float grain = (hashGrain(fragCoord) - 0.5) * 0.024;
        float topLeftWeight = clamp((1.0 - uv.x) * 0.65 + (1.0 - uv.y) * 0.75, 0.0, 1.0);
        float botRightWeight = clamp(uv.x * 0.75 + uv.y * 0.65, 0.0, 1.0);

        float3 col = float3(0.03, 0.05, 0.08);
        float alpha = 0.60;

        if (iThemeMode < 0.5) {
            // === THEME 0: TITANIUM_VAULT (Exact Preserved V6 Smoked Sapphire-Obsidian Glass) ===
            float3 colTop = float3(0.036, 0.056, 0.094);
            float3 colBot = float3(0.020, 0.032, 0.056);
            col = mix(colTop, colBot, uv.y);

            float topLeftGlow = exp(-length((uv - float2(0.14, 0.06)) * float2(1.6, 2.2)) * 2.1);
            col += float3(0.10, 0.15, 0.22) * topLeftGlow * 0.55;
            col += float3(0.76, 0.86, 0.96) * (sheenBand * 0.082 + secondarySheen * 0.045);
            col += float3(grain, grain * 1.05, grain * 1.15);

            float3 platinumRim = float3(0.84, 0.90, 0.98);
            float3 coolCaustic = mix(float3(0.18, 0.42, 0.62), iAccent, 0.52);
            float3 bevelColor = mix(coolCaustic, platinumRim, topLeftWeight);

            col += bevelColor * (rimHairline * 0.48 + rimInnerGlow * 0.065);
            col += iAccent * (botRightWeight * rimInnerGlow * 0.085);

            float topEdge = exp(-abs(fragCoord.y - 2.0) * 0.65) * smoothstep(0.05, 0.25, uv.x) * smoothstep(0.95, 0.75, uv.x);
            col += float3(0.88, 0.93, 1.0) * (topEdge * 0.28);

            // Rich smoked sapphire-obsidian opacity (0.85 center -> 0.95 rim) masks rear cooling ribs
            // cleanly when hosted on Material.None while keeping dark obsidian depth & crisp Fresnel rim
            alpha = (0.85 + 0.08 * radialEdge + 0.10 * rimHairline + 0.03 * sheenBand) * inside;
        } else if (iThemeMode < 1.5) {
            // === THEME 1: FRAMELESS_STRATA (Ultra-Clear Borderless Architectural Glass) ===
            float3 colTop = float3(0.032, 0.052, 0.082);
            float3 colBot = float3(0.022, 0.036, 0.058);
            col = mix(colTop, colBot, uv.y);

            // Whisper-light cool skylight diagonal sheen
            col += float3(0.86, 0.93, 1.0) * (sheenBand * 0.075 + secondarySheen * 0.035);
            col += float3(grain * 0.75, grain * 0.85, grain * 0.95);

            // Luminous 1.2px ice-platinum Fresnel edge glow
            float3 icePlatinum = float3(0.88, 0.95, 1.0);
            col += icePlatinum * (rimHairline * 0.62 + rimInnerGlow * 0.055);
            col += iAccent * (botRightWeight * rimHairline * 0.26);

            // Soft top header band slightly deeper for crisp numeric contrast
            float headerMask = 1.0 - smoothstep(0.14, 0.22, uv.y);
            alpha = (0.36 + 0.09 * radialEdge + 0.12 * headerMask + 0.22 * rimHairline + 0.04 * sheenBand) * inside;
        } else if (iThemeMode < 2.5) {
            // === THEME 2: CRYSTAL_STRATUM (Ultra-Translucent Glacial Crystal Face over 8cm Interior Ridges) ===
            float3 colTop = float3(0.038, 0.068, 0.105);
            float3 colBot = float3(0.022, 0.046, 0.076);
            col = mix(colTop, colBot, uv.y);

            // Crisp glacial diamond-cut refraction glint
            col += float3(0.82, 0.95, 1.0) * (sheenBand * 0.095 + secondarySheen * 0.045);
            col += float3(grain * 0.65, grain * 0.80, grain * 0.95);

            float3 glacierRim = float3(0.78, 0.94, 1.0);
            col += glacierRim * (rimHairline * 0.56 + rimInnerGlow * 0.05);
            col += float3(0.90, 0.75, 0.46) * (botRightWeight * rimInnerGlow * 0.045);

            // Subtle dark scrim halo ONLY behind top telemetry header so prices stay 100% crisp
            // while plot interior stays ultra-clear (alpha ~0.24) exposing the 8cm 3D crystal mountains!
            float headerScrim = 1.0 - smoothstep(0.13, 0.20, uv.y);
            col = mix(col, float3(0.025, 0.042, 0.072), headerScrim * 0.65);

            alpha = (0.24 + 0.12 * radialEdge + 0.30 * headerScrim + 0.24 * rimHairline + 0.04 * sheenBand) * inside;
        } else {
            // === THEME 3: MARKET_ASTROLABE (Warm Smoked Dark-Platinum Astronomical Glass + Gold Horology Arcs) ===
            float3 colTop = float3(0.048, 0.044, 0.056);
            float3 colBot = float3(0.026, 0.026, 0.038);
            col = mix(colTop, colBot, uv.y);

            // Warm champagne-platinum diagonal specular sweep
            float3 champagne = float3(0.90, 0.76, 0.48);
            col += mix(float3(0.86, 0.88, 0.94), champagne, 0.42) * (sheenBand * 0.09 + secondarySheen * 0.04);
            col += float3(grain * 0.90, grain * 0.86, grain * 0.82);

            // Delicate circular champagne-gold horology corner arcs
            float2 cornerDist = abs(p) - (b - float2(34.0, 34.0));
            float cornerArcR = length(max(cornerDist, float2(0.0, 0.0)));
            float horologyRing = exp(-abs(cornerArcR - 22.0) * 0.95) * step(0.0, cornerDist.x) * step(0.0, cornerDist.y);
            float horologyTick = exp(-abs(cornerArcR - 14.0) * 1.15) * step(0.0, cornerDist.x) * step(0.0, cornerDist.y);
            col += champagne * (horologyRing * 0.62 + horologyTick * 0.32);

            // Platinum + warm champagne outer bevel
            float3 astroRim = mix(champagne, float3(0.86, 0.88, 0.95), topLeftWeight);
            col += astroRim * (rimHairline * 0.52 + rimInnerGlow * 0.06);
            col += iAccent * (botRightWeight * rimInnerGlow * 0.06);

            alpha = (0.47 + 0.13 * radialEdge + 0.20 * rimHairline + 0.12 * horologyRing + 0.04 * sheenBand) * inside;
        }

        alpha = clamp(alpha, 0.0, 0.95);

        // STRICT Premultiplied Alpha (pico-spatial-craft Anti-Black-Block Rule #1)
        return half4(col * alpha, alpha);
    }
"""

/** Monotonic frame clock driving the subtle AGSL optical Fresnel sheen */
@Composable
fun rememberOpticalGlassClock(): State<Float> {
    val timeSec = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val startNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                timeSec.floatValue = ((now - startNanos) / 1_000_000_000.0).toFloat()
            }
        }
    }
    return timeSec
}

/**
 * Applies a single cached Android 15 AGSL `RuntimeShader` optical liquid-glass backdrop
 * directly onto a fixed-size `AttachmentPanel` surface, adapting to all 4 V7 SpatialArtThemes.
 */
fun Modifier.opticalLiquidGlassBackground(
    timeSec: Float,
    isPositive: Boolean,
    cornerRadius: Dp = 18.dp,
    themeMode: Int = 0,
): Modifier = composed {
    val accent = if (isPositive) TradingColors.TealBull else TradingColors.CoralBear
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(OPTICAL_LIQUID_GLASS_AGSL) }.getOrNull()
        } else {
            null
        }
    }

    drawWithCache {
        val cornerPx = cornerRadius.toPx()
        val cachedBrush = shader?.let { ShaderBrush(it) }
        val fallbackTopAlpha = when (themeMode) {
            1 -> 0x62
            2 -> 0x45
            3 -> 0x7A
            else -> 0xD8
        }
        val fallbackBotAlpha = when (themeMode) {
            1 -> 0x78
            2 -> 0x5E
            3 -> 0x96
            else -> 0xEA
        }
        val fallbackFill = Brush.verticalGradient(
            colors = listOf(
                Color((fallbackTopAlpha shl 24) or 0x0A1220),
                Color((fallbackBotAlpha shl 24) or 0x070D17),
            ),
        )

        onDrawBehind {
            if (shader != null && cachedBrush != null) {
                shader.setFloatUniform("iResolution", size.width, size.height)
                shader.setFloatUniform("iTime", timeSec)
                shader.setFloatUniform("iCornerRadius", cornerPx)
                shader.setFloatUniform("iAccent", accent.red, accent.green, accent.blue)
                shader.setFloatUniform("iThemeMode", themeMode.toFloat())
                drawRect(brush = cachedBrush)
            } else {
                drawRoundRect(
                    brush = fallbackFill,
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )
                drawRoundRect(
                    color = TradingColors.MonolithBorderPlatinum,
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = 1.dp.toPx()),
                )
                drawLine(
                    color = TradingColors.MonolithSpecularTop,
                    start = Offset(cornerPx, 1.5f),
                    end = Offset(size.width - cornerPx, 1.5f),
                    strokeWidth = 1.2.dp.toPx(),
                )
            }
        }
    }
}
