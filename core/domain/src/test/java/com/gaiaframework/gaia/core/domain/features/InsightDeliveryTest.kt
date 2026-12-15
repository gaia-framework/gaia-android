package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightDelivery
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightReliability
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class InsightDeliveryTest {
    private val now = Instant.parse("2026-12-14T16:00:00Z")
    private val episode = "68639443-8f69-41c3-85ec-bcc109f34903"
    private val status = InsightStatus(true, false, true, null, false, true, now.toString(), reliabilityEnabled = true)
    private val delivery = InsightDelivery("created", 1, false, false, true, emptyList(), notificationId = episode)
    private val item =
        Insight(
            "a",
            4,
            "commitment",
            "Deadline",
            "Review",
            "",
            "verified",
            "active",
            true,
            true,
            now.toString(),
            now.toString(),
            now.plusSeconds(60).toString(),
            delivery = delivery,
        )
    private val prefs =
        InsightPreferences(
            2,
            true,
            false,
            "balanced",
            listOf("commitment"),
            listOf("learned", "project:p"),
            "UTC",
            "22:00",
            "08:00",
            3,
            voice = false,
            personalize = false,
            model = false,
            investigate = false,
            toast = true,
            push = true,
            reliability = InsightReliability(alertProjects = listOf("p")),
        )

    @Test fun aReadCommitmentNeedsACurrentUnacknowledgedEpisode() {
        assertEquals(InsightAlert(item), item.alert(episode, status, prefs, now))
        assertNull(item.alert("previous", status, prefs, now))
        assertNull(item.alert(episode, status, prefs, now.plusSeconds(60)))
        assertNull(item.copy(state = "withdrawn").alert(episode, status, prefs, now))
        assertNull(item.copy(delivery = delivery.copy(acknowledged = true)).alert(episode, status, prefs, now))
    }

    @Test fun projectAlertsRequireBothGrantsAndNeverApplyToAssistants() {
        val project = item.copy(projectId = "p")
        assertEquals(InsightAlert(project), project.alert(episode, status, prefs, now))
        assertNull(project.alert(episode, status, prefs.copy(sources = listOf("learned")), now))
        assertNull(project.alert(episode, status, prefs.copy(reliability = null), now))
        assertNull(project.copy(assistantId = "a").alert(episode, status, prefs, now))
        assertNull(project.copy(projectId = "another").alert(episode, status, prefs, now))
    }

    @Test fun receiptFailuresDoNotBlockAccessAndNeverAcknowledge() =
        runTest {
            val repo = mockk<InsightRepository>()
            coEvery { repo.status() } returns status
            coEvery { repo.preferences() } returns prefs
            coEvery { repo.detail("a") } returns item
            coEvery { repo.respond(item, InsightResponse.Received, episode) } throws InsightFailure(InsightIssue.Conflict)
            val alert = requireNotNull(repo.currentAlert("insights/a", episode, push = false))
            repo.recordReceipt(alert)
            repo.recordReceipt(InsightAlert())
            coVerify(exactly = 1) { repo.respond(item, InsightResponse.Received, episode) }
            coVerify(exactly = 0) { repo.respond(any(), InsightResponse.Acknowledge, any()) }
        }
}
