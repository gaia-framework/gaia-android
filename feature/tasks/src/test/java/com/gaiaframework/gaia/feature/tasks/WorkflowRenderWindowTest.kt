package com.gaiaframework.gaia.feature.tasks

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowRenderWindowTest {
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
