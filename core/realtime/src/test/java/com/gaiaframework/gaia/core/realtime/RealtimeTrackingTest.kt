package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.model.TrackingReview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RealtimeTrackingTest {
    private class Socket : WebSocket {
        val frames = mutableListOf<String>()

        override fun request(): Request = error("No HTTP request expected")

        override fun queueSize() = 0L

        override fun send(text: String) = frames.add(text)

        override fun send(bytes: ByteString): Boolean = error("No audio expected")

        override fun close(
            code: Int,
            reason: String?,
        ) = true

        override fun cancel() = Unit
    }

    private val request = "1975102c-801b-4d50-833a-6b6842dda9d2"
    private val assignment = "fe244e61-7457-4693-97da-a64e610109c5"
    private val value = """{"id":"$assignment","revision":7,"command":"pause"}"""
    private val display = """{"value":$value,"redactions":[],"collapsed":[]}"""
    private val call = """{"providerCallId":"tool","toolName":"control_tracking","displayArguments":$display}"""
    private val pending = """{"status":"pending","approvalRequestId":"$request","gatedToolCalls":[$call]}"""
    private val frame =
        """
        {"type":"conversation.entry.content_item.updated","conversationId":"chat","contentItem":{
          "type":"tool_invocation","functionName":"control_tracking","toolInvocationId":"item",
          "status":"requires_approval","pendingApproval":$pending
        }}
        """.trimIndent()
    private val sent = mutableListOf<String>()
    private var visible: TrackingReview? = null
    private val session = RealtimeTracking("chat", sent::add) { visible = it }

    private fun read(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `acceptance requires a matching outstanding request and never retries`() {
        session.receive(read("""{"data":$frame}"""))
        assertEquals(TrackingReview(request, assignment, 7, "pause"), visible)
        session.decide("other", true)
        assertTrue(sent.isEmpty())
        session.decide(request, true)
        session.receive(read(frame))
        session.decide(request, false)
        assertEquals(true, visible?.submitting)
        val receipt = """{"type":"realtime.tool_approval_decision.accepted","data":{"approvalRequestId":"$request","decision":"approve"}}"""
        session.receive(read(receipt.replace(request, "other")))
        assertEquals(true, visible?.submitting)
        session.receive(read(receipt))
        assertNull(visible)
        session.receive(read(frame))
        session.decide(request, true)
        assertNull(visible)
        val decision = read(sent.single())
        assertEquals("realtime.tool_approval_decision", decision.getValue("type").jsonPrimitive.content)
        assertEquals("approve", decision.getValue("decision").jsonPrimitive.content)
        assertEquals(request, decision.getValue("approvalRequestId").jsonPrimitive.content)
    }

    @Test
    fun `every read-only command can be rejected and another socket cannot use it`() {
        for (command in listOf("start", "pause", "resume", "stop")) {
            val decisions = mutableListOf<String>()
            val current = RealtimeTracking("chat", decisions::add) { visible = it }
            current.receive(read(frame.replace("pause", command)))
            assertEquals(command, visible?.command)
            current.decide(request, false)
            assertEquals("reject", read(decisions.single()).getValue("decision").jsonPrimitive.content)
            session.decide(request, true)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun `incomplete redacted cross-chat or mixed requests cannot be approved`() {
        listOf(
            frame.replace("pause", "publish"),
            frame.replace("control_tracking", "other_tool"),
            frame.replace("chat", "other"),
            """{"conversationId":"other","data":$frame}""",
            frame.replace("[$call]", "[$call,$call]"),
            frame.replace(""""redactions":[]""", """"redactions":[{}]"""),
            frame.replace(""""collapsed":[]""", """"collapsed":[{}]"""),
            frame.replace(assignment, "bad"),
            frame.replace(":7", ":0"),
            frame.replace(":7", ":7,\"scope\":true"),
            frame.replace(""""toolName":"control_tracking"""", """"toolName":"approve_release""""),
            frame.replace(""""toolName"""", """"requestedPayloadPreview":{},"toolName""""),
        ).forEach {
            val current = RealtimeTracking("chat", sent::add) { visible = it }
            current.receive(read(it))
            assertNull(visible)
            current.decide(request, true)
        }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `superseded or already completed calls cannot be used`() {
        session.receive(read(frame))
        session.receive(read(frame.replace("pause", "stop")))
        session.decide(request, true)
        assertNull(visible)
        val second = frame.replace(request, assignment)
        session.receive(read(second))
        session.receive(read(second.replace("requires_approval", "completed")))
        session.decide(assignment, true)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `only a current active conversation can send decisions and reconnect removes outstanding authority`() {
        val config = VoiceSessionConfiguration("openai", VoiceSessionMode.Inline, conversationId = "chat")
        val state = MutableStateFlow(VoiceSessionState(VoiceConnectionState.ACTIVE))
        val channel = TrackingChannel(state)
        val first = Socket()
        val second = Socket()
        val unavailable =
            listOf(
                config.copy(conversationId = null),
                config.copy(runtime = "live"),
                config.copy(toolNames = emptyList()),
                config.copy(toolNames = listOf("list_activity")),
                config.copy(mode = VoiceSessionMode.Translation),
            )
        for (excluded in unavailable) {
            channel.open(first, excluded)
            channel.receive(first, read(frame))
            assertNull(state.value.trackingReview)
        }
        channel.open(first, config)
        channel.receive(first, read(frame))
        assertEquals("pause", state.value.trackingReview?.command)
        state.value = state.value.copy(connection = VoiceConnectionState.INTERRUPTED)
        channel.decide(request, true)
        channel.open(second, config)
        state.value = state.value.copy(connection = VoiceConnectionState.ACTIVE)
        channel.receive(first, read(frame))
        assertNull(state.value.trackingReview)
        channel.decide(request, true)
        assertTrue(first.frames.isEmpty() && second.frames.isEmpty())
        channel.receive(second, read(frame))
        channel.decide(request, false)
        assertEquals("reject", read(second.frames.single()).getValue("decision").jsonPrimitive.content)
        channel.close()
        assertNull(state.value.trackingReview)
    }

    @Test
    fun `continuity tools never enable tracking decisions and never enter translation calls`() {
        val tools = listOf("get_briefing", "plan_next_steps", "use_routine", "find_work")
        val config = VoiceSessionConfiguration("openai", VoiceSessionMode.Call, conversationId = "chat", toolNames = tools)
        val direct = read(config.configureEnvelope()).getValue("payload").jsonObject
        val expected = """[{"name":"get_briefing"},{"name":"plan_next_steps"},{"name":"use_routine"},{"name":"find_work"}]"""
        assertEquals(expected, direct["tools"].toString())
        val translated = read(config.copy(mode = VoiceSessionMode.Translation).configureEnvelope())
        assertNull(translated.getValue("payload").jsonObject["tools"])
        val state = MutableStateFlow(VoiceSessionState(VoiceConnectionState.ACTIVE))
        val channel = TrackingChannel(state)
        val socket = Socket()
        channel.open(socket, config)
        channel.receive(socket, read(frame))
        assertNull(state.value.trackingReview)
        channel.close()
    }

    @Test
    fun `direct voice keeps a selected empty list when a managed proposal is the only tool`() {
        val selected = VoiceSessionConfiguration("openai", VoiceSessionMode.Call, toolNames = listOf("propose_routine"))
        val payload = read(selected.configureEnvelope()).getValue("payload").jsonObject
        assertEquals("[]", payload["tools"].toString())
        val mixed = selected.copy(toolNames = listOf("find_work", "propose_routine"))
        val allowed = read(mixed.configureEnvelope()).getValue("payload").jsonObject
        assertEquals("""[{"name":"find_work"}]""", allowed["tools"].toString())
    }

    @Test
    fun `explicit tools are sent as references only on direct calls`() {
        val selected = VoiceSessionConfiguration("openai", VoiceSessionMode.Call, toolNames = listOf("control_tracking"))
        val payload = read(selected.configureEnvelope()).getValue("payload").jsonObject
        assertEquals("""[{"name":"control_tracking"}]""", payload["tools"].toString())
        val translation = read(selected.copy(mode = VoiceSessionMode.Translation).configureEnvelope())
        assertNull(translation.getValue("payload").jsonObject["tools"])
    }
}
