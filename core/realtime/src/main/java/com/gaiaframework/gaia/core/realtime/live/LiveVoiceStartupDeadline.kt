package com.gaiaframework.gaia.core.realtime.live

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A socket upgrade must reach an effective ready event within a bounded interval. */
internal class LiveVoiceStartupDeadline(
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    fun start(
        stillConnecting: () -> Boolean,
        expired: () -> Unit,
    ) {
        cancel()
        job =
            scope.launch {
                delay(25_000)
                if (stillConnecting()) expired()
            }
    }

    fun cancel() {
        job?.cancel()
    }
}
