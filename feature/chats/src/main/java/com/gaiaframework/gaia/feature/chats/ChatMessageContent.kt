package com.gaiaframework.gaia.feature.chats

import android.util.Base64
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ImageResultProjection
import com.gaiaframework.gaia.core.model.PresentationTool
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunContentReconciliation
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.model.generatedMusicIds
import com.gaiaframework.gaia.core.model.generatedVideoIds
import com.gaiaframework.gaia.core.ui.ChatAudioAttachment
import com.gaiaframework.gaia.core.ui.ChatVideoAttachment
import com.gaiaframework.gaia.core.ui.ConversationSources
import com.gaiaframework.gaia.core.ui.GaiaCopyButton
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.GaiaMarkdown
import com.gaiaframework.gaia.core.ui.GeneratedMusicCard
import com.gaiaframework.gaia.core.ui.GeneratedVideoCard
import com.gaiaframework.gaia.core.ui.InlineProgressText
import com.gaiaframework.gaia.core.ui.LocalGeneratedImageTools
import com.gaiaframework.gaia.core.ui.MessageSourcesMenu
import com.gaiaframework.gaia.core.ui.ReasoningDetails
import com.gaiaframework.gaia.core.ui.SavedImageCard
import com.gaiaframework.gaia.core.ui.ToolInvocationDetails
import com.gaiaframework.gaia.feature.chats.answers.AnswerAt

@Composable
internal fun ChatMessageCard(
    message: ConversationMessage,
    settings: ChatsUiState,
    onOpenLink: (String) -> Unit,
    onAction: (ChatsAction) -> Unit,
    subagents: SubagentsViewModel? = null,
) {
    val isUser = message.role == "user"
    GaiaCard(
        modifier = Modifier.fillMaxWidth().then(messageTiming(message, settings)),
        colors =
            CardDefaults.cardColors(
                containerColor = chatMessageSurfaceColor(isUser),
            ),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (isUser) "You" else message.name ?: "GAIA", style = MaterialTheme.typography.labelLarge)
            VoiceMessageHistoryLink(message, onAction)
            ChatIntegrationFiles(if (message.role == "assistant") message.content else emptyList(), onOpenLink) { open ->
                MessageContentItems(
                    message.content,
                    settings,
                    open,
                    if (isUser) {
                        null
                    } else {
                        { image ->
                            onAction(ChatsAction.UseImageForEdit(image))
                        }
                    },
                    message.id,
                )
            }
            MessageSubagentActivity(message, settings, onOpenLink, subagents)
            if (!isUser && settings.fresh == false && message.conversationSources.isNotEmpty()) {
                ConversationSources(message.conversationSources) { onAction(ChatsAction.Preview(it, message.id)) }
            }
            MessageActions(message, settings.speakingMessageId == message.id, onOpenLink, onAction, settings.inspectionRunId(message))
        }
    }
}

@Composable
private fun MessageSubagentActivity(
    message: ConversationMessage,
    state: ChatsUiState,
    onOpenLink: (String) -> Unit,
    model: SubagentsViewModel?,
) {
    val parent = state.subagentParent(message) ?: return
    val conversation = state.selectedConversationId ?: return
    SubagentsLauncher(
        conversation,
        parent,
        onOpenLink,
        viewModel = model,
        displayState = state,
        observeWhenClosed = parent == (state.presentationRunId ?: state.activeRunId),
    )
}

internal fun ChatsUiState.subagentParent(message: ConversationMessage): String? {
    if (message.role != "assistant") return null
    val current = presentationRunId ?: activeRunId
    val liveMessage = message.id == resultMessageId || message.id == "run:$current"
    return message.runId ?: subagentParentByResult[message.id] ?: current.takeIf { liveMessage }
}

@Composable
private fun MessageActions(
    message: ConversationMessage,
    speaking: Boolean,
    onOpenLink: (String) -> Unit,
    onAction: (ChatsAction) -> Unit,
    runId: String?,
) {
    val text = message.copyableText()

    val canInspect = runId != null && LocalInspector.current != null
    if (text.isBlank() && message.webSources?.entries.isNullOrEmpty() && !canInspect) return

    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (text.isNotBlank()) GaiaCopyButton(text)
        if (message.role != "user") {
            if (text.isNotBlank()) MessageSpeechAction(message, speaking, onAction)
            MessageSourcesMenu(message.webSources, onOpenLink)
            InspectAction(runId)
        }
    }
}

@Composable
private fun MessageSpeechAction(
    message: ConversationMessage,
    speaking: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    GaiaIconButton(
        label = stringResource(message.audioActionLabel(speaking)),
        icon = if (speaking) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
        onClick = { onAction(if (speaking) ChatsAction.StopSpeech else ChatsAction.SpeakMessage(message.id)) },
    )
}

@Composable
private fun VoiceMessageHistoryLink(
    message: ConversationMessage,
    onAction: (ChatsAction) -> Unit,
) {
    if (message.voice?.kind ==
        "task_result"
    ) {
        Text(stringResource(R.string.gaia_chats_task_result), style = MaterialTheme.typography.labelMedium)
    }
    message.voice?.let { voice ->
        TextButton(onClick = { onAction(ChatsAction.ReviewVoiceSession(voice.sessionId)) }) {
            Icon(Icons.Outlined.History, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.gaia_chats_call_details))
        }
    }
}

@Composable
internal fun StreamingMessageCard(
    state: ChatsUiState,
    onOpenLink: (String) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.gaia_chats_gaia), style = MaterialTheme.typography.labelLarge)
            ChatIntegrationFiles(state.streamedContent, onOpenLink) { open -> MessageContentItems(state.streamedContent, state, open) }
            MessageSourcesMenu(state.streamedWebSources, onOpenLink)
            if (state.showReasoning && state.reasoning.isNotBlank()) {
                key(state.selectedConversationId, state.presentationRunId ?: state.activeRunId) {
                    ReasoningDetails(state.reasoning, onOpenLink)
                }
            }

            if (state.isSending) Text(stringResource(R.string.gaia_chats_responding), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun MessageContentItems(
    content: List<RunContent>,
    settings: ChatsUiState,
    onOpenLink: (String) -> Unit,
    onUseForEdit: ((SavedImageReference) -> Unit)? = null,
    messageId: String? = null,
) {
    content.forEachIndexed { index, item ->
        key(RunContentReconciliation.identity(item) ?: "${item.type}:$index") {
            when {
                item.type in TEXT_CONTENT_TYPES -> TextualContentItem(item, settings, onOpenLink)
                messageId != null && PresentationTool.completed(item) -> AnswerAt(messageId, index)
                item.type == "tool_invocation" -> ToolContentItem(item, settings.showToolInvocations, onUseForEdit)
                item.type in MEDIA_CONTENT_TYPES -> MediaContentItem(item, onOpenLink, onUseForEdit)
                else -> PlainContentItem(item)
            }
        }
    }
}

@Composable
private fun TextualContentItem(
    item: RunContent,
    settings: ChatsUiState,
    onOpenLink: (String) -> Unit,
) {
    when (item.type) {
        "text" -> item.text?.takeIf(String::isNotBlank)?.let { GaiaMarkdown(it, onOpenLink = onOpenLink) }
        "reasoning_text" -> if (settings.showReasoning) item.text?.let { ReasoningDetails(it, onOpenLink) }
        "intermediate_text" ->
            if (item.contentItemId?.startsWith("subagent_update_") == true) {
                InlineProgressText(item.text, stringResource(R.string.gaia_chats_progress), onOpenLink)
            } else if (settings.showIntermediateMessages) {
                LabeledText(
                    stringResource(R.string.gaia_chats_progress),
                    item.text,
                    onOpenLink,
                )
            }
    }
}

@Composable
private fun ToolContentItem(
    item: RunContent,
    visible: Boolean,
    onUseForEdit: ((SavedImageReference) -> Unit)?,
) {
    if (visible) ToolInvocationDetails(item)

    item.generatedMusicIds().forEach { mediaId -> key(mediaId) { GeneratedMusicCard(mediaId) } }
    item.generatedVideoIds().forEach { mediaId -> key(mediaId) { GeneratedVideoCard(mediaId) } }
    val images = ImageResultProjection.images(item)

    if (images.isNotEmpty()) {
        Text(ImageResultProjection.heading(item).orEmpty(), style = MaterialTheme.typography.titleSmall)
        images.forEach { image ->
            key(image.mediaId) {
                SavedImageCard(image, onUseForEdit = onUseForEdit?.let { { it(image) } })
                LocalGeneratedImageTools.current(image)
            }
        }
    }
}

@Composable
private fun MediaContentItem(
    item: RunContent,
    onOpenLink: (String) -> Unit,
    onUseForEdit: ((SavedImageReference) -> Unit)?,
) {
    when (item.type) {
        "image" -> {
            val reference = ImageResultProjection.reference(item)

            if (reference !=
                null
            ) {
                SavedImageCard(reference, onUseForEdit = onUseForEdit?.let { { it(reference) } }, showActions = onUseForEdit != null)
            } else {
                item.url?.let { ChatImage(it, onOpenLink) }
            }
        }
        "audio" -> ChatAudioAttachment(item.mediaId, item.url)
        "video" -> ChatVideoAttachment(item.mediaId, item.url)
        else -> MediaLink(item.fileName ?: "Open file", item.url, onOpenLink)
    }
}

@Composable
private fun PlainContentItem(item: RunContent) {
    item.text?.takeIf(String::isNotBlank)?.let { Text(it) }
}

@Composable
private fun LabeledText(
    label: String,
    value: String?,
    onOpenLink: (String) -> Unit,
) {
    value?.takeIf(String::isNotBlank)?.let {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            GaiaMarkdown(it, style = MaterialTheme.typography.bodySmall, onOpenLink = onOpenLink)
        }
    }
}

@Composable
private fun ChatImage(
    value: String,
    onOpenLink: (String) -> Unit,
) {
    val model = imageModel(value)
    AsyncImage(
        model =
            coil3.request.ImageRequest
                .Builder(
                    LocalContext.current,
                ).data(model)
                .diskCachePolicy(coil3.request.CachePolicy.DISABLED)
                .memoryCachePolicy(coil3.request.CachePolicy.DISABLED)
                .build(),
        contentDescription = "Conversation image",
        contentScale = ContentScale.Fit,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 440.dp)
                .clickable(enabled = value.startsWith("https://")) {
                    onOpenLink(value)
                },
    )
}

@Composable
private fun MediaLink(
    label: String,
    url: String?,
    onOpenLink: (String) -> Unit,
) {
    if (url == null) return
    TextButton(onClick = { onOpenLink(url) }) { Text(label) }
}

private fun imageModel(value: String): Any =
    if (value.startsWith("https://") || value.startsWith("content://")) {
        value
    } else {
        runCatching { Base64.decode(value.substringAfter("base64,", value), Base64.DEFAULT) }.getOrDefault(value)
    }

private val TEXT_CONTENT_TYPES = setOf("text", "reasoning_text", "intermediate_text")
private val MEDIA_CONTENT_TYPES = setOf("image", "audio", "video", "document", "file")
