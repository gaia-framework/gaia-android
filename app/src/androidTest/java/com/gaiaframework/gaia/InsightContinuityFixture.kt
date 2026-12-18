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
    var suggest = false
    var question = false
    var restore = false
    var effect: String? = null
    var horizon = false
    val planningRequests = CopyOnWriteArrayList<JSONObject>()
    var planning = false
    var manualGoalsOnly = false

    var changedEvidence = false
    var voiceEnabled = true
    var timeZone: String? = null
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

    fun includeSituation() {
        state.put("investigationLimit", 4)
        val page =
            """
            [{"id":"g1","title":"Ship the Android release","summary":"One build needs review before publishing.",
              "updatedAt":"2026-12-14T11:00:00Z","plan":"Review the build before the next meeting.",
              "investigation":"The latest build failed. The cause is still unknown.",
              "history":[{"at":"2026-12-14T09:00:00Z","detail":"Release candidate prepared."}],
              "links":[{"itemId":"i1","title":"Review the build","reason":"The issue mentions this release.",
                        "relationship":"suggested"}]}]
            """.trimIndent()
        state.put("situations", JSONArray(page))
        if (changedEvidence) {
            val link =
                state
                    .getJSONArray("situations")
                    .getJSONObject(0)
                    .getJSONArray("links")
                    .getJSONObject(0)
            link.put("needsReview", true).put("itemRevision", 7).put("relation", "supports")
        }
        if (horizon) includeHorizon()
    }

    private fun includeHorizon() {
        base.voice.set(true)
        timeZone?.let { state.put("timeZone", it) }
        state.put("spokenBriefings", false).put("briefingLength", "brief")
        val days = JSONArray()
        for (day in 1..5) days.put(JSONObject("""{"day":$day,"start":"09:00","end":"17:00"}"""))
        state.put("workSchedule", days)
        state.put(
            "evaluation",
            JSONObject(
                """{"days":30,"helpful":4,"rated":6,"previousHelpful":3,"previousRated":5,"missed":1,"inaccurate":0,
                   "mistimed":1,"dismissed":3,"summary":"Two updates needed attention.","advice":"Review timing."}""",
            ),
        )
        val situation = state.getJSONArray("situations").getJSONObject(0)
        situation.getJSONArray("links").getJSONObject(0).put("relationship", "verified")
        situation.put(
            "outlook",
            JSONObject(
                """{"status":"at_risk","summary":"Estimated latest start · Dec 16, 12:00 PM UTC.","facts":["Approval pending."],
                   "risks":["Testing could run late."],"next":"Request a review.","targetAt":"2026-12-18T17:00:00Z",
                   "startBy":"2026-12-16T12:00:00Z","evidenceIds":["i1"],"milestones":[{"label":"Test app",
                   "minutes":240,"startAt":"2026-12-16T12:00:00Z","finishAt":"2026-12-16T16:00:00Z"}]}""",
            ),
        )
    }

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path?.removePrefix("/api/v1/me/insights/")
        if (planning && path?.startsWith("planning/") == true) {
            if (request.method != "POST") return MockResponse().setResponseCode(405)
            val body = JSONObject(request.body.readUtf8())
            planningRequests.add(body)
            val reply = JSONObject().put("revision", 2).put("asOf", "2026-12-16T11:00:00Z").put("limitations", JSONArray())
            if (path == "planning/next") {
                reply.put("availableMinutes", 12).put("status", "recommended").put(
                    "recommendation",
                    JSONObject(
                        """{"title":"Review Android notes","estimatedMinutes":10,"estimateSource":"owner",
                    "reason":"Unblocks the release","goalId":"g1"}""",
                    ),
                )
            } else {
                val outlook = state.getJSONArray("situations").getJSONObject(0).getJSONObject("outlook")
                val proposed =
                    JSONObject(outlook.toString())
                        .put("status", "behind")
                        .put("summary", "The remaining steps no longer fit before the target.")
                        .put("next", "Move the target or review the remaining steps.")
                        .put("milestones", JSONArray("""[{"label":"Test app","minutes":240}]"""))
                proposed.remove("startBy")
                reply
                    .put("assumption", "Work starts after the last available opening.")
                    .put("current", outlook)
                    .put("proposed", proposed)
                    .put("affected", JSONArray())
            }
            return response(reply)
        }
        if (path == "continuity") {
            if (planning) state.put("contextualPlanning", true)
            if (request.method == "POST") {
                val body = JSONObject(request.body.readUtf8())
                writes.add(body)
                if (body.getInt("revision") != state.getInt("revision")) return MockResponse().setResponseCode(409)
                apply(body)
                state.put("revision", state.getInt("revision") + 1)
            }
            if (suggest) {
                val proposal = JSONObject("""{"id":"s-1","text":"Group related release updates."}""")
                if (restore) proposal.put("undo", true).put("text", "Use automatic ranking for release updates again.")
                if (effect != null) addDeliveryAdvice(proposal)
                if (question) {
                    proposal.put("text", "Prioritize build updates?").put("question", true)
                    proposal.put("evidence", "You investigated three builds.")
                }
                state.put("suggestions", JSONArray().put(proposal))
            }
            return response(state)
        }
        if (path == "briefing") return response(JSONObject().put("items", JSONArray().put(JSONObject(base.insight))))
        val result = base.dispatch(request)
        if (path !in setOf("status", "preferences", "i1")) return result
        val json = JSONObject(requireNotNull(result.getBody()).readUtf8())
        when (path) {
            "status" -> if (!legacy) json.put("continuityEnabled", true).put("voiceEnabled", voiceEnabled)
            "preferences" ->
                json
                    .put("timeZone", state.optString("timeZone", "UTC"))
                    .put("personalize", allowed)
                    .put("investigate", allowed)
                    .put("reflectOnFeedback", allowed)
                    .put("sources", if (manualGoalsOnly) JSONArray() else JSONArray("""["memory","identity","learned"]"""))
            "i1" -> json.put("investigation", "The final check passed.")
        }
        if ((suggest || horizon) && path == "status") json.put("reliabilityEnabled", true)
        if ((suggest || horizon) && path == "preferences") {
            val reliability =
                JSONObject(
                    """
                    {"priorities":[],"reserve":0,"bypassCooldown":false,"allowBusy":false,"criticalQuiet":false,
                    "criticalCategories":[],"criticalSources":[],"alertProjects":[],"autoReminders":false,"leadMinutes":15,
                    "retryMinutes":0,"retryLimit":0,"planning":false,"effortMinutes":30,"travelMinutes":0,"discoverDependencies":false,
                    "learnOutcomes":true}
                    """.trimIndent(),
                )
            if (effect != null) reliability.put("learnOutcomes", false).put("learnBehavior", true)
            json.put("reliability", reliability)
        }
        return response(json)
    }

    private fun addDeliveryAdvice(proposal: JSONObject) {
        val text =
            when {
                effect == "channels" -> "You postponed three updates. Review delivery options before choosing a daily briefing."
                restore -> "You chose to hold routine commitments for your briefing. Restore normal timing here?"
                else -> "You postponed three updates. Hold routine commitments for your 14:30 briefing? Urgent alerts keep their timing."
            }
        proposal.put("effect", effect).put("text", text)
        state.getJSONArray("signals").optJSONObject(0)?.put("reason", "behavior_snoozed")
    }

    private fun apply(command: JSONObject) {
        when (command.getString("action")) {
            "situation_link" -> updateLink(command)
            "accept_suggestion", "dismiss_suggestion" -> {
                suggest = false
                state.put("suggestions", JSONArray())
            }
            "settings" -> command.keys().forEach { key -> if (state.has(key)) state.put(key, command.get(key)) }
            "reset" -> if (command.has("id")) state.getJSONArray("signals").remove(0) else state.put("signals", JSONArray())
            "delete_goal" -> state.put("goals", JSONArray())
            "save_goal" -> {
                val row = JSONObject(command.toString()).put("matches", JSONArray()).put("id", command.optString("id", "g2"))
                state.put("goals", JSONArray().put(row))
            }
        }
    }

    private fun updateLink(command: JSONObject) {
        val decision = command.getString("decision")
        val situation = state.getJSONArray("situations").getJSONObject(0)
        val link = situation.getJSONArray("links").getJSONObject(0)
        val relationship =
            when (decision) {
                "confirm" -> "confirmed"
                "exclude" -> "excluded"
                "restore" -> "suggested"
                else -> error("Unknown link decision")
            }
        link.put("relationship", relationship).put("needsReview", false)
        if (command.has("relation")) link.put("relation", command.getString("relation"))
    }

    private fun response(value: JSONObject) = MockResponse().setHeader("Content-Type", "application/json").setBody(value.toString())
}
