package com.gaiaframework.gaia.feature.code

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.code.CHAT_TARGET
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodePairing
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.ReasoningChoice
import com.gaiaframework.code.RepositorySelection
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.ScheduleChange
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.rawAttention
import com.gaiaframework.code.withSnapshot
import com.gaiaframework.gaia.core.domain.features.AccountRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class CodeViewModel
    @Inject
    constructor(
        private val api: CodeSessions,
        accounts: AccountRepository? = null,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(CodeState())
        internal val state = mutable.asStateFlow()
        internal val handoffBinding = api.handoffBinding
        private var current: CodeState
            get() = mutable.value
            set(value) {
                mutable.value = value
            }

        internal suspend fun discover() {
            if (current.busy) return
            val result = attempt { api.capabilities() }
            currentCoroutineContext().ensureActive()
            if (current.busy) return
            current =
                result.fold(
                    onSuccess = { current.withAccess(it) },
                    onFailure = { current.afterFailure(it, null) },
                )
        }

        internal val devices = DeviceManager(api.devices, accounts) { current.canPair }

        internal suspend fun pairing(): CodePairing? {
            if (!current.canPair || current.locked) return null
            return attempt { api.pairing() }.getOrNull()
        }

        internal var browser: SessionBrowser
            get() = current.browser
            set(value) {
                current =
                    current.copy(
                        browser = value,
                        status =
                            if (current.browser.archived !=
                                value.archived
                            ) {
                                TaskStatus.ALL
                            } else {
                                current.status
                            },
                    )
            }

        internal val filter: (TaskStatus) -> Unit = { status ->
            current = current.copy(status = status, browser = current.browser.copy(archived = false))
        }

        internal fun changeProject(
            catalog: CodeProjects,
            change: ProjectChange,
        ) {
            if (current.locked || current.projects != catalog || current.permissions?.projects != true) return
            if (!current.accepts(change, catalog)) return
            execute {
                val next = api.changeProjects(catalog.version, change)
                current = current.copy(projects = next)
                if (change is ProjectChange.Archive && change.archived && change.session.id == current.detail?.id) {
                    current = current.clearSelection()
                }
            }
        }

        internal val catalog: (Boolean) -> Unit = { open ->
            val access = current.permissions
            if (!open) {
                current = current.copy(catalog = null)
            } else if (!current.locked && access?.routines == true) {
                execute { current = current.copy(catalog = api.routines(access)) }
            }
        }

        internal val runRoutine: (CodeRoutine) -> Unit = { routine ->
            val access = current.permissions
            if (routine.ready && current.canRequest(routine) && access != null) {
                current = current.copy(catalog = null)
                submit(CodeCommand.RunRoutine(routine, access))
            }
        }

        internal val schedule: (ScheduleChange) -> Unit = { change ->
            if (current.canRequest(change.routine)) {
                execute {
                    val updated = api.schedule(change)
                    current = current.copy(catalog = updated)
                }
            }
        }

        internal val inspectCi: (Boolean) -> Unit = { open ->
            val session = current.detail
            val access = current.permissions
            if (!open) {
                current = current.copy(hosted = null)
            } else if (!current.locked && access != null && session?.canInspectCi(access) == true) {
                current = current.copy(hosted = null)
                execute { current = current.copy(hosted = api.ci(session, access)) }
            }
        }

        internal fun scope(scope: ReviewScope) {
            val s = current.detail ?: return
            if (!current.canScope) return
            execute {
                val review =
                    if (scope == ReviewScope.BRANCH) {
                        null
                    } else {
                        try {
                            api.review(s.id, scope)
                        } catch (failure: CodeFailure) {
                            if (failure.status != 404) throw failure
                            current = current.copy(error = "This review scope isn’t available for this session.")
                            return@execute
                        }
                    }
                current = current.copy(scope = scope, diff = review, error = null)
            }
        }

        internal fun review(decision: CodeDecision) {
            val permissions = current.permissions ?: return
            if (!current.mayDecide || current.detail != decision.session) return
            if (!current.checkout.allows(decision.action) ||
                decision.session.state == "failed" &&
                current.checkout != Checkout.CURRENT
            ) {
                return
            }
            if (decision.action.available(decision.session, permissions)) submit(CodeCommand.Review(decision))
        }

        internal fun refresh(
            discoverAccess: Boolean = true,
            requested: String? = null,
            origin: String? = null,
        ) {
            if (!current.canRefresh(origin, requested)) return
            execute {
                if (discoverAccess) current = current.withAccess(api.capabilities())
                if (!current.enabled) return@execute
                val summaries = api.sessionSummaries(origin, requested)
                val catalog = if (current.permissions?.projects == true) api.projects() else null
                current = current.copy(sessions = summaries, projects = catalog)
                val target = requested ?: current.detail?.id ?: return@execute
                if (requested != null) current = current.forRequest(requested)
                if (current.error == null) reload(target)
            }
        }

        internal fun open(id: String) {
            if (current.locked || current.sessions.none { it.id == id }) return
            execute { reload(id) }
        }

        internal fun compose() {
            if (!current.locked && current.creating) {
                current =
                    current.copy(
                        viewingNew = true,
                        chosenModel = null,
                        reasoningChoice = null,
                        detail = null,
                        targetId = current.permissions?.initialTargetId,
                        error = null,
                        draft = "",
                        branchName = "",
                    )
            }
        }

        internal fun draft(
            value: String = current.draft,
            targetId: String? = current.targetId,
            chosenModel: String? = current.chosenModel,
            effort: ReasoningChoice? = current.reasoningChoice,
            branchName: String = current.branchName,
        ) {
            if (current.locked) return
            current =
                current.copy(
                    draft = value,
                    branchName = if (targetId == current.targetId) branchName else "",
                    targetId = targetId,
                    chosenModel = chosenModel,
                    reasoningChoice = effort.takeIf { chosenModel == current.chosenModel },
                )
        }

        internal fun back(
            checkUncertain: Boolean = false,
            afterClear: () -> Unit = { refresh() },
        ) {
            if (current.busy || current.uncertain != null && !checkUncertain) return
            current = current.clearSelection()
            afterClear()
        }

        internal fun send() {
            if (!current.canSend) return
            val detail = current.detail
            val prompt = current.draft.trim()
            val target = current.targetId
            when {
                current.viewingNew && target != null -> {
                    val model = current.chosenModel
                    if (model != null && model !in current.permissions?.models.orEmpty()) return
                    submit(
                        CodeCommand.Start(
                            target,
                            prompt,
                            model,
                            reasoningEffort = current.reasoningEffort,
                            branchName = current.requestedBranch,
                        ),
                    )
                }
                detail?.resumable == true -> {
                    val model = current.permissions?.turnModel(current.chosenModel)
                    val attach = target?.takeIf { current.attaching }?.let { RepositorySelection(it, current.requestedBranch) }
                    submit(CodeCommand.Turn(detail, prompt, model, reasoningEffort = current.reasoningEffort, attach = attach))
                }
            }
        }

        internal fun stop() {
            val detail = current.detail ?: return
            if (!current.locked && detail.stoppable) submit(CodeCommand.Stop(detail))
        }

        internal fun retry() {
            if (current.busy) return
            val command = current.uncertain ?: return
            if (current.permitsRetry(command)) submit(command)
        }

        internal suspend fun poll() {
            val observed = current.detail ?: return
            if (!current.pollable) return
            // Polling never disables Stop. Ignore a response superseded by navigation or a command.
            val before = current
            val next =
                attempt {
                    val task = api.detail(observed.id)
                    task to api.checkout(task, before.permissions)
                }
            currentCoroutineContext().ensureActive()
            if (current !== before) return
            next.fold(
                onSuccess = { (task, checkout) ->
                    if (task.version >= observed.version) current = current.withDetail(task, checkout)
                },
                onFailure = {
                    current =
                        if (it.isTransientRead()) {
                            current.copy(reconnecting = true)
                        } else {
                            current.afterFailure(it, null)
                        }
                },
            )
        }

        private fun submit(command: CodeCommand) {
            execute(command) {
                val next = api.submit(command)
                current = current.copy(uncertain = null)
                if (command !is CodeCommand.Review) {
                    current = current.copy(draft = "", branchName = "", chosenModel = null, reasoningChoice = null)
                }
                val checkout = api.checkout(next, current.permissions)
                current = current.withDetail(next, checkout)
            }
        }

        private suspend fun reload(id: String) {
            val next = api.detail(id)
            val known = current.sessions.find { it.id == id }
            if (known == null || next.version >= known.version) {
                val checkout = api.checkout(next, current.permissions)
                current = current.withDetail(next, checkout)
            } else {
                current = current.copy(error = "An older snapshot arrived. Refresh to check again.")
            }
        }

        private fun execute(
            command: CodeCommand? = null,
            operation: suspend () -> Unit,
        ) {
            current = current.copy(busy = true, error = null)
            viewModelScope.launch {
                try {
                    val failure = attempt { operation() }.exceptionOrNull() ?: return@launch
                    current = current.copy(catalog = null).afterFailure(failure, command)
                    if ((failure as? CodeFailure)?.conflict == true) {
                        attempt {
                            val catalog = if (current.permissions?.projects == true) api.projects() else null
                            current = current.copy(sessions = api.sessionSummaries(), projects = catalog)
                            current.detail?.id?.let { reload(it) }
                        }.onFailure { current = current.afterFailure(it, null) }
                    }
                } finally {
                    current = current.copy(busy = false)
                }
            }
        }
    }

internal fun CodeViewModel.chooseReasoning(effort: String?) {
    val current = state.value
    val model = current.composerModel ?: return
    if (current.locked || !current.showComposer) return
    if (effort != null && effort !in current.permissions?.effortsFor(model).orEmpty()) return
    draft(effort = ReasoningChoice(model, effort))
}

private fun Throwable.isTransientRead(): Boolean {
    val status = (this as? CodeFailure)?.status
    return this is IOException && (status == null || status == 408 || status >= 500)
}

private suspend fun CodeSessions.sessionSummaries(
    origin: String? = null,
    requested: String? = null,
): List<CodeSession> {
    val tasks = if (origin == null) sessions() else sessions(origin).filter { it.origin == origin && it.id == requested }
    return tasks.map { it.summary() }
}

internal suspend fun CodeViewModel.enter() {
    if (state.value.busy) return
    discover()
    if (state.value.enabled && !state.value.locked && state.value.error == null) refresh(discoverAccess = false)
}

private fun CodeState.forRequest(id: String): CodeState {
    if (draft.isNotBlank() && detail?.id != id) return copy(error = "Finish your draft before opening another session.")
    val task = sessions.singleOrNull { it.id == id }
    return when {
        task == null -> clearSelection().copy(error = "Session unavailable for this account.")
        permissions?.archive == true && projects?.archived(task) == true ->
            clearSelection().copy(error = "Session archived. Restore it from Archived to continue.")
        detail?.id == id -> copy(catalog = null, hosted = null)
        else -> clearSelection()
    }
}

private fun CodeState.canRequest(routine: CodeRoutine) =
    !locked && draft.isBlank() && routine in catalog.orEmpty() && routine.target(permissions) != null

private fun CodeState.clearSelection() =
    copy(
        viewingNew = false,
        hosted = null,
        catalog = null,
        detail = null,
        scope = ReviewScope.BRANCH,
        diff = null,
        draft = "",
        branchName = "",
        targetId = null,
        chosenModel = null,
        reasoningChoice = null,
        error = null,
        uncertain = null,
        reconnecting = false,
    )

private fun CodeState.withAccess(access: CodeCapabilities): CodeState {
    if (!access.supported) return CodeState(permissions = access)
    val retainScope = access.canReview && access.reviewScopes
    val model = if (viewingNew) chosenModel?.takeIf { it in access.models } else access.turnModel(chosenModel)
    return copy(
        permissions = access,
        hosted = hosted.takeIf { permissions == access },
        catalog = catalog.takeIf { permissions == access },
        detail = detail?.visibleFor(access),
        projects = projects.takeIf { access.projects },
        diff = diff.takeIf { retainScope },
        scope = if (retainScope) scope else ReviewScope.BRANCH,
        chosenModel = model,
        reasoningChoice =
            reasoningChoice?.takeIf {
                chosenModel == model && (it.effort == null || it.effort in access.effortsFor(it.model))
            },
    )
}

private fun CodeSession.summary() =
    withoutReview().copy(
        message = null,
        attempt = null,
        attentionReason = rawAttention() ?: "none",
        failure = failure?.copy(revision = null),
    )

/** Retain only navigation and turn metadata when review access ends, even as new SDK fields are added. */
private fun CodeSession.withoutReview() =
    CodeSession(
        id = id,
        title = title,
        repository = repository,
        branch = branch,
        host = host,
        model = model,
        state = state,
        version = version,
        updatedAt = updatedAt,
        targetId = targetId,
        chatOnly = chatOnly,
        message = message,
        routine = routine,
        attempt = attempt,
        reasoningEffort = reasoningEffort,
        canContinue = canContinue,
        checkConfigured = checkConfigured,
        attentionReason = rawAttention(),
        failure = failure?.copy(revision = null, retryCheck = false),
    )

private fun CodeSession.visibleFor(permissions: CodeCapabilities?) = if (permissions?.canReview == true) this else withoutReview()

private suspend fun <T> attempt(call: suspend () -> T): Result<T> =
    try {
        Result.success(call())
    } catch (failure: IOException) {
        Result.failure(failure)
    } catch (malformed: IllegalArgumentException) {
        Result.failure(malformed)
    }

private fun CodeState.afterFailure(
    failure: Throwable,
    command: CodeCommand?,
): CodeState {
    val http = failure as? CodeFailure
    return when {
        http?.denied == true -> CodeState(permissions = CodeCapabilities())
        http?.conflict == true -> copy(uncertain = null, error = "Session changed. Review the latest version before retrying.")
        http != null && http.status in 400..499 -> copy(uncertain = null, error = "Request declined. Check your task.")
        command is CodeCommand.Review && command.decision.action == CodeAction.RERUN ->
            copy(
                uncertain = null,
                error = "Check delivery is unknown. Refresh the task to inspect the latest result.",
            )
        command != null -> copy(uncertain = command, error = "Delivery unconfirmed. Retry the same request or check sessions.")
        else -> copy(error = "Couldn’t update Code. Check your connection and refresh.")
    }
}

private fun CodeState.permitsRetry(command: CodeCommand): Boolean {
    val access = permissions ?: return false
    return when (command) {
        is CodeCommand.RunRoutine -> command.routine.target(access) != null
        is CodeCommand.Review -> command.decision.action.available(command.decision.session, access)
        is CodeCommand.Start -> canRetry(command)
        is CodeCommand.Turn -> canRetry(command)
        else -> access.supported
    }
}

private fun CodeState.sameChat(value: CodeSession) = value.chatOnly && detail?.id == value.id && detail.chatOnly

private fun CodeState.sameRevision(value: CodeSession) = detail?.let { it.id == value.id && it.version == value.version } == true

private fun CodeState.withDetail(
    value: CodeSession,
    checkout: Checkout,
): CodeState {
    val same = sameRevision(value)
    val sameChat = sameChat(value)
    return copy(
        detail = value.visibleFor(permissions),
        reconnecting = false,
        hosted = hosted?.takeIf { detail?.id == value.id && value.canInspectCi(permissions) && it.sha == value.pushed },
        checkout = checkout,
        scope = if (same) scope else ReviewScope.BRANCH,
        diff = diff.takeIf { same },
        sessions = sessions.withSnapshot(value.summary()),
        chosenModel = chosenModel.takeIf { value.id == detail?.id },
        reasoningChoice = reasoningChoice.takeIf { value.id == detail?.id && it?.model == (chosenModel ?: value.model) },
        draft = if (value.id == detail?.id) draft else "",
        branchName = branchName.takeIf { sameChat }.orEmpty(),
        targetId = if (sameChat) targetId else CHAT_TARGET.takeIf { value.chatOnly },
        viewingNew = false,
    )
}
