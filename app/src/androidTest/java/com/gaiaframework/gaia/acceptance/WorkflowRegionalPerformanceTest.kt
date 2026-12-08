package com.gaiaframework.gaia

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.gaiaframework.gaia.core.data.features.NetworkWorkflowRepository
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.feature.tasks.WorkflowsScreen
import com.gaiaframework.gaia.feature.tasks.WorkflowsViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/** Opt-in compositor benchmark against the published regional-delivery workflow on the signed-in QA server. */
class WorkflowRegionalPerformanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val device = UiDevice.getInstance(instrumentation)
    private val packageName get() = instrumentation.targetContext.packageName

    private fun shell(command: String): String =
        ParcelFileDescriptor
            .AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand(command),
            ).bufferedReader()
            .use { it.readText() }

    @Test fun groupMembersAcrossSearchesInRegionalDraft() {
        val id = args.getString("workflowRegionalId")
        val bridge = args.getString("workflowBridge")
        assumeNotNull(id, bridge)
        val connection = runBlocking { NativeAcceptanceConnection.create(checkNotNull(bridge)) }
        try {
            val repository = NetworkWorkflowRepository(connection.retrofit.create(WorkflowApi::class.java))
            val graph = runBlocking { repository.get(checkNotNull(id)) }.draft
            assertEquals(256, graph.getValue("nodes").jsonArray.size)
            val model = compose.runOnUiThread { WorkflowsViewModel(repository, connection.runRepository()) }
            compose.setContent { MaterialTheme { WorkflowsScreen(model, null, {}, {}, {}) } }
            compose.waitUntil(30_000) { model.state.value.capabilities != null && !model.state.value.busy }
            compose.runOnIdle {
                model.newDraft()
                model.editName(
                    "QA · Android group round trip " +
                        java.util.UUID
                            .randomUUID()
                            .toString()
                            .take(8),
                )
                model.editGraph(graph.toString())
            }
            click("Full screen")
            checkFullStepLabel(graph)
            click("Add group")
            val name = compose.onNode(hasText("Group name") and hasSetTextAction())
            val search = compose.onNode(hasText("Find steps by name or ID") and hasSetTextAction())
            val visible = compose.onAllNodes(hasContentDescription("Include step ", substring = true)).fetchSemanticsNodes()
            assertTrue("Only visible picker rows should be composed", visible.size in 1 until 256)
            name.performTextReplacement("Regional dispatch")
            for (member in listOf("route-127", "gate-90")) {
                search.performTextReplacement(member.uppercase())
                compose.onNode(hasContentDescription("Include step " + member + " in group")).performClick()
            }
            search.performTextReplacement("no-such-regional-step")
            compose.onNodeWithText("No matching steps.").assertExists()
            compose.onNodeWithText("2 selected").assertExists()
            click("Save group")
            click("Collapse Regional dispatch")
            click("Expand Regional dispatch")
            click("Edit group Regional dispatch")
            search.performTextReplacement("gate-90")
            compose.onNode(hasContentDescription("Include step gate-90 in group")).performClick()
            name.performTextReplacement("Regional output")
            click("Save group")
            val changed = Json.parseToJsonElement(model.state.value.draft).jsonObject
            val group = changed.getValue("groups").jsonArray.single { it.jsonObject["label"]?.jsonPrimitive?.content == "Regional output" }
            assertEquals(
                listOf("route-127"),
                group.jsonObject
                    .getValue("nodeIds")
                    .jsonArray
                    .map { it.jsonPrimitive.content },
            )
            assertEquals(graph.getValue("nodes"), changed.getValue("nodes"))
            assertEquals(graph.getValue("edges"), changed.getValue("edges"))
            click("Done")
            click("Save draft")
            compose.waitUntil(30_000) { model.state.value.selected != null && !model.state.value.busy }
            val copyId = checkNotNull(model.state.value.selected).id
            assertTrue(copyId != id)
            assertEquals(changed, runBlocking { repository.get(copyId) }.draft)
        } finally {
            connection.close()
        }
    }

    private fun checkFullStepLabel(graph: JsonObject) {
        val label =
            graph
                .getValue("nodes")
                .jsonArray
                .single { it.jsonObject["id"]?.jsonPrimitive?.content == "route-127" }
                .jsonObject
                .getValue("label")
                .jsonPrimitive.content
        click("Find step")
        compose.onNode(hasText("Find by name, kind or group") and hasSetTextAction()).performTextReplacement("route-127")
        compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("workflow-outline-results")) and hasClickAction()).performClick()
        val heading = compose.onNode(hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val layouts = mutableListOf<TextLayoutResult>()
        heading.performScrollTo().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("The inspector must display the entire step name", layouts.single().let { !it.hasVisualOverflow })
    }

    @Test fun measureExpandedRegionalTree() {
        val id = args.getString("workflowRegionalId")
        val bridge = args.getString("workflowBridge")
        assumeNotNull(id, bridge)
        val connection = runBlocking { NativeAcceptanceConnection.create(checkNotNull(bridge)) }
        try {
            val repo = NetworkWorkflowRepository(connection.retrofit.create(WorkflowApi::class.java))
            val saved = runBlocking { repo.get(checkNotNull(id)) }
            val nodes = saved.draft.getValue("nodes").jsonArray
            val control = args.getString("workflowBenchmarkControl") == "true"
            assertEquals(if (control) 2 else 256, nodes.size)
            assertEquals(if (control) 1 else 128, nodes.count { it.jsonObject["kind"]?.jsonPrimitive?.content == "output" })
            assertEquals(
                if (control) 1 else 255,
                saved.draft
                    .getValue("edges")
                    .jsonArray.size,
            )
            val label =
                nodes
                    .single { it.jsonObject["id"]?.jsonPrimitive?.content == "route-127" }
                    .jsonObject
                    .getValue(
                        "label",
                    ).jsonPrimitive.content
            val model = compose.runOnUiThread { WorkflowsViewModel(repo, connection.runRepository()) }
            compose.setContent { MaterialTheme { WorkflowsScreen(model, null, {}, {}, {}) } }
            compose.waitUntil(30_000) { model.state.value.capabilities != null && !model.state.value.busy }
            compose.runOnIdle { model.select(checkNotNull(id)) }
            compose.waitUntil(45_000) {
                model.state.value.selected
                    ?.id == id &&
                    !model.state.value.busy
            }
            click("Full screen")
            click("Hide inspector")
            click("Find step")
            compose.onNode(hasText("Find by name, kind or group") and hasSetTextAction()).performTextReplacement("route-127")
            compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("workflow-outline-results")) and hasClickAction()).performClick()
            click("Fit")
            captureWorkflowEvidence("workflowLibraryScreenshot", "-overview")
            click("Focus")
            compose.onNode(hasText("100%") and hasAnyAncestor(isDialog())).assertExists()
            compose.onAllNodes(hasText(label) and hasAnyAncestor(isDialog())).assertCountEquals(2)
            if (args.getString("workflowOnlyHit") == "true") {
                verifyPhysicalEditing(model)
                return
            }
            captureWorkflowEvidence("workflowLibraryScreenshot", "-focused")
            repeat(3) { zoom("Zoom out") }
            captureWorkflowEvidence("workflowLibraryScreenshot", "-medium")
            click("Focus")
            measure("fit-focus") {
                repeat(4) {
                    click("Fit")
                    click("Focus")
                }
            }
            measure("zoom") {
                repeat(4) {
                    zoom("Zoom out")
                    zoom("Zoom in")
                }
            }
            measureTouchZoom()
            zoom("Zoom out")
            measure("detail-transition") {
                repeat(4) {
                    zoom("Zoom out")
                    zoom("Zoom in")
                }
            }
            zoom("Zoom in")
            val nativeCanvas = checkNotNull(device.findObject(By.desc("Workflow canvas")))
            measure("pinch") {
                repeat(2) {
                    nativeCanvas.pinchOpen(0.32f, 540)
                    nativeCanvas.pinchClose(0.32f, 540)
                }
            }
            click("Fit")
            click("Focus")
            val canvas =
                compose
                    .onNode(
                        hasContentDescription("Workflow canvas") and hasAnyAncestor(isDialog()),
                    ).fetchSemanticsNode()
                    .boundsInWindow
            File(checkNotNull(instrumentation.targetContext.getExternalFilesDir("workflow-design")), "regional-viewport.txt")
                .writeText("viewport=" + canvas + " density=" + instrumentation.targetContext.resources.displayMetrics.density)
            val x = (canvas.left + canvas.width * .28f).toInt()
            val y = (canvas.top + canvas.height * .3f).toInt()
            val end = (canvas.bottom - canvas.height * .3f).toInt()
            measure("pan") {
                repeat(3) {
                    device.swipe(x, y, x, end, 35)
                    device.swipe(x, end, x, y, 35)
                }
            }
            if (!control && args.getString("workflowVerifyHit") == "true") verifyPhysicalEditing(model)
        } finally {
            connection.close()
        }
    }

    private fun measureTouchZoom() {
        val minus = screenCenter("Zoom out")
        val plus = screenCenter("Zoom in")
        measure("touch-zoom") {
            repeat(7) { index ->
                val point = if (index % 2 == 0) minus else plus
                tapScreen(point)
                SystemClock.sleep(160)
            }
        }
        compose.onNode(hasText("80%") and hasAnyAncestor(isDialog())).assertExists()
        zoom("Zoom in")
    }

    private fun tapScreen(point: android.graphics.Point) {
        val down = SystemClock.uptimeMillis()
        injectTouch(down, MotionEvent.ACTION_DOWN, point.x.toFloat(), point.y.toFloat())
        injectTouch(down, MotionEvent.ACTION_UP, point.x.toFloat(), point.y.toFloat())
    }

    private fun screenCenter(description: String): android.graphics.Point {
        val node = compose.onNode(hasContentDescription(description) and hasAnyAncestor(isDialog())).fetchSemanticsNode()
        return compose.runOnIdle {
            val bounds = node.boundsInWindow
            check(!bounds.isEmpty) { "$description must be visible before injecting touch" }
            val coordinates = node.layoutInfo.coordinates
            val center = coordinates.localToScreen(coordinates.windowToLocal(bounds.center))
            android.graphics.Point(center.x.roundToInt(), center.y.roundToInt())
        }
    }

    private fun verifyPhysicalEditing(model: WorkflowsViewModel) {
        click("Fit")
        click("Focus")
        zoom("Zoom out")
        val target = screenCenter("Select step route-126")
        tapScreen(target)
        val graph = Json.parseToJsonElement(model.state.value.draft).jsonObject
        val node = graph.getValue("nodes").jsonArray.single { it.jsonObject["id"]?.jsonPrimitive?.content == "route-126" }
        val caption =
            node.jsonObject
                .getValue("label")
                .jsonPrimitive.content
        compose.onAllNodes(hasText(caption) and hasAnyAncestor(isDialog())).assertCountEquals(2)
        val start =
            graph
                .getValue("layout")
                .jsonObject
                .getValue("route-126")
                .jsonObject
                .getValue("x")
                .jsonPrimitive.content
                .toFloat()
        dragFrom(target.x.toFloat(), target.y.toFloat(), 68f)
        compose.waitForIdle()
        val current = Json.parseToJsonElement(model.state.value.draft).jsonObject
        val x =
            current
                .getValue("layout")
                .jsonObject
                .getValue("route-126")
                .jsonObject
                .getValue("x")
                .jsonPrimitive.content
                .toFloat()
        val density = instrumentation.targetContext.resources.displayMetrics.density
        assertEquals("World-space drag distance at 80% zoom", 68f / (density * 0.8f), x - start, 4f)
    }

    private fun dragFrom(
        x: Float,
        y: Float,
        deltaX: Float,
    ) {
        val down = SystemClock.uptimeMillis()

        injectTouch(down, MotionEvent.ACTION_DOWN, x, y)
        val hold = ViewConfiguration.getLongPressTimeout().toLong() + 250
        SystemClock.sleep(hold)
        compose.mainClock.advanceTimeBy(hold)
        compose.waitForIdle()
        for (step in 1..12) {
            injectTouch(down, MotionEvent.ACTION_MOVE, x + deltaX * step / 12f, y)
            SystemClock.sleep(22)
            compose.mainClock.advanceTimeBy(22)
        }
        injectTouch(down, MotionEvent.ACTION_UP, x + deltaX, y)
    }

    private fun injectTouch(
        down: Long,
        action: Int,
        x: Float,
        y: Float,
    ) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue("Touch $action at ($x, $y) was not injected", instrumentation.uiAutomation.injectInputEvent(event, true))
        } finally {
            event.recycle()
        }
    }

    private fun click(label: String) {
        val match = hasText(label) and hasClickAction()
        val scroller = match and hasAnyAncestor(hasScrollAction())
        if (compose.onAllNodes(scroller).fetchSemanticsNodes().isNotEmpty()) compose.onNode(scroller).performScrollTo()
        compose.onNode(match).performClick()
    }

    private fun zoom(label: String) {
        compose.onNode(hasContentDescription(label) and hasAnyAncestor(isDialog())).performClick()
    }

    private fun measure(
        stage: String,
        gesture: () -> Unit,
    ) {
        val dir = checkNotNull(instrumentation.targetContext.getExternalFilesDir("workflow-design"))
        shell("dumpsys gfxinfo " + packageName + " reset")
        val start = System.nanoTime()
        gesture()
        compose.waitForIdle()
        SystemClock.sleep(120)
        val raw = shell("dumpsys gfxinfo " + packageName + " framestats")
        File(dir, "regional-" + stage + ".txt").writeText(raw)
        val timings = mutableListOf<Long>()
        var slowest = 0L
        var slowestPhases = ""
        var late = 0
        var columns = emptyList<String>()
        for (line in raw.lineSequence()) {
            if (line.startsWith("Flags,") && line.contains(",IntendedVsync,")) {
                columns = line.split(',')
                continue
            }
            if (!line.startsWith("0,") || columns.isEmpty()) continue
            val row = line.split(',')

            fun number(name: String) = row.getOrNull(columns.indexOf(name))?.toLongOrNull() ?: 0L
            val intended = number("IntendedVsync")
            val complete = number("FrameCompleted")
            if (intended < start || complete <= intended || complete - intended > 60_000_000_000) continue
            timings += complete - intended
            if (complete - intended > slowest) {
                slowest = complete - intended
                slowestPhases = describePhases(intended, number("HandleInputStart"), number("SyncQueued"), complete)
            }
            val deadline = number("FrameDeadline")
            if (deadline > intended && complete > deadline) late++
        }
        assertTrue("Missing hardware-rendered frames for " + stage, timings.size >= 3)
        timings.sort()

        fun percentile(p: Double) = timings[((timings.size - 1) * p).toInt()] / 1_000_000.0
        val report =
            stage + " frames=" + timings.size + " deadlineMisses=" + late + " p50ms=" + percentile(.5) + " p95ms=" + percentile(.95) +
                " maxMs=" +
                percentile(1.0) + slowestPhases
        File(dir, "regional-" + stage + "-summary.txt").writeText(report)
        android.util.Log.i("WorkflowFrameTiming", report)
    }

    private fun describePhases(
        intended: Long,
        input: Long,
        queued: Long,
        complete: Long,
    ): String {
        if (input !in intended..queued || queued > complete) return ""
        val nanosPerMs = 1_000_000.0
        return " maxPreInputMs=" + (input - intended) / nanosPerMs +
            " maxUiMs=" + (queued - input) / nanosPerMs +
            " maxPostQueueMs=" + (complete - queued) / nanosPerMs
    }
}
