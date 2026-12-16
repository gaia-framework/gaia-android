package com.gaiaframework.gaia

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.gaiaframework.gaia.feature.activity.ActivityEntry
import com.gaiaframework.gaia.feature.activity.ActivityScreen
import com.gaiaframework.gaia.feature.activity.activityShortcut
import com.gaiaframework.gaia.feature.home.HomeScreen

private const val PINNED = "pin_activity"

internal fun String.activityRoute(): GaiaRoute.Activity? =
    takeIf { it.matches(Regex("activity/[A-Za-z0-9_-]{1,160}")) }?.let { GaiaRoute.Activity(it.substringAfter('/')) }

@Composable
private fun displayPreferences() = LocalContext.current.applicationContext.getSharedPreferences("device_display", Context.MODE_PRIVATE)

@Composable
internal fun NativeActivityScreen(
    route: GaiaRoute.Activity,
    openRoute: (String) -> Unit,
) {
    val preferences = displayPreferences()
    var pinned by remember { mutableStateOf(preferences.getBoolean(PINNED, false)) }
    SessionContent { owner ->
        val launcher = LocalActivityLaunch.current
        val input = remember(route) { launcher?.take(route.requestGeneration) }
        ActivityScreen(
            entry = ActivityEntry(route.id, input),
            model = hiltViewModel(viewModelStoreOwner = owner, key = "activity:$route"),
            pinned = pinned,
            onPin = {
                pinned = it
                preferences.edit { putBoolean(PINNED, it) }
            },
            navigate = openRoute,
        )
    }
}

@Composable
internal fun NativeHomeScreen(openRoute: (String) -> Unit) {
    val pinned = displayPreferences().getBoolean(PINNED, false)
    SessionContent { owner ->
        val caption = activityShortcut(hiltViewModel(viewModelStoreOwner = owner))
        HomeScreen(openRoute, activityCaption = caption ?: "Activity".takeIf { pinned })
    }
}
