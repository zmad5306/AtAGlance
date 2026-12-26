package com.ataglance.widget

import android.app.Application
import com.ataglance.widget.worker.WidgetRefreshScheduler

class AtAGlanceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        WidgetRefreshScheduler.schedulePeriodic(this)
    }
}
