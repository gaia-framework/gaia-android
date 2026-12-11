package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.IdentityEditDto
import com.gaiaframework.gaia.core.network.dto.SetIdentityModeDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class IdentityApiContractTest {
    @Test fun ownerAndNamedJournalContracts() =
        runBlocking {
            MockWebServer().use { server ->
                server.start()
                val api =
                    Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(IdentityApi::class.java)
                val settings = """{"mode":"use","available":true,"learningAvailable":true,"revision":9}"""
                server.enqueue(MockResponse().setBody(settings))
                assertEquals(9L, api.settings("me").revision)
                assertEquals("/api/v1/me/identity", server.takeRequest().path)
                server.enqueue(MockResponse().setBody(settings))
                api.setMode("assistants/atlas", SetIdentityModeDto("use", 8))
                val mode = server.takeRequest()
                assertEquals("/api/v1/assistants/atlas/identity", mode.path)
                assertEquals("""{"mode":"use","revision":8}""", mode.body.readUtf8())

                server.enqueue(MockResponse().setBody("""{"entries":[],"nextCursor":"next"}"""))
                val parameters = mapOf("query" to "voice", "kind" to "preference", "projectId" to "personal", "cursor" to "after")
                assertEquals("next", api.journal("me", parameters).nextCursor)
                assertEquals(
                    "/api/v1/me/identity/journal?query=voice&kind=preference&projectId=personal&cursor=after",
                    server.takeRequest().path,
                )
                server.enqueue(MockResponse().setBody("""{"entries":[]}"""))
                api.profile("me", "project")
                assertEquals("/api/v1/me/identity/profile?projectId=project", server.takeRequest().path)
                server.enqueue(MockResponse().setBody("""{"entries":[]}"""))
                api.changes("assistants/atlas", "project", "after")
                assertEquals("/api/v1/assistants/atlas/identity/changes?projectId=project&cursor=after", server.takeRequest().path)
                server.enqueue(MockResponse().setResponseCode(409))
                val staleShare = runCatching { api.share("assistants/atlas", "entry", IdentityEditDto(revision = 7)) }.exceptionOrNull()
                assertEquals(409, (staleShare as retrofit2.HttpException).code())
                val share = server.takeRequest()
                assertEquals("/api/v1/assistants/atlas/identity/journal/entry/share", share.path)
                assertEquals("""{"revision":7}""", share.body.readUtf8())
                server.enqueue(MockResponse().setBody("""{"entries":[]}"""))
                api.revisions("me", "entry")
                assertEquals("/api/v1/me/identity/journal/entry/revisions", server.takeRequest().path)

                server.enqueue(MockResponse().setResponseCode(409))
                val failure = runCatching { api.update("me", "entry", IdentityEditDto(revision = 7, pinned = true)) }.exceptionOrNull()
                assertEquals(409, (failure as retrofit2.HttpException).code())
                val patch = server.takeRequest()
                assertEquals("PATCH", patch.method)
                assertEquals("""{"revision":7,"pinned":true}""", patch.body.readUtf8())

                server.enqueue(MockResponse().setResponseCode(204))
                api.forget("me", "entry", 9)
                assertEquals("/api/v1/me/identity/journal/entry?revision=9", server.takeRequest().path)
                server.enqueue(MockResponse().setResponseCode(202).setBody("""{"queued":0}"""))
                assertEquals(0, api.reflect("me", buildJsonObject { put("projectId", JsonNull) }).queued)
                assertEquals("""{"projectId":null}""", server.takeRequest().body.readUtf8())
                server.enqueue(MockResponse().setResponseCode(204))
                api.reset("assistants/atlas")
                assertEquals("/api/v1/assistants/atlas/identity/journal", server.takeRequest().path)
            }
        }
}
