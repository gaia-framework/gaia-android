package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.di.NetworkProviders
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class WorkflowApiTest {
    private fun api(server: MockWebServer): WorkflowApi =
        Retrofit
            .Builder()
            .baseUrl(server.url("/api/v1/"))
            .addConverterFactory(NetworkProviders.json().asConverterFactory("application/json".toMediaType()))
            .build()
            .create(WorkflowApi::class.java)

    @Test
    fun decodesTheRetainedCheckAndFetchesItDirectlyOutsideRecentHistory() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse().setBody(
                        """{"execution":{"id":"run","workflowId":"definition","version":1,"sequence":2,"status":"completed",
                        "runtimeProfile":"native","binding":{"id":"binding","generation":3,
                        "sourceId":"w","eventId":"item","watcherCheckId":"old"}}}""",
                    ),
                )
                val origin = requireNotNull(api(server).execution("run").execution.binding)
                assertEquals("item", origin.eventId)
                server.takeRequest()
                val watchers =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(NetworkProviders.json().asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(WatcherApi::class.java)
                server.enqueue(MockResponse().setBody("""{"check":{"id":"old","scheduledAt":"2026-12-05","status":"completed"}}"""))
                val check = watchers.check(origin.sourceId, requireNotNull(origin.watcherCheckId)).check
                assertEquals("old", check.id)
                assertEquals("/api/v1/watchers/w/checks/old", server.takeRequest().path)
            }
        }

    @Test
    fun nameSearchAndOpaqueCursorStayScopedToTheirQuery() =
        runBlocking {
            MockWebServer().use { server ->
                val api = api(server)
                server.enqueue(MockResponse().setBody("""{"workflows":[],"nextCursor":"opaque+/="}"""))
                val cursor = api.list("release & review").nextCursor
                val first = requireNotNull(server.takeRequest().requestUrl)
                assertEquals("release & review", first.queryParameter("search"))
                assertEquals(null, first.queryParameter("cursor"))
                server.enqueue(MockResponse().setBody("""{"workflows":[],"nextCursor":null}"""))
                api.list("release & review", cursor)
                val second = requireNotNull(server.takeRequest().requestUrl)
                assertEquals(cursor, second.queryParameter("cursor"))
                assertEquals("release & review", second.queryParameter("search"))
                server.enqueue(MockResponse().setBody("""{"workflows":[]}"""))
                api.list("other")
                assertEquals(null, server.takeRequest().requestUrl?.queryParameter("cursor"))
            }
        }

    @Test
    fun functionCatalogKeepsScopeAndDecodesItsSchemas() =
        runBlocking {
            MockWebServer().use { server ->
                val api = api(server)
                server.enqueue(
                    MockResponse().setBody(
                        """{"runtimeProfiles":[{"id":"native"}],"defaultProfile":"native","nodeKinds":["tool"],"nextCursor":"more",
                   "functions":[{"name":"inventory","parameters":{"type":"object"},"outputSchema":{"type":"integer"},
                   "approvalMode":"required","registrationId":"reg","accountSource":"mcp-connection"}]}""",
                    ),
                )
                val capabilities = api.capabilities("project", "inventory", "before+/=", "conversation", 10)
                val request = requireNotNull(server.takeRequest().requestUrl)
                assertEquals("project", request.queryParameter("projectId"))
                assertEquals("conversation", request.queryParameter("conversationId"))
                assertEquals("before+/=", request.queryParameter("cursor"))
                assertEquals("10", request.queryParameter("limit"))
                assertEquals("more", capabilities.nextCursor)
                val descriptor = capabilities.functions.single()
                assertEquals("reg", descriptor.registrationId)
                assertEquals("mcp-connection", descriptor.accountSource)
                assertEquals("required", descriptor.approvalMode)
                assertEquals(buildJsonObject { put("type", "integer") }, descriptor.outputSchema)
            }
        }

    @Test
    fun rerunKeepsItsLineageAndRetirementUsesDelete() =
        runBlocking {
            MockWebServer().use { server ->
                val api = api(server)
                server.enqueue(
                    MockResponse().setResponseCode(201).setBody(
                        """{"execution":{"id":"new","workflowId":"w","version":1,"sequence":1,"status":"queued",
                  "runtimeProfile":"native","rerunOfExecutionId":"old"}}""",
                    ),
                )
                val result = api.rerun("old", "fresh-key", buildJsonObject {})
                assertEquals("old", result.execution.rerunOfExecutionId)
                val admission = server.takeRequest()
                assertEquals("/api/v1/workflow-executions/old/reruns", admission.path)
                assertEquals("fresh-key", admission.getHeader("Idempotency-Key"))
                server.enqueue(MockResponse().setResponseCode(204))
                assertEquals(204, api.retireBinding("w", "binding").code())
                val retirement = server.takeRequest()
                assertEquals("DELETE", retirement.method)
                assertEquals("/api/v1/workflows/w/bindings/binding", retirement.path)
            }
        }

    @Test
    fun archiveUsesCurrentRevisionAndAllOmitsStatus() =
        runBlocking {
            MockWebServer().use { server ->
                val api = api(server)
                for (status in listOf("active", "archived", null)) {
                    server.enqueue(MockResponse().setBody("""{"workflows":[]}"""))
                    api.list(search = "release", status = status)
                    val url = requireNotNull(server.takeRequest().requestUrl)
                    assertEquals(status, url.queryParameter("status"))
                    assertEquals("release", url.queryParameter("search"))
                }
                server.enqueue(
                    MockResponse().setBody("""{"workflow":{"id":"w","name":"Review","revision":4,"draft":{},"status":"archived"}}"""),
                )
                val payload = buildJsonObject { put("status", "archived") }
                assertEquals("archived", api.update("w", "\"3\"", payload).workflow.status)
                val request = server.takeRequest()
                assertEquals("PATCH", request.method)
                assertEquals("/api/v1/workflows/w", request.path)
                assertEquals("\"3\"", request.getHeader("If-Match"))
                assertEquals(payload, NetworkProviders.json().parseToJsonElement(request.body.readUtf8()))
            }
        }

    @Test
    fun draftAndApprovalCarryTheirRevisionAndActionIdentity() =
        runBlocking {
            MockWebServer().use { server ->
                val api = api(server)
                val graph = buildJsonObject { put("schemaVersion", 1) }
                server.enqueue(
                    MockResponse().setBody("""{"workflow":{"id":"w","name":"Review","revision":4,"draft":{},"status":"active"}}"""),
                )
                assertEquals(4, api.save("w", "\"3\"", graph).workflow.revision)
                val write = server.takeRequest()
                assertEquals("/api/v1/workflows/w/draft", write.path)
                assertEquals("\"3\"", write.getHeader("If-Match"))
                assertEquals(graph, NetworkProviders.json().parseToJsonElement(write.body.readUtf8()))
                val approval =
                    buildJsonObject {
                        put("decision", "approve")
                        put("requestHash", "immutable-preview")
                    }
                server.enqueue(
                    MockResponse().setBody(
                        """{"approval":{"id":"op","name":"note","status":"approved",
                "argumentsPreview":{"text":"hello"},"requestHash":"immutable-preview"}}""",
                    ),
                )
                assertEquals("approved", api.decideTool("op", "single-use", approval).approval.status)
                val decision = server.takeRequest()
                assertEquals("/api/v1/tool-operations/op/approval/decisions", decision.path)
                assertEquals("single-use", decision.getHeader("Idempotency-Key"))
                assertEquals(approval, NetworkProviders.json().parseToJsonElement(decision.body.readUtf8()))
            }
        }
}
