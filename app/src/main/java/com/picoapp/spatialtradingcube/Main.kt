package com.picoapp.spatialtradingcube

import android.os.Bundle
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.VolumeAlignment
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.resize.VolumeBasePanelType
import com.picoapp.spatialtradingcube.content.DeskDockWindow
import com.picoapp.spatialtradingcube.content.HomeStage
import com.picoapp.spatialtradingcube.content.IntelAlertWindow
import com.picoapp.spatialtradingcube.content.VolumetricTickerWindow
import com.picoapp.spatialtradingcube.contract.SpatialContainerIds

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        // 1. Default Shared Space Window: Compact Desk-Edge Obsidian Control Dock
        DefaultWindowContainer {
            PicoTheme {
                DeskDockWindow()
            }
        }

        // 2. Multi-Instance Shared Space 3D Volumetric K-Line Ticker Windows (up to 4 side-by-side overhead)
        WindowContainer(
            id = SpatialContainerIds.VOLUMETRIC_TICKER,
            form = Form.Volumetric,
            properties = {
                defaultSize = WindowContainerSize(0.58f, 0.32f, 0.20f, LengthUnit.Meters)
                resizeType = ContainerResizeType.Automatic
                defaultResizeRestriction = ContainerResizeRestriction.UniformResizable
                enableMaterialBackground = false
                volumeAlignment = VolumeAlignment.Tilted
                defaultVolumeBasePanelType = VolumeBasePanelType.Default
                defaultCaptionBarType = CaptionBarType.Default
                worldScale = WorldScale.Dynamic
                placement = {
                    val dock = containers.firstOrNull { it.id == SpatialContainerIds.DOCK_WINDOW }
                        ?: containers.firstOrNull()
                    val existingVolumes = containers.filter { it.id == SpatialContainerIds.VOLUMETRIC_TICKER }
                    when (existingVolumes.size) {
                        0 -> if (dock != null) Placement.top(dock, 28.dp) else Placement.none()
                        1 -> Placement.left(existingVolumes.first(), 28.dp)
                        2 -> Placement.right(existingVolumes.first(), 28.dp)
                        else -> Placement.right(existingVolumes.last(), 28.dp)
                    }
                }
            },
        ) {
            PicoTheme {
                VolumetricTickerWindow(bundle = bundle ?: Bundle())
            }
        }

        // 3. Independent AI Technical Attribution & Quick Price Alert Side Window
        WindowContainer(
            id = SpatialContainerIds.INTEL_ALERT_WINDOW,
            form = Form.Planar,
            properties = {
                defaultSize = WindowContainerSize(460.dp, 540.dp, 0.dp)
                resizeType = ContainerResizeType.ContentMinSize
                defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable
                enableMaterialBackground = true
                defaultCaptionBarType = CaptionBarType.Default
                worldScale = WorldScale.Dynamic
                placement = {
                    val dock = containers.firstOrNull { it.id == SpatialContainerIds.DOCK_WINDOW }
                        ?: containers.firstOrNull()
                    if (dock != null) Placement.right(dock, 36.dp) else Placement.none()
                }
            },
        ) {
            PicoTheme {
                IntelAlertWindow()
            }
        }

        // 4. On-Demand Full-Space Immersive 3-Mode Trading Hall (Skyline / Console / Observatory)
        Stage(
            id = SpatialContainerIds.IMMERSIVE_HALL_STAGE,
            immersion = Immersion(100, 100, 100),
            upperLimbRenderMode = UpperLimbRenderMode.Visible,
        ) {
            PicoTheme {
                HomeStage()
            }
        }
    }
