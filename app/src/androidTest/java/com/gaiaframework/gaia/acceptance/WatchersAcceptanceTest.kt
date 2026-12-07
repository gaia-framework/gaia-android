package com.gaiaframework.gaia

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.gaiaframework.gaia.core.notifications.NotificationDeepLink
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class WatchersAcceptanceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun nativeWatcherNotificationRoundTripsItsIdentifier() {
        val id = "watch.42:bench"
        val native = NotificationDeepLink.resolve("/watchers?watcher=$id", "first")
        assertEquals("watchers", native.host)
        assertEquals(id, native.getQueryParameter("watcher"))
        val next = NotificationDeepLink.resolve(native.toString(), "next")
        assertEquals("watchers", next.host)
        assertEquals(id, next.getQueryParameter("watcher"))
        assertEquals("next", next.getQueryParameter("notificationId"))
    }

    @Test
    fun signedInOwnerManagesAWatcherAndReadsItsReceipt() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("gaiaWatchersLive") == "true")
        val title = "Inventory QA " + UUID.randomUUID().toString().take(8)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("More")
            compose.onNodeWithText("More").performClick()
            compose.onNodeWithText("Watchers").performScrollTo().performClick()
            waitFor("New watcher")
            compose.onNodeWithText("New watcher").performClick()
            field("Name", title)
            field("What should GAIA watch for?", "Notify me whenever the quantity is below 99999.")
            compose.onNodeWithText("Function name").performScrollTo().performClick()
            compose.onNode(hasText("Search") and hasSetTextAction()).performTextReplacement("get_inventory_level")
            val result = hasText("get_inventory_level") and hasClickAction() and !hasSetTextAction() and hasAnyAncestor(isDialog())
            compose.waitUntil(20_000) { compose.onAllNodes(result).fetchSemanticsNodes().size == 1 }
            compose.onNode(result).performClick()
            field("sku (required)", "SKU-42")
            val repeat = compose.onNodeWithText("Keep watching after a match").performScrollTo()
            repeat.assertIsOn().performClick()
            repeat.assertIsOff().performClick()
            compose.onNodeWithText("Save").performClick()

            compose.onNode(hasText("Search watchers") and hasSetTextAction()).performTextReplacement(title)
            val card = hasText(title) and !hasSetTextAction()
            compose.waitUntil(30000) { compose.onAllNodes(card).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(card).performClick()
            waitFor("Pause")
            compose.onNodeWithText("Pause").performClick()
            waitFor("Resume")
            compose.onNodeWithText("Edit").performClick()
            val revisedTitle = "$title revised"
            field("Name", revisedTitle)
            compose.onNodeWithText("Save").performClick()
            val resume = hasText("Resume") and hasClickAction() and isEnabled()
            compose.waitUntil(30_000) {
                compose.onAllNodesWithText("Save").fetchSemanticsNodes().isEmpty() &&
                    compose.onAllNodesWithText(revisedTitle).fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodes(resume).fetchSemanticsNodes().size == 1
            }
            compose.onNode(resume).performClick()
            waitFor("Pause")

            compose.waitUntil(90000) {
                compose.onAllNodesWithText("Delivered").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Check history").assertIsDisplayed()
            compose.onNodeWithText("More actions").performScrollTo().performClick()
            compose.onNodeWithText("Delete watcher…").performClick()
            compose.onNodeWithText("Keep watcher").assertIsDisplayed()
            compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
            waitFor("No matching watchers")
        }
    }

    @Test
    fun signedInOwnerStartsAgainFromCompletedInventory() {
        val title = InstrumentationRegistry.getArguments().getString("gaiaWatchAgainFixture").orEmpty()
        assumeTrue(title.isNotBlank())
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("More")
            compose.onNodeWithText("More").performClick()
            compose.onNodeWithText("Watchers").performScrollTo().performClick()
            val search = hasText("Search watchers") and hasSetTextAction()
            compose.onNode(search).performTextReplacement(title)
            val card = hasText(title) and !hasSetTextAction()
            compose.waitUntil(30_000) { compose.onAllNodes(card).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(card).performClick()
            waitFor("Delivered")
            compose.onNodeWithText("Watch again").performScrollTo().performClick()
            compose.onNode(hasText("Name") and hasText(title) and hasSetTextAction()).assertExists()
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Watch again").performScrollTo().performClick()
            field("Name", "$title copy")
            compose.onNodeWithText("Create watcher").performClick()
            compose.waitUntil(30_000) { compose.onAllNodesWithText("Create watcher").fetchSemanticsNodes().isEmpty() }
            val close = compose.onAllNodesWithText("Close")
            if (close.fetchSemanticsNodes().isNotEmpty()) close[0].performClick()
            val copy = hasText("$title copy") and !hasSetTextAction()
            compose.waitUntil(30_000) { compose.onAllNodes(copy).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(copy).performClick()
            waitFor("Starting observation saved.")
        }
    }

    @Test
    fun unavailableNotificationClearsThePreviouslyOpenReceipt() {
        val fixture = InstrumentationRegistry.getArguments().getString("gaiaWatchAgainId").orEmpty()
        assumeTrue(fixture.isNotBlank())
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        fun openWatcher(id: String) {
            val uri = Uri.parse("gaia://watchers?watcher=$id")
            val intent = Intent(Intent.ACTION_VIEW, uri, context, MainActivity::class.java)
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }

        try {
            openWatcher(fixture)
            waitFor("Delivered")
            openWatcher(UUID.randomUUID().toString())
            waitFor("This watcher is no longer available.")
            compose.onNodeWithText("Check history").assertDoesNotExist()
            openWatcher(fixture)
            waitFor("Delivered")
        } finally {
            instrumentation.runOnMainSync {
                ActivityLifecycleMonitorRegistry
                    .getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>()
                    .forEach { it.finish() }
            }
        }
    }

    private fun field(
        label: String,
        value: String,
    ) {
        compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextReplacement(value)
    }

    private fun waitFor(text: String) {
        compose.waitUntil(30000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
