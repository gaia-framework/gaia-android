package com.gaiaframework.gaia.feature.code

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodePairing
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.code.HostedCi
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.ReasoningChoice
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.ScheduleChange
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.withSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

internal data class CodeState(
    val catalog: List<CodeRoutine>? = null,
    val hosted: HostedCi? = null,
    val permissions: CodeCapabilities? = null,
    val sessions: List<CodeSession> = emptyList(),
    val detail: CodeSession? = null,
    val projects: CodeProjects? = null,
    val scope: ReviewScope = ReviewScope.BRANCH,
    val diff: CodeReview? = null,
    val viewingNew: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val uncertain: CodeCommand? = null,
    val draft: String = "",
    val targetId: String? = null,
    val chosenModel: String? = null,
    val reasoningChoice: ReasoningChoice? = null,
    val browser: SessionBrowser = SessionBrowser(),
    val checkout: Checkout = Checkout.CURRENT,
    val reconnecting: Boolean = false,
) {
    val showComposer get() = viewingNew || detail?.resumable == true
    val composerModel get() = chosenModel ?: detail?.model ?: permissions?.model ?: permissions?.models?.singleOrNull()
    val reasoningEffort get() = permissions?.reasoningFor(composerModel, reasoningChoice, detail)
    val emptyLabel get() = if (sessions.isEmpty()) "No coding sessions yet." else "No matching sessions."
    val enabled get() = permissions?.supported == true
    val creating get() = permissions?.canCreate == true && permissions.targets.isNotEmpty()
    val locked get() = busy || uncertain != null
    val pollable get() = !locked && (detail?.active == true || detail?.state in setOf("review", "blocked")) && error == null
    val canScope get() = !locked && permissions?.reviewScopes == true && detail?.state == "review" && detail.review != null
    val mayDecide get() = scope == ReviewScope.BRANCH && !locked && error == null
    val canPair get() = enabled && permissions?.canPair == true
}

@HiltViewModel
class CodeViewModel
    @Inject
    constructor(
        private val api: CodeSessions,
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

        internal suspend fun pairing(): CodePairing? {
            if (!current.canPair || current.locked) return null
            return attempt { api.pairing() }.getOrNull()
        }

        internal var browser: SessionBrowser
            get() = current.browser
            set(value) {
                current = current.copy(browser = value)
            }

        internal fun changeProject(
            catalog: CodeProjects,
            change: ProjectChange,
        ) {
            if (current.locked || current.projects != catalog || current.permissions?.projects != true) return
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
            if (!current.checkout.allows(decision.action)) return
            if (decision.action.available(decision.session, permissions)) submit(CodeCommand.Review(decision))
        }

        internal fun refresh(
            discoverAccess: Boolean = true,
            requested: String? = null,
        ) {
            if (current.locked) return
            execute {
                if (discoverAccess) current = current.withAccess(api.capabilities())
                if (current.enabled) {
                    reload(null)
                    if (current.permissions?.projects == true) current = current.copy(projects = api.projects())
                    if (requested == null) {
                        current.detail?.id?.let { reload(it) }
                    } else {
                        current = current.forRequest(requested)
                        if (current.error == null) reload(requested)
                    }
                }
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
                        targetId =
                            current.permissions
                                ?.targets
                                ?.firstOrNull()
                                ?.id,
                        error = null,
                        draft = "",
                    )
            }
        }

        internal fun draft(
            value: String = current.draft,
            targetId: String? = current.targetId,
            chosenModel: String? = current.chosenModel,
            effort: ReasoningChoice? = current.reasoningChoice,
        ) {
            if (current.locked) return
            current =
                current.copy(
                    draft = value,
                    targetId = targetId,
                    chosenModel = chosenModel,
                    reasoningChoice = effort.takeIf { chosenModel == current.chosenModel },
                )
        }

        internal fun back(checkUncertain: Boolean = false) {
            if (current.busy || current.uncertain != null && !checkUncertain) return
            current = current.clearSelection()
            refresh()
        }

        internal fun send() {
            if (current.locked || current.draft.isBlank()) return
            val detail = current.detail
            val prompt = current.draft.trim()
            val target = current.permissions?.targets?.firstOrNull { it.id == current.targetId }
            when {
                current.viewingNew && current.creating && target != null -> {
                    val model = current.chosenModel
                    if (model != null && model !in current.permissions?.models.orEmpty()) return
                    submit(CodeCommand.Start(target.id, prompt, model, reasoningEffort = current.reasoningEffort))
                }
                detail?.resumable == true -> {
                    val model = current.permissions?.turnModel(current.chosenModel)
                    submit(CodeCommand.Turn(detail, prompt, model, reasoningEffort = current.reasoningEffort))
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
            val access = current.permissions ?: return
            val permitted =
                when (command) {
                    is CodeCommand.RunRoutine -> command.routine.target(access) != null
                    is CodeCommand.Review -> command.decision.action.available(command.decision.session, access)
                    is CodeCommand.Start -> access.canCreate
                    else -> access.supported
                }
            if (permitted) submit(command)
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
                if (command !is CodeCommand.Review) current = current.copy(draft = "", chosenModel = null, reasoningChoice = null)
                val checkout = api.checkout(next, current.permissions)
                current = current.withDetail(next, checkout)
            }
        }

        private suspend fun reload(id: String?) {
            if (id == null) {
                val sessions = api.sessions()
                current = current.copy(sessions = sessions.map { it.summary() })
            } else {
                val next = api.detail(id)
                val known = current.sessions.find { it.id == id }
                if (known == null || next.version >= known.version) {
                    val checkout = api.checkout(next, current.permissions)
                    current = current.withDetail(next, checkout)
                } else {
                    current = current.copy(error = "An older snapshot arrived. Refresh to check again.")
                }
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
                        attempt { reload(current.detail?.id) }.onFailure { current = current.afterFailure(it, null) }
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

private fun CodeSession.summary() = withoutReview().copy(message = null)

private fun CodeSession.withoutReview() =
    copy(
        review = null,
        comments = emptyList(),
        destination = null,
        commitSha = null,
        github = false,
        pushed = null,
        history = emptyList(),
        checkpoints = emptyList(),
        interruptedBase = null,
        debugEvidence = emptyList(),
        commitRevision = null,
        queuedPrompt = null,
        queuedModel = null,
        queuedReasoningEffort = null,
        pullRequest = null,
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
        command != null -> copy(uncertain = command, error = "Delivery unconfirmed. Retry the same request or check sessions.")
        else -> copy(error = "Couldn’t update Code. Check your connection and refresh.")
    }
}

private fun CodeState.withDetail(
    value: CodeSession,
    checkout: Checkout,
): CodeState {
    val same = detail?.let { it.id == value.id && it.version == value.version } == true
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
        viewingNew = false,
    )
}
