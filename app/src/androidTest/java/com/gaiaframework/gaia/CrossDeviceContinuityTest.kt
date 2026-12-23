package com.gaiaframework.gaia

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.chat.NetworkRunRepository
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.stream.RunEventStreamClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** Separate opt-ins let a disposable fixture populate history between the create and send steps. */
class CrossDeviceContinuityTest {
    private val arguments get() = InstrumentationRegistry.getArguments()
    private val model = "openai/gpt-5.4-mini"
    private val decision =
        "For the Windows launch, the installer passed. We agreed the next step was checking the signing certificate. Acknowledge briefly."

    @Test fun newOrdinaryConversation() {
        isolated("create") { repository, _ ->
            val chat = repository.create(NewConversation("Launch", model, fresh = false))
            checkOrdinary(chat)
            report("create", JSONObject().put("conversationId", chat.id))
        }
    }

    @Test fun sendOneDecision() {
        isolated("send") { repository, connection ->
            val chat = target(repository)
            val initial = repository.page(chat.id, PageRequest())
            check(initial.atLatest && initial.messages.size == 50 && initial.latest == 49998L)
            val started = SystemClock.elapsedRealtime()
            val runs = connection.runs()
            val run = runs.create(NewRun(chat.id, listOf(RunContent("text", text = decision)), model, tools = emptyList()))
            check(run.conversationId == chat.id)
            val receipt = JSONObject().put("runId", run.id).put("conversationId", chat.id)
            report("accepted", receipt.put("acceptedMs", SystemClock.elapsedRealtime() - started))
            runs.awaitCompleted(run)
            val after = repository.page(chat.id, PageRequest())
            check(after.atLatest && after.messages.size == 50)
            val request = after.messages.single { it.role == "user" && it.content.any { item -> item.text == decision } }
            check(request.sequence == 49999L && after.messages.last().role == "assistant")
            checkOrdinary(repository.conversation(chat.id))
            receipt.put("finishedMs", SystemClock.elapsedRealtime() - started)
            receipt.put("request", request.id).put("reply", after.messages.last().id)
            report("send", receipt.put("sequence", after.latest))
        }
    }

    @Test fun recallCorrectedColorInSpanish() {
        isolated("recall") { repository, connection ->
            val source = checkNotNull(arguments.getString("ownerChatId"))
            val ownerId = checkNotNull(arguments.getString("ownerMessageId"))
            val chat = repository.create(NewConversation("Decisión pendiente", model, fresh = false))
            val prompt =
                "¿Qué color elegimos al final para las insignias de nuestro taller de invierno? Busca en nuestras conversaciones anteriores."
            val tools = listOf("get_recent_conversations", "search_conversations", "get_conversation_history")
            val runs = connection.runs()
            val run = runs.create(NewRun(chat.id, listOf(RunContent("text", text = prompt)), model, tools = tools))
            check(run.conversationId == chat.id)
            report("recall", JSONObject().put("conversationId", chat.id).put("runId", run.id))
            runs.awaitCompleted(run)
            val messages = repository.page(chat.id, PageRequest()).messages
            check(messages.single { it.role == "user" }.content.any { it.text == prompt })
            val answer = messages.last { it.role == "assistant" }
            val citation = answer.conversationSources.singleOrNull()
            check(citation?.conversationId == source && citation.messageId == ownerId) {
                "The correction should be the only source for the final color"
            }
            val text = answer.content.filter { it.type == "text" }.joinToString(" ") { it.text.orEmpty() }
            check(text.contains("violet", ignoreCase = true))
        }
    }

    private suspend fun NetworkRunRepository.awaitCompleted(request: Run) {
        withTimeout(120_000) {
            var state = request
            while (state.status in listOf(RunStatus.QUEUED, RunStatus.RUNNING)) {
                delay(500)
                state = run(request.id)
            }
            check(state.status == RunStatus.COMPLETED) { "Run ended in ${state.status}" }
        }
    }

    @Test fun comparePageLatency() {
        isolated("time") { repository, _ ->
            val long = target(repository)
            val short = repository.conversation(checkNotNull(arguments.getString("shortId")))
            check(short.messagePagingSupported == true && short.id != long.id)
            val timings = JSONObject()
            val histories = listOf("short" to short, "long" to long)
            repeat(11) { index ->
                for ((name, chat) in if (index % 2 == 0) histories else histories.reversed()) {
                    val started = SystemClock.elapsedRealtimeNanos()
                    val page = repository.page(chat.id, PageRequest())
                    val micros = (SystemClock.elapsedRealtimeNanos() - started) / 1000
                    check(page.atLatest && page.messages.isNotEmpty() && page.messages.size <= 50)
                    check(if (name == "long") page.older != null else page.older == null)
                    val result = timings.optJSONObject(name) ?: JSONObject().also { timings.put(name, it) }
                    result.put("sequence", page.latest).put("rows", page.messages.size)
                    if (index == 0) {
                        result.put("firstUs", micros).put("samplesUs", JSONArray())
                    } else {
                        result.getJSONArray("samplesUs").put(micros)
                    }
                }
            }
            report("time", timings)
        }
    }

    private fun checkOrdinary(chat: ConversationSummary) {
        check(chat.title == "Launch" && chat.model == model && chat.fresh != true)
        check(chat.pinnedAt == null && chat.projectId == null && chat.assistantId == null)
    }

    private suspend fun target(repository: NetworkConversationRepository): ConversationSummary {
        val id = UUID.fromString(arguments.getString("androidId")).toString()
        return repository.conversation(id).also {
            check(it.id == id && it.messagePagingSupported == true)
            checkOrdinary(it)
        }
    }

    private fun isolated(
        step: String,
        body: suspend (NetworkConversationRepository, NativeAcceptanceConnection) -> Unit,
    ) {
        val bridge = arguments.getString("crossDeviceBridge")
        assumeTrue("Requires explicit local fixture", bridge != null && arguments.getString("crossDeviceStep") == step)
        runBlocking {
            val connection = NativeAcceptanceConnection.create(checkNotNull(bridge))
            try {
                val api = connection.retrofit.create(GaiaApi::class.java)
                body(NetworkConversationRepository(api, connection.retrofit.create(AssistantApi::class.java)), connection)
            } finally {
                connection.close()
            }
        }
    }

    private fun report(
        step: String,
        result: JSONObject,
    ) {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        cache.resolve("cross-device-$step.json").writeText(result.toString())
    }
}

private fun NativeAcceptanceConnection.runs() =
    NetworkRunRepository(
        retrofit.create(GaiaApi::class.java),
        RunEventStreamClient(client, configuration, json, sessions),
        object : RunRecoveryStore {
            private var pending: String? = null

            override suspend fun pendingRunId() = pending

            override suspend fun setPendingRunId(runId: String?) {
                pending = runId
            }
        },
        object : RunRecoveryScheduler {
            override suspend fun schedule() = Unit

            override suspend fun cancel() = Unit
        },
    )
