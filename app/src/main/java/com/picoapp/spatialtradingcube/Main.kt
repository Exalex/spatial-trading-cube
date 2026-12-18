package com.picoapp.spatialtradingcube

import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.picoapp.spatialtradingcube.content.HomeStage

/**
 * V13 Stage-first entry: `仿真交易室 MR` opens directly into the immersive MR 2006 Brokerage
 * Trading Room (large black LED Big Board + red-up/green-down 3D K-line). No conflicting
 * Shared-Space floating window containers are registered at launch.
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultStage {
            PicoTheme {
                HomeStage()
            }
        }
    }
