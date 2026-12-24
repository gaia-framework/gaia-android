package com.gaiaframework.gaia.feature.code

import android.net.LocalSocket
import android.net.LocalSocketAddress
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.designsystem.GaiaPageTheme
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/** Optional live QA. The test runner receives no bearer token, server address or account identifier. */
@RunWith(AndroidJUnit4::class)
class CodeServerSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun reviewDisposableCheckout() {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("codeBridge").orEmpty()
        assumeTrue("Use scripts/code-device-smoke.cjs with a disposable QA checkout", bridge.startsWith("gaia-code-qa-"))
        val model = CodeViewModel(CodeClient { path, body -> exchange(bridge, path, body) })
        compose.setContent { GaiaTheme { Surface { GaiaPageTheme { CodeScreen(model) } } } }
        waitFor(model) { it.sessions.size == 1 && !it.busy }
        val session =
            model.state.value.sessions
                .single()
        compose.onNodeWithText(session.title).performClick()
        waitFor(model) { it.detail?.review != null && !it.busy }
        assertEquals(com.gaiaframework.code.Checkout.CURRENT, model.state.value.checkout)
        assertEquals(
            "review",
            model.state.value.detail
                ?.state,
        )
        assertTrue(
            model.state.value.detail
                ?.review
                ?.checks
                .orEmpty()
                .isNotEmpty(),
        )
        if (arguments.getString("codeMutation") != "true") {
            val detail = requireNotNull(model.state.value.detail)
            if (detail.history.isNotEmpty() || detail.checkpoints.isNotEmpty()) {
                clickAction("Task history")
                if (detail.history.isNotEmpty()) compose.onNodeWithText("Turn 1").assertExists()
                if (detail.checkpoints.isNotEmpty()) compose.onNodeWithText("Checkpoints").assertExists()
            }
            return
        }
        val message = "Android review confirmed the retained checkout."
        val version = requireNotNull(model.state.value.detail).version
        clickAction("Add comment")
        compose.onNodeWithText("Comment").performTextInput(message)
        compose.onNodeWithText("Post comment").performClick()
        waitFor(model) { state ->
            state.detail?.let { it.version > version && it.comments.any { comment -> comment.body == message } } == true && !state.busy
        }
        val commented = requireNotNull(model.state.value.detail)
        clickAction("Rerun checks")
        waitFor(model) { state ->
            state.detail?.let { it.version > commented.version && it.state == "review" } == true && !state.busy
        }
        val checks =
            requireNotNull(
                model.state.value.detail
                    ?.review,
            ).checks
        assertTrue(checks.isNotEmpty() && checks.all { it.status == "passed" })
    }

    private fun clickAction(label: String) {
        val lists = compose.onAllNodes(hasScrollToIndexAction())
        lists[lists.fetchSemanticsNodes().size - 1].performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
    }

    private fun waitFor(
        model: CodeViewModel,
        ready: (CodeState) -> Boolean,
    ) {
        compose.waitUntil(timeoutMillis = 120_000) {
            val value = model.state.value
            check(value.error == null) { "Code service rejected the test request" }
            ready(value)
        }
    }

    private suspend fun exchange(
        bridge: String,
        path: String,
        body: String?,
    ): CodeReply =
        withContext(Dispatchers.IO) {
            LocalSocket().use { socket ->
                socket.connect(LocalSocketAddress(bridge, LocalSocketAddress.Namespace.ABSTRACT))
                socket.soTimeout = 60_000
                val request = JSONObject().put("nonce", bridge).put("path", path).put("body", body)
                socket.outputStream.write("$request\n".toByteArray())
                val reader = socket.inputStream.bufferedReader()
                val status = reader.readLine()?.toIntOrNull() ?: throw IOException("No QA response")
                CodeReply(status, reader.readText())
            }
        }
}
