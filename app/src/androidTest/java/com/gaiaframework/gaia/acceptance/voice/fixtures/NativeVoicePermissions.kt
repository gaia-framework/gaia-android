package com.gaiaframework.gaia

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice

/** The shell grant is available on every supported API and applies only to this test target. */
internal fun grantAcceptanceMicrophone() = grantAcceptancePermission(Manifest.permission.RECORD_AUDIO)

internal fun grantAcceptancePermission(permission: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    UiDevice.getInstance(instrumentation).executeShellCommand(
        "pm grant ${context.packageName} $permission",
    )

    check(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
        "The isolated native fixture requires the requested permission."
    }
}
