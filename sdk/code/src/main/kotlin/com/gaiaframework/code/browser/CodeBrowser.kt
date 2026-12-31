package com.gaiaframework.code.browser

import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTransport
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Uses one paired transport. Browser identifiers never become paths or external URLs. */
class CodeBrowser internal constructor(
    private val transport: CodeTransport,
    private val sessionPath: (String) -> String,
) {
    private val format = Json { ignoreUnknownKeys = true }

    suspend fun list(
        task: CodeSession,
        access: CodeCapabilities,
    ): BrowserCatalog {
        val reply = request<BrowserCatalog>(task, access) { put("op", "list") }
        reply.session?.checked()
        return reply.copy(targets = reply.targets.filter { it.available }.distinctBy { it.id })
    }

    suspend fun open(
        task: CodeSession,
        access: CodeCapabilities,
        target: BrowserTarget,
        address: String?,
        viewport: BrowserViewport,
    ): BrowserSession {
        require(target.available)
        require(target.kind != "workspace" || task.workspacePreviewReady)
        require(if (target.connected) address == null else address != null && target.accepts(address))
        val view =
            request<BrowserSession>(task, access) {
                put("op", "open")
                put("targetId", target.id)
                if (address != null) put("address", address)
                put("width", viewport.width)
                put("height", viewport.height)
            }.checked()
        require(view.targetId == target.id && view.kind == target.kind && view.human)
        return view
    }

    suspend fun read(
        task: CodeSession,
        access: CodeCapabilities,
        session: BrowserSession,
    ): BrowserSession =
        request<BrowserSession>(task, access) {
            put("op", "read")
            put("id", session.id)
        }.next(session)

    suspend fun send(
        task: CodeSession,
        access: CodeCapabilities,
        session: BrowserSession,
        command: BrowserCommand,
    ): BrowserSession? {
        require(session.allows(command.op))
        val data: JsonObjectBuilder.() -> Unit = {
            put("op", command.op)
            put("id", session.id)
            put("version", session.version)
            command.fields(this, session)
        }
        if (command.op == "close") {
            require(request<Closed>(task, access, data).closed)
            return null
        }
        return request<BrowserSession>(task, access, data).next(session)
    }

    private fun BrowserSession.next(previous: BrowserSession): BrowserSession {
        if (id != previous.id || targetId != previous.targetId || kind != previous.kind || version < previous.version) {
            throw CodeFailure(409)
        }
        return checked()
    }

    private suspend inline fun <reified T> request(
        task: CodeSession,
        access: CodeCapabilities,
        body: JsonObjectBuilder.() -> Unit,
    ): T {
        require(access.supportsBrowser(task))
        val reply = transport.exchange(sessionPath(task.id) + "/browser", buildJsonObject(body).toString())
        if (reply.status !in 200..202) throw CodeFailure(reply.status)
        return format.decodeFromString<T>(reply.json)
    }

    @Serializable
    private class Closed(
        val closed: Boolean,
    )
}
