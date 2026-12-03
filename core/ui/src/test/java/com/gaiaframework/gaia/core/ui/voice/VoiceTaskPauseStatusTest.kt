package com.gaiaframework.gaia.core.ui.voice

import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VoiceTaskPauseStatusTest {
    @Test fun `accepted voice task pause is retained as attention rather than active work or terminal failure`() {
        val task = RunRecovery(Run("run", "chat", RunStatus.RUNNING), 3, emptyList(), null, "waiting_for_budget")
        assertEquals("Paused at execution limit", task.activityStatus())
        assertFalse(task.isFinished())
        assertEquals("Paused for recovery", task.copy(statusDetail = "waiting_for_recovery").activityStatus())
        assertEquals("Failed", task.copy(run = task.run.copy(status = RunStatus.FAILED)).activityStatus())
    }
}
