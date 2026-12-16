package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities
import com.gaiaframework.gaia.core.model.insights.InsightScope
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class ReleaseStepTest {
    private val policy = DelegationCapabilities(true, "execute", true, 16, releases = true, releaseActions = listOf("publish"))
    private val steps =
        listOf(
            "merge demo/app#7 ${"a".repeat(40)} main ${"b".repeat(40)}",
            "tag demo/app v1.2.3 @1",
            "draft-release demo/app v1.2.3 @1",
        )
    private val values =
        mapOf(
            ReleaseField.Repository to "demo/app",
            ReleaseField.Tag to "v1.2.3",
            ReleaseField.Commit to "@1",
            ReleaseField.Release to "@3",
        )

    @Test
    fun publicationLinksOnlyToEarlierMatchingDraftAndMerge() {
        val step = policy.releaseSteps(DelegatedPermission.Release).single { it.kind == "publish" }
        assertNull(step.error(values, steps))
        assertEquals("publish demo/app @3 v1.2.3 @1", step.line(values))
        assertNotNull(step.error(values + (ReleaseField.Repository to "demo/other"), steps))
        assertNotNull(step.error(values + (ReleaseField.Commit to "@4"), steps))
        assertNotNull(step.error(values + (ReleaseField.Tag to "v2"), steps))
        assertNotNull(step.error(values + (ReleaseField.Release to "@2"), steps))
    }

    @Test
    fun provenanceRemainsReadOnlyAndRejectsInjectedChanges() {
        val checks = policy.releaseSteps(DelegatedPermission.Track)
        assertNull(checks.firstOrNull { it.kind in releaseVerbs })
        val step = checks.single { it.kind == "provenance" }
        val pkg = values + mapOf(ReleaseField.Package to "@demo/sdk@1.2.3", ReleaseField.Distribution to "latest")
        assertNull(step.error(pkg, steps))
        assertEquals("provenance demo/app @demo/sdk@1.2.3 latest @1", step.line(pkg))
        assertNotNull(step.error(pkg + (ReleaseField.Distribution to "latest\nmerge demo/app"), steps))
    }

    @Test
    fun missingCapabilitiesCanBeRefreshedWithoutDiscardingOrSubmittingDraft() =
        runTest {
            val repository = mockk<ActivityRepository>()
            coEvery { repository.capabilities() } returns policy
            val draft = Draft(InsightScope(), "Prepare SDK", permission = DelegatedPermission.Release, changeLimit = 0)
            val unavailable = ActivityState(draft = draft, stale = false)
            assertEquals(true, unavailable.canRefresh)
            val refreshed = repository.reload(unavailable, more = false)
            assertEquals(draft, refreshed.draft)
            assertEquals(policy, refreshed.capabilities)
            assertEquals(false, refreshed.canRefresh)
        }

    @Test
    fun budgetRespectsZeroAndAllowsDefault() {
        val plan = Draft(InsightScope(), permission = DelegatedPermission.Review)
        assertNull(plan.toDraft(Instant.EPOCH).changeLimit)
        assertEquals(0, plan.copy(changeLimit = 0).toDraft(Instant.EPOCH).changeLimit)
        assertNotNull(plan.copy(changeLimit = 17).validation(16))
    }

    @Test
    fun editingPermissionsPreservesZeroWithoutSendingLimitsForReadOnlySteps() {
        val plan = Draft(InsightScope(), permission = DelegatedPermission.Review, changeLimit = 0)
        val monitor = plan.copy(permission = DelegatedPermission.Track)
        val prepare = monitor.copy(permission = DelegatedPermission.Prepare)
        assertNull(monitor.toDraft(Instant.EPOCH).changeLimit)
        assertNull(prepare.toDraft(Instant.EPOCH).changeLimit)
        assertEquals(0, prepare.copy(permission = DelegatedPermission.Release).toDraft(Instant.EPOCH).changeLimit)
    }
}
