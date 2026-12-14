package com.gaiaframework.gaia

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

internal class InsightContinuityFixture : Dispatcher() {
    private val base = InsightFixture()
    val writes = CopyOnWriteArrayList<JSONObject>()
    var allowed = true
    var legacy = false
    private val state =
        JSONObject(
            """
            {"revision":2,"rememberFeedback":false,"smartCatchUp":true,"backgroundInvestigations":false,"reviewBehavior":false,
            "goals":[{"id":"g1","title":"Ship the Android release","state":"active","matches":["i1"],
            "steps":[{"label":"Check release notes","done":false,"detail":""},{"label":"pr river/app#42","done":true,"detail":"Merged"}]}],
            "groups":[{"title":"Release ready for review","summary":"The last dependency merged. One check remains.","urgent":false,"itemIds":["i1"]}],
            "signals":[{"id":"s1","kind":"commitment","reason":"wrong_timing","expiresAt":"2099-08-01T00:00:00Z"},
            {"id":"s2","kind":"release","reason":"fewer","expiresAt":"2099-08-02T00:00:00Z"}],
            "reflections":["You often review deployment checks after lunch."]}
            """.trimIndent(),
        )

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path?.removePrefix("/api/v1/me/insights/")
        if (path == "continuity") {
            if (request.method == "POST") {
                val body = JSONObject(request.body.readUtf8())
                writes.add(body)
                if (body.getInt("revision") != state.getInt("revision")) return MockResponse().setResponseCode(409)
                apply(body)
                state.put("revision", state.getInt("revision") + 1)
            }
            return response(state)
        }
        if (path == "briefing") return response(JSONObject().put("items", JSONArray().put(JSONObject(base.insight))))
        val result = base.dispatch(request)
        if (path !in setOf("status", "preferences", "i1")) return result
        val json = JSONObject(requireNotNull(result.getBody()).readUtf8())
        when (path) {
            "status" -> if (!legacy) json.put("continuityEnabled", true)
            "preferences" ->
                json
                    .put("personalize", allowed)
                    .put("investigate", allowed)
                    .put("reflectOnFeedback", allowed)
                    .put("sources", JSONArray("""["memory","identity","learned"]"""))
            "i1" -> json.put("investigation", "The final check passed.")
        }
        return response(json)
    }

    private fun apply(command: JSONObject) {
        when (command.getString("action")) {
            "settings" -> command.keys().forEach { key -> if (state.has(key)) state.put(key, command.get(key)) }
            "reset" -> if (command.has("id")) state.getJSONArray("signals").remove(0) else state.put("signals", JSONArray())
            "delete_goal" -> state.put("goals", JSONArray())
            "save_goal" -> {
                val row = JSONObject(command.toString()).put("matches", JSONArray()).put("id", command.optString("id", "g2"))
                state.put("goals", JSONArray().put(row))
            }
        }
    }

    private fun response(value: JSONObject) = MockResponse().setHeader("Content-Type", "application/json").setBody(value.toString())
}
