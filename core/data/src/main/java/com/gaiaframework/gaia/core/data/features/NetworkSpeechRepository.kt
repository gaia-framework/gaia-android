package com.gaiaframework.gaia.core.data.features

import android.content.Context
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import androidx.core.content.FileProvider
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.gaiaframework.gaia.core.data.di.SpeechExportScope
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.data.proto.SpeechClipState
import com.gaiaframework.gaia.core.data.store.GaiaStateSerializer
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.model.SpeechClip
import com.gaiaframework.gaia.core.model.SpeechModel
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.core.network.SpeechApi
import com.gaiaframework.gaia.core.network.dto.SynthesizeSpeechDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

@Singleton
class NetworkSpeechRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val api: SpeechApi,
        @SpeechExportScope private val exportScope: CoroutineScope,
    ) : SpeechRepository {
        private val dataStore: DataStore<GaiaState> =
            DataStoreFactory.create(
                serializer = GaiaStateSerializer,
                migrations = listOf(SpeechModelPreferencesMigration),
                produceFile = { context.dataStoreFile("gaia_speech_state.pb") },
            )
        private val clipsDirectory = File(context.filesDir, "speech").apply(File::mkdirs)
        private val playback = SpeechPlaybackController()
        private val exports = PrivateMediaExports(File(context.cacheDir, "speech_exports"))
        override val playbackActive = playback.active

        init {
            exportScope.launch { exports.clean(false) }
        }

        override suspend fun export(id: String): SpeechClip =
            withContext(Dispatchers.IO) {
                val state = dataStore.speechState(id) ?: error("Speech clip not found.")
                val clip = toModel(state)
                val source = clipFile(state.fileName)
                require(source.length() in 1..(32L * 1024 * 1024)) { "Speech clip exceeds the size limit." }
                val session = exports.session()
                val destination = exports.prepare(session, clip.fileName)
                var completed = false
                try {
                    source.inputStream().use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
                    currentCoroutineContext().ensureActive()
                    exports.complete(session, destination)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", destination)
                    exportScope.launch {
                        delay(PrivateMediaExports.LIFETIME_MS)
                        exports.remove(destination)
                    }
                    completed = true
                    clip.copy(exportUri = uri.toString())
                } finally {
                    if (!completed) exports.remove(destination)
                }
            }

        override suspend fun models(): List<SpeechModel> =
            try {
                api.models().models.filter { it.type == "text_to_speech" && !it.provider.isNullOrBlank() }.map {
                    SpeechModel(it.id, requireNotNull(it.provider), it.displayName ?: it.id, it.supportsInstructions == true)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyList()
            }

        override suspend fun modelPreferences(): Map<String, String> = dataStore.data.first().ttsModelsByProviderMap

        override suspend fun selectModel(
            provider: String,
            model: String,
        ) {
            dataStore.updateData { it.withSpeechModelPreference(provider, model) }
        }

        override suspend fun voices(): List<SpeechVoice> =
            api.voices().platforms.flatMap { platform ->
                platform.voices.map { voice ->
                    SpeechVoice(
                        id = "${platform.name}:${voice.id ?: voice.name}",
                        name = voice.name,
                        provider = platform.name,
                        description = voice.description,
                        language = voice.language ?: voice.locale,
                    )
                }
            }

        override suspend fun clips(): List<SpeechClip> =
            dataStore.data
                .first()
                .speechClipsList
                .filter { state -> clipFile(state.fileName).isFile }
                .sortedByDescending(SpeechClipState::getCreatedAtEpochMillis)
                .map(::toModel)

        override suspend fun synthesize(
            text: String,
            voiceName: String,
            provider: String,
            model: String?,
            instructions: String?,
        ): SpeechClip {
            val normalizedText = text.trim().takeIf(String::isNotEmpty) ?: error("Enter text before generating speech.")
            val audio = speechBytes(text, voiceName, provider, model, instructions)
            currentCoroutineContext().ensureActive()
            val id = UUID.randomUUID().toString()
            val fileName = "$id.${audio.extension}"
            val file = clipFile(fileName)
            val state =
                commitSpeechFile(file, audio.bytes) {
                    val saved =
                        SpeechClipState
                            .newBuilder()
                            .setId(id)
                            .setFileName(fileName)
                            .setVoiceName(voiceName)
                            .setProvider(provider)
                            .setTextPreview(normalizedText.take(TEXT_PREVIEW_LIMIT))
                            .setCreatedAtEpochMillis(Instant.now().toEpochMilli())
                            .setDurationMillis(durationMillis(file))
                            .build()
                    persist(saved)
                    saved
                }
            currentCoroutineContext().ensureActive()
            play(id)
            return toModel(state)
        }

        override suspend fun speak(
            text: String,
            voiceName: String,
            provider: String,
            model: String?,
            instructions: String?,
        ) {
            require(text.isNotBlank()) { "There is no message text to speak." }
            val selected = model ?: modelPreferences()[provider]?.takeIf(String::isNotBlank)
            val source = ByteArraySpeechSource(speechBytes(text, voiceName, provider, selected, instructions).bytes)
            currentCoroutineContext().ensureActive()
            playback.play(source)
        }

        override suspend fun play(id: String) {
            val state = dataStore.speechState(id) ?: error("Speech clip not found.")
            playback.play(clipFile(state.fileName).absolutePath)
        }

        override suspend fun stop() {
            playback.stop()
        }

        override suspend fun rename(
            id: String,
            displayName: String,
        ) {
            dataStore.updateData { current ->
                current
                    .toBuilder()
                    .clearSpeechClips()
                    .addAllSpeechClips(
                        current.speechClipsList.map { state ->
                            if (state.id == id) state.toBuilder().setDisplayName(displayName.trim()).build() else state
                        },
                    ).build()
            }
        }

        override suspend fun delete(id: String) {
            val state = dataStore.speechState(id) ?: return
            removeSpeechClip(clipFile(state.fileName))
            dataStore.updateData { current ->
                current
                    .toBuilder()
                    .clearSpeechClips()
                    .addAllSpeechClips(current.speechClipsList.filterNot { it.id == id })
                    .build()
            }
        }

        override suspend fun clear() {
            stop()
            dataStore.data
                .first()
                .speechClipsList
                .forEach { state -> clipFile(state.fileName).removeTemporaryCopy() }
            dataStore.updateData { current -> current.toBuilder().clearSpeechClips().build() }
        }

        private suspend fun persist(newClip: SpeechClipState) {
            var obsolete = emptyList<String>()
            dataStore.updateData { current ->
                val clips = (listOf(newClip) + current.speechClipsList).take(MAX_CLIPS)
                obsolete = current.speechClipsList.drop(MAX_CLIPS - 1).map { it.fileName }
                current
                    .toBuilder()
                    .clearSpeechClips()
                    .addAllSpeechClips(clips)
                    .setSchemaVersion(SCHEMA_VERSION)
                    .build()
            }
            obsolete.forEach { runCatching { clipFile(it).removeTemporaryCopy() } }
        }

        private suspend fun speechBytes(
            text: String,
            voiceName: String,
            provider: String,
            model: String?,
            instructions: String?,
        ): SpeechAudio {
            require(model?.contains('/') != true || model.startsWith("$provider/")) { "Choose a model for the selected provider." }
            return readSpeechAudio(
                api.synthesize(
                    SynthesizeSpeechDto(
                        text = text,
                        voiceName = voiceName,
                        platform = provider,
                        model = model?.takeIf(String::isNotBlank),
                        instructions = instructions?.takeIf(String::isNotBlank),
                    ),
                ),
            )
        }

        private fun clipFile(fileName: String): File = File(clipsDirectory, File(fileName).name)

        private fun toModel(state: SpeechClipState): SpeechClip {
            val file = clipFile(state.fileName)
            val format =
                file.inputStream().use {
                    val header = ByteArray(64)
                    speechAudio(header.copyOf(it.read(header).coerceAtLeast(0)))
                }
            val fileName = "${state.id}.${format.extension}"
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file, fileName)
            return SpeechClip(
                id = state.id,
                displayName = state.displayName.ifBlank { state.voiceName },
                voiceName = state.voiceName,
                provider = state.provider,
                textPreview = state.textPreview,
                createdAtEpochMillis = state.createdAtEpochMillis,
                durationMillis = state.durationMillis,
                exportUri = uri.toString(),
                mimeType = format.mimeType,
                fileName = fileName,
            )
        }

        private companion object {
            const val MAX_CLIPS = 12
            const val TEXT_PREVIEW_LIMIT = 140
            const val SCHEMA_VERSION = 2
        }
    }

private suspend fun DataStore<GaiaState>.speechState(id: String): SpeechClipState? =
    data.first().speechClipsList.firstOrNull { it.id == id }

private fun durationMillis(file: File): Long =
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            retriever.release()
        }
    }.getOrDefault(0L)

private class SpeechPlaybackController {
    private var player: MediaPlayer? = null
    private var temporarySource: MediaDataSource? = null
    private val mutableActive = MutableStateFlow(false)
    val active = mutableActive.asStateFlow()

    fun play(path: String) {
        prepare { setDataSource(path) }
    }

    fun play(source: MediaDataSource) {
        prepare(source) { setDataSource(source) }
    }

    fun stop() {
        player?.release()
        player = null
        temporarySource?.close()
        temporarySource = null
        mutableActive.value = false
    }

    private fun prepare(
        source: MediaDataSource? = null,
        setSource: MediaPlayer.() -> Unit,
    ) {
        stop()
        temporarySource = source
        runCatching {
            val started = MediaPlayer()
            player = started
            started.apply {
                setSource()
                setOnCompletionListener(::finish)
                setOnErrorListener { failed, _, _ ->
                    finish(failed)
                    true
                }
                prepare()
            }
            mutableActive.value = true
            started.start()
        }.onFailure {
            stop()
        }.getOrThrow()
    }

    private fun finish(completed: MediaPlayer) {
        completed.release()
        if (player === completed) {
            player = null
            temporarySource?.close()
            temporarySource = null
            mutableActive.value = false
        }
    }
}

private class ByteArraySpeechSource(
    bytes: ByteArray,
) : MediaDataSource() {
    private var data = bytes

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (position >= data.size) return -1
        val count = min(size, data.size - position.toInt())
        data.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }

    override fun getSize(): Long = data.size.toLong()

    override fun close() {
        data.fill(0)
        data = ByteArray(0)
    }
}
