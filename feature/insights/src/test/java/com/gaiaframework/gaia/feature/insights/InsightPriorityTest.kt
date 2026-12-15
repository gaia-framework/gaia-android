package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightReliability
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightPriorityTest {
    private val policy =
        InsightReliability(
            reserve = 3,
            autoReminders = true,
            alertProjects = listOf("p"),
            criticalSources = listOf("github:a"),
            criticalCategories = listOf("dependency"),
            learnOutcomes = true,
            discoverDependencies = true,
        )
    private val prefs =
        InsightPreferences(
            revision = 1,
            enabled = true,
            paused = false,
            level = "balanced",
            categories = listOf("commitment", "dependency"),
            sources = listOf("github:a", "project:p", "learned", "activity"),
            timeZone = "UTC",
            quietStart = "22:00",
            quietEnd = "08:00",
            dailyLimit = 3,
            voice = true,
            personalize = true,
            model = false,
            investigate = true,
            toast = true,
            push = true,
            reliability = policy,
        )

    @Test fun revocationRemovesDependentPermissionsWithoutEnablingOthers() {
        assertEquals(prefs, prefs.withAllowedPriorities())
        val withdrawn = prefs.copy(sources = emptyList(), categories = emptyList(), personalize = false, dailyLimit = 1)
        assertEquals(InsightReliability(reserve = 1), withdrawn.withAllowedPriorities().reliability)
        assertFalse(requireNotNull(prefs.copy(investigate = false).withAllowedPriorities().reliability).discoverDependencies)
        assertFalse(requireNotNull(prefs.copy(sources = listOf("learned")).withAllowedPriorities().reliability).autoReminders)
        assertEquals(null, prefs.copy(reliability = null).withAllowedPriorities().reliability)
    }

    @Test fun earlierAlertsAndActivityCanOnlyFollowExplicitGrants() {
        val active = policy.copy(learnBehavior = true, planning = true, predictiveAlerts = true)
        assertEquals(active, prefs.copy(reliability = active).withAllowedPriorities().reliability)
        val revoked = prefs.copy(personalize = false, reliability = active.copy(planning = false))
        assertEquals(false, revoked.withAllowedPriorities().reliability?.learnBehavior)
        assertEquals(false, revoked.withAllowedPriorities().reliability?.predictiveAlerts)
        assertEquals(null, prefs.withAllowedPriorities().reliability?.learnBehavior)
        assertEquals(null, prefs.withAllowedPriorities().reliability?.predictiveAlerts)
    }

    @Test fun invalidInputsNeverReachSave() {
        assertTrue(policy.validFor(prefs))
        assertFalse(policy.copy(priorities = listOf("A", "a")).validFor(prefs))
        assertFalse(policy.copy(priorities = listOf("a".repeat(141))).validFor(prefs))
        assertFalse(policy.copy(priorities = listOf("A\tB")).validFor(prefs))
        assertFalse(policy.copy(priorities = List(11, Int::toString)).validFor(prefs))
        assertFalse(policy.copy(reserve = 4).validFor(prefs))
        assertFalse(policy.copy(retryLimit = 1, retryMinutes = 4).validFor(prefs))
        assertFalse(policy.copy(retryLimit = 4, retryMinutes = 30).validFor(prefs))
        assertFalse(policy.copy(leadMinutes = 1441).validFor(prefs))
        assertFalse(policy.copy(planning = true, effortMinutes = 0).validFor(prefs))
        assertFalse(policy.copy(planning = true, travelMinutes = 241).validFor(prefs))
    }

    @Test fun projectDisclosureHonorsConsentAndExcludesVoice() {
        val status = InsightStatus(true, false, true, null, false, true, "2026-12-14T00:00:00Z", reliabilityEnabled = true)
        val settings = InsightSettings(status, prefs, emptyList())
        val state = InsightsUiState(scope = InsightScope(projectId = "p"), settings = settings)
        assertEquals("Private project alerts · In-app · Push", state.deliverySummary())
        assertTrue(state.copy(scope = InsightScope("p", "a")).deliverySummary().contains("inbox only"))
        assertTrue(state.copy(scope = InsightScope(projectId = "other")).deliverySummary().contains("inbox only"))
        assertEquals("Delivery is off", state.copy(settings = settings.copy(preferences = prefs.copy(paused = true))).deliverySummary())
    }

    @Test fun setupDistinguishesDisabledIncompleteAndReadyWithoutChoosingAnyGrants() {
        val status = InsightStatus(true, false, true, null, false, true, "2026-12-14T00:00:00Z")
        val disabled = prefs.copy(enabled = false, sources = emptyList(), categories = emptyList())
        val initial = InsightSettings(status, disabled, emptyList())
        assertTrue(InsightsUiState(settings = initial).offerSetup)
        assertFalse(InsightsUiState(settings = initial.copy(status = status.copy(available = false))).offerSetup)
        val pending = initial.copy(preferences = disabled.copy(enabled = true))
        assertEquals("Setup incomplete", InsightsUiState(settings = pending).deliverySummary())
        assertTrue(prefs.copy(sources = emptyList()).needsSetup)
        assertTrue(prefs.copy(categories = emptyList()).needsSetup)
        assertFalse(prefs.needsSetup)
    }
}
