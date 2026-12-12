package com.gaiaframework.gaia.feature.tasks

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowRenderWindowTest {
    @Test fun immersiveRoundTripKeepsTheSameGraphPointAtTheCenter() {
        val nodes = List(256) { GraphNode("step-$it", "condition", "Step $it", GraphPoint(120f, 120f * it)) }
        val camera = CanvasViewport()
        val selected = nodes[90]
        camera.resize(nodes, 384f, 512f, selected.id, CanvasPanel(600f))
        camera.transform(camera.size / 2f, Offset(19f, -76f), 0.8f)
        val originalOffset = camera.project(selected.position) - camera.size / 2f

        camera.resize(nodes, 384f, 750f, selected.id, CanvasPanel(750f, immersive = true))
        assertEquals(0.8f, camera.scale)
        assertEquals(originalOffset, camera.project(selected.position) - camera.size / 2f)
        assertTrue(checkNotNull(camera.retainedWindow).covers(camera))

        val pan = Offset(43f, 45f)
        camera.transform(camera.size / 2f, pan, 1f)
        camera.resize(nodes, 384f, 512f, selected.id, CanvasPanel(600f))
        assertEquals(0.8f, camera.scale)
        assertEquals(originalOffset + pan, camera.project(selected.position) - camera.size / 2f)
    }

    @Test fun immersiveFitLeavesRoomForFloatingToolsAndPreservesExplicitZoom() {
        val nodes = List(8) { GraphNode("step-$it", "transform", "Step $it", GraphPoint(0f, 120f * it)) }
        val camera = CanvasViewport()
        camera.resize(nodes, 384f, 500f, "step-0")
        val initialScale = camera.scale

        camera.resize(nodes, 384f, 750f, "step-0", CanvasPanel(750f, immersive = true))
        assertEquals(initialScale, camera.scale)
        camera.fit(nodes, 384f, 750f)
        assertTrue(camera.project(nodes.first().position).y >= 71f)
        assertTrue(camera.project(nodes.last().position).y + NODE_HEIGHT * camera.scale <= 679f)
        camera.fit(nodes, 384f, 750f, connecting = true)
        assertTrue(camera.project(nodes.first().position).y >= 123f)
        val fittedScale = camera.scale

        camera.resize(nodes, 384f, 500f, "step-0")
        assertEquals(fittedScale, camera.scale)
    }

    @Test fun backDismissesOnlyTheTopDesignerLayer() {
        assertEquals(StudioMode.Immersive, StudioMode.Inspecting.back())
        assertEquals(StudioMode.Fullscreen, StudioMode.Immersive.back())
        assertEquals(StudioMode.Embedded, StudioMode.Fullscreen.back())
    }

    @Test fun largeWorkflowStartsAtReadableEntryAndHonorsExplicitFitAfterResize() {
        val nodes = List(256) { GraphNode("step-$it", "transform", "Step $it", GraphPoint(120f, 120f * it)) }
        val camera = CanvasViewport()
        camera.resize(nodes, 400f, 240f, "step-90")
        assertEquals(1f, camera.scale)
        assertEquals(Offset(120f, 84f), camera.project(nodes[90].position))

        camera.fit(nodes, 400f, 240f)
        camera.resize(nodes, 400f, 720f, "step-90")
        assertTrue(camera.scale < 0.1f)
        assertTrue(camera.project(nodes.first().position).y >= 0f)
        assertTrue(camera.project(nodes.last().position).y < 720f)
    }

    @Test fun fitAndPanKeepBothEndsOfALongChainAtSubOnePercentZoom() {
        val nodes = List(256) { GraphNode("step-$it", "transform", "Step $it", GraphPoint(it * 300f, 0f)) }
        val camera = CanvasViewport()
        camera.resize(nodes, 358f, 240f, "step-0")
        camera.fit(nodes, 358f, 240f)

        val fitted = camera.scale
        assertTrue(fitted > 0f && fitted < 0.01f)
        assertEquals(16f, camera.project(nodes.first().position).x, 0.01f)
        assertEquals(342f, camera.project(nodes.last().position).x + NODE_WIDTH * fitted, 0.01f)

        val focus = Offset(179f, 120f)
        camera.transform(focus, Offset(4f, 0f), 1f)
        assertEquals(fitted, camera.scale)
        assertEquals(20f, camera.project(nodes.first().position).x, 0.01f)
        camera.transform(focus, Offset.Zero, 2f)
        assertEquals(fitted * 2f, camera.scale)
        camera.transform(focus, Offset.Zero, 0.25f)
        assertEquals(fitted, camera.scale)

        camera.center(nodes.last().position, 358f, 240f)
        assertEquals(1f, camera.scale)
        assertTrue(checkNotNull(camera.retainedWindow).covers(camera))
    }

    @Test fun smallWorkflowStillFitsOnOpening() {
        val nodes = listOf(GraphNode("result", "output", "Result", GraphPoint(0f, 0f)))
        val camera = CanvasViewport()
        camera.resize(nodes, 400f, 240f, "result")
        assertEquals(1.25f, camera.scale)
    }

    @Test fun repeatedPansAcrossASnapBoundaryKeepTheSameRenderLayer() {
        val nodes = List(256) { GraphNode("step-$it", "transform", "Step $it", GraphPoint(48f, 92f + it * 140f)) }
        val camera = CanvasViewport()
        camera.resize(nodes, 400f, 720f, "step-0")
        val initial = checkNotNull(camera.retainedWindow)
        val focus = Offset(200f, 360f)

        repeat(50) {
            camera.transform(focus, Offset(3f, 3f), 1f)
            assertTrue(initial === camera.retainedWindow)
            camera.transform(focus, Offset(-3f, -3f), 1f)
            assertTrue(initial === camera.retainedWindow)
        }

        camera.transform(focus, Offset(-1024f, 384f), 1f)
        val next = checkNotNull(camera.retainedWindow)
        assertTrue(next !== initial)
        assertTrue(next.covers(camera))
    }

    @Test fun reversingDirectionAtMinimumDetailZoomDoesNotRebuildTheLayer() {
        // 358 dp at 70% occupies almost exactly four tiles. The entry center lies
        // halfway between adjacent snapped windows on both axes.
        val nodes = List(256) { GraphNode("step-$it", "transform", "Step $it", GraphPoint(48f, 92f + it * 140f)) }
        val camera = CanvasViewport()
        camera.resize(nodes, 358f, 358f, "step-0")
        val focus = camera.size / 2f
        camera.transform(focus, Offset.Zero, DETAILED_SCALE)
        val initial = checkNotNull(camera.retainedWindow)

        repeat(50) {
            for (offset in listOf(16f, -32f, 16f)) {
                camera.transform(focus, Offset(offset, offset), 1f)
                assertTrue(initial === camera.retainedWindow)
                assertTrue(initial.covers(camera))
            }
        }
    }

    @Test fun zoomingBackFromOverviewRebuildsTheLayerForTheVisibleArea() {
        val nodes = List(256) { GraphNode("step-$it", "transform", "Step $it", GraphPoint(0f, 120f * it)) }
        val camera = CanvasViewport()
        camera.resize(nodes, 384f, 700f, "step-0")
        camera.fit(nodes, 384f, 700f)
        camera.center(nodes.last().position, 384f, 700f)
        assertTrue(checkNotNull(camera.retainedWindow).covers(camera))

        camera.transform(Offset(30f, 30f), Offset(18f, 14f), 0.75f)
        assertTrue(checkNotNull(camera.retainedWindow).covers(camera))
        camera.resize(nodes, 720f, 384f, "step-0")
        assertTrue(checkNotNull(camera.retainedWindow).covers(camera))
    }

    @Test fun grabbingAStepPinsTheFittedZoomUntilFitIsRequestedAgain() {
        val nodes = List(3) { GraphNode("step-$it", "transform", "Step $it", GraphPoint(48f, 160f * it)) }
        val step = nodes[1]
        val camera = CanvasViewport()
        camera.resize(nodes, 384f, 400f, step.id, CanvasPanel(500f))
        val before = camera.project(step.position)
        val zoom = camera.scale

        camera.beginStepMove()
        camera.resize(nodes, 384f, 360f, step.id, CanvasPanel(500f))
        assertEquals(zoom, camera.scale)
        assertEquals(before, camera.project(step.position))

        camera.fit(nodes, 384f, 360f)
        assertTrue(camera.scale < zoom)
    }

    @Test fun changingCaptionHeightKeepsCardsUnderThePointerAfterPanning() {
        val nodes = List(256) { GraphNode("step-$it", "condition", "Step $it", GraphPoint(24f, 160f * it)) }
        val camera = CanvasViewport()
        val step = nodes[84]
        camera.resize(nodes, 384f, 520f, step.id, CanvasPanel(640f))
        camera.transform(camera.size / 2f, Offset(12f, 640f), 0.8f)
        val before = camera.project(step.position)

        for (height in listOf(540f, 520f)) {
            camera.resize(nodes, 384f, height, step.id, CanvasPanel(640f))
            assertEquals(before, camera.project(step.position))
            assertEquals(0.8f, camera.scale)
            assertTrue(checkNotNull(camera.retainedWindow).covers(camera))
        }

        // Opening the inspector and rotating the panel should preserve the center.
        camera.resize(nodes, 384f, 320f, step.id, CanvasPanel(440f))
        assertEquals(before - Offset(0f, 100f), camera.project(step.position))
        camera.resize(nodes, 640f, 280f, step.id, CanvasPanel(400f))
        assertEquals(before + Offset(128f, -120f), camera.project(step.position))
    }

    @Test fun diagonalPanCoversTheEntireViewportAcrossTileBoundaries() {
        val width = 448f
        val height = 896f
        val midpoint = Offset(width, height) / 2f
        val windows = mutableSetOf<WorkflowRenderWindow>()
        for (world in -400..400) {
            val camera = CanvasViewport(midpoint)
            val center = Offset(world.toFloat(), -world.toFloat())
            camera.transform(midpoint, -center * DETAILED_SCALE, DETAILED_SCALE)
            val window = WorkflowRenderWindow.forCamera(camera, width, height)
            windows += window
            val half = midpoint / DETAILED_SCALE
            assertTrue(window.left <= center.x - half.x && window.left + window.width >= center.x + half.x)
            assertTrue(window.top <= center.y - half.y && window.top + window.height >= center.y + half.y)
        }
        assertEquals(5, windows.map { it.left }.distinct().size)
        assertEquals(5, windows.map { it.top }.distinct().size)
    }

    @Test fun readableZoomKeepsTheSameWorldNeighborhoodAndPointerTransform() {
        val camera = CanvasViewport()
        camera.center(GraphPoint(-480f, 18400f), 410f, 700f)
        val before = WorkflowRenderWindow.forCamera(camera, 410f, 700f)
        camera.transform(Offset(205f, 350f), Offset.Zero, 0.8f)
        val after = WorkflowRenderWindow.forCamera(camera, 410f, 700f)
        assertEquals(before, after)
        val world = GraphPoint(-400f, 18432f)
        val pointInLayer = Offset(world.x - after.left, world.y - after.top)
        val projected = after.translation(camera) + pointInLayer * camera.scale
        assertEquals(camera.project(world).x, projected.x, 0.02f)
        assertEquals(camera.project(world).y, projected.y, 0.02f)
        val worldOrigin = Offset.Zero - camera.origin / camera.scale
        assertTrue(worldOrigin.x >= after.left && worldOrigin.y >= after.top)
        assertTrue(worldOrigin.x + 410f / camera.scale <= after.left + after.width)
        assertTrue(worldOrigin.y + 700f / camera.scale <= after.top + after.height)
    }
}
