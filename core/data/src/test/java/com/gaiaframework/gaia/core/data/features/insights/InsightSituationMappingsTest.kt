package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.GoalRelation
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.LinkDecision
import com.gaiaframework.gaia.core.model.insights.SituationRelationship
import com.gaiaframework.gaia.core.network.dto.insights.InsightContinuityDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightSituationMappingsTest {
    private val scope = InsightScope("project", "assistant")
    private val prefix = """{"revision":8,"projectId":"project","assistantId":"assistant","action":"""
    private val original =
        """
        {"revision":8,"rememberFeedback":false,"smartCatchUp":false,"backgroundInvestigations":false,
        "reviewBehavior":false,"goals":[],"signals":[],"groups":[],"reflections":[]}
        """.trimIndent()

    @Test fun serverEvidenceAndSuggestionsAreSeparateFromPermittedDecisions() {
        val response =
            """
            ${original.dropLast(1)},"investigationLimit":0,
            "suggestions":[{"id":"s","question":true,"text":"Prefer build updates?","evidence":"Six close calls."}],
            "situations":[{"id":"g","title":"Publish SDK","summary":"Pending review","updatedAt":"2026-12-14T10:00:00Z",
            "plan":"Plan ahead","investigation":"Tests pending","history":[{"at":"2026-12-14T09:52:00Z","detail":"Draft ready"}],
            "links":[{"itemId":"i","title":"Pull request","reason":"Related commit","relationship":"verified"},
            {"itemId":"bad/path","title":"Invalid","reason":"Skip","relationship":"verified"},
            {"itemId":"a","title":"Unknown","reason":"Ignore","relationship":"pending"}]}]}
            """.trimIndent()
        val page = Json.decodeFromString<InsightContinuityDto>(response).toDomain()
        val situation = requireNotNull(page.situations).single()
        assertEquals(0, page.investigationLimit)
        assertEquals("Tests pending", situation.investigation)
        assertEquals("Plan ahead", situation.plan)
        assertEquals("Draft ready", situation.history.single().detail)
        assertEquals(SituationRelationship.Verified, situation.links.single().relationship)
        assertTrue(page.suggestions.single().question)
        assertEquals("Six close calls.", page.suggestions.single().evidence)
        val older = Json.decodeFromString<InsightContinuityDto>(original).toDomain()
        assertNull(older.investigationLimit)
        assertNull(older.situations)
    }

    @Test fun typedLinksAlwaysBindTheReviewedEvidenceRevision() {
        for (relation in GoalRelation.entries) {
            val link = ContinuityChange.Link("g", "i", LinkDecision.Confirm, 11, relation)
            assertEquals("\"${relation.wire}\"", link.command(scope, 8)["relation"].toString())
            assertEquals("11", link.command(scope, 8)["itemRevision"].toString())
            assertThrows(InsightFailure::class.java) { link.copy(itemRevision = null).command(scope, 8) }
            assertThrows(InsightFailure::class.java) { link.copy(decision = LinkDecision.Exclude).command(scope, 8) }
        }
    }

    @Test fun commandsSpecifyTheCurrentDestinationRevisionAndOnlyTheRequestedChange() {
        for (choice in LinkDecision.entries) {
            val expected = """"situation_link","id":"g","itemId":"i","decision":"${choice.name.lowercase()}"}"""
            assertEquals(prefix + expected, ContinuityChange.Link("g", "i", choice).command(scope, 8).toString())
        }
        for (limit in listOf(0, 12)) {
            val change = ContinuityChange.Settings(investigationLimit = limit)
            assertEquals(prefix + """"settings","investigationLimit":$limit}""", change.command(scope, 8).toString())
        }
        assertThrows(InsightFailure::class.java) { ContinuityChange.Settings(investigationLimit = -1).command(scope, 8) }
        assertThrows(InsightFailure::class.java) { ContinuityChange.Settings(investigationLimit = 13).command(scope, 8) }
        assertThrows(InsightFailure::class.java) { ContinuityChange.Link("g", "../bad", LinkDecision.Confirm).command(scope, 8) }
    }
}
