package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import com.gaiaframework.gaia.core.model.computers.ComputerInventory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ComputerTarget(
    val conversationId: String?,
    val computerId: String?,
    val workspaceId: String? = null,
)

/** Lets a host without Hilt, such as an instrumented test, supply the composer's Computer picker. */
val LocalComputerPicker = staticCompositionLocalOf<ComputerPickerViewModel?> { null }

@HiltViewModel
class ComputerPickerViewModel
    @Inject
    constructor(
        private val repository: ComputerRepository,
    ) : ViewModel() {
        var inventory by mutableStateOf<ComputerInventory?>(null)
            private set
        var busy by mutableStateOf(false)
            private set
        var error by mutableStateOf(false)
            private set
        private var openedFor: String? = null

        fun open(conversation: String?) =
            runRequest {
                openedFor = conversation
                inventory = null
                inventory = repository.list(conversation)
            }

        fun restoreSelection(conversation: String?) {
            if (conversation == null) return
            runRequest(showError = false) {
                inventory = repository.list(conversation)
                openedFor = conversation
            }
        }

        fun selectedComputerId(
            conversation: String?,
            current: ComputerTarget?,
        ): String? {
            val target = current?.takeIf { it.conversationId == conversation }
            return if (target != null) target.computerId else inventory?.conversationComputerId
        }

        fun selectionLabel(selected: String?): String {
            val computer = inventory?.computers?.firstOrNull { it.id == selected }
            return computer?.name ?: if (selected == null) "Computer" else "Computer selected"
        }

        fun more(conversation: String?) =
            runRequest {
                val existing = inventory ?: return@runRequest
                val next = existing.nextCursor ?: return@runRequest
                if (openedFor != conversation) return@runRequest

                val page = repository.list(conversation, next)
                inventory = page.copy(computers = (existing.computers + page.computers).distinctBy { it.id })
            }

        fun select(
            conversation: String?,
            id: String?,
            selected: (ComputerTarget) -> Unit,
        ) = runRequest {
            if (conversation != openedFor) return@runRequest
            if (conversation != null) repository.setPreference(id, conversation)
            selected(ComputerTarget(conversation, id))
        }

        fun findDesktop(
            conversation: String,
            computerId: String?,
            onFound: (String) -> Unit,
        ) = runRequest {
            val desktop = lookupDesktop(conversation, computerId)
            if (desktop == null) noDesktop = true else onFound(desktop)
        }

        private suspend fun lookupDesktop(
            conversation: String,
            computerId: String?,
        ): String? {
            var page = repository.list(conversation)
            val preferred = computerId ?: page.conversationComputerId ?: page.defaultComputerId
            val checked = mutableSetOf<String>()
            val cursors = mutableSetOf<String>()
            while (true) {
                val ids = listOfNotNull(preferred) + page.computers.map { it.id }
                val desktop = ids.filter(checked::add).firstNotNullOfOrNull { liveDesktopOnComputer(conversation, it) }
                if (desktop != null) return desktop

                val next = page.nextCursor?.takeIf(cursors::add) ?: return null
                page = repository.list(conversation, next)
            }
        }

        private suspend fun liveDesktopOnComputer(
            conversation: String,
            computer: String,
        ): String? {
            val seen = mutableSetOf<String>()
            var cursor: String? = null
            do {
                val page = repository.workspaces(computer, cursor)
                val workspace = page.workspaces.firstOrNull { it.conversationId == conversation && it.canOpenDesktop }
                if (workspace != null) return workspace.id
                cursor = page.nextCursor
            } while (cursor != null && seen.add(cursor))
            return null
        }

        var noDesktop by mutableStateOf(false)
            private set

        fun clearNotice() {
            error = false
            noDesktop = false
        }

        private fun runRequest(
            showError: Boolean = true,
            block: suspend () -> Unit,
        ) {
            if (busy) return
            busy = true
            error = false
            noDesktop = false
            viewModelScope.launch {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = showError
                } finally {
                    busy = false
                }
            }
        }
    }

@Composable
internal fun ComputerPicker(
    state: ChatsUiState,
    onSelected: (ComputerTarget) -> Unit,
    onOpenDesktop: ((String) -> Unit)?,
    composer: @Composable (choose: (() -> Unit)?, desktop: (() -> Unit)?) -> Unit,
) {
    val conversation = state.selectedConversationId
    val current = state.computerTarget
    val enabled = !state.isSending
    key(conversation) {
        val picker =
            LocalComputerPicker.current
                ?: hiltViewModel<ComputerPickerViewModel>(key = "computer-picker:${conversation.orEmpty()}")
        var open by remember { mutableStateOf(false) }
        val selected = picker.selectedComputerId(conversation, current)
        LaunchedEffect(conversation) { picker.restoreSelection(conversation) }
        val choose = {
            open = true
            picker.open(conversation)
        }
        if (selected != null) {
            AssistChip(
                onClick = choose,
                enabled = enabled && !picker.busy,
                label = {
                    Text(
                        picker.selectionLabel(selected),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(painterResource(R.drawable.ic_composer_computer), contentDescription = null) },
            )
        }
        composer(
            choose.takeIf { enabled && !picker.busy },
            if (conversation != null && onOpenDesktop != null && !picker.busy) {
                { picker.findDesktop(conversation, selected, onOpenDesktop) }
            } else {
                null
            },
        )
        if (open) {
            ComputerPickerDialog(picker, conversation, current, onSelected) { open = false }
        } else {
            ComputerNotice(picker)
        }
    }
}

@Composable
private fun ComputerNotice(picker: ComputerPickerViewModel) {
    if (picker.noDesktop || picker.error) {
        AlertDialog(
            onDismissRequest = picker::clearNotice,
            title = { Text(if (picker.noDesktop) "No live desktop in this chat" else "Could not open the desktop") },
            confirmButton = { TextButton(onClick = picker::clearNotice) { Text("OK") } },
        )
    }
}

@Composable
private fun ComputerPickerDialog(
    picker: ComputerPickerViewModel,
    conversation: String?,
    current: ComputerTarget?,
    onSelected: (ComputerTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Run tools on") },
        text = {
            Column(Modifier.heightIn(max = 350.dp).verticalScroll(rememberScrollState()).selectableGroup()) {
                if (picker.error) Text("Could not load or save the Computer selection.")
                if (picker.busy) CircularProgressIndicator()
                picker.inventory?.let { page ->
                    val selected = current?.takeIf { it.conversationId == conversation }
                    val selectedId = if (selected == null) page.conversationComputerId else selected.computerId
                    ComputerChoices(page, selectedId, !picker.busy) { id ->
                        picker.select(conversation, id) {
                            onSelected(it)
                            onDismiss()
                        }
                    }
                    if (page.nextCursor != null) {
                        TextButton(enabled = !picker.busy, onClick = { picker.more(conversation) }) { Text("Load more Computers") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun ComputerChoices(
    page: ComputerInventory,
    selectedId: String?,
    enabled: Boolean,
    choose: (String?) -> Unit,
) {
    val accountDefault = page.computers.firstOrNull { it.id == page.defaultComputerId }
    ComputerChoice(
        if (page.defaultComputerId == null) "Installation default" else "Account default",
        accountDefault?.name,
        selected = selectedId == null,
        enabled = enabled,
    ) { choose(null) }
    page.computers.filter { it.selectable }.forEach { computer ->
        val capacity =
            computer.resources?.let {
                val cpu = (it.workspaceCpuMillis / 1000.0).toString().removeSuffix(".0")
                val memory = it.workspaceMemoryBytes / (1024 * 1024)
                "$cpu vCPU · $memory MiB per workspace"
            }
        ComputerChoice(computer.name, capacity, computer.id == selectedId, enabled) { choose(computer.id) }
    }
}

@Composable
private fun ComputerChoice(
    name: String,
    detail: String?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(name) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        modifier =
            Modifier.fillMaxWidth().selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    )
}
