package com.gaiaframework.gaia

import android.app.UiAutomation
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/** Use a deterministic real IME for keyboard regressions, then restore the user's input preferences. */
internal class DockedKeyboardRule : TestRule {
    override fun apply(
        base: Statement,
        description: Description,
    ): Statement {
        if (description.methodName !in
            setOf(
                "searchKeepsFocusWhenTheSoftwareKeyboardResizesThePicker",
                "landscapeSearchRemainsVisibleWhenTheKeyboardResizesThePicker",
                "lightEditorRetainsEditsSelectionAndAttachments",
                "darkLargeEditorRetainsEditsSelectionAndAttachments",
            )
        ) {
            return base
        }
        return object : Statement() {
            override fun evaluate() {
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val device = UiDevice.getInstance(instrumentation)
                val ime = instrumentation.context.packageName + "/com.gaiaframework.gaia.DockedTestInputMethodService"
                val originalIme = device.executeShellCommand("settings get secure default_input_method").trim()
                val originalHardware = device.executeShellCommand("settings get secure show_ime_with_hard_keyboard").trim()
                val enabled =
                    device
                        .executeShellCommand("settings get secure enabled_input_methods")
                        .trim()
                        .split(':')
                        .any { it.substringBefore(';') == ime }
                check(originalIme.isNotBlank() && originalIme != "null") { "An original input method is required for restoration" }
                val rotation =
                    if (description.methodName.startsWith("landscape")) {
                        LandscapeTestRotation(instrumentation.uiAutomation, device)
                    } else {
                        null
                    }
                try {
                    rotation?.enter()
                    device.executeShellCommand("ime enable $ime")
                    device.executeShellCommand("ime set $ime")
                    device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
                    check(device.executeShellCommand("settings get secure default_input_method").trim() == ime) {
                        "The docked test input method was not selected"
                    }
                    base.evaluate()
                } finally {
                    device.executeShellCommand("ime set $originalIme")
                    if (!enabled) device.executeShellCommand("ime disable $ime")
                    val restore =
                        when (originalHardware) {
                            "0", "1" -> "settings put secure show_ime_with_hard_keyboard $originalHardware"
                            else -> "settings delete secure show_ime_with_hard_keyboard"
                        }
                    device.executeShellCommand(restore)
                    rotation?.restore()
                }
            }
        }
    }
}

/** Rotate before the Compose activity launches and restore only after that activity has closed. */
private class LandscapeTestRotation(
    private val automation: UiAutomation,
    private val device: UiDevice,
) {
    private val originalAutomatic = device.executeShellCommand("settings get system accelerometer_rotation").trim()
    private val originalRotation =
        device.executeShellCommand("settings get system user_rotation").trim().toIntOrNull()
            ?: device.displayRotation

    fun enter() {
        check(automation.setRotation(UiAutomation.ROTATION_FREEZE_90)) { "Unable to enter landscape for the keyboard regression" }
        device.waitForIdle()
    }

    fun restore() {
        val mode = if (originalAutomatic == "0") originalRotation else UiAutomation.ROTATION_UNFREEZE
        check(automation.setRotation(mode)) { "Unable to restore the original rotation policy" }
        device.waitForIdle()
    }
}
