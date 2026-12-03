package com.gaiaframework.gaia.feature.prompts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.PromptRepository
import com.gaiaframework.gaia.core.model.Prompt
import com.gaiaframework.gaia.core.model.PromptTemplateSyntax
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PromptDraft(
    val id: String? = null,
    val name: String = "",
    val description: String = "",
    val template: String = "",
)

data class PromptsUiState(
    val items: List<Prompt> = emptyList(),
    val selected: Prompt? = null,
    val draft: PromptDraft? = null,
    val fillValues: Map<String, String>? = null,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val chatPrompt: String? = null,
    val query: String = "",
) {
    val filteredItems: List<Prompt>
        get() {
            val term = query.trim()
            return items.filter { prompt ->
                prompt.name.contains(term, ignoreCase = true) ||
                    prompt.description.orEmpty().contains(term, ignoreCase = true) ||
                    prompt.variables.any { it.contains(term, ignoreCase = true) }
            }
        }
}

sealed interface PromptsAction {
    data object Refresh : PromptsAction

    data class Search(
        val query: String,
    ) : PromptsAction

    data class Select(
        val prompt: Prompt,
    ) : PromptsAction

    data object New : PromptsAction

    data class Edit(
        val prompt: Prompt,
    ) : PromptsAction

    data class UpdateDraft(
        val draft: PromptDraft,
    ) : PromptsAction

    data object Save : PromptsAction

    data class Delete(
        val id: String,
    ) : PromptsAction

    data class Fill(
        val prompt: Prompt,
    ) : PromptsAction

    data class SetVariable(
        val name: String,
        val value: String,
    ) : PromptsAction

    data object Run : PromptsAction

    data object Close : PromptsAction

    data object ConsumeChatLaunch : PromptsAction
}

@HiltViewModel
class PromptsViewModel
    @Inject
    constructor(
        private val repository: PromptRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(PromptsUiState())
        private var listGeneration = 0L
        val state = mutableState.asStateFlow()

        init {
            refresh()
        }

        fun onAction(action: PromptsAction) {
            when (action) {
                PromptsAction.Refresh -> refresh()
                is PromptsAction.Search -> mutableState.update { it.copy(query = action.query) }
                is PromptsAction.Select,
                PromptsAction.New,
                is PromptsAction.Edit,
                PromptsAction.Close,
                -> navigate(action)
                is PromptsAction.UpdateDraft -> mutableState.update { it.copy(draft = action.draft) }
                PromptsAction.Save -> save()
                is PromptsAction.Delete -> delete(action.id)
                is PromptsAction.Fill,
                is PromptsAction.SetVariable,
                PromptsAction.Run,
                -> fill(action)
                PromptsAction.ConsumeChatLaunch -> mutableState.update { it.copy(chatPrompt = null) }
            }
        }

        private fun navigate(action: PromptsAction) {
            mutableState.update { state ->
                when (action) {
                    is PromptsAction.Select -> state.copy(selected = action.prompt)
                    PromptsAction.New -> state.copy(draft = PromptDraft(), selected = null)
                    is PromptsAction.Edit -> state.copy(draft = action.prompt.toDraft(), selected = null)
                    PromptsAction.Close -> state.copy(selected = null, draft = null, fillValues = null)
                    else -> state
                }
            }
        }

        private fun fill(action: PromptsAction) {
            when (action) {
                is PromptsAction.Fill -> beginFill(action.prompt)
                is PromptsAction.SetVariable -> setVariable(action.name, action.value)
                PromptsAction.Run -> runPrompt()
                else -> error("Unexpected prompt fill action: $action")
            }
        }

        private fun refresh() {
            if (state.value.busy) return
            val generation = ++listGeneration
            mutableState.update { it.copy(loading = true, error = null) }
            viewModelScope.launch {
                runCatching { repository.prompts() }
                    .onSuccess { prompts ->
                        if (generation == listGeneration) mutableState.update { it.copy(items = prompts, loading = false) }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        if (generation == listGeneration) showError(error)
                    }
            }
        }

        private fun save() {
            if (state.value.busy) return
            val draft = mutableState.value.draft ?: return
            val validation = validate(draft)
            if (validation != null) {
                mutableState.update { it.copy(error = validation) }
                return
            }
            listGeneration++
            mutableState.update { it.copy(busy = true, loading = false, error = null) }
            viewModelScope.launch {
                runCatching {
                    repository.save(draft.id, draft.name.trim(), draft.description.trim(), draft.template)
                }.onSuccess { prompt ->
                    mutableState.update { state ->
                        val items =
                            if (state.items.any { it.id == prompt.id }) {
                                state.items.map { if (it.id == prompt.id) prompt else it }
                            } else {
                                state.items + prompt
                            }
                        state.copy(items = items, selected = prompt, draft = null, busy = false)
                    }
                    refresh()
                }.onFailure(::showError)
            }
        }

        private fun delete(id: String) {
            if (state.value.busy) return
            listGeneration++
            mutableState.update { it.copy(busy = true, loading = false, error = null) }
            viewModelScope.launch {
                runCatching { repository.delete(id) }
                    .onSuccess {
                        mutableState.update {
                            it.copy(
                                items =
                                    it.items.filterNot { prompt ->
                                        prompt.id == id
                                    },
                                selected = null,
                                fillValues = null,
                                busy = false,
                            )
                        }
                        refresh()
                    }.onFailure(::showError)
            }
        }

        private fun beginFill(prompt: Prompt) {
            mutableState.update { state ->
                state.copy(selected = prompt, fillValues = prompt.variables.associateWith { "" })
            }
        }

        private fun setVariable(
            name: String,
            value: String,
        ) {
            mutableState.update { state -> state.copy(fillValues = state.fillValues.orEmpty() + (name to value)) }
        }

        private fun runPrompt() {
            val state = mutableState.value
            val prompt = state.selected ?: return
            val values = state.fillValues.orEmpty()
            val missing = prompt.variables.firstOrNull { values[it].isNullOrBlank() }
            if (missing != null) {
                mutableState.update { it.copy(error = "Enter a value for $missing.") }
                return
            }
            val filled = PromptTemplateSyntax.render(prompt.template.orEmpty(), values)
            mutableState.update { it.copy(chatPrompt = filled, error = null) }
        }

        private fun validate(draft: PromptDraft): String? {
            if (draft.name.isBlank()) return "Prompt name is required."
            if (draft.template.isBlank()) return "Prompt template is required."
            val invalid = PromptTemplateSyntax.firstInvalidVariableName(draft.template)
            return invalid?.let { "Variable names must use lowercase letters, digits, and underscores." }
        }

        private fun showError(error: Throwable) {
            if (error is CancellationException) throw error
            mutableState.update {
                it.copy(loading = false, busy = false, error = error.message ?: "Prompts are temporarily unavailable.")
            }
        }

        private fun Prompt.toDraft(): PromptDraft = PromptDraft(id, name, description.orEmpty(), template.orEmpty())
    }
