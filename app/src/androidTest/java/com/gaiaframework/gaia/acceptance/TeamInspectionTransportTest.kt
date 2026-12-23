package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.network.RunInspectionApi
import com.gaiaframework.gaia.core.network.di.NetworkProviders
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** The read-only fixture serves inspection GETs only. No account, sign-in or production transport is used. */
class TeamInspectionTransportTest {
    @Test
    fun conversationRunChildAndSampleDescribeTheSameAssignment() {
        val arguments = InstrumentationRegistry.getArguments()
        val port = arguments.getString("teamInspectionPort")
        if (port == null) {
            MockWebServer().use { server ->
                server.dispatcher = InspectorDispatcher(server, team = true)
                server.start()
                verify(server.port, "chat", "run")
            }
        } else {
            verify(
                port.toInt(),
                requireNotNull(arguments.getString("teamInspectionConversation")),
                requireNotNull(arguments.getString("teamInspectionRun")),
            )
        }
    }

    private fun verify(
        port: Int,
        conversationId: String,
        runId: String,
    ) = runBlocking {
        require(port in 1024..65535 && port != 3001)
        val service =
            Retrofit
                .Builder()
                .baseUrl("http://127.0.0.1:$port/api/v1/")
                .client(OkHttpClient.Builder().followRedirects(false).build())
                .addConverterFactory(NetworkProviders.json().asConverterFactory("application/json".toMediaType()))
                .build()
                .create(RunInspectionApi::class.java)
        val conversation = service.inspectConversation(conversationId, null)
        assertEquals(conversationId, conversation.conversationId)
        val turn = requireNotNull(conversation.turns.single { it.runId == runId }.team)
        val run = service.inspectRun(runId)
        assertEquals(runId, run.runId)
        val team = requireNotNull(run.team)
        assertEquals(turn.status, team.status)
        assertEquals(turn.tasks, team.assignments.size)
        assertEquals(turn.attempts, team.assignments.sumOf { it.attempts.size })
        assertEquals(turn.accepted, team.assignments.count { it.state == "accepted" })
        val assignment = team.assignments.first()
        val first = assignment.attempts.first()
        check(run.tree?.nodes?.any { it.runId == first.childRunId && it.parentRunId == runId } == true)
        val child = service.inspectRun(first.childRunId)
        assertEquals(first.childRunId, child.runId)
        assertEquals(first.status, child.status)
        val sample = service.evaluationSample(runId)
        val summary = requireNotNull(sample.team)
        assertEquals(team.accepted, summary.accepted)
        assertEquals(team.attempts, summary.attempts)
        assertEquals(team.assignments.sumOf { it.dependsOn.size }, summary.dependencies)
        assertEquals(team.messages.count { it.status == "retrieved" }, summary.delivered)
        assertFalse(sample.export().contains(first.childRunId))
    }
}
