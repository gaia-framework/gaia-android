package com.gaiaframework.gaia.feature.chats

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID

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
    val voiceReview by viewModel.voiceReviewState.collectAsStateWithLifecycle()
    val historyVisible by viewModel.voiceHistoryVisible.collectAsStateWithLifecycle()
    val canOpenCallHistory =
        state.selectedConversationId != null &&
            voiceSession.connection in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)
    var callHistoryVisible by remember(state.selectedConversationId, canOpenCallHistory) { mutableStateOf(false) }
    val context = LocalContext.current
    val externalLinkHandler = remember(context) { { value: String -> context.openExternalLink(value) } }
    val linkHandler = navigation.onOpenLink ?: externalLinkHandler
    val attachments = rememberAttachmentLaunchers(context, state.selectedConversationId, viewModel::onAction)
    ObserveChatVisibility(viewModel)
    LaunchedEffect(initialRoute, initialRouteGeneration) {
        viewModel.onAction(ChatsAction.Initialize(initialRoute, initialRouteGeneration))
    }
    LaunchedEffect(state.cameraRequestKey) {
        if (state.cameraRequestKey > 0) attachments.openCamera()
    }
    ConversationPanes(
        showList = state.showConversationList,
        allowSplit = voiceSession.connection in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED) && !state.isSending,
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
            ConversationSubagents(state, linkHandler) {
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
                )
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
    val openPicker: () -> Unit,
    val openCamera: () -> Unit,
    val openVoice: () -> Unit,
    val openVideo: () -> Unit = {},
)

private data class PendingCapture(
    val uri: Uri,
    val file: File,
)

@Composable
private fun rememberAttachmentLaunchers(
    context: Context,
    conversationId: String?,
    onAction: (ChatsAction) -> Unit,
): ChatAttachmentLaunchers {
    var pendingCapture by remember { mutableStateOf<PendingCapture?>(null) }
    val startVoice = rememberInlineVoiceStart(context, conversationId, onAction)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_ATTACHMENTS)) { uris ->
            uris.forEach { uri -> context.readImage(uri)?.let(onAction) }
        }
    val scope = rememberCoroutineScope()
    val videoPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    onAction(withContext(Dispatchers.IO) { context.readVideo(uri) })
                }
            }
        }
    val camera =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
            val pending = pendingCapture

            if (captured && pending != null) context.readImage(pending.uri, pending.file.name)?.let(onAction)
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
        openPicker = {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        openCamera = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                beginCamera()
            } else {
                permission.launch(Manifest.permission.CAMERA)
            }
        },
        openVoice = startVoice,
        openVideo = { videoPicker.launch(arrayOf("video/mp4")) },
    )
}

private fun Context.readVideo(uri: Uri): ChatsAction =
    try {
        if (contentResolver.getType(uri) == "video/mp4") {
            readMp4Attachment(uri)
        } else {
            ChatsAction.AttachmentError("Choose an MP4 video.")
        }
    } catch (_: java.io.IOException) {
        ChatsAction.AttachmentError("Could not read this video.")
    } catch (_: SecurityException) {
        ChatsAction.AttachmentError("Access to this video was denied.")
    }

private fun Context.readMp4Attachment(uri: Uri): ChatsAction {
    val limit = 18 * 1024 * 1024
    val bytes = contentResolver.openInputStream(uri)?.use { it.readUpTo(limit + 1) }
    return when {
        bytes == null || bytes.isEmpty() -> ChatsAction.AttachmentError("Could not read this video.")
        bytes.size > limit -> ChatsAction.AttachmentError("Video messages allow up to 18 MiB of attachments.")
        else -> ChatsAction.AddImage(displayName(uri) ?: "Video.mp4", "video/mp4", bytes)
    }
}

private fun Context.readImage(
    uri: Uri,
    fallbackName: String? = null,
): ChatsAction.AddImage? {
    val bytes = contentResolver.openInputStream(uri)?.use { input -> input.readUpTo(MAX_ATTACHMENT_BYTES + 1) } ?: return null

    if (bytes.size > MAX_ATTACHMENT_BYTES) return null

    val mimeType = contentResolver.getType(uri) ?: "image/jpeg"

    return ChatsAction.AddImage(displayName(uri) ?: fallbackName ?: "Photo", mimeType, bytes)
}

private fun InputStream.readUpTo(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

    while (output.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))

        if (read <= 0) break
        output.write(buffer, 0, read)
    }

    return output.toByteArray()
}

private fun Context.displayName(uri: Uri): String? =
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        cursor.getString(0)
    }

private const val MAX_ATTACHMENTS = 6
private const val MAX_ATTACHMENT_BYTES = 15 * 1024 * 1024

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
