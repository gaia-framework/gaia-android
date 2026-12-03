package com.gaiaframework.gaia

/** Numeric wall/CPU comparison distinguishes descheduling from work without retaining payloads. */
internal class NativeVoiceCallTiming {
    private var calls = 0L
    private var maxWallNs = 0L
    private var cpuAtMaxWallNs = 0L
    private var maxCpuNs = 0L
    private var totalCpuNs = 0L
    private var totalWallNs = 0L

    @Synchronized
    fun record(
        wallNs: Long,
        cpuNs: Long,
    ) {
        calls++
        totalCpuNs += cpuNs
        totalWallNs += wallNs
        if (wallNs > maxWallNs) {
            maxWallNs = wallNs
            cpuAtMaxWallNs = cpuNs
        }
        maxCpuNs = maxOf(maxCpuNs, cpuNs)
    }

    @Synchronized
    fun summary(): String =
        "calls=$calls,maxWallMs=${maxWallNs / 1_000_000}," +
            "cpuAtMaxWallMs=${cpuAtMaxWallNs / 1_000_000},maxCpuMs=${maxCpuNs / 1_000_000}," +
            "totalCpuMs=${totalCpuNs / 1_000_000},meanCpuUs=${totalCpuNs / calls.coerceAtLeast(1) / 1_000}," +
            "totalWallMs=${totalWallNs / 1_000_000}"
}
