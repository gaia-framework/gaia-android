package com.gaiaframework.code

import com.gaiaframework.code.agents.AgentTranscript
import com.gaiaframework.code.browser.CodeBrowser
import com.gaiaframework.code.media.CodeAttachments
import com.gaiaframework.code.media.checkedIds
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID

internal fun validConversation(id: String) = id.length in 1..100 && id.isNotBlank() && id == id.trim() && id.none(Char::isISOControl)

private fun CodeCommand.Start.matchesChat(result: CodeSession): Boolean {
    if (origin == null) return true
    // Mutations can omit the private binding. Always confirm it with the scoped Assistant list.
    if (result.targetId != targetId || result.origin != null && result.origin != origin) return false
    return result.draftId == null || result.draftId == draftId
}

private fun CodeCommand.Start.matchesWorkspace(result: CodeSession): Boolean {
    // Older hosts omit the target. A reported target and explicitly selected settings must match.
    if (result.chatOnly || result.targetId != null && result.targetId != targetId) return false
    if (branchName != null && result.branch != branchName) return false
    if (baseBranch != null && result.baseBranch != baseBranch) return false
    return accessMode == null || result.accessMode == accessMode
}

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

    override val devices = CodeDevices(transport, apiBaseUrl)
    override val handoffBinding = apiBaseUrl?.let(CodeHandoff::binding)
    override val attachments = CodeAttachments(transport, ::path)
    override val browser = CodeBrowser(transport, ::path)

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

    override suspend fun repositories(
        query: String,
        page: Int,
    ): ManagedRepositories {
        val search = query.trim()
        require(page > 0 && search.length <= REPOSITORY_QUERY_LIMIT && search.none(Char::isISOControl))
        val filter = if (search.isEmpty()) "" else "q=" + encoded(search) + "&"
        val result = request<ManagedRepositories>("$REPOSITORIES?" + filter + "page=$page")
        if (result.page != page) throw CodeFailure(409)
        return result
    }

    override suspend fun changeRepository(change: RepositoryChange) {
        if (!request<RepositoryResult>(REPOSITORIES, change.payload()).ok) throw CodeFailure(409)
    }

    @Serializable
    private class RepositoryResult(
        val ok: Boolean,
    )

    override suspend fun branches(targetId: String): CodeBranches? =
        try {
            request<CodeBranches>("code/targets/${segment(targetId)}/branches")
        } catch (failure: CodeFailure) {
            if (failure.status != 404 && failure.status != 405) throw failure
            null
        }

    override suspend fun review(
        id: String,
        scope: ReviewScope,
    ): CodeReview = request("${path(id)}/diff?scope=${scope.wireName}")

    override suspend fun rebase(
        task: CodeSession,
        access: CodeCapabilities,
        previous: RebasePlan?,
    ): RebasePlan {
        require(task.canRebase(access) && (previous == null || previous.task == task))
        val response = request<RebasePreview>(path(task.id) + "/rebase", previous?.payload(false))
        return RebasePlan(task, response.checked(task, previous), previous?.choices.orEmpty())
    }

    override suspend fun applyRebase(
        plan: RebasePlan,
        access: CodeCapabilities,
    ): CodeSession {
        val task = plan.task
        require(task.canRebase(access))
        val result = request<CodeSession>(path(task.id) + "/rebase", plan.payload(true)).checked(task.id)
        if (result.version <= task.version ||
            result.targetId != task.targetId ||
            !result.canRebase(access) ||
            result.review?.base != plan.preview.target
        ) {
            throw CodeFailure(409)
        }
        return result
    }

    private fun encoded(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    override suspend fun range(
        session: CodeSession,
        access: CodeCapabilities,
        range: RevisionRange,
    ): CodeReview {
        require(range.available(session, access))
        val route = path(session.id) + "/diff?scope=range&from=" + encoded(range.from) + "&to=" + encoded(range.to)
        val review = request<CodeReview>(route)
        if (review.base != range.from || review.revision != range.to) throw CodeFailure(409)
        return review
    }

    override suspend fun extension(
        session: CodeSession,
        access: CodeCapabilities,
        extension: CodeExtension,
    ): GuestResult {
        require(extension in session.extensions(access))
        val body =
            buildJsonObject {
                put("version", session.version)
                put("requestId", UUID.randomUUID().toString())
                put("extensionId", extension.id)
                put("extensionRevision", extension.revision)
                put("command", extension.command)
            }
        val result = request<GuestResult>(path(session.id) + "/terminal", body.toString())
        val returned = result.session.checked(session.id)
        if (returned.version < session.version || returned.targetId != session.targetId) throw CodeFailure(409)
        return result
    }

    override suspend fun merge(
        session: CodeSession,
        access: CodeCapabilities,
        path: String,
    ): MergePreview {
        require(access.mergePreview && session.managed(access) && path.isNotBlank())
        val preview = request<MergePreview>(this.path(session.id) + "/file?path=" + encoded(path) + "&merge=target")
        if (!preview.validFor(path)) throw CodeFailure(409)
        return preview
    }

    override suspend fun resolve(
        session: CodeSession,
        access: CodeCapabilities,
        preview: MergePreview,
        content: String,
    ): CodeSession {
        require(access.mergePreview && session.managed(access) && preview.validFor(preview.path) && preview.resolved(content))
        val body =
            buildJsonObject {
                put("version", session.version)
                put("requestId", UUID.randomUUID().toString())
                put("path", preview.path)
                put("revision", preview.revision)
                put("mergeRevision", preview.mergeRevision)
                put("content", content)
            }
        val result = request<CodeSession>(path(session.id) + "/file", body.toString()).checked(session.id)
        if (result.version < session.version || result.targetId != session.targetId) throw CodeFailure(409)
        return result
    }

    override suspend fun routines(access: CodeCapabilities): List<CodeRoutine> {
        require(access.supported && access.routines)
        return request<RoutineList>("code/routines").routines
    }

    override suspend fun workflow(
        access: CodeCapabilities,
        change: WorkflowChange?,
    ): CodeWorkflow? {
        require(access.supported && access.routines && access.workflows)
        val result = request<WorkflowView>("code/workflow", change?.payload()).workflow
        require(change == null || result != null && change.matches(result))
        return result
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

    override suspend fun sessions(): List<CodeSession> = listSessions(null)

    override suspend fun sessions(origin: String): List<CodeSession> = listSessions(origin)

    private suspend fun listSessions(origin: String?): List<CodeSession> {
        require(origin == null || validConversation(origin))
        val sessions = linkedMapOf<String, CodeSession>()
        val cursors = mutableSetOf<String>()
        var url = sessionListPath(origin)
        while (true) {
            val page = request<SessionList>(url)
            page.sessions.forEach { session ->
                if (origin != null && session.origin != origin) return@forEach
                session.checked()
                if (session.version > (sessions[session.id]?.version ?: 0L)) sessions[session.id] = session
            }
            val cursor = page.next?.takeIf { it.isNotBlank() } ?: return sessions.values.toList()
            if (!cursors.add(cursor)) throw CodeFailure(502)
            url = sessionListPath(origin, cursor)
        }
    }

    private fun sessionListPath(
        origin: String?,
        cursor: String? = null,
    ): String {
        val params = listOfNotNull(origin?.let { "origin=${encoded(it)}" }, cursor?.let { "cursor=${encoded(it)}" })
        return if (params.isEmpty()) SESSIONS else "$SESSIONS?${params.joinToString("&")}"
    }

    override suspend fun detail(id: String): CodeSession = request<CodeSession>(path(id)).checked(id)

    override suspend fun agentTranscript(
        sessionId: String,
        activityId: String,
        agentId: String,
        before: String?,
    ): AgentTranscript {
        require(activityId.isNotBlank() && activityId.none(Char::isISOControl))
        require(before == null || before.isNotBlank())
        val route =
            buildString {
                append(path(sessionId))
                append("/agents/")
                append(segment(agentId))
                append("?activity=")
                append(encoded(activityId))
                before?.let { append("&before=").append(encoded(it)) }
            }
        val page = request<AgentTranscript>(route)
        require(page.before == null || page.before.isNotBlank() && page.before != before)
        require(page.messages.all { it.id.isNotBlank() } && page.messages.distinctBy { it.id }.size == page.messages.size)
        return page
    }

    override suspend fun history(
        id: String,
        start: Int,
    ): TurnPage {
        require(start >= 0)
        val page = request<TurnPage>("${path(id)}/history?start=$start")
        val remaining = page.historyTotal.toLong() - start
        if (page.historyStart != start || remaining < 0 || page.history.size.toLong() != minOf(40L, remaining)) {
            throw CodeFailure(502)
        }
        return page
    }

    override suspend fun activityDetail(
        session: CodeSession,
        entry: RunEntry,
    ): ActivityDetail {
        val id = requireNotNull(entry.id)
        require(entry.kind == "tool" && entry.hasDetail && UUID.fromString(id).toString().equals(id, ignoreCase = true))
        require(session.history.any { it.activity?.entries?.contains(entry) == true })
        return request("${path(session.checked().id)}/activity/$id")
    }

    override suspend fun answer(
        session: CodeSession,
        access: CodeCapabilities,
        questionId: String,
        response: QuestionResponse,
    ): CodeSession {
        require(access.supported && access.questions)
        val question = requireNotNull(session.question)
        require(questionId.isNotBlank() && question.id == questionId)
        if (response is QuestionResponse.Group) {
            require(access.groupedQuestions && question.validGroup)
            require(response.answers.map { it.id } == question.items?.map { it.id })
        } else {
            require(question.items == null)
        }
        val body =
            buildJsonObject {
                put("questionId", questionId)
                when (response) {
                    is QuestionResponse.Reply -> put("answer", response.text)
                    QuestionResponse.Skip -> put("skip", true)
                    is QuestionResponse.Group ->
                        putJsonArray("answers") {
                            response.answers.forEach { item ->
                                addJsonObject {
                                    put("id", item.id)
                                    if (item.answer != null) put("answer", item.answer) else put("skip", true)
                                }
                            }
                        }
                }
            }
        val updated = sessionChange(session, "answer", body.toString())
        if (updated.question?.id == questionId) throw CodeFailure(409)
        return updated
    }

    override suspend fun decide(
        session: CodeSession,
        access: CodeCapabilities,
        proposal: ToolApproval,
        decision: ToolDecision,
    ): CodeSession {
        require(access.supported && access.toolApprovals && session.state == "running" && session.approval == proposal)
        require(proposal.id.isNotBlank() && (decision == ToolDecision.REJECT || proposal.reviewable))
        val body =
            buildJsonObject {
                put("approvalId", proposal.id)
                put("decision", decision.wire)
            }
        val result = request<CodeSession>("${path(session.checked().id)}/approval", body.toString()).checked(session.id)
        if (result.version < session.version || result.targetId != session.targetId || result.approval?.id == proposal.id) {
            throw CodeFailure(409)
        }
        return result
    }

    override suspend fun revokePermissions(
        session: CodeSession,
        access: CodeCapabilities,
    ): CodeSession {
        require(access.supported && access.sessionPermissions && session.permissions?.enabled == true)
        val body =
            buildJsonObject {
                put("version", session.version)
                put("permissions", format.encodeToJsonElement(SessionPermissions.serializer(), SessionPermissions.Off))
            }
        val result = request<CodeSession>("${path(session.checked().id)}/permissions", body.toString()).checked(session.id)
        if (result.version < session.version || result.targetId != session.targetId || result.permissions?.enabled == true) {
            throw CodeFailure(409)
        }
        return result
    }

    override suspend fun rename(
        session: CodeSession,
        access: CodeCapabilities,
        title: String,
    ): CodeSession {
        require(access.supported && access.renameSessions)
        require(validSessionTitle(title))
        val body =
            buildJsonObject {
                put("title", title.trim())
                put("previousTitle", session.title)
            }
        return sessionChange(session, "rename", body.toString())
    }

    private suspend fun sessionChange(
        session: CodeSession,
        action: String,
        body: String,
    ): CodeSession {
        val result = request<CodeSession>("${path(session.checked().id)}/$action", body).checked(session.id)
        if (result.version <= session.version || result.targetId != session.targetId) throw CodeFailure(409)
        return result
    }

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
            (session.state != "review" && !session.recoverableCheck(access)) ||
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

    private suspend fun startChat(command: CodeCommand.Start): CodeSession {
        require(!command.allowDebug && command.permissions == null && command.attachmentIds.isEmpty())
        require(command.delegation == null && !command.agentEdits && command.agentWorkspace == null)
        require(command.branchName == null && command.accessMode == null)
        require(command.baseBranch == null && command.additionalTargetIds == null)
        val body =
            Mutation(
                command.requestId,
                prompt = command.prompt,
                model = command.model,
                reasoningEffort = command.reasoningEffort?.let(::JsonPrimitive),
                chatOnly = true,
            )
        val result = request<CodeSession>(SESSIONS, format.encodeToString(body)).checked()
        if (!result.chatOnly || result.targetId != CHAT_TARGET) throw CodeFailure(409)
        return result
    }

    private suspend fun startTask(command: CodeCommand.Start): CodeSession {
        require(command.prompt.isNotBlank() && command.targetId.isNotBlank())
        if (command.targetId == CHAT_TARGET) return startChat(command)
        requireWorkspace(command.targetId, command.accessMode, command.baseBranch, command.additionalTargetIds)
        require(command.branchName == null || validTaskBranch(command.branchName, command.baseBranch))
        requireDelegation(command.delegation, command.agentEdits, command.agentWorkspace)
        require(!command.allowDebug || command.permissions?.debug != true)
        val body =
            Mutation(
                command.requestId,
                command.targetId,
                command.prompt,
                model = command.model,
                reasoningEffort = command.reasoningEffort?.let(::JsonPrimitive),
                allowDebug = command.allowDebug.takeIf { it },
                permissions = command.permissions?.takeIf { it.enabled },
                attachmentIds = command.attachmentIds.checkedIds(),
                delegation = command.delegation,
                agentEdits = command.agentEdits,
                agentWorkspace = command.agentWorkspace,
                branchName = command.branchName,
                accessMode = command.accessMode,
                baseBranch = command.baseBranch,
                additionalTargetIds = command.additionalTargetIds,
                origin = command.origin,
            )
        val result = request<CodeSession>(SESSIONS, format.encodeToString(body)).checked()
        if (!command.matchesWorkspace(result) || !command.matchesChat(result)) throw CodeFailure(409)
        return result
    }

    override suspend fun submit(command: CodeCommand): CodeSession =
        when (command) {
            is CodeCommand.RunRoutine -> {
                val body = command.routine.payload(command.requestId)
                val result = request<CodeSession>("code/routines", body).checked()
                require(result.targetId == command.routine.targetId)
                result
            }
            is CodeCommand.Start -> startTask(command)
            is CodeCommand.Turn -> {
                require(command.session.resumable && command.prompt.isNotBlank())
                require(!command.allowDebug || command.permissions?.debug != true)
                require(command.permissions?.enabled != true || command.session.routine == null && command.session.queuedPrompt == null)
                require(!command.allowDebug || command.session.queuedPrompt == null)
                val body =
                    Mutation(
                        command.requestId,
                        prompt = command.prompt,
                        version = command.session.version,
                        model = command.model,
                        reasoningEffort = command.session.encodeEffort(command.reasoningEffort),
                        allowDebug = command.allowDebug.takeIf { it },
                        permissions = command.permissions?.takeIf { it.enabled || command.session.permissions?.enabled == true },
                        attachmentIds = command.attachmentIds.checkedIds(),
                        githubHead = command.githubHead,
                        targetId = command.attach?.targetId,
                        branchName = command.attach?.branchName,
                        accessMode = command.attach?.accessMode,
                        baseBranch = command.attach?.baseBranch,
                        additionalTargetIds = command.attach?.additionalTargetIds,
                    )
                mutate(command.session, "turns", body, command.attach)
            }
            is CodeCommand.Review -> {
                val decision = command.decision
                val session = decision.session
                val body =
                    Mutation(
                        requestId = command.requestId,
                        version = session.version,
                        action = decision.action.wireName,
                        failureId = session.failure?.id?.takeIf { decision.action == CodeAction.RERUN && session.state == "failed" },
                        revision = requireNotNull(session.review).revision,
                        body = decision.body,
                        path = decision.path,
                        line = decision.line,
                    )
                mutate(session, "actions", body)
            }
            is CodeCommand.Queue -> {
                require(command.session.canQueue && command.prompt.trim().length in 1..4000)
                val body =
                    Mutation(
                        command.requestId,
                        prompt = command.prompt.trim(),
                        version = command.session.version,
                        model = command.model,
                        attempt = command.session.attempt,
                        reasoningEffort = command.session.encodeEffort(command.reasoningEffort),
                        attachmentIds = command.attachmentIds.checkedIds(),
                    )
                mutate(command.session, "queue", body)
            }
            is CodeCommand.Steer -> {
                val body = Mutation(command.requestId, prompt = command.prompt, attempt = command.session.attempt)
                mutate(command.session, "steer", body)
            }
            is CodeCommand.Stop -> {
                require(command.session.stoppable)
                val body = Mutation(command.requestId, version = command.session.version, attempt = command.session.attempt)
                mutate(command.session, "stop", body)
            }
        }

    // Omit the field for legacy sessions. An explicit JSON null clears a prior override.
    private fun CodeSession.encodeEffort(effort: String?): JsonElement? =
        effort?.let(::JsonPrimitive) ?: JsonNull.takeIf { reasoningEffort != null }

    private suspend fun mutate(
        session: CodeSession,
        action: String,
        body: Mutation,
        attach: RepositorySelection? = null,
    ): CodeSession {
        val result = request<CodeSession>("${path(session.checked().id)}/$action", format.encodeToString(body)).checked(session.id)
        if (attach != null) {
            if (result.version <= session.version || !attach.matches(result)) throw CodeFailure(409)
        } else if (result.version < session.version || result.targetId != session.targetId || result.chatOnly != session.chatOnly) {
            throw CodeFailure(409)
        }
        if (action == "actions" && result.branch != session.branch) throw CodeFailure(409)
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
        require(historyStart >= 0 && historyStart.toLong() + history.size <= turnCount.toLong())
        path(id)
        require(relatedTasks.size <= 16 && relatedTasks.distinctBy { it.id }.size == relatedTasks.size)
        relatedTasks.forEach { child ->
            require(child.id != id && child.targetId.isNotBlank() && child.version > 0)
            path(child.id)
        }
        return this
    }

    private fun path(id: String) = "$SESSIONS/${segment(id)}"

    private fun segment(id: String): String {
        require(id.isNotBlank() && id != "." && id != ".." && id.none { it == '/' || it == '\\' || it.isISOControl() })
        return encoded(id)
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
        val allowDebug: Boolean? = null,
        val version: Long? = null,
        val action: String? = null,
        val failureId: String? = null,
        val revision: String? = null,
        val body: String? = null,
        val path: String? = null,
        val line: Int? = null,
        val attempt: String? = null,
        val reasoningEffort: JsonElement? = null,
        val permissions: SessionPermissions? = null,
        val attachmentIds: List<String>? = null,
        val delegation: String? = null,
        val agentEdits: Boolean = false,
        val agentWorkspace: String? = null,
        val branchName: String? = null,
        val githubHead: String? = null,
        val chatOnly: Boolean = false,
        val accessMode: String? = null,
        val baseBranch: String? = null,
        val additionalTargetIds: List<String>? = null,
        val origin: String? = null,
    )

    private companion object {
        const val SESSIONS = "code/sessions"
        const val REPOSITORIES = "code/github/repositories"
    }
}
