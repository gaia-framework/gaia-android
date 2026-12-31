package com.gaiaframework.gaia.feature.code

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.designsystem.GaiaPageTheme
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CodeAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun scheduleReply(
        routine: JSONObject,
        body: String,
    ): CodeReply {
        if (JSONObject(body).has("cancel")) {
            routine.remove("schedule")
        } else {
            val batch = """{"id":"batch","nextAt":"2027-01-02T03:00:00Z","remaining":2,"intervalMinutes":60}"""
            routine.put("schedule", JSONObject(batch))
        }
        return CodeReply(200, """{"routines":[$routine]}""")
    }

    private fun showRoutine(writes: MutableList<String>) {
        val caps = """{"version":1,"enabled":true,"canReview":true,"routines":true,"ci":true,
            "targets":[{"id":"pc","name":"Calendar","host":"Lab","branch":"main"}]}"""
        val routine =
            org.json.JSONObject(
                """{"id":"test","name":"Daily calendar","targetId":"pc","model":"one",
                    "kind":"review","prompt":"Audit only","revision":"r1"}""",
            )
        val task = """{"id":"demo","title":"Check results","repository":"Calendar","branch":"topic","host":"Lab","model":"one",
            "state":"review","version":4,"updatedAt":"now","targetId":"pc","github":true,"pushed":"abc","commitSha":"next"}"""
        val checks = """{"sha":"abc","state":"pending","checks":[{"name":"Build","status":"passed"}],"truncated":true}"""
        val client =
            CodeClient { path, body ->
                writes += listOfNotNull(body)
                when (path) {
                    "code/capabilities" -> CodeReply(200, caps)
                    "code/sessions" -> CodeReply(200, """{"sessions":[]}""")
                    "code/routines" -> if (body == null) CodeReply(200, """{"routines":[$routine]}""") else CodeReply(202, task)
                    "code/schedules" -> scheduleReply(routine, requireNotNull(body))
                    "code/sessions/demo/ci" -> CodeReply(200, checks)
                    "code/sessions/demo" -> CodeReply(200, task)
                    else -> error(path)
                }
            }
        show(CodeViewModel(client), dark = true)
    }

    @Test
    fun approvedRoutineAndGithubChecks() {
        val writes = mutableListOf<String>()
        showRoutine(writes)
        compose.onNodeWithText("Routines").performClick()
        compose.onNodeWithText("Daily calendar").performClick()
        compose.onNodeWithText("Audit only").assertExists()
        compose.onNodeWithText("review · one").assertExists()
        assertEquals(0, writes.size)
        compose.onNodeWithText("Schedule runs").performScrollTo().performClick()
        compose.onNodeWithText("Run once").assertDoesNotExist()
        compose.onNodeWithText("Interval in minutes").performTextReplacement("59")
        compose.onNodeWithText("Confirm schedule").assertIsNotEnabled()
        compose.onNodeWithText("Interval in minutes").performTextReplacement("60")
        compose.onNodeWithText("Number of runs").performTextReplacement("2")
        compose.onNodeWithText("2 runs, every 60 minutes.").assertExists()
        capture("schedule")
        compose.onNodeWithText("Confirm schedule").performScrollTo().performClick()
        compose.onNodeWithText("Daily calendar").performClick()
        compose.onNodeWithText("Cancel schedule").performScrollTo().performClick()
        compose.onNodeWithText("Confirm cancellation").performScrollTo().performClick()
        compose.onNodeWithText("Daily calendar").performClick()
        assertEquals(2, writes.size)
        assertEquals(2, JSONObject(writes.first()).getInt("limit"))
        assertEquals("batch", JSONObject(writes.last()).getString("cancel"))
        val before = writes.size
        compose.onNodeWithText("Run once").performClick()
        compose.onNodeWithText("GitHub checks").performScrollTo().performClick()
        compose.onNodeWithText("GitHub checks · Pending").assertExists()
        compose.onNodeWithText("These checks cover an earlier commit.").assertExists()
        compose.onNodeWithText("Passed").assertExists()
        compose.onNodeWithText("Only part of the check list is available.").assertExists()
        compose.onNodeWithText("Refresh checks").performClick()
        compose.onNodeWithText("Build").assertExists()
        assertEquals(before + 1, writes.size)
        assertEquals("r1", org.json.JSONObject(writes.last()).getString("revision"))
        capture("checks")
    }

    @Test
    fun missingRepositoryOffersLinkedGitHubSetup() {
        val client =
            CodeClient { path, _ ->
                if (path == "code/capabilities") {
                    CodeReply(200, """{"version":1,"enabled":true,"canCreate":true}""")
                } else {
                    CodeReply(200, """{"sessions":[]}""")
                }
            }
        var opened = false
        show(CodeViewModel(client), dark = false, manageGithub = { opened = true })
        compose.onNodeWithText("No repositories available").assertIsDisplayed()
        compose.onNodeWithText("No coding sessions yet.").assertDoesNotExist()
        capture("setup")
        compose.onNodeWithText("Manage GitHub").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test
    fun searchAndReturnToSessions() {
        val access = JSONObject(capabilities).put("canPair", true).put("routines", true)
        val other = JSONObject(snapshot()).put("id", "docs").put("state", "running").put("title", "Document the calendar rules")
        other.remove("review")
        val client =
            CodeClient { path, _ ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, access.toString())
                    "code/sessions" -> CodeReply(200, """{"sessions":[${snapshot()},$other]}""")
                    else -> CodeReply(200, snapshot())
                }
            }
        show(CodeViewModel(client), dark = true, manageGithub = {})
        compose.onNodeWithText("Code").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pair GAIA Code").assertHeightIsAtLeast(48.dp)
        capture("sessions")
        compose.onNodeWithText("Search sessions").performTextInput("missing")
        compose.onNodeWithText("Clear filters").performScrollTo().performClick()
        compose.onNodeWithText("Search sessions").performTextInput("timezone")
        compose.onNodeWithText("Document the calendar rules").assertDoesNotExist()
        compose.onNodeWithText("Fix the timezone test").performScrollTo().performClick()
        compose.onNodeWithContentDescription("All sessions").assertHeightIsAtLeast(48.dp)
        if (compose.onAllNodes(hasText("Search sessions")).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Search sessions").assertIsNotFocused()
        }
        compose.onNodeWithText("Task details").assertIsDisplayed()
        capture("selected")
        compose.onNodeWithContentDescription("All sessions").performClick()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText("Document the calendar rules").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun activeTaskDistinguishesReplyAndApprovalFromOrdinaryProgress() {
        val task = JSONObject(snapshot()).put("state", "running")
        task.remove("review")
        task.remove("message")
        task.put("question", JSONObject("""{"id":"q1","text":"Which tests?"}"""))
        task.put(
            "approval",
            JSONObject("""{"id":"a1","summary":"Run checks","createdAt":"now","tools":[{"name":"run","summary":"Run tests"}]}"""),
        )
        val client =
            CodeClient { path, _ ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, capabilities)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    else -> CodeReply(200, task.toString())
                }
            }
        show(CodeViewModel(client), dark = false)
        compose.onNodeWithText("Approval and reply needed").assertDoesNotExist()
        compose.onNodeWithText("Fix the timezone test").performClick()
        compose.onNodeWithText("Approval and reply needed").assertIsDisplayed()
        compose.onNodeWithText("Open GAIA Code to review the actions and reply.").assertIsDisplayed()
        capture("pending")
    }

    @Test
    fun largeCatalogKeepsTheComposerVisible() {
        val targets =
            (1..10).map { id ->
                JSONObject("""{"id":"site$id","name":"Repository $id","branch":"main","host":"Agent"}""")
            }
        val choices = JSONObject(capabilities).put("targets", org.json.JSONArray(targets))
        val client =
            CodeClient { path, _ ->
                if (path == "code/capabilities") CodeReply(200, choices.toString()) else CodeReply(200, """{"sessions":[]}""")
            }
        val model = CodeViewModel(client)
        show(model, dark = false)
        compose.onNodeWithText("New task").performClick()
        compose.onNodeWithText("What should GAIA work on?").assertIsDisplayed()
        compose.onNodeWithText("Repository 1").performClick()
        reviewItem("Repository 10").performClick()
        compose.onNodeWithText("Repository 10").assertIsDisplayed()
        capture("create")
        compose.waitForIdle()
        assertEquals("site10", model.state.value.targetId)
    }

    @Test
    fun createAndReview() {
        val writes = mutableListOf<String>()
        val client =
            CodeClient { path, body ->
                if (body != null) writes += body
                when {
                    path == "code/capabilities" -> CodeReply(200, capabilities)
                    body == null -> CodeReply(200, """{"sessions":[]}""")
                    else -> CodeReply(202, snapshot())
                }
            }
        val model = CodeViewModel(client)
        show(model, dark = true)
        compose.onNodeWithText("New task").performClick()
        compose.onNode(hasText("What should GAIA work on?")).performTextInput("Fix the timezone test")
        compose.onNodeWithText("Start task").performScrollTo().performClick()
        compose.onAllNodes(hasText("Ready for review"))[0].assertExists()
        val result = "New York calendar days · Passed"
        compose.onAllNodes(hasScrollToIndexAction()).let { nodes ->
            nodes[nodes.fetchSemanticsNodes().size - 1].performScrollToNode(hasText(result))
        }
        compose.onNodeWithText(result).assertIsDisplayed()
        capture("review")
        compose.onNodeWithContentDescription("Show test output").performClick()
        compose.onNodeWithText("CHECK=passed", substring = true).assertExists()
        compose.onNodeWithContentDescription("Hide test output").performClick()
        assertTrue(writes.single().contains("calendar"))
    }

    @Test
    fun localTargetAndModelSelectionUsesAuthorizedIds() {
        val choices = """{"enabled":true,"version":1,"canCreate":true,"customBranches":true,"model":"first","models":["first","second"],
            "targets":[{"id":"cloud","name":"Calendar","branch":"main","host":"Managed"},
            {"id":"disk","name":"Calendar","branch":"develop","host":"Local Agent · Laptop","local":true}]}"""
        val writes = mutableListOf<String>()
        val model =
            CodeViewModel(
                CodeClient { path, body ->
                    when {
                        path == "code/capabilities" -> CodeReply(200, choices)
                        body == null -> CodeReply(200, """{"sessions":[]}""")
                        else -> {
                            writes += body
                            val task = JSONObject(snapshot()).put("branch", "feature/dates").put("targetId", "disk")
                            CodeReply(202, task.toString())
                        }
                    }
                },
            )
        show(model, dark = false)
        compose.onNodeWithText("New task").performClick()
        compose.onNodeWithText("develop · Local Agent · Laptop").performScrollTo().performClick()
        compose.onNodeWithText("Model · first").performClick()
        compose.onNodeWithText("second").performClick()
        compose.onNodeWithText("Model · second").assertExists()
        capture("composer")
        compose.onNode(hasText("What should GAIA work on?")).performTextInput("Check calendar")
        compose.onNodeWithText("Task branch (optional)").performScrollTo().performTextInput("develop")
        compose.onNodeWithText("Start task").assertIsNotEnabled()
        compose.onNodeWithText("Task branch (optional)").performTextReplacement("feature/dates")
        compose.onNodeWithText("Start task").performScrollTo().performClick()
        compose.waitUntil { writes.isNotEmpty() }
        assertEquals("disk", JSONObject(writes.single()).getString("targetId"))
        assertEquals("feature/dates", JSONObject(writes.single()).getString("branchName"))
        assertEquals("second", JSONObject(writes.single()).getString("model"))
    }

    @Test
    fun chooseModelForOneFollowUp() {
        val review =
            org.json
                .JSONObject(snapshot())
                .put("model", "first")
                .toString()
        val caps =
            org.json
                .JSONObject(capabilities)
                .put("models", org.json.JSONArray("""["first","second"]"""))
                .put("turnModels", true)
        var choice: String? = null
        val client =
            CodeClient { path, body ->
                when {
                    path == "code/capabilities" -> CodeReply(200, caps.toString())
                    path == "code/sessions" -> CodeReply(200, """{"sessions":[$review]}""")
                    body != null -> {
                        choice = org.json.JSONObject(body).getString("model")
                        val updated = org.json.JSONObject(review).put("model", choice)
                        CodeReply(202, updated.put("version", updated.getLong("version") + 1).toString())
                    }
                    else -> CodeReply(200, review)
                }
            }
        show(CodeViewModel(client), dark = true)
        compose.onNodeWithText("Fix the timezone test").performClick()
        compose.onNodeWithText("Model · first").performScrollTo().performClick()
        compose.onNodeWithText("second").performClick()
        compose.onNode(hasText("Follow-up instructions")).performTextInput("Inspect")
        compose.onNodeWithText("Send follow-up").performScrollTo().performClick()
        compose.onNodeWithText("Model · second").assertExists()
        assertEquals("second", choice)
    }

    @Test
    fun resumeThenStop() {
        val operations = mutableListOf<String>()
        val review = snapshot()
        val running = review.replace("\"review\",", "\"running\",")
        val client =
            CodeClient { path, body ->
                if (body != null) operations += path.substringAfterLast('/')
                when {
                    path == "code/capabilities" -> CodeReply(200, capabilities)
                    path == "code/sessions" -> CodeReply(200, """{"sessions":[$review]}""")
                    path.endsWith("/turns") -> CodeReply(202, running)
                    path.endsWith("/stop") -> CodeReply(200, running.replace("\"running\",", "\"stopped\","))
                    else -> CodeReply(200, review)
                }
            }
        val model = CodeViewModel(client)
        show(model, dark = false)
        compose.onNodeWithText("Fix the timezone test").performClick()
        compose.onNode(hasText("Follow-up instructions")).performTextInput("Rerun tests")
        compose.onNodeWithText("Send follow-up").performScrollTo().performClick()
        compose.onNodeWithText("Stop task").performClick()
        compose.onAllNodes(hasText("Stopped"))[0].assertExists()
        capture("stopped")
        assertEquals(listOf("turns", "stop"), operations)
    }

    @Test
    fun separateDecisionsAndLineComments() {
        val writes = mutableListOf<JSONObject>()
        val state = JSONObject(snapshot()).put("destination", "local/fixture")
        state.put("history", org.json.JSONArray("""[{"prompt":"Fix the test","summary":"Reviewed the failing assertion."}]"""))
        state.put("checkpoints", org.json.JSONArray("""["retained-base"]"""))
        state.getJSONObject("review").put("files", org.json.JSONArray("""[{"path":"calendar.js","status":"M"}]"""))
        val client =
            CodeClient { path, body ->
                when {
                    path == "code/capabilities" -> CodeReply(200, reviewCapabilities)
                    path == "code/sessions" -> CodeReply(200, """{"sessions":[$state]}""")
                    body == null -> CodeReply(200, state.toString())
                    else -> {
                        val request = JSONObject(body)
                        writes.add(request)
                        state.put("version", state.getLong("version") + 1)
                        if (request.getString("action") == "commit") state.put("commitSha", "synthetic-commit")
                        CodeReply(200, state.toString())
                    }
                }
            }
        show(CodeViewModel(client), dark = true)
        compose.onNodeWithText("Fix the timezone test").performClick()
        reviewAction("Task history")
        reviewItem("Reviewed the failing assertion.").assertIsDisplayed()
        reviewItem("retained-base").assertIsDisplayed()
        capture("actions")
        reviewAction("Add comment")
        compose.onNodeWithText("Whole revision").performClick()
        compose.onAllNodes(hasText("calendar.js")).onLast().performClick()
        compose.onNodeWithText("Line number (optional)").performTextInput("2")
        compose.onNodeWithText("Comment").performTextInput("Looks correct")
        compose.onNodeWithText("Post comment").performClick()
        assertEquals("calendar.js", writes.single().getString("path"))
        assertEquals(2, writes.single().getInt("line"))
        reviewAction("Rerun checks")
        reviewAction("Commit changes")
        compose.onNodeWithText("Destination · local/fixture").assertExists()
        capture("confirmation")
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(2, writes.size)
        reviewAction("Commit changes")
        compose.onNodeWithText("Commit message").performTextInput("Fix timezone")
        compose.onNodeWithText("Confirm commit").performClick()
        reviewAction("Push commit")
        compose.onNodeWithText("Push commit synthetic-commit to this destination?").assertExists()
        assertEquals(3, writes.size)
        compose.onNodeWithText("Confirm push").performClick()
        assertEquals(listOf("comment", "rerun", "commit", "push"), writes.map { it.getString("action") })
        assertEquals(4, writes.map { it.getString("requestId") }.distinct().size)
    }

    @Test
    fun draftPullRequestRequiresItsOwnTitleAndConfirmation() {
        val writes = mutableListOf<JSONObject>()
        val state =
            JSONObject(snapshot())
                .put("targetId", "calendar")
                .put("branch", "topic")
                .put("destination", "example/calendar")
                .put("github", true)
                .put("githubActions", org.json.JSONArray("""["draft","ready","merge"]"""))
                .put("pushed", "reviewed-sha")
                .put("commitSha", "reviewed-sha")
        state.put("commitRevision", state.getJSONObject("review").getString("revision"))
        val access = """{"enabled":true,"version":1,"canReview":true,"actions":["push","draft","ready","merge"],
            "targets":[{"id":"calendar","name":"Calendar","host":"Runner","branch":"main"}]}"""
        val client =
            CodeClient { path, body ->
                when {
                    path == "code/capabilities" -> CodeReply(200, access)
                    path == "code/sessions" -> CodeReply(200, """{"sessions":[$state]}""")
                    body == null -> CodeReply(200, state.toString())
                    else -> {
                        writes.add(JSONObject(body))
                        state.put("version", state.getLong("version") + 1)
                        state.put("pullRequest", "https://example.test/pull/1")
                        if (writes.last().getString("action") == "ready") state.put("pullRequestReady", true)
                        CodeReply(200, state.toString())
                    }
                }
            }
        show(CodeViewModel(client), dark = false)
        compose.onNodeWithText("Fix the timezone test").performClick()
        reviewAction("Open draft pull request")
        compose.onNodeWithText("Open a draft pull request from topic into main?").assertExists()
        compose.onNodeWithText("Open draft").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, writes.size)
        reviewAction("Open draft pull request")
        compose.onNodeWithText("Pull request title").performTextInput("Correct timezone")
        compose.onNodeWithText("Open draft").performClick()
        compose.waitForIdle()
        assertEquals("draft", writes.single().getString("action"))
        assertEquals("Correct timezone", writes.single().getString("body"))
        compose.onNodeWithText("Open draft pull request").assertDoesNotExist()
        reviewAction("Mark ready for review")
        compose.onNodeWithText("Mark ready").performClick()
        reviewAction("Merge pull request")
        compose.onNodeWithText("Task branch").performTextInput("main")
        compose.onNodeWithText("Confirm merge").assertIsNotEnabled()
        compose.onNodeWithText("Task branch").performTextReplacement("topic")
        compose.onNodeWithText("Confirm merge").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("draft", "ready"), writes.map { it.getString("action") })
    }

    @Test
    fun interruptedTaskOffersPairingButCannotRecoverOrCommit() {
        val task =
            org.json
                .JSONObject(snapshot())
                .put("state", "blocked")
                .put("interruptedBase", "base")
                .apply { remove("review") }
        var writes = 0
        val client =
            CodeClient { path, body ->
                if (body != null) writes++
                when (path) {
                    "code/capabilities" -> CodeReply(200, reviewCapabilities)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    else -> CodeReply(200, task.toString())
                }
            }
        show(CodeViewModel(client), dark = false)
        compose.onNodeWithText("Fix the timezone test").performClick()
        compose.onNodeWithText("Interrupted task").assertExists()
        compose.onNodeWithContentDescription("Pair GAIA Code").performClick()
        compose.onNodeWithText("Get pairing code").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Commit changes").assertDoesNotExist()
        compose.onNodeWithText("Recover checkout").assertDoesNotExist()
        assertEquals(0, writes)
    }

    @Test
    fun openFromNotificationAndRoutineHistoryConsumesNoApproval() {
        val task = snapshot()
        val id = JSONObject(task).getString("id")
        val choices = JSONObject(capabilities).put("routines", true).toString()
        val list = """{"routines":[{"name":"Daily calendar","id":"r","targetId":"calendar","prompt":"","revision":"1",
            "kind":"checks","recentRuns":[{"id":"$id","state":"review","updatedAt":"2026-01-01T00:00:00Z","savedChecks":"passed"}]}]}"""
        var opens = 0
        val client =
            CodeClient { path, body ->
                check(body == null)
                when (path) {
                    "code/capabilities" -> CodeReply(200, choices)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    "code/routines" -> CodeReply(200, list)
                    "code/sessions/$id" -> {
                        opens++
                        CodeReply(200, task)
                    }
                    else -> error("Unexpected request")
                }
            }
        show(CodeViewModel(client), dark = true, requested = id)
        compose.onNodeWithContentDescription("All sessions").performClick()
        compose.onNodeWithText("Routines").performClick()
        compose.onNodeWithText("Daily calendar").performClick()
        compose.onNodeWithText("Review · Checks passed").performScrollTo().assertIsDisplayed()
        capture("routine-history")
        compose.onNodeWithText("Review · Checks passed").performClick()
        compose.onNodeWithContentDescription("All sessions").assertExists()
        assertEquals(2, opens)
    }

    @Test
    fun activeHistoryShowsOnlyPublicSummariesInOrder() {
        val state = JSONObject(snapshot()).put("state", "running")
        state.remove("review")
        val history =
            """[{"prompt":"Review the time zone change","activity":{"id":"run","startedAt":"now","status":"running","entries":[
            {"kind":"reasoning","text":"Check the calendar rules.","at":"now"},
            {"kind":"tool","text":"Internal tool details","at":"now"},
            {"kind":"progress","text":"Reviewing tests.","at":"now"},
            {"kind":"reasoning","text":"Check the day boundary.","at":"now"}]}}]"""
        state.put("history", org.json.JSONArray(history))
        val client =
            CodeClient { path, _ ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, reviewCapabilities)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$state]}""")
                    else -> CodeReply(200, state.toString())
                }
            }
        show(CodeViewModel(client), dark = false)
        compose.onNodeWithText("Fix the timezone test").performClick()
        reviewAction("Task history")
        val toggle = compose.onNodeWithText("Show reasoning (2)").performScrollTo()
        toggle.assertHeightIsAtLeast(48.dp).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithText("Reviewing tests.").assertDoesNotExist()
        capture("reasoning-collapsed")
        toggle.performClick()
        compose.onNodeWithText("Hide reasoning (2)").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        compose.onNodeWithText("Internal tool details").assertDoesNotExist()
        compose.onNodeWithText("Check the day boundary.").performScrollTo().assertIsDisplayed()
        val first = compose.onNodeWithText("Check the calendar rules.").fetchSemanticsNode().boundsInRoot
        val progress = compose.onNodeWithText("Reviewing tests.").fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithText("Check the day boundary.").fetchSemanticsNode().boundsInRoot
        assertTrue(first.top < progress.top && progress.top < last.top)
        capture("reasoning-expanded")
    }

    @Test
    fun pairingRequiresExplicitUserRequest() {
        var requests = 0
        val client =
            CodeClient { path, _ ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, reviewCapabilities)
                    "code/pairings" -> {
                        requests++
                        CodeReply(200, """{"code":"TEST ONLY","expiresAt":"2099-01-01T00:00:00Z"}""")
                    }
                    else -> CodeReply(200, """{"sessions":[]}""")
                }
            }
        show(CodeViewModel(client), dark = false)
        compose.onNodeWithContentDescription("Pair GAIA Code").performClick()
        assertEquals(0, requests)
        compose.onNodeWithText("Get pairing code").performClick()
        compose.onNodeWithText("TEST ONLY").assertExists()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("TEST ONLY").assertDoesNotExist()
        assertEquals(1, requests)
    }

    private val reviewCapabilities =
        """{"enabled":true,"version":1,"canReview":true,"canPair":true,"actions":["comment","rerun","commit","push"]}"""

    private fun reviewAction(label: String) {
        reviewItem(label).performClick()
    }

    private fun reviewItem(label: String): androidx.compose.ui.test.SemanticsNodeInteraction {
        val lists = compose.onAllNodes(hasScrollToIndexAction())
        lists[lists.fetchSemanticsNodes().size - 1].performScrollToNode(hasText(label))
        return compose.onNodeWithText(label)
    }

    private fun show(
        model: CodeViewModel,
        dark: Boolean,
        requested: String? = null,
        manageGithub: (() -> Unit)? = null,
    ) {
        compose.setContent {
            GaiaTheme(darkTheme = dark) {
                Surface(Modifier.safeDrawingPadding()) { GaiaPageTheme { CodeScreen(model, requested, manageGithub = manageGithub) } }
            }
        }
    }

    private fun capture(stage: String) {
        if (InstrumentationRegistry.getArguments().getString("codeScreenshots") != "true") return
        val runner = InstrumentationRegistry.getInstrumentation()
        compose.mainClock.advanceTimeBy(400L)
        compose.waitForIdle()
        val bitmap =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                compose.runOnUiThread {
                    val view =
                        android.view.inspector.WindowInspector
                            .getGlobalWindowViews()
                            .last { it.isShown && it.width > 0 && it.height > 0 }
                    val frame = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                    view.draw(android.graphics.Canvas(frame))
                    frame
                }
            } else {
                compose
                    .onAllNodes(isRoot())
                    .onLast()
                    .captureToImage()
                    .asAndroidBitmap()
            }
        val file = java.io.File(runner.targetContext.cacheDir, "code-$stage.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun snapshot(): String =
        InstrumentationRegistry
            .getInstrumentation()
            .context.assets
            .open("calendar.json")
            .bufferedReader()
            .use { it.readText() }

    private val capabilities =
        """{"enabled":true,"version":1,"canCreate":true,"canReview":true,
        "targets":[{"id":"calendar","name":"Calendar","branch":"develop","host":"Local Docker"}]}"""
}
