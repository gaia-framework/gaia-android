package com.gaiaframework.gaia

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkWorkflowRepository
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.feature.tasks.WorkflowLoad
import com.gaiaframework.gaia.feature.tasks.WorkflowsScreen
import com.gaiaframework.gaia.feature.tasks.WorkflowsViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class WorkflowsAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun authorPublishRunAndApproveOnTheDisposableBackend() {
        val bridge = InstrumentationRegistry.getArguments().getString("workflowBridge")
        assumeTrue("Supply the disposable native workflow bridge", bridge != null)
        val connection = runBlocking { NativeAcceptanceConnection.create(checkNotNull(bridge)) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var model: WorkflowsViewModel
        instrumentation.runOnMainSync {
            model =
                WorkflowsViewModel(
                    NetworkWorkflowRepository(connection.retrofit.create(WorkflowApi::class.java)),
                    connection.runRepository(),
                )
        }
        try {
            compose.setContent { MaterialTheme { WorkflowsScreen(model, null, {}, {}, {}) } }
            waitUntil(model) { it.capabilities != null }
            click("New workflow")
            val title = "Android review " + UUID.randomUUID().toString().take(8)
            field("Workflow name", title)
            click("decision")
            field("Decision prompt", "Approve the Android release?")
            compose.onNodeWithText("Insert step").performClick()
            click("Save draft")
            waitUntil(model) { it.selected?.name == title }
            click("Published versions")
            compose.onNodeWithText("No published versions yet.").assertExists()
            captureWorkflowEvidence("workflowLibraryScreenshot", "-empty")
            openLibrary(model)
            field("Search workflows", title.takeLast(8))
            click("Search")
            waitUntil(model) {
                it.catalog.records
                    .singleOrNull()
                    ?.name == title
            }
            compose.onNodeWithText("Draft only").assertExists()
            compose.onNodeWithText("Resume edited draft").assertDoesNotExist()
            click(title)
            waitUntil(model) { !it.libraryVisible }
            click("Publish first version")
            waitUntil(model) { it.selected?.publishedVersion == 1 }
            field("Run input JSON", """{"release":"android-smoke"}""")
            click("Run published version")
            waitUntil(model) { it.run?.status == "waiting" }
            click("Review step")
            val review = hasAnyAncestor(isDialog())
            compose.onNode(hasText("Approve the Android release?") and review).assertExists()
            compose.onNode(hasText("Approve") and review).performClick()
            waitUntil(model) { it.run?.status == "completed" }
            val state = model.state.value
            assertEquals(title, state.selected?.name)
            assertEquals("""{"release":"android-smoke"}""", state.run?.output.toString())
            assertTrue(state.events.size >= 5)
            assertNotNull(state.run?.id)
            val runId = requireNotNull(state.run).id
            val partialName = title.takeLast(8)
            openLibrary(model)
            field("Search workflows", partialName)
            click("Search")
            waitUntil(model) {
                it.catalog.query == partialName &&
                    it.catalog.records
                        .singleOrNull()
                        ?.name == title
            }
            compose.onNodeWithText("Published v1").assertExists()
            compose.onNodeWithText("Resume edited draft").assertDoesNotExist()
            captureWorkflowEvidence("workflowLibraryScreenshot", "-library")
            click(title)
            waitUntil(model) { !it.libraryVisible }
            verifyArchivedWorkflow(model, title, runId)
        } finally {
            connection.close()
        }
    }

    private fun verifyArchivedWorkflow(
        model: WorkflowsViewModel,
        title: String,
        runId: String,
    ) {
        click("Archive workflow")
        compose.onNodeWithText("Keep active").performClick()
        assertEquals(
            "active",
            model.state.value.selected
                ?.status,
        )
        click("Archive workflow")
        compose.onNodeWithText("Archive").performClick()
        waitUntil(model) { it.selected?.archived == true && it.catalog.records.isEmpty() }
        openLibrary(model)
        click("Archived")
        waitUntil(model) {
            it.catalog.records
                .singleOrNull()
                ?.name == title
        }
        click(title)
        waitUntil(model) { it.selected?.name == title && it.selected?.archived == true }
        compose.onNodeWithText("Archived workflow").assertExists()
        compose.onNodeWithText("Publish new version").assertDoesNotExist()
        compose.onNodeWithText("Run published version").assertDoesNotExist()
        click("Trigger bindings")
        compose.onNodeWithText("Add trigger").assertDoesNotExist()
        click("completed · " + runId.take(8))
        waitUntil(model) { it.run?.id == runId && it.events.isNotEmpty() }
        click("Workflow templates")
        click("Export published template")
        waitUntil(model) { it.template.isNotBlank() }
        openLibrary(model)
        click("All")
        waitUntil(model) {
            it.catalog.filter.name == "All" &&
                it.catalog.records
                    .singleOrNull()
                    ?.name == title
        }
        compose.onNodeWithContentDescription("Clear search").performScrollTo().performClick()
        waitUntil(model) {
            it.catalog.query.isEmpty() && it.catalog.filter.name == "All" && it.catalog.load == WorkflowLoad.Ready
        }
    }

    private fun openLibrary(model: WorkflowsViewModel) {
        click("Saved workflows")
        waitUntil(model) { it.libraryVisible }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun field(
        label: String,
        text: String,
    ) = compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextReplacement(text)

    private fun waitUntil(
        model: WorkflowsViewModel,
        done: (com.gaiaframework.gaia.feature.tasks.WorkflowsState) -> Boolean,
    ) {
        compose.waitUntil(60_000) { !model.state.value.busy && done(model.state.value) }
    }
}
