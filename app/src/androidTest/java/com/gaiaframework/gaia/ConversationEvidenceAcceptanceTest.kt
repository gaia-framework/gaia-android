package com.gaiaframework.gaia

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.domain.chat.preview
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.SourcePreview
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.ui.SourcePreviewSheet
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationTimeline
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Verifies links from a real synthetic account, including corrections and same-title choices. */
class ConversationEvidenceAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun openOriginalOwnerStatement() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("evidenceBridge")
        assumeTrue("Requires an explicitly reversed disposable server", bridge != null)
        val origin = checkNotNull(args.getString("answerChatId"))
        val expected = checkNotNull(args.getString("ownerMessageId"))
        runBlocking {
            val connection = NativeAcceptanceConnection.create(checkNotNull(bridge))
            try {
                val repository =
                    NetworkConversationRepository(
                        connection.retrofit.create(GaiaApi::class.java),
                        connection.retrofit.create(AssistantApi::class.java),
                    )
                verifyAnswer(repository, origin, expected)
            } finally {
                connection.close()
            }
        }
    }

    private suspend fun verifyAnswer(
        repository: NetworkConversationRepository,
        origin: String,
        expected: String,
    ) {
        val args = InstrumentationRegistry.getArguments()
        val answerId = args.getString("answerMessageId")
        val messages = repository.page(origin, PageRequest()).messages
        // Resolve the answer before checking its citations. A valid earlier answer must not mask a missing citation.
        val answer = messages.last { it.role == "assistant" && (answerId == null || it.id == answerId) }
        args.getString("expectedMessageIds")?.let { ids ->
            assertEquals(ids.split(',').sorted(), answer.conversationSources.map { it.messageId }.sorted())
        }
        val source = answer.conversationSources.single { it.messageId == expected }
        assertEquals(args.getString("ownerChatId"), source.conversationId)
        val summary = repository.conversation(origin)
        check(summary.fresh != true && summary.messagePagingSupported == true)
        val state =
            ChatsUiState(
                conversations = repository.conversations(),
                selectedConversationId = summary.id,
                showConversationList = false,
                isLoading = false,
                messages = listOf(answer),
                fresh = false,
            )
        var request: ChatsAction.Preview? = null
        var preview by mutableStateOf<SourcePreview?>(null)
        compose.setContent {
            GaiaTheme(darkTheme = args.getString("dark") == "true") {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ConversationTimeline(state, 0, {}, { if (it is ChatsAction.Preview) request = it })
                    preview?.let { SourcePreviewSheet(it, { preview = null }, {}) }
                }
            }
        }
        val label = select(answer, source)
        val action = compose.runOnIdle { checkNotNull(request) }
        assertEquals(source, action.source)
        assertEquals(answer.id, action.answer)
        val loaded = repository.preview(source, origin, answer.id)
        val statement = checkNotNull(loaded.message)
        assertEquals(expected, statement.id)
        assertEquals("user", statement.role)
        assertEquals(checkNotNull(args.getString("ownerSequence")).toLong(), statement.sequence)
        compose.runOnIdle { preview = loaded }
        compose.onNodeWithText("Open chat").assertIsDisplayed()
        compose.captureContinuity("evidence-preview")
        compose.onNodeWithText("Back to answer").performClick()
        compose.onNodeWithText(label, substring = true).assertIsDisplayed()
    }

    private fun select(
        answer: ConversationMessage,
        source: ConversationSource,
    ): String {
        val sources = answer.conversationSources
        val position = sources.indexOf(source) + 1
        val label =
            if (sources.count { it.title.equals(source.title, ignoreCase = true) } > 1) {
                "Source $position of ${sources.size}"
            } else {
                "From ${source.title}"
            }
        if (sources.size > 1) compose.onNodeWithText("+${sources.size - 1} more").performClick()
        val link = compose.onNodeWithText(label, substring = true)
        link.assertIsDisplayed()
        compose.captureContinuity("evidence-answer")
        link.performClick()
        return label
    }
}
