package com.gaiaframework.gaia

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.material3.Surface
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.MessageWebSource
import com.gaiaframework.gaia.core.model.MessageWebSources
import com.gaiaframework.gaia.core.ui.MessageSourcesMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Opt-in actual TalkBack source readout under controlled native focus; no audible acceptance. */
class NativeWebSourcesTalkBackTest {
    @Test
    fun realTalkBackAnnouncesSourceActionsAndOpensCitedSource() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("nativeWebSourcesTalkBack") == "true")

        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val originalFlags = automation.serviceInfo.flags
        val manager = instrumentation.targetContext.getSystemService(AccessibilityManager::class.java)

        assertTrue(manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).any { it.id.startsWith(TALKBACK) })

        val links = CopyOnWriteArrayList<String>()
        var scenario: ActivityScenario<NativeWebSourcesFixtureActivity>? = null

        try {
            automation.serviceInfo =
                automation.serviceInfo.apply {
                    flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                }
            instrumentation.runOnMainSync {
                NativeWebSourcesFixtureActivity.content = { GaiaTheme { Surface { MessageSourcesMenu(sources(), links::add) } } }
            }
            scenario = ActivityScenario.launch(NativeWebSourcesFixtureActivity::class.java)

            val shortcut = actionNode(awaitNode(automation) { it.text?.toString()?.startsWith("Sources · ") == true })
            focusAndVerifySpeech(automation, shortcut, "Sources", "sources-shortcut")
            assertTrue(shortcut.performAction(AccessibilityNodeInfo.ACTION_CLICK))

            val citation = awaitNode(automation) { it.text?.toString() == "Opened reference" }
            val cited = actionNode(citation)

            assertTrue(find(cited) { it.className?.toString() == "android.widget.Button" } != null)
            assertTrue(text(cited).contains("Opened reference"))
            assertTrue(citation.isVisibleToUser)
            val sheetText = text(requireNotNull(automation.rootInActiveWindow))
            val citedPosition = sheetText.indexOf("Opened reference")
            val searchPosition = sheetText.indexOf("Search reference")

            assertTrue(citedPosition >= 0 && searchPosition > citedPosition)

            // Keep the same UiAutomation connection: UiDevice's default connection suppresses TalkBack.
            for ((title, expected) in sourceReadouts()) {
                assertTrue(
                    manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).any { it.id.startsWith(TALKBACK) },
                )
                val row = actionNode(awaitNode(automation) { it.text?.toString() == title })
                focusAndVerifySpeech(automation, row, expected, title)
            }

            assertTrue(links.isEmpty())
            val currentCited = actionNode(awaitNode(automation) { it.text?.toString() == "Opened reference" })
            assertTrue(currentCited.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            waitUntil(5_000) { links.size == 1 }
            assertEquals(listOf("https://example.com/opened"), links)
        } finally {
            try {
                capture(automation, "final")
            } finally {
                try {
                    scenario?.close()
                } finally {
                    NativeWebSourcesFixtureActivity.content = null
                    automation.serviceInfo = automation.serviceInfo.apply { flags = originalFlags }
                }
            }
        }
    }

    private fun focusAndVerifySpeech(
        automation: UiAutomation,
        node: AccessibilityNodeInfo,
        expected: String,
        name: String,
    ) = focusAndVerifySpeech(automation, node, listOf(expected), name)

    private fun focusAndVerifySpeech(
        automation: UiAutomation,
        node: AccessibilityNodeInfo,
        expected: List<String>,
        name: String,
    ) {
        automation.waitForIdle(300, 5_000)
        node.refresh()
        node.performAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS))

        try {
            waitUntil(10_000) {
                node.refresh()
                val output = speech(automation)
                node.isAccessibilityFocused && expected.all { output.contains(it, ignoreCase = true) }
            }
        } finally {
            capture(automation, name)
        }
    }

    private fun capture(
        automation: UiAutomation,
        name: String,
    ) {
        val output = speech(automation)
        val root = requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null))
        File(root, "web-sources-talkback-$name.txt").writeText(output)
        automation.rootInActiveWindow?.let { File(root, "web-sources-talkback-$name-nodes.txt").writeText(describe(it)) }
        val screenshot = requireNotNull(automation.takeScreenshot())
        File(root, "web-sources-talkback-$name.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun awaitNode(
        automation: UiAutomation,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo {
        var result: AccessibilityNodeInfo? = null

        waitUntil(10_000) {
            result = automation.rootInActiveWindow?.let { find(it, predicate) }
            result != null
        }

        return requireNotNull(result)
    }

    private fun waitUntil(
        timeout: Long,
        condition: () -> Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + timeout

        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(20)
        }

        assertTrue("Native condition timed out", condition())
    }

    private fun sourceReadouts(): List<Pair<String, List<String>>> =
        listOf(
            "Opened reference" to
                listOf(
                    "Opened reference",
                    "example.com",
                    "Opened",
                    "Button",
                ),
            "Search reference" to
                listOf("Search reference", "example.com", "Search result", "Button"),
        )

    private fun find(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (predicate(node)) return node

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            find(child, predicate)?.let { return it }
        }

        return null
    }

    private fun actionNode(label: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var node: AccessibilityNodeInfo? = label

        while (node != null) {
            if (node.isClickable && node.isEnabled) return node
            node = node.parent
        }

        error("The observed label has no enabled accessibility click action")
    }

    private fun speech(automation: UiAutomation): String =
        automation.windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
            .mapNotNull { it.root }
            .joinToString("\n") { text(it) }

    private fun text(node: AccessibilityNodeInfo): String =
        buildList {
            node.text?.toString()?.let(::add)
            for (index in 0 until node.childCount) node.getChild(index)?.let { add(text(it)) }
        }.joinToString("\n")

    private fun describe(node: AccessibilityNodeInfo): String =
        buildList {
            add(
                "${node.className}: text=${node.text}, description=${node.contentDescription}, clickable=${node.isClickable}, focused=${node.isAccessibilityFocused}",
            )
            for (index in 0 until node.childCount) node.getChild(index)?.let { add(describe(it)) }
        }.joinToString("\n")

    private fun sources() =
        MessageWebSources(
            1,
            listOf(
                source("search", "Search reference", "search_result", false),
                source("opened", "Opened reference", "extracted_page", true),
            ),
        )

    private fun source(
        id: String,
        title: String,
        kind: String,
        cited: Boolean,
    ) = MessageWebSource(id, "tool", "https://example.com/$id", title, kind, "2026-10-24T00:00:00Z", cited)

    private companion object {
        const val TALKBACK = "com.google.android.marvin.talkback/"
    }
}
