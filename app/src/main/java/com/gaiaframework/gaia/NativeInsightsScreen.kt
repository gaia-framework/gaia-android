package com.gaiaframework.gaia

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.produceState
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.feature.activity.ActivityInput
import com.gaiaframework.gaia.feature.activity.ActivityShortcutModel
import com.gaiaframework.gaia.feature.activity.ActivityViewModel
import com.gaiaframework.gaia.feature.activity.AssignmentDelivery
import com.gaiaframework.gaia.feature.insights.DelegationEntry
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import com.gaiaframework.gaia.feature.insights.InsightsViewModel
import com.gaiaframework.gaia.feature.insights.LocalAssignmentDelivery
import com.gaiaframework.gaia.feature.insights.LocalDelegate

// Internal navigation preserves both identifiers. External App Links still use the existing route allowlist.
internal fun String.activityInsightRoute(): GaiaRoute.Insights? {
    val parts = split('/')
    val landing = parts.size == 4 && parts[3] in setOf("settings", "home")
    val item = parts.size == 5 && parts[3] == "item" && parts[4].isNotBlank()
    if (!landing && !item) return null
    val safe = Regex("[A-Za-z0-9_-]{0,160}")
    if (parts.first() != "activity-insights" || parts.drop(1).any { !it.matches(safe) }) return null
    return GaiaRoute.Insights(
        id = parts.getOrNull(4),
        projectId = parts[1].ifEmpty { null },
        assistantId = parts[2].ifEmpty { null },
        settings = parts[3] == "settings",
    )
}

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
        val discovery = hiltViewModel<ActivityShortcutModel>(viewModelStoreOwner = owner)
        val enabled = produceState(false, discovery) { value = discovery.delegationEnabled() }
        val launcher = LocalActivityLaunch.current
        val delegate: (DelegationEntry) -> Unit = { request ->
            val input = ActivityInput(request.scope, request.objective, request.steps, request.goalId)
            launcher?.stage(input)?.let { openRoute("activity-request/$it") }
        }
        val delivery: @Composable (InsightScope) -> Unit = { scope ->
            val activity = hiltViewModel<ActivityViewModel>(viewModelStoreOwner = owner, key = "assignment-alerts:$scope")
            AssignmentDelivery(activity, scope)
        }
        CompositionLocalProvider(
            LocalDelegate provides delegate.takeIf { enabled.value && launcher != null },
            LocalAssignmentDelivery provides delivery,
        ) {
            InsightsScreen(model, destination) { target, message ->
                if (message == null) openRoute(target) else openRoute("chat/${Uri.encode(target)}?messageId=${Uri.encode(message)}")
            }
        }
    }
}
