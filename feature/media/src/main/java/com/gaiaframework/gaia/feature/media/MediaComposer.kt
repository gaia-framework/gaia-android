package com.gaiaframework.gaia.feature.media

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.PasteMediaImages

@Composable
internal fun CreationToolbar(vm: MediaCreationViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val upload = uploadPicker { vm.chooseUploads(it, false) }
    val idle = !state.savingUploads && !state.busy
    Column {
        val available = generationKinds.filter { !state.catalogs[it].isNullOrEmpty() }
        if (available.isNotEmpty()) CreationActions(available, idle) { vm.open(it) }
        for (kind in state.catalogFailures) {
            TextButton(onClick = { vm.discover(kind) }) { Text("Retry " + kind + " models") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = upload, enabled = !state.savingUploads) { Text("Upload images") }
            PasteMediaImages(!state.savingUploads) { vm.chooseUploads(it, false) }
        }
        if (state.draft == null && state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.draft == null && state.message.isNotEmpty()) {
            Text(state.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

@Composable
private fun CreationActions(
    kinds: List<String>,
    enabled: Boolean,
    open: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < (42.dp + 88.dp * LocalDensity.current.fontScale) * kinds.size
        Row(
            modifier = Modifier.widthIn(max = 170.dp * kinds.size),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            kinds.forEach { kind ->
                FilledTonalButton(
                    onClick = { open(kind) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    shape = if (stacked) MaterialTheme.shapes.large else MaterialTheme.shapes.extraLarge,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                ) {
                    if (stacked) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(creationIcon(kind), null, Modifier.size(20.dp))
                            Text(stringResource(R.string.media_create_kind, kind), textAlign = TextAlign.Center)
                        }
                    } else {
                        Icon(creationIcon(kind), null, Modifier.size(18.dp))
                        Text(stringResource(R.string.media_create_kind, kind), Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
    }
}

private fun creationIcon(kind: String) =
    when (kind) {
        "image" -> Icons.Outlined.PhotoLibrary
        "music" -> Icons.Outlined.MusicNote
        else -> Icons.Outlined.Videocam
    }

@Composable
private fun uploadPicker(onPick: (List<String>) -> Unit): () -> Unit {
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            onPick(uris.map(Uri::toString))
        }
    return { picker.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }
}

@Composable
internal fun CreationDialogs(
    vm: MediaCreationViewModel,
    refresh: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.revision) { if (state.revision > 0) refresh() }
    state.draft?.let { draft ->
        if (state.kind == "music") MusicDialog(state, draft, vm) else CreationDialog(state, draft, vm)
    }
    if (state.uploads.isNotEmpty()) UploadDialog(state, vm)
    if (state.editor != null) LayerDialog(state, vm)
}

@Composable
private fun CreationDialog(
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    val kind = state.kind ?: return
    AlertDialog(
        onDismissRequest = vm::closeComposer,
        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(0.94f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(R.string.media_create_kind, kind)) },
        text = {
            GaiaDialogContent {
                if (state.result != null) {
                    VideoPlayback(state.result.previewUrl, Modifier.fillMaxWidth().height(190.dp))
                    if (draft.mode == "extend" && draft.caps.extensionVideoOnly) Text("The download contains only the new segment.")
                } else if (state.busy) {
                    CircularProgressIndicator()
                    Text("Rendering continues when you close this dialog.")
                } else {
                    CreationFields(kind, state, draft, vm)
                }
                if (state.message.isNotBlank()) Text(state.message)
            }
        },
        confirmButton = {
            GenerationButton(kind, state, draft, vm)
        },
        dismissButton = { TextButton(onClick = vm::closeComposer) { Text("Close") } },
    )
}

@Composable
private fun CreationFields(
    kind: String,
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    if (draft.mode != "upscale" && !(draft.mode == "cutout" && draft.model.id.startsWith("ideogram/"))) {
        OutlinedTextField(draft.prompt, { vm.change(draft.copy(prompt = it)) }, label = {
            Text(if (draft.imageOperation) "Instructions (optional)" else "Prompt")
        }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
    }
    SectionHeading(stringResource(R.string.media_generation_settings))
    ModelPicker(kind, state, draft, vm)
    if (kind == "image") ImageForm(draft, vm::change) else VideoForm(draft, vm::change)
    if ((kind == "video" || draft.imageOperation) && draft.referencePickerAvailable) {
        SectionHeading(stringResource(R.string.media_references))
        SourcePicker(state, draft, vm)
    }
}

@Composable
private fun GenerationButton(
    kind: String,
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    if (state.result != null) {
        Button(onClick = { vm.change(draft) }) { Text("Create another") }
    } else if (state.busy) {
        TextButton(onClick = vm::stopWaiting) { Text("Stop waiting") }
    } else {
        Button(onClick = vm::generate, enabled = !state.busy && !state.savingUploads && draft.request(kind) != null) {
            Text("Generate " + kind)
        }
    }
}

@Composable
internal fun ModelPicker(
    kind: String,
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    val models = state.catalogs[kind].orEmpty()
    val providers = models.map { it.provider }.distinct()
    if (kind == "video" && providers.size > 1) {
        SelectValue("Provider", draft.model.provider, providers) { provider ->
            val choices = models.filter { it.provider == provider }
            vm.change(GenerationDraft(choices.firstOrNull { it.capabilities.referenceImages } ?: choices.first(), prompt = draft.prompt))
        }
    }
    val choices = models.filter { kind != "video" || it.provider == draft.model.provider }
    GaiaChoicePicker("Model", draft.model.id, choices.map { GaiaChoice(it.id, it.displayName.ifBlank { it.id }, it.provider) }) { id ->
        if (id != draft.model.id) vm.change(GenerationDraft(choices.first { it.id == id }, prompt = draft.prompt))
    }
}

@Composable
private fun ImageForm(
    draft: GenerationDraft,
    change: (GenerationDraft) -> Unit,
) {
    val caps = draft.caps
    if (caps.sourceOperations.isNotEmpty()) {
        SelectValue("Operation", draft.mode, listOf("generate") + caps.sourceOperations) {
            change(GenerationDraft(draft.model, mode = it, prompt = draft.prompt))
        }
    }
    if (draft.mode == "upscale") {
        SelectValue("Upscale size", draft.size.ifBlank { draft.upscaleSizes().first() }, draft.upscaleSizes()) {
            change(draft.copy(size = it))
        }
    }
    if (!draft.imageOperation) {
        if (caps.customSize != null) {
            OutlinedTextField(draft.size, { change(draft.copy(size = it)) }, label = { Text("Size (width x height)") })
        } else {
            OptionalValue("Size", draft.size, caps.sizes) { change(draft.copy(size = it)) }
        }
        OptionalValue("Quality", draft.quality, caps.qualities) { change(draft.copy(quality = it)) }
        OptionalValue("Background", draft.background, caps.backgrounds) {
            change(draft.copy(background = it, format = if (it == "transparent" && draft.format == "jpeg") "" else draft.format))
        }
        OptionalValue("File format", draft.format, caps.outputFormats.filter { it != "jpeg" || draft.background != "transparent" }) {
            change(draft.copy(format = it))
        }
    }
}

@Composable
private fun VideoForm(
    draft: GenerationDraft,
    change: (GenerationDraft) -> Unit,
) {
    val caps = draft.caps
    VideoMode(draft, change)
    OptionalValue("Render mode", draft.renderMode, caps.renderModes) { change(draft.copy(renderMode = it)) }
    OptionalValue("Resolution", draft.resolution, caps.resolutions) { change(draft.copy(resolution = it)) }
    if (!draft.fixedRatio &&
        !draft.adaptiveRatio
    ) {
        OptionalValue("Aspect ratio", draft.ratio, caps.aspectRatios) { change(draft.copy(ratio = it)) }
    }
    if (draft.adaptiveRatio) Text("Aspect ratio adapts to the source.")
    if (caps.durationControl && !draft.preserveDuration) {
        GaiaChoicePicker(
            "Duration",
            draft.chosenDuration().toString(),
            draft.durations().map {
                GaiaChoice(it.toString(), if (it == -1) "Automatic" else "$it seconds")
            },
        ) { change(draft.copy(duration = it.toInt())) }
    }
    if (caps.outputAudio) {
        Row {
            Text("Generate soundtrack", Modifier.weight(1f))
            Switch(draft.audio, { change(draft.copy(audio = it)) })
        }
    }
}

@Composable
private fun VideoMode(
    draft: GenerationDraft,
    change: (GenerationDraft) -> Unit,
) {
    val caps = draft.caps
    val modes =
        buildList {
            add("generate")
            if (caps.firstLastFrames || caps.singleFrame) add("frames")
            if (caps.videoEditing) add("edit")
            if (caps.videoExtension) add("extend")
        }
    if (modes.size > 1) SelectValue("Operation", draft.mode, modes) { change(draft.copy(mode = it, sources = emptyList())) }
}

@Composable
private fun SourcePicker(
    state: CreationState,
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    val upload = uploadPicker { vm.chooseUploads(it, true) }
    val options = state.library.filter(draft::canAdd)
    if (options.isNotEmpty()) {
        val choices =
            options.map { item ->
                val title = item.libraryTitle()
                val detail = if (title == item.name) item.type else item.type + " · " + item.name
                GaiaChoice(item.id, title, detail)
            }
        GaiaChoicePicker("Saved media", "", choices) { id ->
            vm.change(draft.add(options.first { it.id == id }))
        }
    }
    if (state.more != null || state.message == "Could not load saved media.") {
        TextButton(onClick = { vm.loadLibrary(state.more != null) }, enabled = !state.loadingLibrary) { Text("Load more saved media") }
    }
    if (draft.canAdd("image")) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = upload, enabled = !state.savingUploads) { Text("Upload reference images") }
            PasteMediaImages(!state.savingUploads) { vm.chooseUploads(it, true) }
        }
    }
    draft.caps.referenceLimits?.maxClipSeconds?.let {
        Text(
            if (draft.caps.referenceLimits?.clipLimitPerReference ==
                true
            ) {
                "Up to $it seconds per clip."
            } else {
                "Video and audio each allow $it seconds combined."
            },
        )
    }
    SelectedSources(draft, vm)
}

@Composable
private fun SelectedSources(
    draft: GenerationDraft,
    vm: MediaCreationViewModel,
) {
    draft.sources.forEachIndexed { index, source ->
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (source.item.type == "image") MediaPreview(source.item, Modifier.size(64.dp))
                    Text(source.item.libraryTitle(), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                }
                if (draft.frames && !draft.caps.singleFrame) {
                    SelectValue("Frame role", source.role, listOf("firstFrame", "lastFrame")) { role ->
                        vm.change(draft.copy(sources = draft.sources.mapIndexed { i, s -> if (i == index) s.copy(role = role) else s }))
                    }
                }
                TextButton(onClick = { vm.change(draft.copy(sources = draft.sources.filterIndexed { i, _ -> i != index })) }) {
                    Text("Remove reference")
                }
            }
        }
    }
}

@Composable
private fun OptionalValue(
    label: String,
    selected: String,
    values: List<String>,
    change: (String) -> Unit,
) {
    if (values.isNotEmpty()) SelectValue(label, selected, listOf("") + values, change)
}

@Composable
private fun SelectValue(
    label: String,
    selected: String,
    values: List<String>,
    change: (String) -> Unit,
) {
    GaiaChoicePicker(label, selected, values.map { GaiaChoice(it, creationChoiceLabels[it] ?: it) }, onSelect = change)
}

@Composable
private fun UploadDialog(
    state: CreationState,
    vm: MediaCreationViewModel,
) {
    AlertDialog(
        onDismissRequest = vm::dismissUploads,
        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(0.94f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Upload images") },
        text = {
            GaiaDialogContent {
                SectionHeading(pluralStringResource(R.plurals.media_selected_images, state.uploads.size, state.uploads.size))
                state.uploads.forEachIndexed { index, file ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AsyncImage(
                            ImageRequest
                                .Builder(LocalContext.current)
                                .data(Uri.parse(file.uri))
                                .diskCachePolicy(CachePolicy.DISABLED)
                                .memoryCachePolicy(CachePolicy.DISABLED)
                                .build(),
                            contentDescription = null,
                            modifier = Modifier.size(60.dp),
                        )
                        OutlinedTextField(
                            file.name,
                            { vm.rename(index, it) },
                            label = { Text("Filename") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            enabled = !state.savingUploads,
                        )
                    }
                }
                if (state.message.isNotEmpty()) Text(state.message)
            }
        },
        confirmButton = {
            Button(onClick = vm::saveUploads, enabled = !state.savingUploads) {
                Text(if (state.savingUploads) stringResource(R.string.media_saving) else "Save images")
            }
        },
        dismissButton = { TextButton(onClick = vm::dismissUploads, enabled = !state.savingUploads) { Text("Cancel") } },
    )
}

private val creationChoiceLabels =
    mapOf(
        "" to "Model default",
        "generate" to "Generate",
        "frames" to "Start and end frames",
        "edit" to "Edit video",
        "extend" to "Extend video",
        "firstFrame" to "Start frame",
        "lastFrame" to "End frame",
        "upscale" to "Upscale a saved image",
        "layers" to "Separate raster layers",
        "cutout" to "Isolate a subject",
    )
