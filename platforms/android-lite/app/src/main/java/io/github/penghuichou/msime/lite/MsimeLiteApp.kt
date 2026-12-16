package io.github.penghuichou.msime.lite

import android.app.Application
import com.google.android.material.color.DynamicColors

class MsimeLiteApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
