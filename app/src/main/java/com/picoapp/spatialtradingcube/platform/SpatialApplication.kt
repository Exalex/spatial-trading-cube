package com.picoapp.spatialtradingcube.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.picoapp.spatialtradingcube.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
