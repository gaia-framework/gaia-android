package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.model.insights.BriefingLength
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.GoalStep
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightVoiceOffer
import com.gaiaframework.gaia.core.model.insights.OutlookStatus
import com.gaiaframework.gaia.core.model.insights.WorkHours
import com.gaiaframework.gaia.core.network.dto.insights.InsightContinuityDto
import com.gaiaframework.gaia.core.network.dto.insights.VoiceOfferDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonMappingsTest {
    @Test fun zoneChangesAreNamedOptionalAndShareOneRevisionWithHours() {
        val hours = listOf(WorkHours(1))
        val update = ContinuityChange.Settings(workSchedule = hours, timeZone = "Europe/London")
        val expected = """{"revision":7,"action":"settings","workSchedule":[{"day":1,"start":"09:00","end":"17:00"}],"""
        assertEquals(expected + """"timeZone":"Europe/London"}""", update.command(InsightScope(), 7).toString())
        for (zone in listOf("UTC", "GMT", "Etc/GMT+5", "US/Eastern", "Asia/Tokyo")) {
            val patch = update.copy(workSchedule = null, timeZone = zone).command(InsightScope(), 7)
            assertEquals("""{"revision":7,"action":"settings","timeZone":"$zone"}""", patch.toString())
        }
        for (zone in listOf("+07:00", "GMT+4", "-05:00", "EST", "No/City", "america/chicago", "")) {
            assertThrows(InsightFailure::class.java) { update.copy(timeZone = zone).command(InsightScope(), 7) }
        }
    }

    @Test fun weeklyHoursAreOrderedAndBoundToTheCurrentRevision() {
        val hours = listOf(WorkHours(7, "22:00", "09:00"), WorkHours(1))
        val command = ContinuityChange.Settings(workSchedule = hours).command(InsightScope(), 5)
        val saved = """[{"day":1,"start":"09:00","end":"17:00"},{"day":7,"start":"22:00","end":"09:00"}]"""
        assertEquals("""{"revision":5,"action":"settings","workSchedule":$saved}""", command.toString())
        val dto = InsightContinuityDto(5, false, true, false, false, emptyList(), emptyList(), emptyList(), emptyList())
        assertNull(dto.toDomain().workSchedule)
        assertEquals(hours.reversed(), dto.copy(workSchedule = Json.decodeFromString(saved)).toDomain().workSchedule)
        assertNull(dto.copy(workSchedule = emptyList()).toDomain().workSchedule)
    }

    @Test fun rejectsInvalidHoursAndSundayOverlap() {
        val monday = WorkHours(1)
        val invalid =
            listOf(
                emptyList(),
                listOf(monday, monday),
                listOf(WorkHours(8)),
                listOf(monday.copy(start = "9:00")),
                listOf(monday.copy(end = "24:00")),
                listOf(monday.copy(end = "10:60")),
                listOf(monday.copy(end = "09:00")),
                listOf(monday, WorkHours(7, "22:00", "09:01")),
                listOf(WorkHours(1, "21:00", "10:00"), WorkHours(2)),
            )
        for (hours in invalid) {
            assertThrows(InsightFailure::class.java) {
                ContinuityChange.Settings(workSchedule = hours).command(InsightScope(), 1)
            }
        }
    }

    @Test fun mapsConfirmedSourcesOnlyAndKeepsObservedCountsSeparate() {
        val fixture =
            """
            {"revision":1,"rememberFeedback":true,"smartCatchUp":false,"backgroundInvestigations":true,"reviewBehavior":false,
            "signals":[],"goals":[],"reflections":[],"groups":[],"spokenBriefings":false,"briefingLength":"detailed",
            "evaluation":{"days":30,"helpful":3,"inaccurate":1,"mistimed":0,"missed":1,"dismissed":2,"previousHelpful":1,
              "previousRated":1,"rated":5,"summary":"Review","advice":"Check timing"},
            "situations":[{"id":"goal","title":"Release","summary":"Status","updatedAt":"now","history":[],"links":[
              {"itemId":"a","title":"Build","relationship":"verified","reason":"CI"},
              {"itemId":"b","title":"Other","relationship":"excluded","reason":"Unrelated"}],
              "outlook":{"status":"at_risk","summary":"Waiting","facts":["Published"],"risks":["Overrun"],
              "evidenceIds":["a","b","c","../unsafe","a"],"next":"Review","milestones":[{"label":"Test","minutes":90}]}}]}
            """.trimIndent()
        val current = Json.decodeFromString<InsightContinuityDto>(fixture).toDomain()
        assertEquals(BriefingLength.Detailed, current.briefingLength)
        assertEquals(2, current.evaluation?.dismissed)
        val outlook = requireNotNull(current.situations?.single()?.outlook)
        assertEquals(OutlookStatus.AtRisk, outlook.status)
        assertEquals(listOf("a"), outlook.evidenceIds)
        assertEquals(90, outlook.milestones.single().minutes)
    }

    @Test fun explicitClearsAndSettingsAreNarrowAndLegacyGoalsRemainCompatible() {
        val scope = InsightScope()
        val goal = ContinuityChange.SaveGoal("id", "Review", "active", listOf(GoalStep("Review")), includePlanning = true)
        val json = goal.command(scope, 3)
        assertEquals(JsonNull, json["targetAt"])
        assertTrue(json.toString().contains(""""minutes":null"""))
        assertNull(goal.copy(includePlanning = false).command(scope, 3)["targetAt"])
        assertThrows(InsightFailure::class.java) { goal.copy(steps = listOf(GoalStep("Read", minutes = 4801))).command(scope, 3) }
        val choose = ContinuityChange.Settings(briefingLength = BriefingLength.Brief)
        assertEquals("""{"revision":4,"action":"settings","briefingLength":"brief"}""", choose.command(scope, 4).toString())
    }

    @Test fun onlyExactPromptsAndBoundedRepliesCanBeSpoken() {
        val id = "46204523-2fb7-435d-b610-5e2c14f5239d"
        val offer = VoiceOfferDto(InsightVoiceOffer.BRIEFING, id, 5)
        assertEquals(InsightVoiceOffer.Briefing(id, 5), offer.toOffer(true))
        assertNull(offer.toOffer(false))
        assertNull(offer.copy(count = 6).toOffer(true))
        assertNull(offer.copy(announcement = "Read now").toOffer(true))
        assertNull(offer.copy(offerId = "wrong").toOffer(true))
        assertNull(offer.copy(briefing = "Before consent").toOffer(true))
        assertNull(VoiceOfferDto(briefing = "x".repeat(1201)).audioText(true))
        assertNull(VoiceOfferDto(briefing = "text").audioText(false))
        assertEquals("text", VoiceOfferDto(briefing = "text").audioText(true))
    }
}
