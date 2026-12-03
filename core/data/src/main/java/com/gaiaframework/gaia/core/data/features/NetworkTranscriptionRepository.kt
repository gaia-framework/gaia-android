package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.TranscriptionRepository
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionCapabilities
import com.gaiaframework.gaia.core.model.TranscriptionOptions
import com.gaiaframework.gaia.core.model.TranscriptionResult
import com.gaiaframework.gaia.core.network.TranscriptionApi
import com.gaiaframework.gaia.core.network.di.AuthenticatedHttpClient
import com.gaiaframework.gaia.core.network.dto.FileTranscriptEventDto
import com.gaiaframework.gaia.core.network.dto.TranscriptionResultDto
import com.gaiaframework.gaia.core.network.stream.TranscriptionEventReader
import com.gaiaframework.gaia.core.network.wireConfiguration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkTranscriptionRepository
    @Inject
    constructor(
        private val api: TranscriptionApi,
        @AuthenticatedHttpClient client: OkHttpClient,
        private val configuration: EnvironmentConfiguration,
        private val json: Json,
    ) : TranscriptionRepository {
        private val http =
            client
                .newBuilder()
                .retryOnConnectionFailure(false)
                .readTimeout(90, TimeUnit.SECONDS)
                .build()

        override suspend fun capabilities(): TranscriptionCapabilities = api.capabilities().model()

        override fun transcribe(
            audio: TranscriptionAudio,
            options: TranscriptionOptions,
            stream: Boolean,
        ): Flow<TranscriptionResult> =
            callbackFlow {
                val url =
                    configuration.apiBaseUrl
                        .toHttpUrl()
                        .newBuilder()
                        .addPathSegments("audio/speech/stt/recognize")
                        .build()
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .post(multipart(audio, options, stream))
                        .header("Accept", if (stream) "text/event-stream" else "application/json")
                        .build()
                val call = http.newCall(request)
                val response = AtomicReference<Response?>()
                call.enqueue(
                    object : Callback {
                        override fun onFailure(
                            call: Call,
                            error: IOException,
                        ) {
                            close(IOException("The transcription connection failed."))
                        }

                        override fun onResponse(
                            call: Call,
                            result: Response,
                        ) {
                            response.set(result)
                            if (!isActive) {
                                response.getAndSet(null)?.close()
                                return
                            }
                            launch(Dispatchers.IO) {
                                runCatching { result.use { receive(it, stream) } }.onFailure {
                                    if (it is CancellationException) throw it
                                    close(it)
                                }
                                close()
                            }
                        }
                    },
                )
                awaitClose {
                    call.cancel()
                    response.getAndSet(null)?.close()
                }
            }

        private suspend fun ProducerScope<TranscriptionResult>.receive(
            response: Response,
            stream: Boolean,
        ) {
            if (!response.isSuccessful) throw IOException("Transcription returned HTTP ${response.code}.")
            val source = response.body.source()
            if (!stream) {
                if (source.request(
                        TranscriptionEventReader.MAX_EVENT_BYTES + 1,
                    )
                ) {
                    throw IOException("The transcript response exceeded its size limit.")
                }
                send(json.decodeFromString<TranscriptionResultDto>(source.readUtf8()).model())
                return
            }
            receiveStream(TranscriptionEventReader(source))
        }

        private suspend fun ProducerScope<TranscriptionResult>.receiveStream(reader: TranscriptionEventReader) {
            var result = TranscriptionResult()
            while (true) {
                val data =
                    reader.next()
                        ?: throw IOException(
                            "The connection ended before transcription completed. Received text is still available.",
                        )
                val event = json.decodeFromString<FileTranscriptEventDto>(data)
                if (event.type == "transcript.failure") throw IOException("The transcription provider could not complete the request.")
                result = applyTranscriptEvent(result, event)
                send(result)
                if (event.type == "transcript.completed") return
            }
        }

        private fun applyTranscriptEvent(
            current: TranscriptionResult,
            event: FileTranscriptEventDto,
        ): TranscriptionResult {
            val result =
                when (event.type) {
                    "transcript.delta" -> current.copy(text = current.text + event.delta.orEmpty())
                    "transcript.snapshot", "transcript.completed" ->
                        event.result?.model()
                            ?: throw IOException("The transcript result is incomplete.")
                    else -> current
                }
            if (result.text.length > MAX_TRANSCRIPT_CHARS) throw IOException("The transcript exceeded its text limit.")
            return result
        }

        private fun multipart(
            audio: TranscriptionAudio,
            options: TranscriptionOptions,
            stream: Boolean,
        ): MultipartBody {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            if ('/' in options.model) body.addFormDataPart("platform", options.model.substringBefore('/'))
            options.wireConfiguration().forEach { (key, value) ->
                if (key !in
                    setOf("delay", "turnDetection")
                ) {
                    body.addFormDataPart(key, (value as? JsonPrimitive)?.content ?: value.toString())
                }
            }
            if (stream) body.addFormDataPart("stream", "true")
            val upload =
                object : RequestBody() {
                    override fun contentType() = audio.mimeType.toMediaType()

                    override fun contentLength(): Long = audio.byteCount.toLong()

                    override fun isOneShot(): Boolean = true

                    override fun writeTo(sink: BufferedSink) {
                        sink.write(audio.bytes())
                    }
                }
            val extension =
                audio.name
                    .substringAfterLast('.', "bin")
                    .lowercase()
                    .filter(Char::isLetterOrDigit)
                    .take(12)
                    .ifEmpty { "bin" }
            return body.addFormDataPart("file", "audio.$extension", upload).build()
        }

        private companion object {
            const val MAX_TRANSCRIPT_CHARS = 1_048_576
        }
    }
