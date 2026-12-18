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

/**
 * V13.1 MR-first architecture: 《仿真交易室 MR》的核心主体是 PICO OS 6 官方 Shared Space 空间内的
 * 多窗口 MR 盯盘（桌边控台 + 最多 4 扇独立 3D 立体 K 线体积挂件窗 + 异动归因副窗）；
 * 而「2006 中国证券营业部仿真大厅」作为情怀彩蛋（COS 游戏）按需一键进入。
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        // 1. 主体 · Shared Space 官方空间默认窗口：桌边微缩控台（与 0° 主工作屏共存）
        DefaultWindowContainer {
            PicoTheme {
                DeskDockWindow()
            }
        }

        // 2. 主体 · 多实例 3D 立体 K 线体积挂件窗（最多 4 扇，排成一排高挂于主屏上方）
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

        // 3. 主体 · 独立 AI 技术归因 & 价格突破预警副窗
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

        // 4. 彩蛋 · 2006 中国证券营业部仿真大厅（COS Game 彩蛋，从控台彩蛋按钮按需进入）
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
