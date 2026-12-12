package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkWorkflowRepository
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.feature.tasks.WorkflowsScreen
import com.gaiaframework.gaia.feature.tasks.WorkflowsViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class WorkflowComplexDesignerAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun navigateCollapsedBranchesAndExecutePublishedReleaseReview() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("workflowBridge")
        assumeNotNull(bridge)
        val connection = runBlocking { NativeAcceptanceConnection.create(checkNotNull(bridge)) }
        try {
            val repo = NetworkWorkflowRepository(connection.retrofit.create(WorkflowApi::class.java))
            val raw =
                InstrumentationRegistry
                    .getInstrumentation()
                    .context.assets
                    .open("workflows/release-readiness.json")
                    .bufferedReader()
                    .use { it.readText() }
            val graph = Json.parseToJsonElement(raw).jsonObject
            val workflow = runBlocking { repo.create("Release readiness review", graph) }
            val model = compose.runOnUiThread { WorkflowsViewModel(repo, connection.runRepository()) }
            compose.setContent { MaterialTheme { WorkflowsScreen(model, null, {}, {}, {}) } }
            compose.waitUntil(30_000) { model.state.value.capabilities != null && !model.state.value.busy }
            compose.runOnIdle { model.select(workflow.id) }
            compose.waitUntil(30_000) {
                model.state.value.selected
                    ?.id == workflow.id &&
                    !model.state.value.busy
            }
            click("Full screen")
            click("Arrange")
            val compact =
                InstrumentationRegistry
                    .getInstrumentation()
                    .targetContext.resources.configuration.screenWidthDp < 600
            click(if (compact) "Top to bottom" else "Left to right")
            click("Hide inspector")
            click("Fit")
            graphCount("16 steps · 18 connections")
            captureWorkflowEvidence("workflowLibraryScreenshot", "-overview")
            click("Show inspector")
            click("Collapse Manual review")
            graphCount("16 steps · 4 hidden · 18 connections")
            click("Find step")
            val field = hasText("Find by name, kind or group") and hasSetTextAction()
            compose.onNode(field).performTextReplacement("Owner approval")
            val match = hasText("Owner approval") and hasClickAction() and hasAnyAncestor(hasTestTag("workflow-outline-results"))
            compose.onNode(match).performClick()
            graphCount("16 steps · 18 connections")
            changeApproveRoute(model, "Wait for rollout", "window")
            findStep("Owner approval")
            changeApproveRoute(model, "Post approval note", "note")
            findStep("Owner approval")
            click("Hide inspector")
            click("Fit")
            click("Focus")
            compose.onNode(hasText("100%") and hasAnyAncestor(isDialog())).assertExists()
            captureWorkflowEvidence("workflowLibraryScreenshot", "-focused")
            verifyImmersiveInspector()
            click("Show inspector")
            click("Done")
            click("Save draft")
            compose.waitUntil(30_000) {
                !model.state.value.busy &&
                    model.state.value.message
                        .startsWith("Saved draft")
            }
            val saved = runBlocking { repo.get(workflow.id) }
            assertEquals(graph["edges"], saved.draft["edges"])
            assertEquals(graph["nodes"], saved.draft["nodes"])
            val diagnostics = runBlocking { repo.validate(workflow.id, saved.draft) }
            assertEquals(emptyList<String>(), diagnostics)
            val version = runBlocking { repo.publish(workflow.id, saved.revision, UUID.randomUUID().toString()) }
            val run =
                runBlocking {
                    repo.start(
                        workflow.id,
                        version,
                        Json.parseToJsonElement("""{"manual":false,"healthy":false}"""),
                        "native",
                        UUID.randomUUID().toString(),
                    )
                }
            compose.waitUntil(45_000) { runBlocking { repo.execution(run.id).status == "completed" } }
            val result = runBlocking { repo.execution(run.id) }
            assertEquals("\"needs-work\"", result.output.toString())
        } finally {
            connection.close()
        }
    }

    private fun verifyImmersiveInspector() {
        val dialog = hasAnyAncestor(isDialog())
        val canvas = compose.onNode(dialog and hasContentDescription("Workflow canvas"))
        val owner = compose.onNode(dialog and hasContentDescription("Select step owner"))

        compose.onNode(dialog and hasContentDescription("Zoom out")).performClick()
        val originalHeight = canvas.fetchSemanticsNode().boundsInRoot.height
        val originalCenter = owner.fetchSemanticsNode().boundsInRoot.center
        compose.onNode(dialog and hasContentDescription("Enter immersive mode")).performClick()

        assertTrue(canvas.fetchSemanticsNode().boundsInRoot.height > originalHeight)
        compose.onNode(dialog and hasText("80%")).assertExists()
        compose.onNode(dialog and hasContentDescription("Focus")).assertExists()
        owner.performClick()
        compose.onNode(hasText("Step ID · owner")).assertExists()
        compose.onNode(hasContentDescription("Close inspector")).performClick()
        compose.onNode(dialog and hasContentDescription("Exit immersive mode")).performClick()

        compose.onNode(dialog and hasText("80%")).assertExists()
        compose.onNode(dialog and hasText("Show inspector")).assertExists()
        val restoredCenter = owner.fetchSemanticsNode().boundsInRoot.center
        assertEquals(originalCenter.x, restoredCenter.x, 2f)
        assertEquals(originalCenter.y, restoredCenter.y, 2f)
    }

    private fun changeApproveRoute(
        model: WorkflowsViewModel,
        label: String,
        id: String,
    ) {
        click("Connect")
        click("Connect approve")
        findStep(label)
        val edges =
            Json
                .parseToJsonElement(model.state.value.draft)
                .jsonObject
                .getValue("edges")
                .jsonArray
        val approval = edges.map { it.jsonObject }.single { it["id"]?.jsonPrimitive?.content == "owner-approve" }
        assertEquals(id, approval["to"]?.jsonPrimitive?.content)
    }

    private fun findStep(label: String) {
        click("Find step")
        compose.onNode(hasText("Find by name, kind or group") and hasSetTextAction()).performTextReplacement(label)
        compose.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(hasTestTag("workflow-outline-results"))).performClick()
    }

    private fun graphCount(label: String) = compose.onNode(hasText(label) and hasAnyAncestor(isDialog())).assertExists()

    private fun click(label: String) {
        val button = hasText(label) and hasClickAction()
        val scrollable = button and hasAnyAncestor(hasScrollAction())
        if (compose.onAllNodes(scrollable).fetchSemanticsNodes().isNotEmpty()) compose.onNode(scrollable).performScrollTo()
        compose.onNode(button).performClick()
    }
}
