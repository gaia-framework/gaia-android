package com.gaiaframework.gaia.feature.media

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.MusicPlayback
import com.gaiaframework.gaia.core.ui.readChatAudioSource
import kotlinx.coroutines.flow.first

@Composable
internal fun MusicDialog(
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    AlertDialog(
        onDismissRequest = vm::closeComposer,
        modifier =
            Modifier
                .safeDrawingPadding()
                .padding(vertical = 8.dp)
                .widthIn(max = 680.dp)
                .fillMaxWidth(0.94f),
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        text = {
            // Start each stage at the top, even if the previous form was scrolled.
            key(state.busy, state.savingUploads, state.result?.id) {
                MusicDialogBody(state, draft, vm)
            }
        },
        confirmButton = { MusicConfirmButton(state, draft, vm) },
        dismissButton = {
            if (state.result != null) {
                TextButton(onClick = { vm.change(draft) }) { Text(stringResource(R.string.music_again)) }
            } else if (!state.busy) {
                TextButton(onClick = vm::closeComposer, contentPadding = PaddingValues(8.dp)) {
                    Text(stringResource(if (state.savingUploads) R.string.gaia_media_cancel else R.string.gaia_media_close))
                }
            }
        },
    )
}

@Composable
private fun MusicDialogBody(
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    val inProgress = state.busy || state.savingUploads
    Column(Modifier.fillMaxWidth().heightIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Scroll the heading with the form so a keyboard never pins it above the field.
            Text(
                stringResource(if (state.result == null) R.string.music_create else R.string.music_saved),
                modifier = Modifier.semantics { heading() },
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineSmall,
            )
            when {
                state.result != null -> MusicPlayer(state.result, vm)
                inProgress -> MusicProgress(state)
                else -> MusicFields(state, draft, vm)
            }
        }
        // Keep failures beside the action even while the keyboard scrolls the prompt into view.
        if (state.result == null && !inProgress && state.message.isNotBlank()) {
            Text(
                state.message,
                Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun MusicProgress(state: CreationState) {
    val fraction = state.audioProgress
    if (state.savingUploads && fraction != null) {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Text(state.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (state.busy) Text(stringResource(R.string.music_working))
}

@Composable
private fun MusicConfirmButton(
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    when {
        state.busy -> Button(onClick = vm::closeComposer) { Text(stringResource(R.string.music_continue)) }
        state.result != null -> Button(onClick = vm::closeComposer) { Text(stringResource(R.string.music_done)) }
        !state.savingUploads -> {
            val focus = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            Button(
                onClick = {
                    focus.clearFocus(force = true)
                    keyboard?.hide()
                    vm.generate()
                },
                enabled = draft.request("music") != null,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(stringResource(R.string.music_generate))
            }
        }
    }
}

@Composable
internal fun MusicPlayer(
    item: MediaItem,
    vm: MediaCreationViewModel?,
    close: () -> Unit = {},
) {
    TrackCard(item)
    val contents = item.songText?.takeIf { it.isNotBlank() }
    var expanded by remember(item.id) { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (vm != null) EditMusicButton(item, vm, close)
        if (contents != null) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.music_hide_lyrics else R.string.music_lyrics))
            }
        }
    }
    if (expanded && contents != null) {
        SelectionContainer { Text(contents, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun EditMusicButton(
    item: MediaItem,
    vm: MediaCreationViewModel,
    close: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    if (state.editModel(item) == null) return
    OutlinedButton(
        onClick = {
            close()
            vm.open("music", item)
        },
        enabled = !state.busy && !state.savingUploads,
    ) { Text(stringResource(R.string.music_edit)) }
}

@Composable
private fun MusicFields(
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    if (state.catalogs["music"].orEmpty().size == 1) {
        val name = draft.model.displayName.ifBlank { draft.model.id }
        val provider = draft.model.provider.replaceFirstChar { it.uppercase() }
        Text(
            listOf(name, provider).filter(String::isNotBlank).joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    } else {
        ModelPicker("music", state, draft, vm)
    }
    MusicModes(draft, vm::change)
    if (draft.mode != "generate") MusicSource(state, draft, vm)
    MusicPrompt(draft, state.message.isNotBlank(), vm::change)
    val formats = draft.caps.musicFormats
    MusicOptions(
        heading = stringResource(R.string.music_format),
        options = formats.map { it to it.uppercase() },
        selected = draft.format.ifBlank { formats.first() },
    ) { vm.change(draft.copy(format = it)) }
}

@Composable
private fun MusicModes(
    draft: GenerationDraft,
    change: (GenerationDraft) -> Unit,
) {
    if (!draft.caps.audioReference && !draft.caps.editing) return
    val modes =
        buildList {
            add("generate" to stringResource(R.string.music_text))
            if (draft.caps.audioReference) add("reference" to stringResource(R.string.music_reference))
            if (draft.caps.editing) add("edit" to stringResource(R.string.music_edit_mode))
        }
    MusicOptions(stringResource(R.string.music_start), modes, draft.mode) { mode ->
        if (mode != draft.mode) change(draft.copy(mode = mode, sources = emptyList()))
    }
}

@Composable
private fun MusicPrompt(
    draft: GenerationDraft,
    hasError: Boolean,
    change: (GenerationDraft) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    if (hasError) {
        // Give the field its space back on an intentional tap. Restored system
        // focus alone must never dismiss an error the user has not seen yet.
        LaunchedEffect(interactions, draft) {
            interactions.interactions.first { it is PressInteraction.Release }
            change(draft)
        }
    }
    val hint =
        when (draft.mode) {
            "edit" -> R.string.music_edit_hint
            "reference" -> R.string.music_reference_hint
            else -> R.string.music_prompt_hint
        }
    OutlinedTextField(
        value = draft.prompt,
        interactionSource = interactions,
        onValueChange = { change(draft.copy(prompt = it)) },
        label = { Text(stringResource(if (draft.mode == "edit") R.string.music_edit_instructions else R.string.music_prompt)) },
        supportingText = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(hint))
                if (draft.prompt.length >= MUSIC_PROMPT_LIMIT * 9 / 10) {
                    Text(
                        stringResource(R.string.music_prompt_count, draft.prompt.length, MUSIC_PROMPT_LIMIT),
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }
        },
        isError = draft.prompt.length > MUSIC_PROMPT_LIMIT,
        minLines = 3,
        maxLines = 8,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun MusicSource(
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    val selected = draft.sources.singleOrNull()?.item
    val edit = draft.mode == "edit"
    if (selected != null) {
        val focus = LocalFocusManager.current
        TrackCard(selected) {
            focus.clearFocus()
            vm.change(draft.copy(sources = emptyList()))
        }
        return
    }
    if (!edit) {
        ReferenceHelp(draft.caps)
        if (draft.caps.canUploadMusic) UploadMusicButton(vm)
    }
    SavedTrackPicker(state, draft, vm)
}

@Composable
private fun SavedTrackPicker(
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    val edit = draft.mode == "edit"
    val tracks = state.library.filter { draft.model.acceptsTrack(draft.mode, it) }
    if (tracks.isNotEmpty()) {
        GaiaChoicePicker(
            stringResource(if (edit) R.string.music_edit_source else R.string.music_reference_source),
            "",
            tracks.map(::savedTrackChoice),
        ) { id -> tracks.find { it.id == id }?.let { vm.change(draft.withTrack(it)) } }
    }
    when {
        state.loadingLibrary -> {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        state.libraryFailed -> {
            Text(
                stringResource(R.string.music_load_failed),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = { vm.loadLibrary(state.more != null) }) { Text(stringResource(R.string.gaia_media_try_again)) }
        }
        state.more != null -> {
            TextButton(onClick = { vm.loadLibrary(true) }) { Text(stringResource(R.string.music_more)) }
        }
        tracks.isEmpty() -> {
            Text(
                stringResource(if (edit) R.string.music_no_edits else R.string.music_no_references),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun savedTrackChoice(track: MediaItem): GaiaChoice {
    val detail =
        listOfNotNull(
            track.durationSeconds?.toLong()?.let { DateUtils.formatElapsedTime(it) },
            track.createdAt?.let(::mediaDisplayTime),
        ).joinToString(" · ")
    return GaiaChoice(track.id, track.libraryTitle(), detail)
}

@Composable
private fun ReferenceHelp(caps: GenerationCapabilities) {
    val details = mutableListOf<String>()
    val min = caps.minReferenceSeconds
    val max = caps.maxReferenceSeconds
    if (min != null && max != null) details += stringResource(R.string.music_reference_duration, min, max)
    caps.maxReferenceBytes?.let {
        details += stringResource(R.string.music_reference_size, Formatter.formatShortFileSize(LocalContext.current, it))
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.music_reference_rules), style = MaterialTheme.typography.bodyMedium)
        if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun UploadMusicButton(vm: MediaCreationViewModel) {
    val resolver = LocalContext.current.contentResolver
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) vm.uploadInstrumental { readChatAudioSource(resolver, uri) }
        }
    OutlinedButton(onClick = { picker.launch(musicMimeTypes.toTypedArray()) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.music_upload))
    }
}

@Composable
private fun MusicOptions(
    heading: String,
    options: List<Pair<String, String>>,
    selected: String,
    select: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeading(heading)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Let labels wrap as individual chips at large font sizes or in a split window.
            val needed = (32.dp + 40.dp * LocalDensity.current.fontScale) * options.size
            if (maxWidth < needed) {
                FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { (key, title) ->
                        FilterChip(
                            selected = key == selected,
                            onClick = { select(key) },
                            label = { Text(title) },
                            leadingIcon =
                                if (key == selected) {
                                    { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }
                                } else {
                                    null
                                },
                        )
                    }
                }
            } else {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { index, (key, title) ->
                        SegmentedButton(
                            selected = selected == key,
                            onClick = { select(key) },
                            shape = SegmentedButtonDefaults.itemShape(index, options.size),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) { Text(title) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackCard(
    item: MediaItem,
    remove: (() -> Unit)? = null,
) {
    val facts =
        listOfNotNull(
            item.format?.uppercase(),
            item.durationSeconds?.toLong()?.let { DateUtils.formatElapsedTime(it) },
            item.fileSize?.let { Formatter.formatShortFileSize(LocalContext.current, it) },
        )
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text(
                        item.libraryTitle(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (facts.isNotEmpty()) {
                        Text(
                            facts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (remove != null) {
                    IconButton(onClick = remove) {
                        Icon(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.music_remove_source))
                    }
                }
            }
            MusicPlayback(item.id, item.previewUrl)
        }
    }
}
