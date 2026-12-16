package com.gaiaframework.gaia

import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.staticCompositionLocalOf
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.activity.gitHubSelection
import com.gaiaframework.gaia.feature.activity.ActivityInput
import java.util.concurrent.atomic.AtomicLong

internal val LocalActivityLaunch = staticCompositionLocalOf<ActivityLaunch?> { null }

// Navigation receives an opaque, one-shot key only. Draft text stays in the signed-in process.
internal class ActivityLaunch(
    private val sessions: SessionManager,
) {
    private val generation = AtomicLong()
    private var pending: Pending? = null
    private val owner get() = (sessions.state.value as? AuthSessionState.SignedIn)?.sessionGeneration

    fun stage(input: ActivityInput): Long? {
        val current = owner ?: return null
        val key = generation.decrementAndGet()
        pending = Pending(current, key, SystemClock.elapsedRealtime() + 60_000, input)
        return key
    }

    fun take(key: Long): ActivityInput? {
        val value = pending ?: return null
        if (value.key != key) return null
        pending = null
        return value.input.takeIf { value.owner == owner && value.until > SystemClock.elapsedRealtime() }
    }

    private class Pending(
        val owner: Long,
        val key: Long,
        val until: Long,
        val input: ActivityInput,
    )
}

internal fun Intent.sharedActivityInput(): ActivityInput? {
    if (action != Intent.ACTION_SEND || type != "text/plain") return null
    val url = getStringExtra(Intent.EXTRA_TEXT)?.let(::gitHubSelection) ?: return null
    return ActivityInput(sharedUrl = url)
}
