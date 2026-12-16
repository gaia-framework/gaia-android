package com.gaiaframework.gaia

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkProjectsRepository
import com.gaiaframework.gaia.core.data.features.activity.NetworkActivityRepository
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand
import com.gaiaframework.gaia.core.model.activity.AssignmentDraft
import com.gaiaframework.gaia.core.model.activity.AssignmentReference
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.SelectionSignal
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.network.ProjectsApi
import com.gaiaframework.gaia.core.network.ScheduledTaskApi
import com.gaiaframework.gaia.core.notifications.NotificationDeepLink
import com.gaiaframework.gaia.feature.activity.ActivityDestinations
import com.gaiaframework.gaia.feature.activity.ActivityEntry
import com.gaiaframework.gaia.feature.activity.ActivityScreen
import com.gaiaframework.gaia.feature.activity.ActivityViewModel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Instant
import java.util.UUID

class ActivityAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun linksValidateOriginPathAndAssignmentBeforeOpening() {
        val origin = "https://gaia.example.org"
        val tap = NotificationDeepLink.resolve("/activity/a-123", "notice", origin)
        assertEquals("activity/a-123", deepLinkRoute(tap, origin))
        assertEquals("activity/a-123", deepLinkRoute(Uri.parse("$origin/activity/a-123"), origin))
        assertEquals("notifications", deepLinkRoute(Uri.parse("https://other.example.org/activity/a-123"), origin))
        assertEquals("notifications", deepLinkRoute(Uri.parse("gaia://activity/a%2Fb"), origin))
        assertEquals("notifications", deepLinkRoute(Uri.parse("gaia://activity/a/approve"), origin))
        assertEquals("notifications", deepLinkRoute(Uri.parse("gaia://activity/a#approve"), origin))
    }

    @Test
    fun localOwnerCanSelectSyntheticAppointment() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("gaiaSyntheticCalendar") == "true")
        val api = localServer()
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val model = activityModel(repository, api)
        val sample = runBlocking { repository.appointments().items.single() }
        assertTrue(sample.title.startsWith("GAIA private appointment test"))
        compose.setContent {
            GaiaTheme {
                Surface(Modifier.fillMaxSize()) {
                    ActivityScreen(model, entry = ActivityEntry(), pinned = false, onPin = {}, navigate = {})
                }
            }
        }
        click("Delegate")
        click("Add appointment")
        awaitEnabled(sample.title)
        compose.onNode(hasText(sample.title) and hasClickAction()).performClick()
        scroll(sample.label)
        compose.onNodeWithContentDescription("Back").performClick()
    }

    @Test
    fun localOwnerCanReviewPreparedPatch() {
        val arguments = InstrumentationRegistry.getArguments()
        val id = arguments.getString("gaiaPreparedAssignment")
        assumeTrue(id != null && id.matches(Regex("[a-f0-9-]{36}")))
        val api = localServer()
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val model = activityModel(repository, api)
        compose.setContent {
            GaiaTheme {
                Surface(Modifier.fillMaxSize()) {
                    ActivityScreen(model, entry = ActivityEntry(id), pinned = false, onPin = {}, navigate = {})
                }
            }
        }
        click("Review patch")
        awaitEnabled("Copy patch")
        compose.onNodeWithText("Close").performClick()
        runBlocking {
            val saved = repository.assignment(requireNotNull(id))
            assertTrue(saved.steps.any { it.kind == "patch" && it.status == "verified" && !it.patch.isNullOrBlank() })
        }
    }

    @Test
    fun localOwnerCanPreviewReviewConfirmAndTransfer() {
        val api = localServer()
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val model = activityModel(repository, api)
        val title = "Check the Android build ${UUID.randomUUID().toString().take(6)}"
        compose.setContent {
            GaiaTheme {
                Surface(Modifier.fillMaxSize()) {
                    ActivityScreen(model, entry = ActivityEntry(), pinned = false, onPin = {}, navigate = {})
                }
            }
        }
        click("Delegate")
        compose.onNodeWithText("What should GAIA accomplish?").performTextInput(title)
        compose.onNodeWithText("Steps · one per line").performTextInput("Confirm emulator results")
        click("Preview plan")
        click("Review and start")
        click("Start assignment")
        click("Continue on another device")
        awaitEnabled("Revoke code")
        compose.onNodeWithText("Revoke code").performClick()
        awaitEnabled("Pause")
        click("Pause")
        click("Pause")
        click("Resume")
        click("Resume")
        click("Confirm step")
        click("I completed this step")
        scroll("Completed")
        click("Use this plan")
        awaitEnabled("Use in draft")
        compose.onNodeWithText("Use in draft").performClick()
        scroll(title)
        compose.onNodeWithContentDescription("Back").performClick()
        click("History")
        scroll(title)
        runBlocking {
            val row = repository.list(ActivitySection.History).items.first { it.title == title }
            assertEquals("completed", row.status)
            val saved = repository.assignment(row.sourceId)
            assertEquals("confirmed", saved.steps.single().status)
            assertTrue(saved.actions.all { it.feedbackLabel != null || it == AssignmentCommand.Audit })
            verifyTransferAndConflict(repository)
            val capabilities = repository.capabilities()
            val tasks = api.create(ScheduledTaskApi::class.java)
            if (capabilities.reminders) verifyReminder(repository, tasks)
            if (capabilities.selectedReminders) verifySelected(repository, tasks)
        }
    }

    private suspend fun verifySelected(
        repository: NetworkActivityRepository,
        tasks: ScheduledTaskApi,
    ) {
        val due = Instant.now().plusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        val labels = listOf("wait 2026-01-01T12:00:00Z", "remind $due Check Android selected")
        val proposal = repository.propose(AssignmentDraft("Android selected", DelegatedPermission.Selected, labels))
        assertTrue(!proposal.canStart && AssignmentCommand.Authorize in proposal.actions)
        assertTrue(proposal.steps.none { it.authorizedAt != null })
        val request = UUID.randomUUID().toString()
        val started = repository.command(proposal, AssignmentCommand.Authorize, request)
        val id = requireNotNull(started.steps.last().executionId)
        try {
            val duplicate = repository.command(proposal, AssignmentCommand.Authorize, request)
            assertEquals(id, duplicate.steps.last().executionId)
            assertEquals(due, Instant.parse(tasks.task(id).nextTriggerAt))
            val result = repository.command(started, AssignmentCommand.Check, UUID.randomUUID().toString())
            assertEquals("completed", result.item.status)
            assertTrue(result.steps.all { it.status == "verified" })
        } finally {
            tasks.cancel(id)
        }
    }

    private suspend fun verifyReminder(
        repository: NetworkActivityRepository,
        tasks: ScheduledTaskApi,
    ) {
        val due = Instant.now().plusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        val label = "remind $due Check Android receipt"
        val proposal = repository.propose(AssignmentDraft("Android receipt", DelegatedPermission.Review, listOf(label)))
        val review = repository.start(proposal, UUID.randomUUID().toString())
        assertEquals("review", review.item.status)
        assertTrue(review.steps.single().authorizedAt == null)
        val request = UUID.randomUUID().toString()
        val approved = repository.command(review, AssignmentCommand.Approve, request)
        val id = requireNotNull(approved.steps.single().executionId)
        try {
            val duplicate = repository.command(review, AssignmentCommand.Approve, request)
            assertEquals(id, duplicate.steps.single().executionId)
            val task = tasks.task(id)
            assertEquals("active", task.status)
            assertEquals(due, Instant.parse(task.nextTriggerAt))
            val result = repository.command(approved, AssignmentCommand.Check, UUID.randomUUID().toString())
            assertEquals("completed", result.item.status)
            assertEquals("verified", result.steps.single().status)
        } finally {
            tasks.cancel(id)
        }
    }

    private suspend fun verifyTransferAndConflict(repository: NetworkActivityRepository) {
        val draft = AssignmentDraft("Check Android handoff", DelegatedPermission.Prepare, listOf("Record acceptance evidence"))
        val proposal = repository.propose(draft)
        val request = UUID.randomUUID().toString()
        val started = repository.start(proposal, request)
        val id = started.item.sourceId
        assertEquals(id, repository.start(proposal, request).item.sourceId)
        val code = repository.handoff(id).code
        assertEquals(id, repository.claim(code).item.sourceId)
        assertEquals(ActivityIssue.Unavailable, failure { repository.claim(code) })
        val revoked = repository.handoff(id).code
        assertTrue(repository.revoke(revoked))
        assertEquals(ActivityIssue.Unavailable, failure { repository.claim(revoked) })
        val paused = repository.command(started, AssignmentCommand.Pause, UUID.randomUUID().toString())
        assertEquals(
            ActivityIssue.Conflict,
            failure { repository.command(started, AssignmentCommand.Confirm, UUID.randomUUID().toString()) },
        )
        assertEquals("paused", repository.assignment(id).item.status)
        val reference = AssignmentReference(id, paused.item.revision)
        val signal = SelectionSignal(InsightScope(), UUID.randomUUID().toString(), 1, Instant.now().toString(), reference)
        val selection = repository.select(signal)
        assertTrue(repository.clear(selection))
        assertEquals(ActivityIssue.Unavailable, failure { repository.resolve(selection) })
        val selected = repository.select(signal.copy(sequence = 2))
        assertEquals(draft.objective, repository.resolve(selected).objective)
        assertEquals(ActivityIssue.Unavailable, failure { repository.resolve(selected) })
        val replacement = repository.propose(draft.copy(replaces = reference))
        assertEquals("paused", repository.assignment(id).item.status)
        val active = repository.start(replacement, UUID.randomUUID().toString())
        assertEquals("stopped", repository.assignment(id).item.status)
        assertEquals("stopped", repository.command(active, AssignmentCommand.Stop, UUID.randomUUID().toString()).item.status)
    }

    private suspend fun failure(block: suspend () -> Unit): ActivityIssue? =
        try {
            block()
            null
        } catch (failure: ActivityFailure) {
            failure.issue
        }

    private fun awaitEnabled(text: String) {
        compose.waitUntil(12_000) {
            compose.onAllNodes(hasText(text) and hasClickAction() and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun click(text: String) {
        scroll(text)
        awaitEnabled(text)
        compose.onNode(hasText(text) and hasClickAction() and isEnabled()).performClick()
    }

    private fun scroll(text: String) {
        compose.waitUntil(12_000) {
            runCatching {
                compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
                true
            }.getOrDefault(false)
        }
    }
}

internal fun activityModel(
    repository: NetworkActivityRepository,
    api: Retrofit,
): ActivityViewModel {
    val choices =
        ActivityDestinations(
            NetworkProjectsRepository(api.create(ProjectsApi::class.java)),
            NetworkInsightRepository(api.create(InsightApi::class.java)),
        )
    val updates =
        object : UserEventRepository {
            override val events = emptyFlow<UserEvent>()
            override val connected = emptyFlow<Boolean>()
        }
    return ActivityViewModel(repository, choices, updates)
}

internal fun localServer(): Retrofit {
    val args = InstrumentationRegistry.getArguments()
    val port = args.getString("gaiaActivityPort")?.toIntOrNull()
    assumeTrue(port != null && port in 1..65535)
    // All authenticated live tests use the isolated acceptance gateway on adb reverse.
    val client =
        OkHttpClient
            .Builder()
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    return Retrofit
        .Builder()
        .baseUrl("http://127.0.0.1:$port/api/v1/")
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
}
