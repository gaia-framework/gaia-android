package com.gaiaframework.gaia.core.ui.voice

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.GaiaFilledIconButton
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@Composable
internal fun VoiceInputComposer(
    session: VoiceSessionState,
    onControl: (VoiceControlAction) -> Unit,
) {
    var text by remember(session.sessionId) { mutableStateOf("") }
    var images by remember(session.sessionId) { mutableStateOf(emptyList<VoiceInputImage>()) }
    var loadingImages by remember(session.sessionId) { mutableStateOf(false) }
    var imageError by remember(session.sessionId) { mutableStateOf<String?>(null) }
    val enabled = session.connection == VoiceConnectionState.ACTIVE && !session.pendingText
    LaunchedEffect(session.acceptedTextRevision) {
        if (session.acceptedText == text.trim()) {
            text = ""
            images = emptyList()
        }
    }
    val hasInput = voiceInputPresent(text, images)
    val canEdit = enabled && !loadingImages
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (images.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pluralStringResource(R.plurals.gaia_ui_images_attached, images.size, images.size), Modifier.weight(1f))
                GaiaIconButton(
                    stringResource(R.string.gaia_ui_remove_images),
                    Icons.Outlined.Close,
                    { images = emptyList() },
                    enabled = canEdit,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            VoiceImagePicker(session.sessionId, enabled, { loadingImages = it }, { imageError = it }) { images = it }
            OutlinedTextField(
                text,
                { text = it },
                label = { Text(stringResource(R.string.gaia_ui_type_to_gaia)) },
                maxLines = 3,
                enabled = canEdit,
                modifier = Modifier.weight(1f),
            )
            GaiaFilledIconButton(
                label = if (session.pendingText) stringResource(R.string.gaia_ui_sending) else stringResource(R.string.gaia_ui_send),
                icon = Icons.Filled.ArrowUpward,
                enabled = canEdit && hasInput,
                onClick = { onControl(VoiceControlAction.Text(text, images)) },
            )
        }
        imageError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

private fun voiceInputPresent(
    text: String,
    images: List<VoiceInputImage>,
): Boolean = text.isNotBlank() || images.isNotEmpty()

@Composable
private fun VoiceImagePicker(
    sessionId: String?,
    enabled: Boolean,
    onBusyChanged: (Boolean) -> Unit,
    onError: (String?) -> Unit,
    onSelected: (List<VoiceInputImage>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentId by rememberUpdatedState(sessionId)
    val currentEnabled by rememberUpdatedState(enabled)
    var busy by remember(sessionId) { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
            val expected = sessionId
            scope.launch {
                busy = true
                onBusyChanged(true)
                onError(null)
                try {
                    val result =
                        withContext(Dispatchers.IO) {
                            runCatching { uris.mapIndexed { index, uri -> context.readVoiceImage(uri, index) } }
                        }
                    if (currentId == expected && currentEnabled) {
                        result
                            .onSuccess(onSelected)
                            .onFailure { onError("Use PNG, JPEG, or WebP images up to 8 MiB each.") }
                    }
                } finally {
                    if (currentId == expected) {
                        busy = false
                        onBusyChanged(false)
                    }
                }
            }
        }
    GaiaIconButton(
        label = if (busy) stringResource(R.string.gaia_ui_loading_images) else stringResource(R.string.gaia_ui_attach_images),
        icon = Icons.Outlined.PhotoLibrary,
        enabled = enabled && !busy,
        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
    )
}

private fun Context.readVoiceImage(
    uri: Uri,
    index: Int,
): VoiceInputImage {
    val mime = contentResolver.getType(uri)

    require(mime in setOf("image/png", "image/jpeg", "image/webp"))

    val bytes =
        contentResolver.openInputStream(uri)?.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)

            while (output.size() <= MAX_VOICE_IMAGE_BYTES) {
                val count = stream.read(buffer, 0, minOf(buffer.size, MAX_VOICE_IMAGE_BYTES + 1 - output.size()))

                if (count <= 0) break
                output.write(buffer, 0, count)
            }

            require(output.size() <= MAX_VOICE_IMAGE_BYTES)
            output.toByteArray()
        } ?: error("Image unavailable")
    return VoiceInputImage("Image ${index + 1}", "data:$mime;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}")
}

private const val MAX_VOICE_IMAGE_BYTES = 8 * 1024 * 1024
