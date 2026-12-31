package com.gaiaframework.gaia.feature.media

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.MediaCreationRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.model.LibraryUpload
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.SavedImageReference
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal data class CreationState(
    val catalogs: Map<String, List<GenerationModel>> = emptyMap(),
    val catalogFailures: Set<String> = emptySet(),
    val kind: String? = null,
    val draft: GenerationDraft? = null,
    val library: List<MediaItem> = emptyList(),
    val more: String? = null,
    val loadingLibrary: Boolean = false,
    val libraryFailed: Boolean = false,
    val audioProgress: Float? = null,
    val busy: Boolean = false,
    val uploads: List<LibraryUpload> = emptyList(),
    val uploadAsReference: Boolean = false,
    val savingUploads: Boolean = false,
    val message: String = "",
    val revision: Long = 0,
    val result: MediaItem? = null,
    val editor: LayerEditorState? = null,
)

@HiltViewModel
class MediaCreationViewModel
    @Inject
    constructor(
        private val creation: MediaCreationRepository,
        private val media: MediaRepository,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(CreationState())
        internal val state = mutable.asStateFlow()
        private var listing: Job? = null
        private var preparation: Job? = null
        private var rendering: Job? = null
        private var uploadingAudio: Job? = null
        private val drafts = linkedMapOf<LayerDocumentRequest, LayerDraft>()

        init {
            generationKinds.forEach(::discover)
        }

        internal fun discover(kind: String) {
            mutable.update { it.copy(catalogFailures = it.catalogFailures - kind) }
            viewModelScope.launch {
                attempt({ creation.models(kind) }, { models ->
                    val supported = if (kind == "music") models.filter { it.capabilities.musicFormats.isNotEmpty() } else models
                    mutable.update { it.copy(catalogs = it.catalogs + (kind to supported)) }
                }) { error ->
                    // Older servers may not have the music catalog endpoint. Keep their existing toolbar intact.
                    if (!unsupportedMusicCatalog(kind, error)) mutable.update { it.copy(catalogFailures = it.catalogFailures + kind) }
                }
            }
        }

        internal fun open(
            kind: String,
            edit: MediaItem? = null,
        ) {
            val current = mutable.value
            val draft = current.draftFor(kind, edit) ?: return
            if (current.busy || current.savingUploads) return
            mutable.update {
                it.copy(
                    kind = kind,
                    result = null,
                    draft = draft,
                    library = emptyList(),
                    more = null,
                    message = "",
                )
            }
            loadLibrary()
        }

        internal fun uploadInstrumental(read: () -> ChatUploadSource) {
            val current = mutable.value
            val draft = current.draft ?: return
            if (current.kind != "music" || current.busy || current.savingUploads) return
            if (draft.mode != "reference" || !draft.caps.canUploadMusic) return
            mutable.update { it.copy(savingUploads = true, audioProgress = null, message = "Checking audio…") }
            uploadingAudio =
                viewModelScope.launch {
                    attempt({
                        val source = withContext(Dispatchers.IO) { read() }
                        require(draft.caps.acceptsUpload(source))
                        creation.uploadAudio(
                            source,
                            checkNotNull(draft.caps.maxReferenceBytes),
                            checkNotNull(draft.caps.uploadPartBytes),
                        ) { progress ->
                            mutable.update { it.withMusicProgress(progress) }
                        }
                    }, { item ->
                        val usable = draft.model.acceptsTrack("reference", item)
                        mutable.update {
                            it.copy(
                                revision = it.revision + 1,
                                library = (listOf(item) + it.library).distinctBy(MediaItem::id),
                                draft = if (usable) draft.withTrack(item) else draft,
                                message = if (usable) "" else "This recording does not meet the reference limits.",
                                savingUploads = false,
                            )
                        }
                    }) {
                        mutable.update { state ->
                            state.copy(
                                message = "Could not upload audio. Check the format, length, size and connection.",
                                savingUploads = false,
                            )
                        }
                    }
                }
        }

        internal fun loadLibrary(more: Boolean = false) {
            val cursor = if (more) mutable.value.more ?: return else null
            listing?.cancel()
            mutable.update { it.copy(loadingLibrary = true, libraryFailed = false) }
            listing =
                viewModelScope.launch {
                    val type =
                        when (mutable.value.kind) {
                            "music" -> "audio"
                            "image" -> "image"
                            else -> null
                        }
                    attempt({ media.mediaPage(type = type, cursor = cursor) }, { page ->
                        mutable.update {
                            it.copy(
                                library = (it.library + page.items).distinctBy(MediaItem::id),
                                more = page.nextCursor,
                                loadingLibrary = false,
                            )
                        }
                    }) {
                        mutable.update { state ->
                            state.copy(
                                loadingLibrary = false,
                                libraryFailed = true,
                                message = if (state.kind == "music") state.message else "Could not load saved media.",
                            )
                        }
                    }
                }
        }

        internal fun change(draft: GenerationDraft) {
            if (!mutable.value.busy && !mutable.value.savingUploads) {
                mutable.update {
                    val clearMessage = it.result != null || it.kind == "music"
                    it.copy(draft = draft, result = null, message = if (clearMessage) "" else it.message)
                }
            }
        }

        internal fun closeComposer() {
            if (mutable.value.savingUploads) {
                if (mutable.value.kind == "music") {
                    uploadingAudio?.cancel()
                    mutable.update { it.copy(savingUploads = false, message = "") }
                }
                return
            }
            listing?.cancel()
            mutable.update { it.copy(kind = null, draft = null, result = null, uploads = emptyList()) }
        }

        internal fun generate() {
            val current = mutable.value
            val kind = current.kind ?: return
            val request = current.draft?.request(kind) ?: return
            if (current.busy || current.savingUploads || current.uploads.isNotEmpty()) return
            mutable.update { it.copy(busy = true, message = "Generating " + kind + "…") }
            rendering =
                viewModelScope.launch {
                    attempt({ creation.generate(kind, request) }, { saved ->
                        mutable.update { state ->
                            val preview = saved.firstOrNull()?.takeIf { kind != "image" && state.kind == kind }
                            state.copy(
                                busy = false,
                                kind = state.kind.takeIf { preview != null },
                                draft = state.draft.takeIf { preview != null },
                                result = preview,
                                library = (saved + state.library).distinctBy(MediaItem::id),
                                revision = state.revision + 1,
                                message = "Saved to your library.",
                            )
                        }
                        if (kind == "video") notify(saved.first().id, request.prompt)
                    }) { error ->
                        val failed = generationFailure(error, kind)
                        mutable.update { it.copy(busy = false, message = failed) }
                        if (kind == "video") notify(null, failed)
                    }
                }
        }

        internal fun stopWaiting() {
            rendering?.cancel()
            mutable.update { it.copy(busy = false, message = "Stopped waiting. A submitted render may still finish at the provider.") }
        }

        private val notify: suspend (String?, String) -> Unit = { id, preview ->
            attempt({ creation.notifyVideo(id, preview) }, {}) {
                mutable.update { it.copy(message = it.message + " Notification delivery failed.") }
            }
        }

        internal fun chooseUploads(
            uris: List<String>,
            references: Boolean,
        ) {
            if (uris.isEmpty() || mutable.value.savingUploads) return
            mutable.update { it.copy(savingUploads = true, uploadAsReference = references, message = "") }
            viewModelScope.launch {
                val files = mutableListOf<LibraryUpload>()
                var failed = false
                uris.distinct().forEach { uri -> attempt({ creation.describe(uri) }, { files += it }) { failed = true } }
                mutable.update {
                    it.copy(
                        uploads = files,
                        savingUploads = false,
                        message = if (failed) "Choose PNG, JPEG or WebP images." else "",
                    )
                }
            }
        }

        internal fun rename(
            index: Int,
            name: String,
        ) {
            mutable.update { state ->
                state.copy(
                    uploads =
                        state.uploads.mapIndexed { i, file ->
                            if (i ==
                                index
                            ) {
                                file.copy(name = name.take(160))
                            } else {
                                file
                            }
                        },
                )
            }
        }

        internal fun dismissUploads() {
            if (!mutable.value.savingUploads) mutable.update { it.copy(uploads = emptyList()) }
        }

        internal fun saveUploads() {
            val current = mutable.value
            if (current.savingUploads || current.uploads.isEmpty()) return
            mutable.update { it.copy(savingUploads = true) }
            viewModelScope.launch {
                val failed = mutableListOf<LibraryUpload>()
                for (file in current.uploads) {
                    if (current.uploadAsReference && mutable.value.draft?.canAdd("image") != true) {
                        failed.add(file)
                    } else {
                        attempt({ creation.upload(file) }, { item ->
                            mutable.update { state ->
                                state.copy(
                                    revision = state.revision + 1,
                                    library = (listOf(item) + state.library).distinctBy(MediaItem::id),
                                    draft = if (current.uploadAsReference) state.draft?.add(item) else state.draft,
                                )
                            }
                        }) { failed.add(file) }
                    }
                }
                mutable.update { it.withUploadResult(failed) }
            }
        }

        internal val source = media::media

        internal fun openEditor(
            item: MediaItem,
            documentId: String? = null,
        ): Boolean {
            val models = mutable.value.layerModels(item.generationModel, item.mimeType)
            val editor = LayerEditorState(item, models, documentId)
            val request = editor.request() ?: return false
            preparation?.cancel()
            mutable.update { it.copy(editor = editor.copy(canResume = request in drafts)) }
            // A tool result already owns its document. Opening it can only fetch that receipt.
            if (documentId != null) prepareLayers()
            return true
        }

        internal fun configureEditor(editor: LayerEditorState) {
            val active = mutable.value.editor ?: return
            if (!active.canConfigure) return
            if (editor.source != active.source || editor.documentId != null) return
            val resume = editor.request()?.let(drafts::containsKey) == true
            mutable.update { it.copy(editor = editor.copy(failure = null, canResume = resume)) }
        }

        internal fun prepareLayers() {
            val editor = mutable.value.editor ?: return
            val request = editor.request() ?: return
            if (editor.preparing || editor.draft != null) return
            drafts[request]?.let { saved ->
                mutable.update { it.copy(editor = editor.copy(draft = saved)) }
                return
            }
            mutable.update { it.copy(editor = editor.copy(preparing = true, failure = null)) }
            preparation =
                viewModelScope.launch {
                    attempt({ creation.layerDocument(request) }, { svg ->
                        currentCoroutineContext().ensureActive()
                        rememberDraft(svg, "{}")
                    }) { error ->
                        currentCoroutineContext().ensureActive()
                        mutable.update { it.copy(editor = editor.copy(failure = editor.failureFor(error))) }
                    }
                }
        }

        internal fun rememberDraft(
            svg: String,
            edits: String,
            imported: Boolean = false,
        ) {
            val current = mutable.value.editor ?: return
            if (imported && !current.canConfigure) return
            // A file identifies its source, but no model or prompt. Keep it separate from prepared documents.
            val editor = if (imported) current.copy(model = null, canResume = false) else current
            val draft = LayerDraft(svg, edits)
            editor.request()?.let { request ->
                drafts.remove(request)
                drafts[request] = draft
                if (drafts.size > 3) drafts.remove(drafts.keys.first())
            }
            mutable.update { it.copy(editor = editor.copy(draft = draft, preparing = false, failure = null)) }
        }

        internal fun closeEditor() {
            preparation?.cancel()
            mutable.update { it.copy(editor = null) }
        }
    }

internal suspend fun MediaCreationViewModel.openChatLayer(reference: SavedImageReference): Boolean {
    var opened = false
    attempt({ source(reference.mediaId) }, { item ->
        currentCoroutineContext().ensureActive()
        opened = item.id == reference.mediaId && openEditor(item, reference.layerDocumentId)
    }) { opened = false }
    return opened
}

// Repository adapters may fail during selection, decoding, or transport. Preserve cancellation across this UI boundary.
@Suppress("TooGenericExceptionCaught")
private suspend fun <T> attempt(
    block: suspend () -> T,
    success: suspend (T) -> Unit,
    failure: suspend (Exception) -> Unit,
) {
    val result =
        try {
            block()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            failure(exception)
            return
        }
    success(result)
}

internal val generationKinds = listOf("image", "video", "music")

private fun unsupportedMusicCatalog(
    kind: String,
    error: Exception,
) = kind == "music" && error is GaiaServiceException && error.statusCode in setOf(400, 403, 404, 422)

private fun CreationState.draftFor(
    kind: String,
    edit: MediaItem?,
): GenerationDraft? {
    if (edit != null) {
        if (kind != "music") return null
        return editModel(edit)?.let { GenerationDraft(it, mode = "edit").withTrack(edit) }
    }
    val models = catalogs[kind].orEmpty()
    val preferred = models.firstOrNull { kind == "video" && it.capabilities.referenceImages }
    return (preferred ?: models.firstOrNull())?.let { GenerationDraft(it) }
}

private fun generationFailure(
    error: Exception,
    kind: String,
): String =
    when {
        error !is GaiaServiceException ->
            "Generation could not be confirmed. Check your library before trying again."
        kind == "music" -> musicFailure(error)
        error.statusCode == 401 && error.errorCode == "video_provider_rejected" ->
            "The video provider rejected its credential. Choose another provider."
        error.statusCode == 401 -> "Your session expired. Sign in again."
        else -> "Generation failed. Check your library before trying again."
    }

private fun CreationState.withUploadResult(failed: List<LibraryUpload>): CreationState {
    val message =
        if (failed.isEmpty()) {
            "Images saved to your library."
        } else {
            "Some images could not be saved. Check reference limits and the 20 MB file limit."
        }
    return copy(uploads = failed, savingUploads = false, message = message)
}
