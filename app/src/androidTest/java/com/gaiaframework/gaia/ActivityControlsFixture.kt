package com.gaiaframework.gaia

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

internal class ActivityControlsFixture : Dispatcher() {
    @Volatile var policy = 0

    @Volatile var proposals = 0

    @Volatile var queries = 0
    val commands = CopyOnWriteArrayList<String>()
    private val instant = "2026-12-15T15:30:00Z"
    private val label = "appointment ${"a".repeat(43)} 1 $instant"

    override fun dispatch(request: RecordedRequest): MockResponse =
        when (
            request.path
                .orEmpty()
                .substringBefore('?')
                .removePrefix("/api/v1/")
        ) {
            "projects" -> result("[]")
            "me/insights/continuity" ->
                result(
                    """{"revision":1,"rememberFeedback":false,"smartCatchUp":false,"backgroundInvestigations":false,
                        "reviewBehavior":false,"goals":[],"signals":[],"groups":[],"reflections":[]}""",
                )
            "assistants" -> result("""{"assistants":[]}""")
            "me/activity" -> activity(request)
            "me/delegations/capabilities" -> capabilities()
            "me/delegations/policy" -> controls(JSONObject(request.body.readUtf8()))
            "me/delegations/appointments" -> appointments()
            "me/delegations/proposals" -> propose(JSONObject(request.body.readUtf8()))
            "me/delegations/release" -> release()
            "me/delegations/resumed" -> resumed()
            "me/delegations/resumed/commands" -> {
                commands += JSONObject(request.body.readUtf8()).getString("command")
                completed("resumed")
            }
            "me/delegations/release/commands" -> {
                commands += JSONObject(request.body.readUtf8()).getString("command")
                completed("release")
            }
            "me/delegations/726271bd-161f-4024-b65c-4b08ae800000" -> completed("726271bd-161f-4024-b65c-4b08ae800000")
            "me/delegations/result" -> completed()
            "me/delegations/result/commands" -> {
                commands += JSONObject(request.body.readUtf8()).getString("command")
                completed()
            }
            else -> MockResponse().setResponseCode(404)
        }

    private fun activity(request: RecordedRequest): MockResponse {
        val url = request.requestUrl
        if (url?.queryParameter("section") != "history") {
            return result("""{"items":[],"active":0,"needsYou":0,"asOf":"$instant"}""")
        }
        val title = if (url.queryParameter("cursor") == "next+page") "Older release" else "Recent release"
        return result(
            """{"items":[{"id":"$title","sourceId":"$title","source":"delegation","status":"completed","revision":1,
                "title":"$title","detail":"Verified","updatedAt":"$instant","needsYou":false}],
                "nextCursor":"next+page","active":0,"needsYou":0,"asOf":"$instant"}""",
        )
    }

    private fun appointments(): MockResponse {
        queries++
        return result(
            """{"items":[{"label":"$label","title":"Demo review","startsAt":"$instant"},
                {"label":"wrong","title":"Invalid","startsAt":"$instant"}],"incomplete":false}""",
        )
    }

    private fun controls(input: JSONObject): MockResponse {
        val changed =
            if (policy == 0) {
                input.optInt("ownerDailyLimit") == 3 && !input.optBoolean("contextAllowed", true)
            } else {
                input.has("ownerDailyLimit") && input.isNull("ownerDailyLimit") && !input.has("contextAllowed")
            }
        if (!changed || input.getInt("revision") != policy || input.getBoolean("frozen")) return MockResponse().setResponseCode(409)
        policy++
        return capabilities()
    }

    private fun capabilities() =
        result(
            """{"enabled":true,"mode":"execute","maxSteps":16,"context":${policy == 0},"policyRevision":$policy,
                "releases":true,"drafts":true,"releaseActions":["apply-patch","merge","tag","draft-release","publish"],"resolverAvailable":true,
                "metrics":{"pendingNotifications":2,"oldestPendingSeconds":13,"retries":3,"duplicateChangesBlocked":4,
                "completed":5,"failed":6,"uncertain":1},
                "dailyChangeLimit":20,"dailyChangesUsed":1,"ownerDailyLimit":${if (policy == 1) 3 else null},
                "contextAvailable":true,"contextAllowed":${policy == 0},"frozen":false,"reminders":true}""",
        )

    private fun propose(body: JSONObject): MockResponse {
        if (body.getJSONArray("steps").getString(0) != label || body.toString().contains("Demo review")) {
            return MockResponse().setResponseCode(400)
        }
        proposals++
        return result(
            """{"id":"draft","sourceId":"draft","source":"delegation","status":"proposed","revision":1,
                "updatedAt":"$instant","needsYou":true,"title":"Check appointment","objective":"Check appointment",
                "detail":"Calendar check","actions":["start"],"expiresAt":"2026-12-22T15:30:00Z","permission":"track",
                "steps":[{"label":"$label","status":"pending","kind":"appointment","detail":"Verify time."}]}""",
        )
    }

    private fun resumed() =
        result(
            """{"id":"resumed","sourceId":"resumed","source":"delegation","status":"review","revision":8,
            "updatedAt":"$instant","needsYou":true,"title":"Release the SDK","objective":"Release the SDK",
            "detail":"Your permission has ended. Review this change.","actions":["approve","reject"],
            "expiresAt":"2027-01-14T16:00:00Z","permission":"release","steps":[
            {"label":"publish org/client 123 v1.2.3 ${"a".repeat(40)}","status":"pending","kind":"publish",
            "detail":"Publish the approved draft."}]}""",
        )

    private fun release() =
        result(
            """{"id":"release","sourceId":"release","source":"delegation","status":"proposed","revision":1,
        "updatedAt":"$instant","needsYou":true,"title":"Release the SDK","objective":"Release the SDK",
        "detail":"Review both changes before authorizing.","actions":["authorize","start"],
        "expiresAt":"2027-01-14T16:00:00Z","permission":"release","steps":[
        {"label":"apply-patch org/client 726271bd-161f-4024-b65c-4b08ae800000 1 gaia/sdk","status":"pending","kind":"apply-patch",
        "detail":"Update the SDK and lockfile.","patch":"--- a/package.json\n+++ b/package.json\n+sdk"},
        {"label":"publish org/client 123 v1.2.3 ${"a".repeat(40)}","status":"pending","kind":"publish",
        "detail":"Publish the approved draft."}]}""",
        )

    private fun completed(id: String = "result"): MockResponse {
        val action = if (commands.lastOrNull() == "audit") "stop" else "audit"
        val detail = if ("bad_timing" in commands) "Feedback recorded" else "Private preparation complete"
        return result(
            """{"id":"$id","sourceId":"$id","source":"delegation","status":"completed","revision":${commands.size + 1},
                "updatedAt":"$instant","needsYou":false,"title":"Review the SDK change","objective":"Review the SDK change",
                "detail":"$detail","result":"A private dependency patch is ready.\nReview both files.","actions":["$action","acknowledge","bad_timing","wrong_result","approve","unknown"],
                "expiresAt":"2026-12-22T15:30:00Z","permission":"prepare",
                "steps":[{"label":"patch org/repo ${"a".repeat(40)} sdk@1.2.3","status":"verified","kind":"patch",
                "detail":"Verified in a private workspace.","dependsOn":[],"patch":"--- a/package.json\n+++ b/package.json\n+sdk"},
                {"kind":"remind","status":"verified","label":"remind 2026-12-15T14:45:00Z Check results","detail":"Reminder delivered."}]}""",
        )
    }

    private fun result(data: String) = MockResponse().setBody(data).addHeader("Content-Type", "application/json")
}
