package com.gaiaframework.gaia.feature.activity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import javax.inject.Inject

@HiltViewModel
class ActivityShortcutModel
    @Inject
    constructor(
        private val repository: ActivityRepository,
        events: UserEventRepository,
    ) : ViewModel() {
        internal val changes = events.activityUpdates()

        suspend fun delegationEnabled(): Boolean =
            try {
                repository.capabilities().permissions.isNotEmpty()
            } catch (_: ActivityFailure) {
                false
            }

        internal suspend fun caption(): String? =
            try {
                val value = repository.summary()
                when {
                    value.partial.isNotEmpty() -> "Activity · Some sources unavailable"
                    value.needsYou == 1 -> "Activity · 1 needs your input"
                    value.needsYou > 0 -> "Activity · ${value.needsYou} need your input"
                    value.active > 0 -> "Activity · ${value.active} active"
                    else -> null
                }
            } catch (_: ActivityFailure) {
                null
            }
    }

@Composable
fun activityShortcut(model: ActivityShortcutModel): String? {
    var value by remember(model) { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = model.caption()
            model.changes.collectLatest {
                delay(300)
                value = model.caption()
            }
        }
    }
    return value
}
