package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkWorkflowRepository
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.core.network.WorkflowExecutionResponseDto
import com.gaiaframework.gaia.feature.tasks.WorkflowsScreen
import com.gaiaframework.gaia.feature.tasks.WorkflowsState
import com.gaiaframework.gaia.feature.tasks.WorkflowsViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.UUID

private interface WorkflowAcceptanceDelivery {
    @POST("workflows/{id}/bindings/{binding}/deliveries")
    suspend fun deliver(
        @Path("id") id: String,
        @Path("binding") binding: String,
        @Header("Idempotency-Key") key: String,
        @Body payload: JsonObject,
    ): WorkflowExecutionResponseDto
}

class WorkflowDesignerAcceptanceTest {
    private val transportOffline =
        java.util.concurrent.atomic
            .AtomicBoolean(false)

    private val failVersionReads =
        java.util.concurrent.atomic
            .AtomicBoolean(false)
    private val releaseVersionRead = java.util.concurrent.CountDownLatch(1)

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun diagramVersionsAndTriggerAfterBackgroundResume() {
        val bridge = InstrumentationRegistry.getArguments().getString("workflowBridge")
        assumeNotNull(bridge)
        val connection = runBlocking { NativeAcceptanceConnection.create(checkNotNull(bridge)) }
        try {
            val appClient =
                connection.client
                    .newBuilder()
                    .addNetworkInterceptor { chain ->
                        if (failVersionReads.get() &&
                            chain.request().method == "GET" &&
                            chain
                                .request()
                                .url.encodedPath
                                .endsWith("/versions")
                        ) {
                            releaseVersionRead.await(30, java.util.concurrent.TimeUnit.SECONDS)
                            throw java.io.IOException("Fixture failed the history read")
                        }
                        if (transportOffline.get()) {
                            chain.connection()?.socket()?.close()
                            throw java.io.IOException("Test connection interrupted")
                        }
                        chain.proceed(chain.request())
                    }.build()
            val appTransport =
                connection.retrofit
                    .newBuilder()
                    .client(appClient)
                    .build()
            val repository = NetworkWorkflowRepository(appTransport.create(WorkflowApi::class.java))
            val model = compose.runOnUiThread { WorkflowsViewModel(repository, connection.runRepository()) }
            compose.setContent { MaterialTheme { WorkflowsScreen(model, null, {}, {}, {}) } }
            waitFor(model) { it.capabilities != null }
            val suffix = UUID.randomUUID().toString().take(8)
            click("New workflow")
            field("Workflow name", "Android designer " + suffix)
            createDiagram(model)
            click("Save draft")
            waitFor(model) { it.selected != null }
            click("Validate draft")
            waitFor(model) { it.message == "Draft is valid." }
            verifyHistoryFailureAndRetry(model)
            reviseAndRestore(model)
            verifyBackgroundDelivery(connection, model, suffix)
            verifyTypedInspector(model)
            verifyNamedChildren(model, repository, suffix)
        } finally {
            connection.close()
        }
    }

    private fun verifyHistoryFailureAndRetry(model: WorkflowsViewModel) {
        failVersionReads.set(true)
        click("Publish first version")
        compose.waitUntil(30_000) {
            model.state.value.selected
                ?.publishedVersion == 1 &&
                model.state.value.versionLoad == com.gaiaframework.gaia.feature.tasks.WorkflowLoad.Loading
        }
        click("Published versions")
        compose.onNodeWithText("Loading published versions…").assertExists()
        releaseVersionRead.countDown()
        waitFor(model) { it.versionLoad == com.gaiaframework.gaia.feature.tasks.WorkflowLoad.Failed }
        compose.onNodeWithText("Published versions could not be loaded.").assertExists()
        field("Workflow name", "Edited while version history was unavailable")
        failVersionReads.set(false)
        click("Retry versions")
        waitFor(model) { it.chosenVersion == 1 && it.versionLoad == com.gaiaframework.gaia.feature.tasks.WorkflowLoad.Ready }
        assertEquals("Edited while version history was unavailable", model.state.value.name)
        click("Published versions")
    }

    private fun createDiagram(model: WorkflowsViewModel) {
        click("Full screen")
        val dialog = hasAnyAncestor(isDialog())
        compose.onNode(dialog and hasText("Fit") and hasClickAction()).performClick()
        compose.onNode(dialog and hasContentDescription("Zoom in")).performClick()
        val card = compose.onNode(dialog and hasContentDescription("Select step result"))
        val canvas = compose.onNode(dialog and hasContentDescription("Workflow canvas"))
        val previous = card.fetchSemanticsNode().boundsInRoot.center
        canvas.performMouseInput {
            moveTo(Offset(32f, 32f))
            press(MouseButton.Secondary)
            moveTo(Offset(72f, 60f))
            release(MouseButton.Secondary)
        }
        compose.waitForIdle()
        assertEquals(
            40f,
            card
                .fetchSemanticsNode()
                .boundsInRoot.center.x - previous.x,
            3f,
        )
        compose.onNode(dialog and hasText("Fit") and hasClickAction()).performClick()
        card.performClick()
        card.performTouchInput {
            down(center)
            advanceEventTime(800)
            moveBy(Offset(34f, 18f))
            moveBy(Offset(18f, 12f))
            up()
        }
        waitFor(model) { "result" in (Json.parseToJsonElement(it.draft).jsonObject["layout"] as? JsonObject).orEmpty() }
        compose.onNode(dialog and hasText("Add a step")).performScrollTo().performClick()
        compose.onNode(dialog and hasText("timer") and hasClickAction()).performScrollTo().performClick()
        field("Delay in milliseconds", "50")
        field("Step ID", "wait-for-review")
        compose.onNodeWithText("Insert step").performClick()
        waitFor(model) { it.draft.contains("wait-for-review") }
        compose.onNode(dialog and hasText("Add group")).performScrollTo().performClick()
        field("Group name", "Verification")
        compose.onNode(hasContentDescription("Include step wait-for-review in group")).performScrollTo().performClick()
        compose.onNodeWithText("Save group").performClick()
        waitFor(model) { it.draft.contains("Verification") }
        compose.onNode(dialog and hasText("Collapse Verification")).performScrollTo().performClick()
        compose.onNode(dialog and hasText("Expand Verification")).performScrollTo().performClick()
        compose.onNode(dialog and hasText("1 step")).assertExists()
        compose.onNode(dialog and hasText("Fit") and hasClickAction()).performClick()
        captureWorkflowEvidence("workflowScreenshot")
        compose.onNode(dialog and hasText("Done")).performClick()
    }

    private fun verifyTypedInspector(model: WorkflowsViewModel) {
        val raw = """{"schemaVersion":1,"entry":"task","nodes":[{"id":"task","kind":"tool","function":{"kind":"registered","name":"fixture"},
            "arguments":{"enabled":{"literal":true},"payload":{"literal":{"limit":5,"flags":[false,3]}},
            "identity":{"from":"input","path":["owner","id"]}},"requireApproval":true,"metadata":{"futureField":22}},
            {"id":"done","kind":"output"}],"edges":[{"id":"next","from":"task","outcome":"success","to":"done"}],
            "layout":{"task":{"x":-400,"y":-180,"port":"left"}},"futureGraph":["keep"]}"""
        val original = Json.parseToJsonElement(raw).jsonObject
        compose.runOnIdle {
            model.newDraft()
            model.editGraph(raw)
        }
        click("Full screen")
        val dialog = hasAnyAncestor(isDialog())
        val card = compose.onNode(dialog and hasContentDescription("Select step task"))
        checkMovingDestinationKeepsPendingConnection(model)
        card.performClick()
        card.performTouchInput {
            down(center)
            advanceEventTime(800)
            moveBy(Offset(25f, 12f))
            moveBy(Offset(15f, 8f))
            up()
        }

        fun position(draft: String) =
            Json
                .parseToJsonElement(draft)
                .jsonObject
                .getValue("layout")
                .jsonObject
                .getValue("task")
                .jsonObject
        waitFor(model) {
            position(it.draft)
                .getValue("x")
                .jsonPrimitive.content
                .toFloat() != -400f
        }
        val moved = position(model.state.value.draft)
        val x =
            moved
                .getValue("x")
                .jsonPrimitive.content
                .toFloat()
        org.junit.Assert.assertTrue(x > -400f && x < 0f)
        assertEquals("left", moved.getValue("port").jsonPrimitive.content)
        compose.onNode(dialog and hasText("Edit step")).performScrollTo().performClick()
        click("Advanced step JSON")
        field("Step configuration JSON", "{}")
        field("Step configuration JSON", """{"id":"task","kind":"output","value":{"op":{}}}""")
        field("Step configuration JSON", """{"id":"task","kind":"output","value":{"from":"step","nodeId":{},"path":[{}]}}""")
        field(
            "Step configuration JSON",
            original
                .getValue("nodes")
                .jsonArray
                .first()
                .toString(),
        )
        click("Hide step JSON")
        field("Step label", "Preserved fields")
        compose.onNode(dialog and hasText("Apply step changes")).performScrollTo().performClick()
        val actual = Json.parseToJsonElement(model.state.value.draft).jsonObject
        val step =
            actual
                .getValue("nodes")
                .jsonArray
                .first()
                .jsonObject
        assertEquals("Preserved fields", step.getValue("label").jsonPrimitive.content)
        assertEquals(original.getValue("nodes").jsonArray.first(), JsonObject(step - "label"))
        assertEquals(original - "nodes" - "layout", actual - "nodes" - "layout")
        assertEquals(moved, actual.getValue("layout").jsonObject.getValue("task"))
        compose.onNode(dialog and hasText("Done")).performClick()
    }

    private fun checkMovingDestinationKeepsPendingConnection(model: WorkflowsViewModel) {
        val dialog = hasAnyAncestor(isDialog())
        compose.onNode(dialog and hasContentDescription("Select step task")).performClick()
        compose.onNode(dialog and hasText("Connect") and hasClickAction()).performClick()
        compose.onNodeWithText("Connect success").performClick()
        val before = Json.parseToJsonElement(model.state.value.draft).jsonObject
        val destination = compose.onNode(dialog and hasContentDescription("Select step done"))
        val move = destination.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Move right" }
        compose.runOnUiThread { org.junit.Assert.assertTrue(move.action()) }
        waitFor(model) { Json.parseToJsonElement(it.draft).jsonObject["layout"] != before["layout"] }
        assertEquals(before["edges"], Json.parseToJsonElement(model.state.value.draft).jsonObject["edges"])
        compose.onNode(dialog and hasText("Cancel connection")).performClick()
    }

    private fun verifyNamedChildren(
        model: WorkflowsViewModel,
        repository: NetworkWorkflowRepository,
        suffix: String,
    ) {
        val childName = "Published child " + suffix
        val output = """{"schemaVersion":1,"entry":"result","nodes":[{"id":"result","kind":"output","value":{"literal":1}}],"edges":[]}"""
        val child =
            runBlocking {
                val row = repository.create(childName, Json.parseToJsonElement(output).jsonObject)
                repository.publish(row.id, row.revision, UUID.randomUUID().toString())
                val changed = Json.parseToJsonElement(output.replace("literal\":1", "literal\":2")).jsonObject
                val saved = repository.save(row.id, changed, repository.get(row.id).revision)
                repository.publish(row.id, saved.revision, UUID.randomUUID().toString())
                row
            }
        compose.runOnIdle { model.newDraft() }
        field("Workflow name", "Android child references " + suffix)
        click("Full screen")
        val dialog = hasAnyAncestor(isDialog())
        compose.onNode(dialog and hasContentDescription("Select step result")).performClick()

        fun add(
            kind: String,
            configure: () -> Unit,
        ) {
            compose.onNode(dialog and hasText("Add a step")).performScrollTo().performClick()
            compose.onNode(dialog and hasText(kind) and hasClickAction()).performScrollTo().performClick()
            field("Step ID", "step-" + kind)
            configure()
            compose.onNodeWithText("Insert step").performClick()
            waitFor(model) { it.draft.contains("step-" + kind) }
        }
        add("subworkflow") { pickChild(childName, 1) }
        add("forEach") { pickChild(childName, 2) }
        add("parallel") {
            click("Branch first")
            pickChild(childName, 1)
            click("Branch first")
            click("Add branch")
            click("Branch branch-1")
            pickChild(childName, 2)
        }
        compose.onNode(dialog and hasText("Done")).performClick()
        click("Save draft")
        waitFor(model) { it.selected != null }
        click("Publish first version")
        waitFor(model) { it.selected?.publishedVersion == 1 }
        val savedGraph = runBlocking { repository.version(requireNotNull(model.state.value.selected).id, 1) }
        val nodes =
            savedGraph
                .getValue("nodes")
                .jsonArray
                .map { it.jsonObject }
                .associateBy { it.getValue("kind").jsonPrimitive.content }
        val branches =
            nodes
                .getValue("parallel")
                .getValue("branches")
                .jsonArray
                .map { it.jsonObject }
        val refs = listOf(nodes.getValue("subworkflow"), nodes.getValue("forEach")) + branches
        assertEquals(listOf("1", "2", "1", "2"), refs.map { it.getValue("version").jsonPrimitive.content })
        assertEquals(setOf(child.id), refs.map { it.getValue("workflowId").jsonPrimitive.content }.toSet())
    }

    private fun pickChild(
        name: String,
        version: Int,
    ) {
        click("Choose child workflow")
        field("Find child workflow", name)
        val row = hasText(name) and hasClickAction() and !hasSetTextAction()
        compose.waitUntil(30_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(row).performScrollTo().performClick()
        val versionLabel = "Use version " + version
        compose.waitUntil(30_000) { compose.onAllNodes(hasText(versionLabel) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        click(versionLabel)
    }

    private fun reviseAndRestore(model: WorkflowsViewModel) {
        click("Edit graph and connections")
        val original = model.state.value.draft
        val graph = Json.parseToJsonElement(original).jsonObject
        assertNotNull(graph["layout"])
        field("Workflow graph JSON", original.replace("wait-for-review", "updated-timer"))
        click("Publish new version")
        waitFor(model) { it.selected?.publishedVersion == 2 }
        click("Published versions")
        click("Version 1")
        waitFor(model) { it.chosenVersion == 1 }
        captureWorkflowEvidence("workflowLibraryScreenshot", "-versions")
        click("Compare with draft")
        compose.onNodeWithText("Hide differences").assertExists()
        compose.onNodeWithText("Definition.nodes.wait-for-review", substring = true).assertExists()
        click("Restore to draft")
        compose.onNodeWithText("Restore draft").performClick()
        waitFor(model) { it.draft.contains("wait-for-review") && it.selected?.publishedVersion == 2 }
        assertEquals(1, model.state.value.chosenVersion)
    }

    private fun verifyBackgroundDelivery(
        connection: NativeAcceptanceConnection,
        model: WorkflowsViewModel,
        suffix: String,
    ) {
        click("Trigger bindings")
        click("Webhook")
        field("Webhook source ID", "designer-" + suffix)
        click("Add trigger")
        waitFor(model) { it.bindings.any { binding -> binding.status == "active" } }
        val binding =
            model.state.value.bindings
                .single()
        assertEquals(1, binding.version)
        val id = requireNotNull(model.state.value.selected).id
        val key = UUID.randomUUID().toString()
        field("Workflow name", "Unsaved offline edit " + suffix)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        transportOffline.set(true)
        val execution =
            runBlocking {
                connection.retrofit
                    .create(WorkflowAcceptanceDelivery::class.java)
                    .deliver(
                        id,
                        binding.id,
                        key,
                        buildJsonObject {
                            put("source", "android-test")
                        },
                    ).execution
            }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor(model) { it.retryReads }
        transportOffline.set(false)
        click("Refresh connection")
        waitFor(model) { state -> state.executions.any { it.id == execution.id } }
        assertEquals("Unsaved offline edit " + suffix, model.state.value.name)
        val listed =
            model.state.value.executions
                .first { it.id == execution.id }
        click(listed.status + " · " + listed.id.take(8))
        waitFor(model) { it.run?.status == "completed" }
        assertEquals(
            1,
            model.state.value.run
                ?.version,
        )
        click("Retire trigger")
        compose.onNodeWithText("Retire").performClick()
        waitFor(model) { it.bindings.none { binding -> binding.status == "active" } }
    }

    private fun click(label: String) = compose.onNode(hasText(label) and hasClickAction()).performScrollTo().performClick()

    private fun field(
        label: String,
        value: String,
    ) = compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextReplacement(value)

    private fun waitFor(
        model: WorkflowsViewModel,
        ready: (WorkflowsState) -> Boolean,
    ) {
        compose.waitUntil(45_000) { !model.state.value.busy && ready(model.state.value) }
    }
}

internal fun captureWorkflowEvidence(
    argument: String,
    suffix: String = "",
) {
    val name = InstrumentationRegistry.getArguments().getString(argument) ?: return
    require(name.matches(Regex("[A-Za-z0-9_-]{1,80}")))
    if (argument == "workflowLibraryScreenshot") {
        androidx.test.espresso.Espresso
            .closeSoftKeyboard()
    }
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    androidx.test.uiautomator.UiDevice
        .getInstance(instrumentation)
        .waitForIdle()
    val root = requireNotNull(instrumentation.targetContext.getExternalFilesDir("workflow-design"))
    val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
    java.io.File(root, name + suffix + ".png").outputStream().use { out ->
        check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out))
    }
    image.recycle()
}
