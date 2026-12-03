package com.gaiaframework.gaia

import java.util.concurrent.atomic.AtomicLong

/** Test-only decoded-output ownership. Retirement uses the same gate as observation. */
internal fun observeCurrentRtcOutput(
    gate: Any,
    expectedGeneration: Long,
    currentGeneration: AtomicLong,
    observe: () -> Unit,
): Boolean =
    synchronized(gate) {
        if (expectedGeneration != currentGeneration.get()) {
            false
        } else {
            observe()
            true
        }
    }
