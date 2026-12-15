package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.model.insights.InsightHistoryItem
import com.gaiaframework.gaia.core.model.insights.InsightHistoryPreview
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InsightReviewTest {
    private val repository = mockk<InsightRepository>()
    private val scope = InsightScope(projectId = "red")
    private val at = "2026-12-13T01:00:00Z"
    private val settings =
        InsightSettings(
            InsightStatus(true, false, true, null, false, true, at),
            InsightPreferences(
                revision = 9,
                enabled = true,
                paused = false,
                level = "balanced",
                categories = listOf("commitment"),
                sources = listOf("memory", "project:red"),
                timeZone = "UTC",
                quietStart = "22:00",
                quietEnd = "08:00",
                dailyLimit = 3,
                voice = false,
                personalize = false,
                model = false,
                investigate = false,
                toast = false,
                push = false,
            ),
            emptyList(),
        )
    private val state = InsightsUiState(scope = scope, settingsOpen = true, settings = settings)
    private val preview =
        InsightHistoryPreview(
            previewId = "preview",
            expiresAt = "2099-12-12T01:00:00Z",
            items = listOf(InsightHistoryItem("entry", "One", "A review", "memory", at)),
        )

    @Test fun noImplicitImportsAndNoUnlistedIds() =
        runTest {
            coEvery { repository.previewHistory(scope, 9) } returns preview
            val offered = repository.reviewSettings(state, InsightsAction.PreviewHistory)
            assertEquals(preview, offered.history)
            for (ids in listOf(emptySet(), setOf("entry", "unexpected"))) {
                assertEquals(offered, repository.reviewSettings(offered, InsightsAction.ImportHistory(ids)))
            }
            coVerify(exactly = 0) { repository.importHistory(any(), any(), any(), any()) }
            coEvery { repository.importHistory(scope, 9, preview.previewId, setOf("entry")) } returns 1
            val imported = repository.reviewSettings(offered, InsightsAction.ImportHistory(setOf("entry")))
            assertNull(imported.history)
            assertNotNull(imported.notice)
        }

    @Test fun disabledMemoryPausedAndShadowDoNotReadOldContent() =
        runTest {
            val blocked =
                listOf(
                    settings.copy(preferences = settings.preferences.copy(sources = emptyList())),
                    settings.copy(preferences = settings.preferences.copy(paused = true)),
                    settings.copy(status = settings.status.copy(shadow = true)),
                )
            for (invalid in blocked) {
                val result = repository.reviewSettings(state.copy(settings = invalid), InsightsAction.PreviewHistory)
                assertNull(result.history)
            }
            coVerify(exactly = 0) { repository.previewHistory(any(), any()) }
        }

    @Test fun expiredSelectionRequiresAnotherReview() =
        runTest {
            val expired = state.copy(history = preview.copy(expiresAt = at))
            val result = runCatching { repository.reviewSettings(expired, InsightsAction.ImportHistory(setOf("entry"))) }
            assertEquals(InsightIssue.Conflict, (result.exceptionOrNull() as InsightFailure).issue)
            coVerify(exactly = 0) { repository.importHistory(any(), any(), any(), any()) }
        }

    @Test fun olderServerPreservesSettingsWhenDiagnosticsAreUnavailable() =
        runTest {
            coEvery { repository.diagnostics() } throws InsightFailure(InsightIssue.Unsupported)
            val result = repository.reviewSettings(state, InsightsAction.Diagnostics)
            assertEquals(state.settings, result.settings)
            assertNotNull(result.notice)
            assertNull(result.diagnostics)
        }
}
