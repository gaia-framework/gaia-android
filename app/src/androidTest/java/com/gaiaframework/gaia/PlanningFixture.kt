package com.gaiaframework.gaia

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import java.time.Instant

internal class PlanningFixture : Dispatcher() {
    @Volatile var writes = 0

    @Volatile var correctCheckpoint = false

    @Volatile var offline = false

    @Volatile var otherPlan = false

    @Volatile var routineVersion = 0

    @Volatile var openedExecution = false

    @Volatile private var asOf = Instant.parse("2027-01-02T23:59:59Z")

    @Volatile private var partial = true

    fun advance() {
        partial = false
        asOf = asOf.plusSeconds(48 * 3600L)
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
            "me/delegations/capabilities" -> result("""{"enabled":true,"mode":"observe","maxSteps":16,"context":false}""")
            "me/activity" -> result("""{"items":[],"active":0,"needsYou":0,"asOf":"$asOf"}""")
            "me/activity/continuity" -> if (request.method == "GET") briefing() else conflict(request)
            "me/delegations/previous" -> {
                openedExecution = true
                MockResponse().setResponseCode(404)
            }
            else -> MockResponse().setResponseCode(404)
        }

    private fun result(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun briefing(): MockResponse {
        if (offline) return MockResponse().setResponseCode(503)
        val issues = if (partial) """["insight"]""" else "[]"
        val rows =
            (1..3).joinToString(",") {
                val title = if (writes > 0 && it == 1) "A newer decision" else "Review request $it"
                """{"id":"$it","source":"delegation","sourceId":"$it","title":"$title","detail":"Review this plan",
                "status":"review","updatedAt":"$asOf","reason":"Waiting for you","needsYou":true}"""
            }
        val plan =
            if (otherPlan) {
                """"plan":{"id":"other","title":"Updated elsewhere","steps":["Check again"],
                   "explanation":[],"preserved":[],"removed":[],"permission":"track"},"""
            } else {
                ""
            }
        return result(
            """{$plan"planning":{"suggestPlans":true,"autoReplan":true,"suggestRoutines":false,"maxReplans":1,"limit":2},
                "reliability":{"verified":56,"confirmed":19,"uncertain":8,"failed":5,"corrected":2,"reversed":1},
                "asOf":"$asOf","revision":$writes,"partial":$issues,"total":6,"items":[$rows],"alerts":"inbox",
                "learning":false,"goals":[],"lessons":[],"routines":${routines()},"suggestions":[]}""",
        )
    }

    private fun routines(): String {
        if (routineVersion == 0) return "[]"
        return """[{
            "id":"r","title":"Release review","uses":4,"version":$routineVersion,"enabled":true,
            "steps":["Check the source","Review the checklist"],
            "parameters":[{"key":"p1","kind":"repository","label":"Repository","value":"example/current"}],
            "history":[{"version":1,"title":"Original","enabled":false,
            "parameters":[{"key":"p1","kind":"repository","label":"Repository","value":"example/previous"}]}],
            "executions":[{"assignmentId":"previous","version":1,"title":"Release checks",
            "status":"completed","updatedAt":"$asOf"}]
        }]"""
    }

    private fun conflict(request: RecordedRequest): MockResponse {
        val body = JSONObject(request.body.readUtf8())
        writes++
        correctCheckpoint = body.getString("action") == "seen" && body.getString("asOf") == asOf.toString() && body.getInt("revision") == 0
        advance()
        return MockResponse().setResponseCode(409)
    }
}
