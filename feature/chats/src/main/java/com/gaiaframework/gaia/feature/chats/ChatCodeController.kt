package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.gaia.core.domain.notifications.CodeAlert
import com.gaiaframework.gaia.core.model.CodeChatTools
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RunContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val DRAFT_TOOL = CodeChatTools.DRAFT
internal val codeTools = CodeChatTools.all

internal val CodeCapabilities.taskTools: Set<String>
    get() =
        when {
            !chatTasks -> emptySet()
            chatTaskPolicy == "automatic" -> CodeChatTools.automatic
            chatTaskPolicy == null || chatTaskPolicy == "confirm" -> CodeChatTools.confirm
            else -> emptySet()
        }

private val draftPattern = Regex("[a-f0-9]{64}")

internal data class CodeDraft(
    val id: String,
    val task: String,
)

internal val ChatsUiState.personalChat: Boolean
    get() {
        if (selectedProjectId != null || selectedAssistantId != null) return false
        val id = selectedConversationId ?: return true
        val current = conversations.singleOrNull { it.id == id } ?: return false
        return current.projectId == null && current.assistantId == null && id.isNotBlank() && id.length <= 100
    }

/** Only a completed, structured tool result on the latest Assistant turn can offer a draft. */
internal fun ChatsUiState.codeDraft(): CodeDraft? {
    val origin = selectedConversationId ?: return null
    if (!readyForDraft || !personalChat) return null
    val transcript = if (streamedContent.isEmpty()) messages else timeline().map { it.message }
    return transcript
        .asReversed()
        .asSequence()
        .takeWhile { it.role != "user" && (it.conversationId == null || it.conversationId == origin) }
        .filter { it.role == "assistant" }
        .flatMap { it.content.asReversed() }
        .firstNotNullOfOrNull { it.codeDraft() }
}

private val ChatsUiState.readyForDraft get() = !isLoadingMessages && !isSending && activeRunId == null && window.following

private fun RunContent.codeDraft(): CodeDraft? {
    if (type != "tool_invocation" || toolId != "gaiaCodeDelegation") return null
    if (functionName != DRAFT_TOOL || status != "completed") return null
    return ((displayResult as? JsonObject)?.get("value") as? JsonObject)?.draftFields()
}

private fun JsonObject.draftFields(): CodeDraft? {
    fun field(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    val id = field("id")?.takeIf(draftPattern::matches) ?: return null
    val task = field("task")?.takeIf { it.isNotBlank() && it.length <= 1500 } ?: return null
    return if (field("status") == "draft") CodeDraft(id, task) else null
}

internal data class ChatCodeForm(
    val draftId: String? = null,
    val prompt: String = "",
    val target: String = "",
    val model: String? = null,
)

internal data class ChatCodeState(
    val origin: String? = null,
    val access: CodeCapabilities? = null,
    val tasks: List<CodeSession> = emptyList(),
    val draft: CodeDraft? = null,
    val expanded: Boolean = false,
    val form: ChatCodeForm? = null,
    val suggestions: Boolean = false,
    val actions: Set<String> = emptySet(),
    val starting: Boolean = false,
    val unavailable: Boolean = false,
    val error: String? = null,
) {
    val current get() = tasks.firstOrNull { it.active } ?: tasks.firstOrNull()

    val managing get() = actions.isNotEmpty() && actions == access?.taskTools

    fun pollInterval(dispatching: Boolean) = if (current?.active == true || managing && dispatching) 2500L else 15000L

    fun visibleIn(id: String?) = origin == id && (access != null || unavailable)

    val canStart: Boolean
        get() {
            val input = form ?: return false
            val caps = access ?: return false
            return origin != null &&
                !starting &&
                !unavailable &&
                caps.supported &&
                caps.canCreate &&
                input.prompt.isNotBlank() &&
                input.prompt.length <= 4000 &&
                caps.targets.count { it.id == input.target } == 1 &&
                (input.draftId == null || input.draftId == draft?.id && caps.chatDelegation) &&
                (input.model == null || input.model in caps.models || input.model == caps.model)
        }

    fun tools(selected: List<String>): List<String> {
        val normal = selected.filterNot { it.trim() in codeTools }
        val caps = access?.takeIf { it.supported } ?: return normal
        val allowDraft = caps.chatDelegation && caps.canCreate && suggestions
        val draftNames = if (allowDraft) listOf(DRAFT_TOOL) else emptyList()
        return (normal + draftNames + actionTools(caps, selected)).filterNot {
            !caps.canCreate && it.removeSuffix("_automatic") == "start_code_task"
        }
    }

    private fun actionTools(
        caps: CodeCapabilities,
        selected: List<String>,
    ) = when {
        !caps.chatTasks && caps.statusTools -> selected.filter { it == CodeChatTools.STATUS }
        actions == caps.taskTools -> actions
        else -> emptySet()
    }
}

/** Owned by the signed-in ChatsViewModel. No prompt, transcript, tool choice or task is saved to disk. */
internal class ChatCodeController(
    private val api: CodeSessions,
    private val scope: CoroutineScope,
) {
    private val mutable = MutableStateFlow(ChatCodeState())
    val binding get() = api.handoffBinding
    val state = mutable.asStateFlow()
    private var value: ChatCodeState
        get() = mutable.value
        set(next) {
            mutable.value = next
        }

    private var generation = 0L
    private var pending: CodeCommand.Start? = null
    private var suggestion: CodeDraft? = null

    // Two consecutive unsent chats have the same null origin. Navigation must still revoke the first chat's choices.
    fun clearToolChoices() {
        value = value.copy(actions = emptySet(), suggestions = false, expanded = false)
    }

    fun configure(chat: ChatsUiState): ChatsUiState {
        val selected = chat.selectedToolFunctions
        val tools =
            if (chat.personalChat && chat.selectedConversationId == value.origin) {
                value.tools(selected)
            } else {
                selected.filterNot { it.trim() in codeTools }
            }
        return chat.copy(selectedToolFunctions = tools)
    }

    fun admitted(chat: ConversationSummary) {
        if (value.origin == null && chat.projectId == null && chat.assistantId == null) {
            generation++
            value = value.copy(origin = chat.id)
        }
    }

    suspend fun refresh(
        origin: String?,
        draft: CodeDraft?,
        discover: Boolean = true,
    ) {
        if (origin != value.origin) {
            pending = null
            value = ChatCodeState(origin = origin)
        }
        suggestion = draft
        if (value.starting) return
        val turn = ++generation
        try {
            val caps = access(discover)
            val tasks = if (origin != null && caps.supported) linkedTasks(origin) else emptyList()
            currentCoroutineContext().ensureActive()
            if (turn != generation) return
            receive(caps, tasks)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (turn == generation) value = value.copy(access = null, tasks = emptyList(), draft = null, unavailable = true)
        }
    }

    private suspend fun linkedTasks(origin: String) =
        api.sessions(origin).filter { it.origin == origin && CodeAlert.session("code?session=${it.id}") != null }

    private suspend fun access(discover: Boolean) = if (discover) api.capabilities() else value.access ?: api.capabilities()

    private fun receive(
        caps: CodeCapabilities,
        tasks: List<CodeSession>,
    ) {
        val offer = suggestion?.takeIf { caps.chatDelegation && caps.canCreate && tasks.none { task -> task.draftId == it.id } }
        val form = value.form?.takeIf { caps.canCreate && (it.draftId == null || it.draftId == offer?.id) }
        if (form == null) pending = null
        val actions = value.actions.takeIf { it == caps.taskTools }.orEmpty()
        value =
            value.copy(
                access = caps,
                tasks = tasks,
                draft = offer,
                form = form,
                unavailable = false,
                actions = actions,
                suggestions = value.suggestions && caps.chatDelegation && caps.canCreate,
            )
    }

    fun retry() {
        scope.launch { refresh(value.origin, suggestion) }
    }

    fun open() {
        value = value.copy(expanded = true)
        if (value.form == null && (value.draft != null || value.tasks.isEmpty())) editNew()
    }

    fun close() {
        if (!value.starting) value = value.copy(expanded = false)
    }

    fun editNew() {
        val caps = value.access ?: return
        if (value.starting || value.origin == null || !caps.canCreate) return
        if (caps.targets.isEmpty()) return
        val offer = value.draft
        val model = caps.model ?: caps.models.singleOrNull()
        edit(ChatCodeForm(offer?.id, offer?.task.orEmpty(), model = model))
    }

    fun edit(form: ChatCodeForm?) {
        if (!value.starting) {
            if (form != value.form) pending = null
            value = value.copy(form = form, error = null)
        }
    }

    fun suggestions(enabled: Boolean) {
        value = value.copy(suggestions = enabled)
    }

    fun actions(
        enabled: Boolean,
        offered: Set<String> = value.access?.taskTools.orEmpty(),
    ) {
        val selected = offered.takeIf { enabled && it == value.access?.taskTools }.orEmpty()
        value = value.copy(actions = selected)
    }

    fun start() {
        val form = value.form ?: return
        val origin = value.origin ?: return
        if (!value.canStart) return
        val command =
            pending ?: CodeCommand.Start(
                form.target,
                form.prompt.trim(),
                model = form.model,
                additionalTargetIds = emptyList(),
                origin = origin,
                draftId = form.draftId,
            )
        pending = command
        val turn = ++generation
        value = value.copy(starting = true, error = null)
        scope.launch {
            try {
                val result = api.submit(command)
                val tasks = linkedTasks(origin)
                ensureActive()
                if (turn != generation) return@launch
                check(tasks.firstOrNull { it.id == result.id }?.matches(form) == true)
                pending = null
                value = value.copy(starting = false, expanded = false, form = null, draft = null, tasks = tasks)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (turn == generation) {
                    value = value.copy(starting = false, error = "Start was not confirmed. Check tasks or retry the same request.")
                    refresh(origin, suggestion)
                }
            }
        }
    }
}

private fun CodeSession.matches(form: ChatCodeForm) = draftId == form.draftId && targetId == form.target
