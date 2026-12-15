package com.gaiaframework.gaia

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

/** The body is read already, but the new deadline alert is unacknowledged. */
internal class InsightReliabilityFixture : Dispatcher() {
    private val base = InsightFixture(reviews = true)
    val actions = CopyOnWriteArrayList<JSONObject>()
    var allowed = true
    var projectAlert = false
    var scheduledTasks = true
    var activitySupported = true
    var episode = "pi-test-notice"
    private val tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1)
    private val due = tomorrow.atTime(13, 0).toInstant(ZoneOffset.UTC)
    val parameters = """{"schedule": {"dueAt": "${due.minusSeconds(900)}"}, "enabled": true}"""
    val approval = "Create one reminder for $tomorrow at 12:45 PM UTC. No email will be sent."

    private val delivery =
        JSONObject(
            """
            {"stage":"notification_created","attempts":1,"acknowledged":false,"protected":false,"canProtect":true,
             "events":[{"stage":"verified","at":"2026-12-14T09:00:00Z","detail":"Deadline confirmed in chat."},
             {"stage":"notification_created","at":"2026-12-14T09:30:00Z","detail":"Sent to your inbox."}]}
            """.trimIndent(),
        )
    private val item =
        JSONObject(base.insight)
            .put("priority", "urgent")
            .put("confirmedDueAt", due.toString())
            .put("actions", JSONArray("""["investigate","create_reminder"]"""))
            .put("planningNote", "A meeting leaves only 20 minutes for review.")
            .put("delivery", delivery)
    private var policy =
        JSONObject(
            """
            {"priorities":["Release blockers","Deadlines"],"reserve":1,"bypassCooldown":false,"allowBusy":false,
            "criticalQuiet":false,"criticalCategories":[],"criticalSources":[],"alertProjects":[],"autoReminders":false,
            "leadMinutes":15,"retryMinutes":0,"retryLimit":0,"planning":false,"effortMinutes":30,"travelMinutes":0,
            "discoverDependencies":false,"learnOutcomes":true,"learnBehavior":false,"predictiveAlerts":false}
            """.trimIndent(),
        )
    private var revision = 0

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path?.removePrefix("/api/v1/me/insights")
        if (path == "/catch-up") return catchUp()
        if (path == "/i1/actions/preview") return preview(JSONObject(request.body.readUtf8()))
        if (path == "/i1/response") return respond(JSONObject(request.body.readUtf8()))
        if (path == "?projectId=p1" && projectAlert || path == "" && !projectAlert) {
            return jsonResponse(JSONObject().put("items", JSONArray().put(currentItem())))
        }
        if (path == "/preferences" && request.method == "PATCH") {
            val body = JSONObject(request.body.clone().readUtf8())
            if (body.getInt("revision") != revision) return MockResponse().setResponseCode(409)
            policy = body.getJSONObject("reliability")
            revision++
        }
        val result = base.dispatch(request)
        if (path !in setOf("/status", "/preferences", "/i1", "/sources?destinationsOnly=true")) return result
        val json = JSONObject(requireNotNull(result.getBody()).readUtf8())
        val response =
            when (path) {
                "/status" ->
                    json
                        .put("reliabilityEnabled", true)
                        .put("automaticRemindersEnabled", scheduledTasks)
                        .put("timedReminders", true)
                "/preferences" -> settings(json)
                "/i1" -> currentItem()
                else -> json.put("sources", JSONArray("""[{"id":"project:p1","label":"App","kind":"project","description":""}]"""))
            }
        return jsonResponse(response)
    }

    private fun settings(json: JSONObject): JSONObject {
        if (!activitySupported) {
            policy.remove("learnBehavior")
            policy.remove("predictiveAlerts")
        }
        if (projectAlert && allowed) policy.put("alertProjects", JSONArray("""["p1"]"""))
        val sources = if (allowed) """["memory","project:p1","learned","activity","github:repo"]""" else """["memory"]"""
        return json
            .put("revision", revision)
            .put("sources", JSONArray(sources))
            .put("categories", JSONArray("""["commitment","dependency"]"""))
            .put("personalize", allowed)
            .put("investigate", allowed)
            .put("push", true)
            .put("toast", true)
            .put("reliability", policy)
    }

    private fun preview(request: JSONObject): MockResponse {
        if (request.optString("reminderTiming") != "before_15m") return MockResponse().setResponseCode(400)
        return jsonResponse(
            JSONObject()
                .put("id", "preview")
                .put("title", "Review reminder")
                .put("description", "$approval\n\n$parameters")
                .put("expiresAt", Instant.now().plusSeconds(300).toString())
                .put("requiresApproval", true),
        )
    }

    private fun catchUp(): MockResponse =
        jsonResponse(
            JSONObject()
                .put("items", JSONArray().put(currentItem()))
                .put("asOf", Instant.now().toString())
                .put("checkpoint", "batch-" + item.getInt("revision"))
                .put("remaining", 0),
        )

    private fun currentItem(): JSONObject {
        delivery.put("notificationId", episode)
        if (projectAlert) item.put("projectId", "p1")
        return item
    }

    private fun respond(body: JSONObject): MockResponse {
        if (body.getInt("revision") != item.getInt("revision")) return MockResponse().setResponseCode(409)
        actions.add(body)
        val action = body.getString("action")
        when (action) {
            "protect", "unprotect" -> {
                delivery.put("protected", action == "protect")
                item.put("priority", if (action == "protect") "critical" else "urgent")
            }
            "acknowledge" -> delivery.put("acknowledged", true)
            "received" -> delivery.put("stage", "device_received")
            "clear_outcome" -> delivery.remove("outcome")
            else -> delivery.put("outcome", action)
        }
        item.put("revision", item.getInt("revision") + 1)
        return jsonResponse(currentItem())
    }

    private fun jsonResponse(value: JSONObject) = MockResponse().setHeader("Content-Type", "application/json").setBody(value.toString())
}
