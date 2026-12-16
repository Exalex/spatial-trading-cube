package com.picoapp.spatialtradingcube.platform

import android.content.Intent
import android.os.Bundle
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        applyDemoExtras(intent)
        super.onCreate(savedInstanceState)
    }

    override fun onNewIntent(intent: Intent) {
        applyDemoExtras(intent)
        super.onNewIntent(intent)
    }

    private fun applyDemoExtras(intent: Intent?) {
        LaunchDemoConfig.initialDemoMode = intent?.getStringExtra(EXTRA_DEMO_MODE)?.trim().orEmpty()
        LaunchDemoConfig.initialDemoTheme = intent?.getStringExtra(EXTRA_DEMO_THEME)?.trim().orEmpty()
    }

    companion object {
        const val EXTRA_DEMO_MODE = "demo_mode"
        const val EXTRA_DEMO_THEME = "demo_theme"
    }
}
