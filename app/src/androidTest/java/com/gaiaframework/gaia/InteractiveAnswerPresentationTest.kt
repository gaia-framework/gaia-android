package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkAnswerRepository
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.features.NetworkConnectedDeviceRepository
import com.gaiaframework.gaia.core.data.features.NetworkMediaRepository
import com.gaiaframework.gaia.core.data.features.NetworkScheduledTaskRepository
import com.gaiaframework.gaia.core.data.features.NetworkWorkflowRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.AnswerKey
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.InteractiveMode
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.network.AnswerApi
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.ConnectedDeviceApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.ScheduledTaskApi
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.feature.chats.ChatsScreen
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationTimeline
import com.gaiaframework.gaia.feature.chats.LocalComputerPicker
import com.gaiaframework.gaia.feature.chats.LocalConversationSubagents
import com.gaiaframework.gaia.feature.chats.answers.AnswerAccount
import com.gaiaframework.gaia.feature.chats.answers.AnswerHistory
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
import java.io.File

class InteractiveAnswerPresentationTest {
    @get:Rule val compose = createComposeRule()

    private val arguments get() = InstrumentationRegistry.getArguments()
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun streamedResultReplacesPendingCallEvenWhenDiagnosticsHidden() {
        val doc = """{"value":{"version":1,"title":"Supplies","sections":[{"kind":"checklist","heading":"Pack",
            "items":[{"label":"Water","value":"","detail":""},{"label":"Hat","value":"","detail":""}]}]}}"""
        val item =
            RunContent(
                "tool_invocation",
                toolId = "interactiveAnswers",
                functionName = "present_ui",
                status = "executing",
                toolInvocationId = "call",
                displayResult = json.parseToJsonElement(doc),
            )
        var current by mutableStateOf(item)
        compose.setContent {
            Frame {
                ConversationTimeline(
                    ChatsUiState(selectedConversationId = "chat", streamedContent = listOf(current), showToolInvocations = false),
                    0,
                    {},
                    {},
                )
            }
        }
        compose.onNodeWithText("Supplies").assertDoesNotExist()
        compose.runOnIdle { current = current.copy(status = "completed") }
        compose.onNodeWithText("Water").performScrollTo().performClick()
        compose.onNodeWithText("1 of 2 done").assertExists()
        capture("checklist")
        compose.onNodeWithText("Text view").performScrollTo().performClick()
        compose.onNodeWithText("Done · Water").assertExists()
        compose.onNodeWithText("To do · Hat").assertExists()
        compose.onNodeWithText("10").assertDoesNotExist()
        capture("checklist-text")
        compose.onNodeWithText("Interactive view").performScrollTo().performClick()
        compose.onNodeWithText("Water").assertIsOn()
        compose.onNodeWithText("Reset checklist").performScrollTo().performClick()
        compose.onNodeWithText("0 of 2 done").assertExists()
    }

    @Test fun keyboardAdvancesBudgetByOneStepAndRecalculatesTheTotal() {
        showAnswer(
            """
            {"id":"food","kind":"slider","parent":"","label":"Daily food","value":"70|20|120|5","items":[]},
            {"id":"total","kind":"metric","parent":"","label":"Seven days","value":"={food}*7","items":[]}
            """.trimIndent(),
        )
        val slider = compose.onNodeWithContentDescription("Daily food")
        slider.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
        slider.performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("75").assertExists()
        compose.onNodeWithText("525").assertExists()
        slider.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithText("70").assertExists()
        compose.onNodeWithText("490").assertExists()
    }

    @Test fun twoStopSliderHasAccessibleOneStepButtons() {
        showAnswer(
            """
            {"id":"days","kind":"slider","parent":"","label":"Travel days","value":"1|1|2|1","items":[]},
            {"id":"fare","kind":"metric","parent":"","label":"Fare","value":"={days}*50","items":[]}
            """.trimIndent(),
        )
        val increase = compose.onNodeWithContentDescription("Increase Travel days")
        val decrease = compose.onNodeWithContentDescription("Decrease Travel days")
        decrease.assertIsNotEnabled()
        increase.performScrollTo().performClick()
        compose.onNodeWithText("100").assertExists()
        increase.assertIsNotEnabled()
        decrease.performScrollTo().performClick()
        compose.onNodeWithText("50").assertExists()
    }

    @Test fun compareChoicesAndReadChartDetails() {
        showAnswer(
            """
            {"id":"travel","kind":"options","parent":"","label":"Travel by","value":"20","items":[
              {"label":"Train","value":"20","detail":"Direct service"},
              {"label":"Ferry","value":"30","detail":"Harbor route"}]},
            {"id":"extra","kind":"checkbox","parent":"","label":"Bring a bike","value":"false","items":[]},
            {"id":"prices","kind":"bars","parent":"","label":"Trip costs","value":"USD","items":[
              {"label":"Fare","value":"={travel} + {extra} * 5","detail":""},
              {"label":"Lunch","value":"14","detail":""}]}
            """.trimIndent(),
        )
        compose.onNodeWithText("Ferry").performScrollTo().performClick()
        compose.onNodeWithText("Ferry").assertIsSelected()
        compose.onNodeWithText("Bring a bike").performScrollTo().performClick()
        compose.onNodeWithText("Bring a bike").assertIsOn()
        compose.onNodeWithText("Fare").performScrollTo().performClick()
        compose.onNodeWithText("Fare").assertIsSelected()
        compose.onNodeWithText("$35").assertExists()
        capture("costs")
        compose.onNodeWithText("Text view").performScrollTo().performClick()
        compose.onNodeWithText("Selected · Ferry", substring = true).assertExists()
        compose.onNodeWithText("Checked").assertExists()
        compose.onNodeWithText("Fare — 35").assertExists()
    }

    @Test fun switchPanelsAndInspectSortDirection() {
        val title = "Weekend rail itinerary with transfers and overnight stops"
        showAnswer(
            """
            {"id":"tabs","kind":"tabs","parent":"","label":"","value":"","items":[]},
            {"id":"overview","kind":"text","parent":"tabs","label":"Overview","value":"Overnight stops","items":[]},
            {"id":"places","kind":"column","parent":"tabs","label":"Stations and travel times","value":"","items":[]},
            {"id":"trips","kind":"table","parent":"places","label":"","value":"City|Minutes","items":[
              {"label":"Osaka","value":"30","detail":""},{"label":"Kyoto","value":"10","detail":""}]},
            {"id":"notes","kind":"accordion","parent":"places","label":"","value":"","items":[
              {"label":"Transfers","value":"One stop","detail":""}]}
            """.trimIndent(),
            title = title,
        )
        compose.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Text view").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Overnight stops").assertExists()
        compose.onNodeWithText("Stations and travel times").performScrollTo().performClick()
        compose.onNodeWithText("City ↕").performScrollTo().performClick()
        compose.onNodeWithText("City ↑").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Ascending"))
        compose.onNodeWithText("+ Transfers").performScrollTo().performClick()
        compose.onNodeWithText("− Transfers").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        compose.onNodeWithText("One stop").performScrollTo().assertIsDisplayed()
        capture("stations")
    }

    @Test fun expandingLongSectionKeepsTheDisclosureVisible() {
        val lines = "Travel notes. ".repeat(45)
        showAnswer(
            """
            {"id":"plan","kind":"accordion","parent":"","label":"","value":"","items":[]},
            {"id":"day","kind":"column","parent":"plan","label":"Day one","value":"","items":[]},
            {"id":"first","kind":"text","parent":"day","label":"First stop","value":"$lines","items":[]},
            {"id":"last","kind":"text","parent":"day","label":"Last stop","value":"$lines","items":[]}
            """.trimIndent(),
        )
        compose.onNodeWithText("+ Day one").performClick()
        compose.onNodeWithText("− Day one").assertIsDisplayed()
        compose.onNodeWithText("First stop").assertIsDisplayed()
        compose.onNodeWithText("Last stop").performScrollTo().assertIsDisplayed()
    }

    private fun showAnswer(
        nodes: String,
        title: String = "Weekend trip",
    ) {
        val item =
            RunContent(
                "tool_invocation",
                toolId = "interactiveAnswers",
                functionName = "present_ui",
                status = "completed",
                toolInvocationId = "call",
                displayResult = json.parseToJsonElement("""{"value":{"version":2,"title":"$title","nodes":[$nodes]}}"""),
            )
        val message = ConversationMessage("msg", 1, "assistant", null, listOf(item), null, "chat")
        compose.setContent {
            Frame {
                ConversationTimeline(ChatsUiState(selectedConversationId = "chat", messages = listOf(message)), 0, {}, {})
            }
        }
    }

    @Test fun livePlannerRevision() {
        val (history, repository) = live("plannerChat")
        val answer = history.last { it.role == "assistant" && it.content.any { call -> call.functionName == "present_ui" } }
        val call = answer.content.first { it.functionName == "present_ui" }
        val id = requireNotNull(answer.conversationId)
        val key = AnswerKey(id, answer.id, requireNotNull(call.toolInvocationId))
        val initial = runBlocking { repository.load(key) }
        compose.setContent {
            Frame {
                AnswerHistory(id, repository) { Transcript(history, answer) }
            }
        }
        compose.waitUntil(20000) { compose.onAllNodesWithText("Choices saved privately").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Previous version").assertExists()
        val selected = runBlocking { repository.load(key) }
        if (initial.revision == 0L) assertEquals("1", selected.values["stay"])
        val hotel = selected.values["stay"] == "1"
        val change = if (hotel) "Ryokan" else "Hotel"
        val expected = if (hotel) "2" else "1"
        compose.onNodeWithText(change).performScrollTo().performClick()
        compose.onNodeWithText(change).assertIsSelected()
        compose.waitUntil(20000) {
            runBlocking { repository.load(key) }.let { it.revision > selected.revision && it.values["stay"] == expected }
        }
        compose.onNodeWithText("Japan 7-Day Rail Trip Planner").performScrollTo().assertIsDisplayed()
        capture("planner")
        compose.onNodeWithText("Expense Breakdown · USD").performScrollTo().assertIsDisplayed()
        capture("budget")
        compose.onNodeWithText("Previous version").performScrollTo().performClick()
        compose.onNodeWithText("Japan 5-Day Rail Trip Planner").performScrollTo().assertIsDisplayed()
    }

    @Test fun liveBudgetAcrossTwoReplies() {
        val (history, _) = live("overflowChat")
        val replies = history.filter { message -> message.content.any { it.functionName == "present_ui" } }
        assertTrue(replies.size >= 2)
        var answer by mutableStateOf(replies.first())
        compose.setContent { Frame { Transcript(listOf(answer), answer) } }
        listOf("Monday", "Tuesday", "Wednesday", "Thursday").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Friday").assertDoesNotExist()
        compose.onAllNodesWithText("Additional interactive content exceeds the display limit.").assertCountEquals(1)
        compose.runOnIdle { answer = replies[1] }
        compose.onNodeWithText("Friday").performScrollTo().assertIsDisplayed()
    }

    @Test fun livePersonalChatSend() {
        val port = arguments.getString("answerSendPort")?.toIntOrNull()
        val provider = arguments.getString("answerModel")
        assumeTrue("Requires an isolated chat creation fixture", port != null && port in 1..65535 && provider != null)
        val api = retrofit(requireNotNull(port))
        val repository = NetworkAnswerRepository(api.create(AnswerApi::class.java))
        val fixture =
            runBlocking {
                NativeImageLiveFixture
                    .create(
                        InstrumentationRegistry.getInstrumentation().targetContext,
                        "http://127.0.0.1:$port",
                        requireNotNull(provider),
                        emptyList(),
                        answers = account(api, repository),
                    ).also {
                        it.dependencies.settings.update(AppSettings(model = provider, interactiveMode = InteractiveMode.OnRequest))
                    }
            }
        val store = ViewModelStore()
        val model = compose.runOnIdle { fixture.viewModel().also { store.put("answers", it) } }
        val subagents = compose.runOnIdle { fixture.subagentsViewModel().also { store.put("subagents", it) } }
        val computers = compose.runOnIdle { fixture.computerPickerViewModel().also { store.put("computers", it) } }
        try {
            compose.setContent {
                Frame {
                    CompositionLocalProvider(LocalConversationSubagents provides subagents, LocalComputerPicker provides computers) {
                        ChatsScreen(initialRoute = "chat/new", viewModel = model)
                    }
                }
            }
            compose.waitUntil(20000) { compose.onAllNodesWithText("Interactive").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Interactive").performClick()
            compose.onNodeWithText("Interactive · next reply").assertExists()
            compose.onNodeWithText("Message GAIA").performTextInput(
                "Call present_ui once for a tiny interactive day hike checklist titled Trail planner with Water, Map, and Snacks. " +
                    "Use a single version 2 checklist node, exact item labels Water, Map, Snacks in this order, all unchecked. " +
                    "Use only this tool. No other actions. End with one sentence.",
            )
            compose.onNodeWithContentDescription("Send message").performClick()
            compose.waitUntil(120000) { compose.onAllNodesWithText("Text view").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Water").performScrollTo().performClick()
            compose.waitUntil(30000) {
                !model.state.value.isSending && compose.onAllNodesWithText("Choices saved privately").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(!model.state.value.interactiveRequested)
            compose.onNodeWithText("1 of 3 done").assertExists()
            compose.onNodeWithText("Choices saved privately").performScrollTo().assertIsDisplayed()
            capture("native-send")
            val id = requireNotNull(model.state.value.selectedConversationId)
            val history = runBlocking { fixture.dependencies.conversations.messages(id) }
            val answer = history.last { message -> message.content.any { it.functionName == "present_ui" && it.status == "completed" } }
            val invocation = answer.content.first { it.functionName == "present_ui" }.toolInvocationId
            val saved = runBlocking { repository.load(AnswerKey(id, answer.id, requireNotNull(invocation))) }
            assertTrue("Checkmark must persist to the saved message", "100" in saved.values.values)
        } finally {
            compose.runOnIdle { store.clear() }
            fixture.close()
        }
    }

    private fun showLatest(argument: String) {
        val (history, _) = live(argument)
        val latest = history.last { it.content.any { call -> call.functionName == "present_ui" } }
        compose.setContent { Frame { Transcript(listOf(latest), latest) } }
    }

    @Test fun liveTabsTableAndQuiz() {
        showLatest("controlsChat")
        compose.onNodeWithText("Session Date").assertExists()
        compose.onNodeWithText("Star Catalog & Flashcards").performScrollTo().performClick()
        compose.onNodeWithText("Next page").performScrollTo().performClick()
        compose.onNodeWithText("Rigel").assertExists()
        compose.onNodeWithText("Previous page").performClick()
        compose.onNodeWithText("Reveal answer").performScrollTo().performClick()
        compose.onNodeWithText("Hide answer").assertExists()
        capture("catalog")
        compose.onNodeWithText("Filter rows").performScrollTo().performTextInput("Vega")
        compose.onAllNodesWithText("Vega").assertCountEquals(2)
        compose.onNodeWithText("Rigel").assertDoesNotExist()
    }

    @Test fun liveChartAndDraftReview() {
        showLatest("chartChat")
        compose.onNodeWithContentDescription("Quantity").performSemanticsAction(SemanticsActions.SetProgress) { it(0.85f) }
        compose.onNodeWithText("Cost split").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Highest first").performScrollTo().performClick()
        capture("chart")
        compose.onNodeWithText("Review message").performScrollTo().performClick()
        compose.onNodeWithText("Suggested message").assertIsDisplayed()
        compose.onNodeWithText("Add to composer").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
    }

    @Test fun liveDashboardWithoutAccountPermissions() {
        showLatest("dashboardChat")
        listOf("tasks", "pending chat approvals", "workflows", "media", "devices").forEach {
            compose.onNodeWithText("View my $it").assertIsNotEnabled()
        }
        compose.onNodeWithText("Review reminders").assertIsNotEnabled()
        capture("dashboard")
    }

    @Test fun liveDashboardReadOnly() {
        assumeTrue("Requires a read-only dashboard fixture", arguments.getString("answerReadPanels") == "true")
        val (history, repository) = live("dashboardChat")
        val answer = history.last { it.content.any { call -> call.functionName == "present_ui" } }
        val port = requireNotNull(arguments.getString("answerBridgePort")?.toIntOrNull())
        val api = retrofit(port)
        val account = account(api, repository)
        compose.setContent {
            Frame {
                AnswerHistory(requireNotNull(answer.conversationId), repository, account) { Transcript(listOf(answer), answer) }
            }
        }
        listOf("tasks", "pending chat approvals", "workflows", "media", "devices").forEach {
            compose.onNodeWithText("View my $it").performScrollTo().performClick()
            compose.waitUntil(15000) { compose.onAllNodesWithText("Loading…").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText("Couldn’t refresh.", substring = true).assertDoesNotExist()
            compose.onNodeWithText("Refresh").assertExists()
            compose.onNodeWithText("Hide $it").performScrollTo().performClick()
        }
        compose.onNodeWithText("Review reminders").performScrollTo().performClick()
        compose.onAllNodesWithText("Save one-time reminder").assertCountEquals(2)
    }

    private fun account(
        api: Retrofit,
        repository: NetworkAnswerRepository,
    ): AnswerAccount {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return AnswerAccount(
            repository,
            NetworkScheduledTaskRepository(api.create(ScheduledTaskApi::class.java)),
            NetworkConnectedDeviceRepository(api.create(ConnectedDeviceApi::class.java)),
            NetworkWorkflowRepository(api.create(WorkflowApi::class.java)),
            NetworkMediaRepository(api.create(MediaApi::class.java), OkHttpClient(), context),
        )
    }

    private fun retrofit(port: Int): Retrofit =
        Retrofit
            .Builder()
            .baseUrl("http://127.0.0.1:$port/api/v1/")
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    private fun live(argument: String): Pair<List<ConversationMessage>, NetworkAnswerRepository> {
        val port = arguments.getString("answerBridgePort")?.toIntOrNull()
        val id = arguments.getString(argument)
        assumeTrue("Requires dedicated synthetic loopback fixtures", port != null && port in 1..65535 && id != null)
        val retrofit = retrofit(requireNotNull(port))
        val api = retrofit.create(GaiaApi::class.java)
        val repository = NetworkConversationRepository(api, retrofit.create(AssistantApi::class.java))
        // Exclude independent subagent launchers in this isolated transcript host.
        val messages = runBlocking { repository.messages(requireNotNull(id)) }.map { it.copy(runId = null) }
        return messages to NetworkAnswerRepository(retrofit.create(AnswerApi::class.java))
    }

    @Composable
    private fun Transcript(
        history: List<ConversationMessage>,
        answer: ConversationMessage,
    ) {
        ConversationTimeline(
            ChatsUiState(
                selectedConversationId = answer.conversationId,
                messages = history,
                sourceMessageId = answer.id,
                showToolInvocations = false,
            ),
            0,
            {},
            {},
        )
    }

    @Composable
    private fun Frame(content: @Composable () -> Unit) {
        GaiaTheme {
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
            }
        }
    }

    private fun capture(name: String) {
        if (arguments.getString("answerScreens") != "true") return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        automation.waitForIdle(350, 4000)
        val screenshot = requireNotNull(automation.takeScreenshot())
        File(instrumentation.targetContext.cacheDir, "answer-$name.png").outputStream().use {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        screenshot.recycle()
    }
}
