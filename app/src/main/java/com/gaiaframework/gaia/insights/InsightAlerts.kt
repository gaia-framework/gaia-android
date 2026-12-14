package com.gaiaframework.gaia.insights

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.SessionContent
import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.features.currentPersonalTarget
import com.gaiaframework.gaia.core.domain.features.insightAccessChanged
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.insights.allowsInterruption
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun UserEvent.insightAlert(): Pair<String, String>? {
    if (replayed || family != "notification" || type != "notification.created") return null
    val row = payload["notification"] as? JsonObject ?: return null
    val id = row.text("id")
    return if (id == null || row.text("type") != "insight.available") null else id to row.destination()
}

private fun JsonObject.destination(): String {
    val action = this["action"] as? JsonObject
    val target = action?.text("targetId")
    return if (action?.text("type") == "open_insight" && target?.matches(Regex("[A-Za-z0-9_-]{1,160}")) == true) {
        "insights/$target"
    } else {
        "insights"
    }
}

@HiltViewModel
internal class InsightAlertsViewModel
    @Inject
    constructor(
        events: UserEventRepository,
        private val repository: InsightRepository,
    ) : ViewModel() {
        private val seen = linkedSetOf<String>()
        val alerts = events.events.filter { it.insightAccessChanged || it.insightAlert() != null }

        suspend fun accept(
            id: String,
            target: String,
        ): Boolean {
            if (!seen.add(id)) return false
            if (seen.size > 128) seen.remove(seen.first())
            return try {
                val status = repository.status()
                if (!status.canNotify) return false
                val settings = repository.preferences()
                status.allowsInterruption(settings) && settings.toast && repository.currentPersonalTarget(target)
            } catch (_: InsightFailure) {
                false
            }
        }
    }

@Composable
internal fun InsightAlerts(open: (String) -> Unit) {
    SessionContent { owner ->
        val model = hiltViewModel<InsightAlertsViewModel>(viewModelStoreOwner = owner)
        val host = remember { SnackbarHostState() }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val navigate = rememberUpdatedState(open)
        LaunchedEffect(model, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.alerts.collectLatest { event ->
                    val (id, target) = event.insightAlert() ?: return@collectLatest
                    if (!model.accept(id, target)) return@collectLatest
                    val result =
                        host.showSnackbar(
                            message = "An insight is ready to review.",
                            actionLabel = "View",
                            withDismissAction = true,
                            duration = SnackbarDuration.Long,
                        )
                    if (result == SnackbarResult.ActionPerformed) navigate.value(target)
                }
            }
        }
        Box(Modifier.fillMaxSize().navigationBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            SnackbarHost(host)
        }
    }
}
