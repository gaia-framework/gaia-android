package com.gaiaframework.gaia.feature.chats.answers

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunContentReconciliation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerSchemaTest {
    private fun node(
        id: String = "a",
        parent: String = "",
        kind: String = "text",
        value: String = "Body",
        count: Int = 0,
    ) = buildJsonObject {
        put("id", id)
        put("kind", kind)
        put("parent", parent)
        put("label", "Label")
        put("value", value)
        put("items", JsonArray(List(count) { Json.parseToJsonElement("""{"label":"item","value":"3","detail":""}""") }))
    }

    private fun call(
        vararg nodes: JsonObject,
        id: String = "call",
    ): RunContent {
        val value =
            buildJsonObject {
                put("title", "Plan")
                put("version", 2)
                put("nodes", JsonArray(nodes.toList()))
            }
        return RunContent(
            "tool_invocation",
            toolId = "interactiveAnswers",
            functionName = "present_ui",
            status = "completed",
            toolInvocationId = id,
            displayResult = buildJsonObject { put("value", value) },
        )
    }

    private fun message(vararg calls: RunContent) = ConversationMessage("msg", 1, "assistant", null, calls.toList(), null, "chat")

    @Test fun onlyCompleteUnredactedAssistantResultsUseTheRenderer() {
        val ok = call(node())
        assertTrue(message(ok).answerSlots("chat")[0] is AnswerSlot.Ready)
        assertTrue(message(ok).copy(role = "user").answerSlots("chat").isEmpty())
        assertTrue(message(ok).answerSlots("different").isEmpty())
        listOf(ok.copy(status = "running"), ok.copy(functionName = "other"), ok.copy(toolId = "other")).forEach {
            assertTrue(message(it).answerSlots("chat").isEmpty())
        }
        val result = ok.displayResult as JsonObject
        val hidden = ok.copy(displayResult = JsonObject(result + ("redactions" to JsonArray(listOf(JsonPrimitive("title"))))))
        val truncated = ok.copy(displayResult = JsonObject(result + ("collapsed" to JsonPrimitive(false))))
        val waiting = ok.copy(pendingApproval = PendingRunApproval("pending", "Review", null))
        val fragments = ok.copy(displayArguments = result, displayResult = null)
        listOf(hidden, truncated, waiting, fragments).forEach { assertNull(it.parseDocument()) }
    }

    @Test fun terminalEventMustCarryItsOwnPresentation() {
        val complete = call(node())
        val partial = complete.copy(status = "running")
        val empty = complete.copy(displayResult = null)
        assertNull(RunContentReconciliation.merge(partial, empty).parseDocument())
        assertEquals(complete, RunContentReconciliation.merge(partial, complete))
    }

    @Test fun badShapesAndScriptLikeContentNeverBecomeCode() {
        val bad =
            listOf(
                call(node("root")),
                call(node("a"), node("a")),
                call(node("constructor")),
                call(node("x", "y")),
                call(node("x"), node("child", "x")),
                call(node(kind = "webview")),
                call(node(kind = "button", value = "create_tasks")),
                call(JsonObject(node() + ("action" to JsonPrimitive("go")))),
                call(node(kind = "slider", value = "1|0|Infinity|1")),
                call(node(kind = "slider", value = "1|0|10|0")),
                call(node(kind = "slider", value = "1|0|10|11")),
                call(node(kind = "slider", value = "1|0|1000001|1")),
                call(node(kind = "quiz")),
                call(node(count = 17)),
                call(node(value = "x".repeat(701))),
                call(*Array(7) { node("x$it", if (it == 0) "" else "x" + (it - 1), "card") }),
                call(*Array(49) { node("x$it") }),
                call(*Array(9) { node("x$it", count = 16) }),
                call(*Array(20) { node("x$it", value = "界".repeat(600)) }),
            )
        bad.forEach { assertNull(it.parseDocument()) }
        val docs = call(node(kind = "metric", value = "=eval(9)")).parseDocument()
        assertEquals("—", docs?.resolve(emptyMap())?.first()?.value)
    }

    @Test fun enforceAggregateBudgetsAndStopAtFirstOverflow() {
        val small = Array(8) { call(node("a$it"), id = "call$it") }
        val capped = message(*small).answerSlots("chat")
        assertEquals(5, capped.size)
        assertEquals(AnswerSlot.Overflow, capped[4])
        val many = call(*Array(40) { node("a$it") })
        val items = call(*Array(6) { node("b$it", count = 16) })
        val large = call(*Array(10) { node("c$it", value = "界".repeat(600)) })
        listOf(many, items, large).forEach {
            val slots = message(it, it.copy(toolInvocationId = "next"), *small).answerSlots("chat")
            assertEquals(2, slots.size)
            assertTrue(slots[0] is AnswerSlot.Ready)
            assertEquals(AnswerSlot.Overflow, slots[1])
        }
    }

    @Test fun appendOnlyIndependentAdjacentTreesAndKeepTheirOwnership() {
        val first = call(node("x", kind = "input"))
        val independent = call(node("y"), id = "next")
        val joined = message(first, independent).answerSlots("chat")
        assertEquals(2, (joined[0] as AnswerSlot.Ready).surface.parts.size)
        assertEquals(AnswerSlot.Joined, joined[1])
        val reference = call(node("y", value = "{x}"), id = "next")
        assertTrue(message(first, reference).answerSlots("chat")[1] is AnswerSlot.Ready)
        assertTrue(message(first, RunContent("text"), independent).answerSlots("chat")[2] is AnswerSlot.Ready)
    }

    @Test fun boundedMathAndInterpolationTreatInputAsData() {
        val doc =
            requireNotNull(
                call(
                    node("a", kind = "input", value = "3"),
                    node("b", kind = "metric", value = "=(.5 + {a}) * 4 - -1"),
                    node("c", value = "Total {b}"),
                    node("d", kind = "metric", value = "={e}"),
                    node("e", kind = "metric", value = "={d}"),
                    node("f", kind = "metric", value = "=1/0"),
                    node("g", kind = "metric", value = "{a}".repeat(200)),
                    node("h", kind = "metric", value = "{g}".repeat(200)),
                ).parseDocument(),
            )
        val values = doc.resolve(emptyMap()).map(Block::value)
        assertEquals(listOf("15", "Total 15", "—", "—", "—"), values.subList(1, 6))
        assertEquals(1200, values.last().length)
        assertEquals("—", doc.resolve(mapOf("a" to "2+2"))[1].value)
    }
}
