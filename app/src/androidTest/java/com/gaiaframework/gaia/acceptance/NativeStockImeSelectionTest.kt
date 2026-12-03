package com.gaiaframework.gaia

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.GaiaMessageInput
import com.gaiaframework.gaia.core.ui.MessageInputActions
import com.gaiaframework.gaia.core.ui.MessageInputState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Opt-in native pointer selection with the original stock IME; no semantic selection command. */
class NativeStockImeSelectionTest {
    @Test
    fun realWordSelectionSurvivesStockKeyboardDismissalRecreationAndCollapse() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("nativeStockImeSelection") == "true")

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val originalFlags = automation.serviceInfo.flags
        val device = UiDevice.getInstance(instrumentation)
        val originalIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val originalEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        val originalHardware = device.executeShellCommand("settings get secure show_ime_with_hard_keyboard").trim()
        val manager = instrumentation.targetContext.getSystemService(AccessibilityManager::class.java)

        assertTrue(manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).isEmpty())
        assertTrue(originalIme.isNotBlank() && originalIme != "null" && !originalIme.startsWith(instrumentation.context.packageName))

        var text by mutableStateOf(DRAFT)
        var scenario: ActivityScenario<NativeWebSourcesFixtureActivity>? = null

        try {
            automation.serviceInfo =
                automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
            device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
            instrumentation.runOnMainSync {
                NativeWebSourcesFixtureActivity.content = {
                    GaiaTheme {
                        Surface {
                            GaiaMessageInput(MessageInputState(text, false, true), MessageInputActions({ text = it }, {}, {}, {}))
                        }
                    }
                }
            }
            scenario = ActivityScenario.launch(NativeWebSourcesFixtureActivity::class.java)

            requireNotNull(device.wait(Until.findObject(By.desc("Expand message")), 10_000)).click()
            assertTrue(device.wait(Until.hasObject(By.desc("Collapse message")), 10_000))
            awaitKeyboard(originalIme.substringBefore('/'), true)

            val glyph = characterBounds(nativeField(), 10)
            assertTrue(device.drag(glyph.centerX().toInt(), glyph.centerY().toInt(), glyph.centerX().toInt(), glyph.centerY().toInt(), 100))
            device.waitForIdle()
            assertSelection("long-press")

            closeKeyboard()
            awaitKeyboard(originalIme.substringBefore('/'), false)
            assertTrue(device.hasObject(By.desc("Collapse message")))
            assertSelection("dismissed")

            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.desc("Collapse message")), 10_000))
            awaitKeyboard(originalIme.substringBefore('/'), true)
            assertSelection("recreated")

            closeKeyboard()
            awaitKeyboard(originalIme.substringBefore('/'), false)
            assertSelection("recreated-dismissed")

            device.findObject(By.desc("Collapse message")).click()
            assertTrue(device.wait(Until.gone(By.desc("Collapse message")), 10_000))
            assertSelection("collapsed")
            instrumentation.runOnMainSync { assertEquals(DRAFT, text) }
        } finally {
            try {
                scenario?.close()
            } finally {
                NativeWebSourcesFixtureActivity.content = null
                val restore =
                    if (originalHardware in setOf("0", "1")) {
                        "settings put secure show_ime_with_hard_keyboard $originalHardware"
                    } else {
                        "settings delete secure show_ime_with_hard_keyboard"
                    }
                device.executeShellCommand(restore)
                automation.serviceInfo = automation.serviceInfo.apply { flags = originalFlags }
                assertEquals(originalIme, device.executeShellCommand("settings get secure default_input_method").trim())
                assertEquals(originalEnabled, device.executeShellCommand("settings get secure enabled_input_methods").trim())
                assertEquals(originalHardware, device.executeShellCommand("settings get secure show_ime_with_hard_keyboard").trim())
            }
        }
    }

    private fun closeKeyboard() {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        onView(isRoot()).inRoot(isDialog()).perform(ViewActions.closeSoftKeyboard())
    }

    private fun awaitKeyboard(
        imePackage: String,
        visible: Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + 10_000

        while (SystemClock.uptimeMillis() < deadline) {
            if (keyboardVisible(imePackage) == visible) return
            SystemClock.sleep(20)
        }

        assertEquals("Stock keyboard visibility", visible, keyboardVisible(imePackage))
    }

    private fun nativeField(): AccessibilityNodeInfo =
        InstrumentationRegistry
            .getInstrumentation()
            .uiAutomation.windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .firstNotNullOfOrNull { it.root?.let(::findField) }
            ?.also { check(it.refresh()) }
            ?: error("The active native draft field is absent")

    private fun findField(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable && node.text?.toString() == DRAFT) return node

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            findField(child)?.let { return it }
        }

        return null
    }

    private fun characterBounds(
        field: AccessibilityNodeInfo,
        index: Int,
    ): RectF {
        val key = AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY
        val arguments =
            Bundle().apply {
                putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, index)
                putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, 1)
            }

        check(field.refreshWithExtraData(key, arguments))

        return requireNotNull(field.extras.getParcelableArray(key)?.singleOrNull() as? RectF)
    }

    private fun keyboardVisible(imePackage: String): Boolean =
        InstrumentationRegistry.getInstrumentation().uiAutomation.windows.any {
            val bounds = Rect()
            it.getBoundsInScreen(bounds)
            it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.packageName?.toString() == imePackage && !bounds.isEmpty
        }

    private fun assertSelection(stage: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val output = requireNotNull(instrumentation.targetContext.getExternalFilesDir(null))
        val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(output, "stock-ime-$stage.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val field = nativeField()
        File(output, "stock-ime-$stage.txt").writeText(
            "selection=${field.textSelectionStart},${field.textSelectionEnd}; focused=${field.isFocused}\n" +
                instrumentation.uiAutomation.windows.joinToString("\n") { window ->
                    "window type=${window.type} layer=${window.layer} active=${window.isActive} focused=${window.isFocused}\n" +
                        (window.root?.let(::describeFields).orEmpty())
                },
        )

        // Passive observer only: the real native pointer gesture above owns selection.
        // Compose suppresses native selection fields when ContentDescription is present.
        val interaction = onView(isRoot())
        if (stage != "collapsed") interaction.inRoot(isDialog())

        interaction.check { root, failure ->
            if (failure != null) throw failure
            val selections =
                roots(root).flatMap { owner ->
                    owner.semanticsOwner
                        .getAllSemanticsNodes(mergingEnabled = false)
                        .filter { it.config.getOrNull(SemanticsProperties.EditableText)?.text == DRAFT }
                        .mapNotNull { it.config.getOrNull(SemanticsProperties.TextSelectionRange) }
                }

            File(output, "stock-ime-$stage.txt").appendText("\npassiveSemantics=$selections\n")
            assertEquals(listOf(TextRange(7, 16)), selections)
        }
    }

    private fun roots(view: View): List<RootForTest> =
        buildList {
            if (view is RootForTest) add(view)
            if (view is ViewGroup) for (index in 0 until view.childCount) addAll(roots(view.getChildAt(index)))
        }

    private fun describeFields(node: AccessibilityNodeInfo): String =
        buildString {
            if (node.isEditable) {
                appendLine(
                    "editable=${node.className} focused=${node.isFocused} selection=${node.textSelectionStart},${node.textSelectionEnd}",
                )
            }
            for (index in 0 until node.childCount) node.getChild(index)?.let { append(describeFields(it)) }
        }

    private companion object {
        const val DRAFT = "Edited paragraph.\n\nSecond paragraph."
    }
}
