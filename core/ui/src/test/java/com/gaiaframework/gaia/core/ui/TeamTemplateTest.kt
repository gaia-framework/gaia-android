package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.model.AgentTeamLimits
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TeamTemplateTest {
    private val task = AgentTeamTaskSpec("a", "writer", "Write", "Done", emptyList())
    private val review = task.copy(key = "b", role = "reviewer", dependsOn = listOf("a"), independentReview = true)
    private val other = task.copy(key = "c")
    private val team = AgentTeamPreset("t", "Report", emptyList(), 1, tasks = listOf(task, review, other))
    private val limits = AgentTeamLimits(4, 1, 3, true, 8)

    @Test
    fun editingEitherEndOfIndependentReviewPreservesSeparation() {
        assertNotNull(team.dependencyIssue(review.copy(role = task.role), limits))
        assertNotNull(team.dependencyIssue(task.copy(role = review.role), limits))
        assertNull(team.dependencyIssue(review.copy(role = task.role, independentReview = false), limits))
        assertNull(team.dependencyIssue(review, limits))
    }

    @Test
    fun editedLinksReplacePreviousLinksAndCannotIntroduceCycles() {
        assertEquals(listOf(other), team.tasks.allowedSources(task.key))
        assertNull(team.dependencyIssue(review.copy(dependsOn = listOf(other.key)), limits))
        assertNotNull(team.dependencyIssue(other.copy(dependsOn = listOf(task.key)), limits))
        assertNull(team.dependencyIssue(other.copy(dependsOn = listOf(task.key)), null))
    }
}
