package com.gaiaframework.code

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URLEncoder

/** Bound to a single login. Encode only the root URL in the host app. Null body means GET. */
fun interface CodeTransport {
    suspend fun exchange(
        relativePath: String,
        jsonBody: String?,
    ): CodeReply
}

class CodeReply(
    val status: Int,
    val json: String,
)

class CodeFailure(
    val status: Int,
) : IOException("Code request failed ($status)") {
    val denied get() = status in setOf(401, 403, 404)
    val conflict get() = status == 409
}

/** Stateless v1 snapshot client. Authentication and cancellation belong to the injected transport. */
class CodeClient(
    apiBaseUrl: String?,
    private val transport: CodeTransport,
) : CodeSessions {
    constructor(transport: CodeTransport) : this(null, transport)

    override val handoffBinding = apiBaseUrl?.let(CodeHandoff::binding)

    private val format =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

    override suspend fun capabilities(): CodeCapabilities =
        try {
            request<CodeCapabilities>("code/capabilities").takeIf { it.supported } ?: CodeCapabilities()
        } catch (failure: CodeFailure) {
            if (!failure.denied) throw failure
            CodeCapabilities()
        }

    override suspend fun review(
        id: String,
        scope: ReviewScope,
    ): CodeReview = request("${path(id)}/diff?scope=${scope.wireName}")

    override suspend fun routines(access: CodeCapabilities): List<CodeRoutine> {
        require(access.supported && access.routines)
        return request<RoutineList>("code/routines").routines
    }

    override suspend fun schedule(change: ScheduleChange): List<CodeRoutine> =
        request<RoutineList>("code/schedules", change.payload()).routines

    override suspend fun ci(
        session: CodeSession,
        access: CodeCapabilities,
    ): HostedCi {
        require(session.canInspectCi(access))
        val status = request<HostedCi>("${path(session.id)}/ci")
        if (status.sha != session.pushed) throw CodeFailure(409)
        return status
    }

    override suspend fun projects(): CodeProjects = request("code/projects")

    override suspend fun changeProjects(
        version: Long,
        change: ProjectChange,
    ): CodeProjects = request("code/projects", change.payload(version))

    override suspend fun pairing(): CodePairing = request<CodePairing>("code/pairings", "{}").also { require(it.code.isNotBlank()) }

    override suspend fun sessions(): List<CodeSession> {
        val sessions = linkedMapOf<String, CodeSession>()
        val cursors = mutableSetOf<String>()
        var url = SESSIONS
        while (true) {
            val page = request<SessionList>(url)
            page.sessions.forEach { session ->
                session.checked()
                if (session.version > (sessions[session.id]?.version ?: 0L)) sessions[session.id] = session
            }
            val cursor = page.next?.takeIf { it.isNotBlank() } ?: return sessions.values.toList()
            if (!cursors.add(cursor)) throw CodeFailure(502)
            url = "$SESSIONS?cursor=${URLEncoder.encode(cursor, "UTF-8").replace("+", "%20")}"
        }
    }

    override suspend fun detail(id: String): CodeSession = request<CodeSession>(path(id)).checked(id)

    @Serializable
    private data class Freshness(
        val current: Boolean,
        val version: Long,
    )

    override suspend fun checkout(
        session: CodeSession,
        access: CodeCapabilities?,
    ): Checkout {
        if (access?.worktreeStatus != true ||
            !access.canReview ||
            session.state != "review" ||
            session.review == null
        ) {
            return Checkout.CURRENT
        }
        if (access.targets.none { it.id == session.targetId && it.local }) return Checkout.CURRENT
        return try {
            val result = request<Freshness>("${path(session.id)}/freshness")
            when {
                result.version != session.version -> Checkout.UNVERIFIED
                result.current -> Checkout.CURRENT
                else -> Checkout.CHANGED
            }
        } catch (e: CodeFailure) {
            when {
                e.denied -> throw e
                e.status == 503 -> Checkout.OFFLINE
                else -> Checkout.UNVERIFIED
            }
        } catch (_: IOException) {
            Checkout.UNVERIFIED
        } catch (_: IllegalArgumentException) {
            Checkout.UNVERIFIED
        }
    }

    override suspend fun submit(command: CodeCommand): CodeSession =
        when (command) {
            is CodeCommand.RunRoutine -> {
                val body = command.routine.payload(command.requestId)
                val result = request<CodeSession>("code/routines", body).checked()
                require(result.targetId == command.routine.targetId)
                result
            }
            is CodeCommand.Start -> {
                require(command.prompt.isNotBlank() && command.targetId.isNotBlank())
                val body = Mutation(command.requestId, command.targetId, command.prompt, model = command.model)
                request<CodeSession>(SESSIONS, format.encodeToString(body)).checked()
            }
            is CodeCommand.Turn -> {
                require(command.session.resumable && command.prompt.isNotBlank())
                val body = Mutation(command.requestId, prompt = command.prompt, version = command.session.version, model = command.model)
                mutate(command.session, "turns", body)
            }
            is CodeCommand.Review -> {
                val decision = command.decision
                val session = decision.session
                val body =
                    Mutation(
                        requestId = command.requestId,
                        version = session.version,
                        action = decision.action.wireName,
                        revision = requireNotNull(session.review).revision,
                        body = decision.body,
                        path = decision.path,
                        line = decision.line,
                    )
                mutate(session, "actions", body)
            }
            is CodeCommand.Stop -> {
                require(command.session.stoppable)
                mutate(command.session, "stop", Mutation(command.requestId, version = command.session.version))
            }
        }

    private suspend fun mutate(
        session: CodeSession,
        action: String,
        body: Mutation,
    ): CodeSession {
        val result = request<CodeSession>("${path(session.checked().id)}/$action", format.encodeToString(body)).checked(session.id)
        if (result.version < session.version) throw CodeFailure(409)
        return result
    }

    private suspend inline fun <reified T> request(
        path: String,
        body: String? = null,
    ): T {
        val reply = transport.exchange(path, body)
        if (reply.status != 200 && reply.status != 202) throw CodeFailure(reply.status)
        return format.decodeFromString<T>(reply.json)
    }

    private fun CodeSession.checked(expectedId: String = id): CodeSession {
        require(id == expectedId && version > 0)
        path(id)
        return this
    }

    private fun path(id: String): String {
        require(id.isNotBlank() && id != "." && id != ".." && id.none { it == '/' || it == '\\' || it.isISOControl() })
        return "$SESSIONS/${URLEncoder.encode(id, "UTF-8").replace("+", "%20")}"
    }

    @Serializable
    private class SessionList(
        val sessions: List<CodeSession>,
        val next: String? = null,
    )

    @Serializable
    private class Mutation(
        val requestId: String,
        val targetId: String? = null,
        val prompt: String? = null,
        val model: String? = null,
        val version: Long? = null,
        val action: String? = null,
        val revision: String? = null,
        val body: String? = null,
        val path: String? = null,
        val line: Int? = null,
    )

    private companion object {
        const val SESSIONS = "code/sessions"
    }
}
