package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeSession
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.codeTaskText
import kotlinx.coroutines.delay

private const val REVIEW_TASK_LABEL = "Review coding task"

@Composable
internal fun ChatCode(
    chat: ChatsUiState,
    controller: ChatCodeController?,
    navigation: ChatCodeNavigation?,
) {
    if (!chat.personalChat || controller == null || navigation == null) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val origin = chat.selectedConversationId
    val draft = chat.codeDraft()
    val state by controller.state.collectAsStateWithLifecycle()
    val interval = state.pollInterval(chat.activeRunId != null || chat.isSending)
    LaunchedEffect(controller, lifecycle, origin, draft, chat.activeRunId, chat.messages.lastOrNull()?.id, interval) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            controller.refresh(origin, draft)
            while (origin != null &&
                controller.state.value.access
                    ?.supported != false
            ) {
                delay(interval)
                controller.refresh(origin, draft, discover = false)
            }
        }
    }
    if (!state.visibleIn(origin)) return
    CodeShortcut(state, controller::open, navigation.openCode)
    if (state.expanded) {
        CodeSheet(chat, state, controller, navigation) { id ->
            controller.close()
            navigation.openCode(id)
        }
    }
}

private val CodeSession.progress: String
    get() =
        when {
            approval != null && question != null -> "Approval and reply needed"
            approval != null -> "Approval needed"
            question != null -> "Question for you"
            state == "review" -> "Ready for review"
            state == "blocked" -> "Needs attention"
            state == "stopped" -> "Stopped"
            else -> state.replaceFirstChar(Char::titlecase)
        }

@Composable
private fun CodeShortcut(
    state: ChatCodeState,
    open: () -> Unit,
    openCode: (String?) -> Unit,
) {
    val draft = state.draft
    val task = state.current.takeIf { draft == null }
    if (task == null && draft == null) {
        TextButton(onClick = open, modifier = Modifier.padding(start = 8.dp)) {
            Icon(Icons.Outlined.Code, null, Modifier.size(20.dp))
            Text(state.shortcutLabel, Modifier.padding(start = 8.dp))
        }
        return
    }
    GaiaCard(open, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp).semantics {
                liveRegion =
                    LiveRegionMode.Polite
            },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CodeIndicator(task)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val label = task?.progress ?: REVIEW_TASK_LABEL
                    Text("Code · $label", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    if (task != null) {
                        val more = state.tasks.size - 1
                        CodeCaption(if (more > 0) "+$more more" else task.repository, singleLine = true)
                    }
                }
                Text(
                    codeTaskText(draft?.task ?: task?.title.orEmpty()),
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (task != null) {
                IconButton(onClick = { openCode(task.id) }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Open task in Code")
                }
            } else {
                Icon(Icons.Outlined.ExpandLess, null, Modifier.padding(end = 8.dp))
            }
        }
    }
}

private val ChatCodeState.shortcutLabel: String
    get() =
        when {
            access?.supported != true -> "GAIA Code"
            managing && access.chatTaskPolicy == "automatic" -> "Code tasks on · Automatic"
            managing -> "Code tasks on"
            suggestions -> "Code suggestions on"
            else -> "Delegate to Code"
        }

@Composable
private fun CodeIndicator(task: CodeSession?) {
    val colors = MaterialTheme.colorScheme
    val alert = task?.state in setOf("failed", "blocked") || task?.approval != null || task?.question != null
    val tint = if (alert) colors.error else colors.primary
    Surface(color = tint.copy(alpha = 0.1f), contentColor = tint, shape = CircleShape) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            when {
                alert -> Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(20.dp))
                task?.active == true -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                task?.state == "review" -> Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp))
                else -> Icon(Icons.Outlined.Code, null, Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodeSheet(
    chat: ChatsUiState,
    state: ChatCodeState,
    controller: ChatCodeController,
    navigation: ChatCodeNavigation,
    openCode: (String?) -> Unit,
) {
    var selected by remember(state.origin) { mutableStateOf<String?>(null) }
    val linked = state.tasks.singleOrNull { it.id == selected }
    val panel = navigation.taskPanel
    val origin = state.origin
    ModalBottomSheet(
        onDismissRequest = controller::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        if (linked != null && panel != null && origin != null) {
            panel(origin, linked.id) {
                selected = null
                controller.retry()
            }
            return@ModalBottomSheet
        }
        Column(
            modifier =
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetHeader(state, controller)
            if (state.form != null) CodeOptions(state, controller)
            LinkedTasks(state, controller, navigation) { id ->
                if (panel == null) openCode(id) else selected = id
            }
            if (state.form == null) CodeOptions(state, controller)
            state.access?.takeIf { it.supported }?.let {
                ChatToolOptions(chat, state, it, controller)
                HorizontalDivider()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ openCode(null) }, enabled = !state.starting) { Text("Open Code") }
                    TextButton(navigation.manageGithub, enabled = !state.starting) { Text("Manage GitHub") }
                }
            }
        }
    }
}

@Composable
private fun LinkedTasks(
    state: ChatCodeState,
    controller: ChatCodeController,
    navigation: ChatCodeNavigation,
    inspect: (String?) -> Unit,
) {
    if (state.tasks.isEmpty()) return
    ChatTasks(state, inspect)
    val current = state.current ?: return
    val access = state.access ?: return
    if (!state.starting) navigation.companion(current.id, controller.binding, access)
}

@Composable
private fun SheetHeader(
    state: ChatCodeState,
    controller: ChatCodeController,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val title =
            when {
                state.form == null -> "GAIA Code"
                state.form.draftId != null -> REVIEW_TASK_LABEL
                else -> "New coding task"
            }
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        IconButton(onClick = controller::retry, enabled = !state.starting) { Icon(Icons.Outlined.Refresh, "Refresh Code") }
        IconButton(onClick = controller::close, enabled = !state.starting) { Icon(Icons.Outlined.Close, "Close Code") }
    }
}

@Composable
private fun ChatTasks(
    state: ChatCodeState,
    openCode: (String?) -> Unit,
) {
    Text("Tasks in this chat", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    state.tasks.sortedByDescending { it.active }.forEach { task ->
        GaiaCard(onClick = { if (!state.starting) openCode(task.id) }, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                CodeIndicator(task)
                Column(Modifier.weight(1f)) {
                    Text(
                        codeTaskText(task.title),
                        maxLines = 2,
                        style = MaterialTheme.typography.titleSmall,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CodeCaption("${task.progress} · ${task.repository} · ${task.host}")
                    Text(
                        if (task.state == "review") "Review changes" else "View task",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Open ${task.title}")
            }
        }
    }
}

@Composable
private fun CodeOptions(
    state: ChatCodeState,
    controller: ChatCodeController,
) {
    val caps = state.access
    when {
        state.unavailable -> Text("Couldn’t load Code. Check your connection and refresh.")
        caps?.supported != true -> Text("Code is unavailable for this account. Ask the server administrator to enable GAIA Code.")
        !caps.canCreate -> CodeCaption("This account cannot start tasks. Ask the server administrator for access.")
        caps.targets.isEmpty() ->
            Text("No repositories available. Check your linked GitHub installation or ask for access to a Code workspace.")
        state.origin == null -> FirstMessageHelp(caps)
        state.form != null -> CodeEditor(caps, state, state.form, controller)
        else ->
            FilledTonalButton(controller::editNew) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Text(state.actionLabel, Modifier.padding(start = 6.dp))
            }
    }
}

@Composable
private fun FirstMessageHelp(caps: CodeCapabilities) {
    if (caps.chatTasks) {
        CodeCaption("With task management on, name a repository and describe the change in your first message.")
    }
    CodeCaption("To start a task manually, send a message first or open Code.")
}

private val ChatCodeState.actionLabel get() = if (draft == null) "New coding task" else REVIEW_TASK_LABEL

@Composable
private fun CodeEditor(
    caps: CodeCapabilities,
    state: ChatCodeState,
    form: ChatCodeForm,
    controller: ChatCodeController,
) {
    val enabled = !state.starting
    OutlinedTextField(
        value = form.prompt,
        onValueChange = { controller.edit(form.copy(prompt = it)) },
        label = { Text("Task instructions") },
        minLines = 2,
        maxLines = 5,
        isError = form.prompt.length > 4000,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
    GaiaChoicePicker(
        "Repository",
        form.target,
        caps.targets.map { GaiaChoice(it.id, it.name, "${it.host} · ${it.branch}") },
        enabled,
    ) { controller.edit(form.copy(target = it)) }
    caps.targets.singleOrNull { it.id == form.target }?.let { CodeCaption("${it.host} · ${it.branch}") }
    val models = (caps.models + listOfNotNull(caps.model)).distinct()
    if (models.isNotEmpty()) {
        GaiaChoicePicker("Code model", form.model.orEmpty(), models.map { GaiaChoice(it, it) }, enabled) {
            controller.edit(form.copy(model = it))
        }
    }
    CodeCaption("Code receives these instructions and a link to this chat. The transcript stays here.")
    if (form.prompt.length > 4000) Text("Shorten the instructions to 4,000 characters.", color = MaterialTheme.colorScheme.error)
    state.error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
    Button(controller::start, enabled = state.canStart, modifier = Modifier.fillMaxWidth()) {
        val label =
            when {
                state.starting -> "Starting…"
                state.error != null -> "Retry start"
                else -> "Start task"
            }
        Text(label)
    }
}

@Composable
internal fun CodeCaption(
    text: String,
    singleLine: Boolean = false,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
    )
}
