package com.picoapp.christmaswonderland.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.picoapp.christmaswonderland.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
