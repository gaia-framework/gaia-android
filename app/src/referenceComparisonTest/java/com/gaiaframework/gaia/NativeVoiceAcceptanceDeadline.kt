package com.gaiaframework.gaia

/** One monotonic test-only voice lifetime; per-stage waits cannot reset its budget. */
internal class NativeVoiceAcceptanceDeadline(
    lifetimeMs: Long = 120_000,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val endsAt = clockMs() + lifetimeMs

    fun remaining(requestedMs: Long): Long {
        val available = endsAt - clockMs()
        check(available > 0) { "Native voice acceptance lifetime expired" }
        require(requestedMs > 0)
        return minOf(requestedMs, available)
    }
}
