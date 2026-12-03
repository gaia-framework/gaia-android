package com.gaiaframework.gaia.core.ui

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity

/** Native window font configuration stays isolated from the user's device settings. */
class SourceSheetFixtureActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val configuration = Configuration(newBase.resources.configuration).apply { fontScale = fixtureFontScale }

        super.attachBaseContext(newBase.createConfigurationContext(configuration))
    }

    companion object {
        var fixtureFontScale: Float = 1f
    }
}
