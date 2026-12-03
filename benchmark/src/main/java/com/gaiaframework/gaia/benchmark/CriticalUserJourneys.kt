package com.gaiaframework.gaia.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

internal object CriticalUserJourneys {
    fun targetPackageName(): String =
        InstrumentationRegistry.getArguments()
            .getString(PACKAGE_ARGUMENT)
            ?.takeIf(String::isNotBlank)
            ?: PRODUCTION_PACKAGE

    fun MacrobenchmarkScope.startAndRequireSignedOut() {
        pressHome()
        startActivityAndWait()
        val action = "Connect to a server"
        check(device.wait(Until.hasObject(By.text(action)), TIMEOUT_MILLIS)) {
            "Expected the deterministic signed-out GAIA surface."
        }
    }

    private const val PRODUCTION_PACKAGE = "com.gaiaframework.gaia"
    private const val PACKAGE_ARGUMENT = "gaia.benchmark.packageName"
    private const val TIMEOUT_MILLIS = 10_000L
}
