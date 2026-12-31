package com.gaiaframework.gaia.feature.chats

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.ui.voice.TrackingReviewDialog
import com.gaiaframework.gaia.feature.chats.answers.LocalAnswers
import java.io.File
import java.util.UUID

@Composable
private fun ConversationProviders(
    viewModel: ChatsViewModel,
    state: ChatsUiState,
    linkHandler: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAnswers provides viewModel.answers(state.selectedConversationId)) {
        ConversationSubagents(state, linkHandler) { content() }
    }
}

@Composable
fun ChatsScreen(
    initialRoute: String? = null,
    initialRouteGeneration: Long = 0,
    modifier: Modifier = Modifier,
    navigation: ChatScreenNavigation = ChatScreenNavigation(),
    viewModel: ChatsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ChatBackNavigation(state.showConversationList, navigation.onDetailChanged) { viewModel.onAction(ChatsAction.BackToList) }
    val entryPlayback by viewModel.voiceEntryPlayback.collectAsStateWithLifecycle()
    val voiceSession by viewModel.voiceSessionState.collectAsStateWithLifecycle()
    TrackingReviewDialog(voiceSession, state.selectedConversationId, viewModel.onVoiceControl)
    val voiceReview by viewModel.voiceReviewState.collectAsStateWithLifecycle()
    val historyVisible by viewModel.voiceHistoryVisible.collectAsStateWithLifecycle()
    val voiceIdle = voiceSession.connection in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)
    val canOpenCallHistory = state.selectedConversationId != null && voiceIdle
    var callHistoryVisible by remember(state.selectedConversationId, canOpenCallHistory) { mutableStateOf(false) }
    val context = LocalContext.current
    val externalLinkHandler = remember(context) { { value: String -> context.openExternalLink(value) } }
    val linkHandler = navigation.onOpenLink ?: externalLinkHandler
    val attachments = rememberAttachmentLaunchers(context, state, viewModel::onAction)
    ObserveChatVisibility(viewModel)
    LaunchedEffect(initialRoute, initialRouteGeneration, navigation.deskPrompt) {
        viewModel.onAction(ChatsAction.Initialize(initialRoute, initialRouteGeneration, navigation.deskPrompt))
    }
    LaunchedEffect(state.cameraRequestKey) { if (state.cameraRequestKey > 0) attachments.openCamera() }
    RunInspectionHost(viewModel.inspector, state.selectedConversationId) {
        ConversationPanes(
            showList = state.showConversationList,
            allowSplit = voiceIdle && !state.isSending,
            list = { ConversationListPane(state, viewModel::onAction) },
            modifier = modifier,
        ) {
            Column {
                com.gaiaframework.gaia.core.ui.voice.VoiceEntryPlayback(
                    entryPlayback,
                    canOpenCallHistory,
                    viewModel.stopVoiceEntryPlayback,
                    viewModel.voiceEntryPlaybackEnded,
                )
                ConversationProviders(viewModel, state, linkHandler) {
                    ConversationDetailPane(
                        state,
                        ChatVoicePanelBinding(
                            voiceSession,
                            voiceReview,
                            viewModel.onVoiceControl,
                            viewModel.onVoiceReview,
                            onOpenHistory = if (canOpenCallHistory) ({ callHistoryVisible = true }) else null,
                        ),
                        attachments,
                        linkHandler,
                        viewModel::onAction,
                        navigation.onOpenDesktop,
                        navigation.onOpenIdentity,
                    ) { ChatCode(state, viewModel.code, navigation.code) }
                }
            }
        }
    }
    ConversationDeleteDialog(state, viewModel::onAction)

    if (historyVisible) SavedVoiceHistory(viewModel)
    if (callHistoryVisible) VoiceCallHistoryDialog(viewModel) { callHistoryVisible = false }
}

@Composable
internal fun ConversationPanes(
    showList: Boolean,
    allowSplit: Boolean,
    list: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    detail: @Composable () -> Unit,
) {
    val holder = rememberSaveableStateHolder()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val split = !showList && allowSplit && maxWidth >= 840.dp * scale
        val listWidth = (maxWidth * 0.34f).coerceIn(320.dp * scale, 440.dp * scale)
        Row(Modifier.fillMaxSize()) {
            if (showList || split) {
                Box(if (split) Modifier.width(listWidth) else Modifier.fillMaxSize()) {
                    holder.SaveableStateProvider("list") { list() }
                }
            }
            if (split) VerticalDivider()
            if (!showList) {
                Box(Modifier.weight(1f)) { detail() }
            }
        }
    }
}

@Composable
private fun ObserveChatVisibility(viewModel: ChatsViewModel) {
    val visibilityOwnerId = remember { UUID.randomUUID().toString() }
    LifecycleStartEffect(viewModel, visibilityOwnerId) {
        viewModel.onAction(ChatsAction.ScreenVisibilityChanged(visibilityOwnerId, true))
        onStopOrDispose {
            viewModel.onAction(ChatsAction.ScreenVisibilityChanged(visibilityOwnerId, false))
        }
    }
}

@Composable
private fun ConversationDeleteDialog(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    state.deleteCandidate?.let { conversation ->
        AlertDialog(
            onDismissRequest = { onAction(ChatsAction.DismissDelete) },
            icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.gaia_chats_delete_conversation)) },
            text = { Text(stringResource(R.string.gaia_chats_value_and_its_messages_will_be_permanently_deleted, conversation.title)) },
            confirmButton = {
                TextButton(onClick = {
                    onAction(ChatsAction.ConfirmDelete)
                }) { Text(stringResource(R.string.gaia_chats_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { onAction(ChatsAction.DismissDelete) }) { Text(stringResource(R.string.gaia_chats_cancel)) }
            },
        )
    }
}

@Composable
private fun SavedVoiceHistory(viewModel: ChatsViewModel) {
    val session by viewModel.voiceHistoryState.collectAsStateWithLifecycle()
    val review by viewModel.voiceHistoryReview.collectAsStateWithLifecycle()
    VoiceHistoryDialog(session, review, viewModel.onHistoryReview, viewModel.closeVoiceHistory)
}

private fun Context.openExternalLink(value: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value))) }
}

internal class ChatAttachmentLaunchers(
    val files: ChatFilePicker,
    val openCamera: () -> Unit,
    val openVoice: () -> Unit,
)

private data class PendingCapture(
    val uri: Uri,
    val file: File,
)

@Composable
private fun rememberAttachmentLaunchers(
    context: Context,
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
): ChatAttachmentLaunchers {
    var pendingCapture by remember { mutableStateOf<PendingCapture?>(null) }
    val startVoice = rememberInlineVoiceStart(context, state.selectedConversationId, onAction)
    val files = key(state.selectedConversationId) { rememberChatFilePicker(state, onAction) }
    val camera =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
            val pending = pendingCapture

            if (captured && pending != null) {
                onAction(
                    context.contentResolver.readImage(pending.uri, pending.file.name)
                        ?: ChatsAction.AttachmentError("Choose a smaller image."),
                )
            }
            pending?.file?.delete()
            pendingCapture = null
        }
    val beginCamera = {
        val directory = File(context.cacheDir, "chat_capture").apply { mkdirs() }
        val file = File.createTempFile("gaia-camera-", ".jpg", directory)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        pendingCapture = PendingCapture(uri, file)
        camera.launch(uri)
    }

    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) beginCamera()
        }
    return ChatAttachmentLaunchers(
        files = files,
        openCamera = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                beginCamera()
            } else {
                permission.launch(Manifest.permission.CAMERA)
            }
        },
        openVoice = startVoice,
    )
}

@Composable
private fun rememberInlineVoiceStart(
    context: Context,
    conversationId: String?,
    onAction: (ChatsAction) -> Unit,
): () -> Unit {
    val supportsSubagents = com.gaiaframework.gaia.core.ui.voice.LocalVoiceSubagentInspector.current != null
    var pendingVoiceConversation by remember { mutableStateOf<String?>(null) }
    DisposableEffect(conversationId) { onDispose { pendingVoiceConversation = null } }
    val microphonePermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val acceptedConversation = pendingVoiceConversation
            pendingVoiceConversation = null

            if (granted &&
                acceptedConversation != null &&
                acceptedConversation == conversationId
            ) {
                onAction(ChatsAction.StartInlineVoice(supportsSubagents))
            }
        }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            onAction(ChatsAction.StartInlineVoice(supportsSubagents))
        } else {
            pendingVoiceConversation = conversationId
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

@Composable
private fun ChatBackNavigation(
    showList: Boolean,
    onDetailChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val detailChanged by rememberUpdatedState(onDetailChanged)
    LaunchedEffect(showList) { detailChanged(!showList) }
    BackHandler(enabled = !showList, onBack = onBack)
}
