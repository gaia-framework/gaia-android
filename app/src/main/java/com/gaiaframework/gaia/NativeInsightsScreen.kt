package com.gaiaframework.gaia

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import com.gaiaframework.gaia.feature.insights.InsightsViewModel

internal fun String.insightsRoute(): GaiaRoute.Insights? {
    val id = substringAfter('/', "").takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,160}")) } ?: return null
    return when (substringBefore('/')) {
        "insights" -> GaiaRoute.Insights(id = id)
        "insights-project" -> GaiaRoute.Insights(projectId = id)
        "insights-assistant" -> GaiaRoute.Insights(assistantId = id)
        else -> null
    }
}

@Composable
internal fun NativeInsightsScreen(
    route: GaiaRoute.Insights,
    openRoute: (String) -> Unit,
) {
    SessionContent { owner ->
        val model = hiltViewModel<InsightsViewModel>(viewModelStoreOwner = owner, key = "insights:$route")
        val destination = InsightDestination(InsightScope(route.projectId, route.assistantId), route.id, route.settings)
        InsightsScreen(model, destination) { target, message ->
            if (message == null) openRoute(target) else openRoute("chat/${Uri.encode(target)}?messageId=${Uri.encode(message)}")
        }
    }
}
