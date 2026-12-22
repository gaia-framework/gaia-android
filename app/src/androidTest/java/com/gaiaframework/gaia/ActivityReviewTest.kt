package com.gaiaframework.gaia

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.activity.NetworkActivityRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.feature.activity.ActivityEntry
import com.gaiaframework.gaia.feature.activity.ActivityScreen
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import java.net.InetAddress

class ActivityReviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private interface ReleaseRehearsal {
        @GET("test/release")
        suspend fun fixture(): ResponseBody

        @GET("test/handoff")
        suspend fun handoff(): ResponseBody
    }

    private fun isolatedApi(option: String = "gaiaSimulatedReleasePort"): Retrofit {
        val port = InstrumentationRegistry.getArguments().getString(option)?.toIntOrNull()
        assumeTrue(port != null && port in 1..65535)
        return Retrofit
            .Builder()
            .baseUrl("http://127.0.0.1:$port/api/v1/")
            .client(OkHttpClient.Builder().followRedirects(false).build())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @Test
    fun continueTrackingFromAnotherDevice() {
        val api = isolatedApi("gaiaActivityHandoffPort")
        val fixture = runBlocking { api.create(ReleaseRehearsal::class.java).handoff().use { JSONObject(it.string()) } }
        check(fixture.getBoolean("disposable"))
        val id = fixture.getString("id")
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val initial = runBlocking { repository.assignment(id) }
        check(initial.permission == "track" && initial.item.title == fixture.getString("title"))
        check(initial.item.projectId == null && initial.item.assistantId == null)
        check(initial.item.status in setOf("monitoring", "waiting") && (initial.item.changesUsed ?: 0) == 0)
        val model = activityModel(repository, api)
        compose.setContent {
            GaiaTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) { ActivityScreen(model, ActivityEntry(), false, {}, {}) }
            }
        }
        click("Enter code")
        compose.onNodeWithText("One-time code").performTextReplacement(fixture.getString("code"))
        confirm("Open assignment")
        scroll(initial.item.title)
        click("Stop")
        scroll("Stop future work?")
        capture("android-handoff-review")
        click("Stop")
        scroll("Stopped")
        capture("android-handoff-stopped")
        assertEquals("stopped", runBlocking { repository.assignment(id) }.item.status)
    }

    @Test
    fun inspectCompletedRelease() {
        val api = isolatedApi("gaiaReadOnlyReleasePort")
        val args = InstrumentationRegistry.getArguments()
        val id = requireNotNull(args.getString("gaiaReadOnlyReleaseId"))
        val title = requireNotNull(args.getString("gaiaReadOnlyReleaseTitle"))
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val release = runBlocking { repository.assignment(id) }
        assertEquals(title, release.item.title)
        assertEquals("completed", release.item.status)
        assertEquals(10, release.item.changeLimit)
        assertEquals(10, release.item.changesUsed)
        val sequence = listOf("merge", "tag", "draft-release", "dispatch", "build", "publish", "published")
        assertEquals(sequence + sequence, release.steps.map { it.kind })
        assertTrue(release.steps.all { it.status == "verified" && it.verifiedAt != null })
        val model = activityModel(repository, api)
        compose.setContent {
            GaiaTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) { ActivityScreen(model, ActivityEntry(), false, {}, {}) }
            }
        }
        click("History")
        scroll(title)
        click("Details")
        scroll("View private report")
        capture("android-live-release")
        for (index in listOf(0, 7, 12)) {
            scroll(release.steps[index].detail)
            capture("android-live-step-${index + 1}")
        }
    }

    @Test
    fun simulatedBranchRouter() {
        val api = isolatedApi()
        val fixture = runBlocking { api.create(ReleaseRehearsal::class.java).fixture().use { JSONObject(it.string()) } }
        check(fixture.getBoolean("simulated"))
        val id = fixture.getString("pending")
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val initial = runBlocking { repository.assignment(id) }
        check(initial.steps.map { it.kind } == listOf("apply-patch", "draft-pr"))
        check(initial.steps.all { it.label.split(' ')[1] == "demo/consumer" })
        val model = activityModel(repository, api)
        compose.setContent {
            GaiaTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) { ActivityScreen(model, ActivityEntry(id), false, {}, {}) }
            }
        }
        click("Review and start")
        scroll("Open draft PR")
        click("Start assignment")
        click("Review change")
        click("Review patch")
        await("Copy patch")
        confirm("Close")
        scroll("Apply dependency patch")
        capture("live-patch")
        click("Approve this change")
        waitForStep(repository, id, "review", 1)
        click("Review change")
        scroll("Open draft PR")
        scroll("Go back")
        capture("live-draft")
        click("Approve this change")
        waitForStep(repository, id, "completed", 2)
        scroll("Completed")
        capture("live-reviewed")
    }

    private fun waitForStep(
        repository: NetworkActivityRepository,
        id: String,
        status: String,
        done: Int,
    ) {
        compose.waitUntil(40_000) {
            val plan =
                runBlocking {
                    kotlinx.coroutines.delay(500)
                    repository.assignment(id)
                }
            plan.item.status == status && plan.steps.count { it.status == "verified" } == done
        }
        compose.onNodeWithContentDescription("Refresh activity").performClick()
    }

    @Test
    fun simulatedReleaseRouter() {
        val api = isolatedApi()
        val fixture = runBlocking { api.create(ReleaseRehearsal::class.java).fixture().use { JSONObject(it.string()) } }
        check(fixture.getBoolean("simulated"))
        val id = fixture.getString("release")
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val initial = runBlocking { repository.assignment(id) }
        check(initial.steps.map { it.kind } == listOf("merge", "dispatch", "publish"))
        check(initial.steps.all { it.label.split(' ')[1].substringBefore('#') == "demo/consumer" })
        val model = activityModel(repository, api)
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize()) { ActivityScreen(model, ActivityEntry(id), false, {}, {}) }
            }
        }
        click("Review release plan")
        scroll("Merge pull request")
        capture("live-merge")
        scroll("Run GitHub workflow")
        capture("live-run")
        scroll("Publish release")
        scroll("Go back")
        capture("live-authorize")
        click("Authorize this release plan")
        waitForStep(repository, id, "completed", 3)
        scroll("Completed")
        capture("live-complete")
    }

    @Test
    fun olderHistoryStopsOnRepeatedCursor() {
        withFixture(false) {
            click("History")
            scroll("Recent release")
            click("Load more")
            scroll("Older release")
            compose.onNodeWithText("Load more").assertDoesNotExist()
        }
    }

    @Test
    fun releaseBuilderLinksAnEarlierCommitWithoutStarting() {
        withFixture(false) { fixture ->
            click("Activity controls")
            compose.onNodeWithText("5 completed · 6 failed · 1 uncertain").assertExists()
            capture("activity-metrics", dialog = true)
            confirm("Cancel")
            click("Delegate")
            compose.onNodeWithText("What should GAIA accomplish?").performTextReplacement("Test linked changes")
            click("Authorize this release plan")
            val merge = "merge demo/consumer#3 ${"a".repeat(40)} main ${"b".repeat(40)}"
            scroll("Steps · one per line")
            compose.onNodeWithText("Steps · one per line").performTextReplacement(merge)
            click("Add release step")
            confirm("Create release tag")
            compose.onNodeWithText("GitHub repository").performTextReplacement("demo/other")
            compose.onNodeWithText("Git tag").performTextReplacement("v1.2.3")
            compose.onNodeWithText("Commit or merge step").performTextReplacement("@1")
            compose.onNodeWithText("Add step").assertIsNotEnabled()
            compose.onNodeWithText("GitHub repository").performTextReplacement("demo/consumer")
            capture("activity-linked", dialog = true)
            confirm("Add step")
            scroll("$merge\ntag demo/consumer v1.2.3 @1")
            scroll("Change limit for this plan")
            compose.onNodeWithText("Change limit for this plan").performTextReplacement("2")
            capture("activity-budget")
            click("Authorize this release plan")
            click("Track only")
            click("Ask first")
            scroll("Change limit for this plan")
            compose.onNode(hasText("Change limit for this plan") and hasText("2")).assertExists()
            assertTrue(fixture.commands.isEmpty())
            assertEquals(0, fixture.proposals)
        }
    }

    @Test
    fun choosePersonalAppointmentAndSaveControls() {
        withFixture(false) { fixture ->
            click("Activity controls")
            compose.onNodeWithText("Daily change limit").performTextReplacement("21")
            compose.onNodeWithText("Save controls").assertIsNotEnabled()
            compose.onNodeWithText("Daily change limit").performTextReplacement("3")
            compose.onNodeWithContentDescription("Selected context and handoffs").performClick()
            confirm("Save controls")
            scroll("Activity controls")
            capture("activity-controls")
            click("Activity controls")
            compose.onNodeWithText("Daily change limit").performTextReplacement("")
            confirm("Save controls")
            click("Delegate")
            assertEquals(0, fixture.queries)
            compose.onNodeWithText("What should GAIA accomplish?").performTextReplacement("Check appointment")
            closeSoftKeyboard()
            click("Add appointment")
            compose.waitUntil(10_000) { fixture.queries == 1 }
            compose.waitUntil(10_000) {
                runCatching {
                    compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasText("Demo review"))
                }.isSuccess
            }
            confirm("Demo review")
            click("Preview plan")
            scroll("Review and start")
            assertEquals(1, fixture.queries)
            assertEquals(2, fixture.policy)
            assertEquals(1, fixture.proposals)
        }
    }

    @Test
    fun reusePatchOffersReviewWithoutSendingChanges() {
        val id = "726271bd-161f-4024-b65c-4b08ae800000"
        withFixture(false, ActivityEntry(id)) { fixture ->
            click("Use in new plan")
            scroll("Ask first")
            scroll("apply-patch org/repo $id 1 gaia/deps-726271bd-1")
            capture("activity-patch-draft")
            click("Add a draft pull request")
            compose.onNodeWithText("Add draft PR step").assertIsNotEnabled()
            compose.onNodeWithText("Target branch").performTextReplacement("develop")
            confirm("Add draft PR step")
            scroll("apply-patch org/repo $id 1 gaia/deps-726271bd-1\ndraft-pr org/repo gaia/deps-726271bd-1 develop")
            capture("activity-draft-pr")
            click("Authorize this release plan")
            click("Available release actions")
            scroll("Publish release")
            capture("activity-release-help")
            assertTrue(fixture.commands.isEmpty())
            assertEquals(0, fixture.proposals)
        }
    }

    @Test
    fun resumedReleaseNeedsApprovalForTheCurrentChange() {
        withFixture(false, ActivityEntry("resumed")) { fixture ->
            click("Review change")
            scroll("Publish release")
            scroll("Go back")
            capture("activity-resumed")
            assertTrue(fixture.commands.isEmpty())
            click("Approve this change")
            scroll("Start daily checks")
            assertEquals(listOf("approve"), fixture.commands)
        }
    }

    @Test
    fun reviewReleaseBeforeSingleAuthorization() {
        withFixture(true, ActivityEntry("release")) { fixture ->
            click("Review release plan")
            scroll("Apply dependency patch")
            capture("activity-release")
            click("Review patch")
            await("Copy patch")
            confirm("Close")
            scroll("Publish release")
            scroll("Go back")
            capture("activity-publish")
            assertTrue(fixture.commands.isEmpty())
            click("Authorize this release plan")
            scroll("Start daily checks")
            assertEquals(listOf("authorize"), fixture.commands)
        }
    }

    @Test
    fun readPrivatePatchAndAuditWithoutRepeatingChanges() {
        withFixture(true, ActivityEntry("result")) { fixture ->
            click("View private report")
            await("Copy report")
            confirm("Close")
            click("Review patch")
            await("Copy patch")
            confirm("Close")
            click("Start daily checks")
            click("Start daily checks")
            click("Stop follow-up checks")
            click("Stop follow-up checks")
            click("Acknowledge reminder")
            click("Acknowledge reminder")
            click("Bad timing")
            scroll("Feedback recorded")
            capture("activity-audit")
            assertEquals(listOf("audit", "stop", "acknowledge", "bad_timing"), fixture.commands)
        }
    }

    private fun withFixture(
        dark: Boolean,
        entry: ActivityEntry = ActivityEntry(),
        run: (ActivityControlsFixture) -> Unit,
    ) {
        MockWebServer().use { server ->
            val fixture = ActivityControlsFixture()
            render(server, fixture, dark, entry)
            run(fixture)
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun render(
        server: MockWebServer,
        fixture: Dispatcher,
        dark: Boolean,
        entry: ActivityEntry,
    ) {
        server.dispatcher = fixture
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val api =
            Retrofit
                .Builder()
                .baseUrl("http://127.0.0.1:${server.port}/api/v1/")
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
        val model = activityModel(NetworkActivityRepository(api.create(ActivityApi::class.java)), api)
        compose.setContent {
            GaiaTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize()) { ActivityScreen(model, entry, false, {}, {}) }
            }
        }
    }

    @Test fun reviewInLight() = exercise(false)

    @Test fun reviewInDark() = exercise(true)

    @Test fun preapprovalInDark() = exercise(true, selected = true)

    private fun exercise(
        dark: Boolean,
        selected: Boolean = false,
    ) {
        MockWebServer().use { server ->
            val fixture = ReviewFixture(selected)
            val action = if (selected) "Review reminder" else "Review change"
            render(server, fixture, dark, ActivityEntry())
            await("Freeze changes")
            if (!selected) capture("activity-$dark")
            click("Freeze changes")
            confirm("Freeze account changes")
            await("Allow approvals")
            click("Review")
            scroll(action)
            compose.onNodeWithText(action).assertIsNotEnabled()
            compose.onNodeWithContentDescription("Back").performClick()
            click("Allow approvals")
            confirm("Allow new approvals")
            await("Freeze changes")
            click("Review")
            scroll(action)
            if (!selected) capture("before-review-$dark")
            click(action)
            if (selected) scroll("Artifact · Pending")
            scroll("Go back")
            await("Go back")
            capture(if (selected) "authorize" else "decision-$dark")
            fixture.advance()
            click(if (selected) "Authorize one reminder" else "Approve this change")
            scroll("Plan changed")
            assertEquals(0, fixture.executed)
            assertEquals(1, fixture.conflicts)
            assertEquals(2, fixture.policy)
        }
    }

    private fun click(label: String) {
        scroll(label)
        confirm(label)
    }

    private fun confirm(label: String) {
        await(label)
        compose.onNode(hasText(label) and hasClickAction() and isEnabled()).performClick()
    }

    private fun await(label: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(label) and hasClickAction() and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun scroll(label: String) {
        compose.waitUntil(10_000) {
            runCatching { compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(label)) }.isSuccess
        }
    }

    private fun capture(
        name: String,
        dialog: Boolean = false,
    ) {
        if (InstrumentationRegistry.getArguments().getString("gaiaActivityScreenshots") != "true") return
        if (dialog && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val root = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        compose.activity.cacheDir.resolve("$name.png").outputStream().use {
            assertTrue(
                root
                    .captureToImage()
                    .asAndroidBitmap()
                    .compress(Bitmap.CompressFormat.PNG, 100, it),
            )
        }
    }
}

private class ReviewFixture(
    private val selected: Boolean,
) : Dispatcher() {
    @Volatile var policy = 0

    @Volatile var conflicts = 0

    @Volatile var executed = 0

    @Volatile private var frozen = false

    @Volatile private var revision = 1
    private val instant = "2026-12-15T15:30:00Z"

    fun advance() {
        revision++
    }

    override fun dispatch(request: RecordedRequest): MockResponse =
        when (
            request.path
                .orEmpty()
                .substringBefore('?')
                .removePrefix("/api/v1/")
        ) {
            "projects" -> result("[]")
            "assistants" -> result("""{"assistants":[]}""")
            "me/delegations/capabilities" -> capabilities()
            "me/delegations/policy" -> policy(JSONObject(request.body.readUtf8()))
            "me/activity" -> result("""{"items":[${assignment()}],"active":1,"needsYou":1,"asOf":"$instant","partial":[]}""")
            "me/delegations/example" -> result(assignment())
            "me/delegations/example/commands" -> decide(JSONObject(request.body.readUtf8()))
            else -> MockResponse().setResponseCode(404)
        }

    private fun policy(input: JSONObject): MockResponse {
        if (policy != input.getInt("revision")) return MockResponse().setResponseCode(409)
        frozen = input.getBoolean("frozen")
        policy++
        return capabilities()
    }

    private fun capabilities() =
        result(
            """{"enabled":true,"mode":"execute","maxSteps":16,"context":true,"policyRevision":$policy,
                "frozen":$frozen,"workflows":true,"reminders":true,"selectedReminders":$selected,"drafts":false}""",
        )

    private fun decide(input: JSONObject): MockResponse {
        if (revision != input.getInt("revision") || frozen) {
            conflicts++
            return MockResponse().setResponseCode(409)
        }
        executed++
        return result(assignment())
    }

    private fun assignment(): String {
        val title = if (revision == 1) "Prepare the release checklist" else "Plan changed"
        val permission = if (selected) "selected" else "review"
        val status = if (selected) "proposed" else "review"
        val action = if (selected) "authorize" else "approve"
        return """{"id":"example","sourceId":"example","source":"delegation","status":"$status","revision":$revision,
            "updatedAt":"$instant","needsYou":true,"title":"$title","objective":"$title","done":${if (selected) 0 else 1},"total":2,
            "detail":"Review the proposed reminder before continuing.","actions":["$action","stop"],
            "expiresAt":"2027-01-14T16:00:00Z","permission":"$permission","events":[],"steps":[
                ${evidence()},
                {"kind":"remind","status":"pending","label":"remind 2027-01-14T15:30:00Z Review release notes",
                 "detail":"Create one reminder on January 14 at 15:30 UTC."}]}"""
    }

    private fun evidence(): String {
        if (!selected) return """{"kind":"manual","status":"confirmed","label":"Verify test results","detail":"Confirmed by you."}"""
        val pin = "sha512-" + "A".repeat(86) + "=="
        return """{"kind":"artifact","status":"pending","label":"artifact @fixture/sdk@2.0.0 $pin",
            "detail":"Check the published SDK against the selected digest."}"""
    }

    private fun result(body: String) = MockResponse().setBody(body).addHeader("Content-Type", "application/json")
}
