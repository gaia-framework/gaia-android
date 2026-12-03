package com.gaiaframework.gaia.core.network.stream

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.network.di.RunEventHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RunEventStreamClient
    @Inject
    constructor(
        @RunEventHttpClient private val client: OkHttpClient,
        private val configuration: EnvironmentConfiguration,
        private val json: Json,
        private val sessions: SessionManager,
    ) {
        fun events(
            runId: String,
            afterSequence: Long?,
        ): Flow<RunEvent> =
            callbackFlow {
                val url =
                    configuration.apiBaseUrl
                        .toHttpUrl()
                        .newBuilder()
                        .addPathSegment("runs")
                        .addPathSegment(runId)
                        .addPathSegment("events")
                        .apply { afterSequence?.let { addQueryParameter("after", it.toString()) } }
                        .build()
                val token = sessions.accessToken()
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .header("Accept", "text/event-stream")
                        .apply {
                            token?.let { header("Authorization", "Bearer $it") }
                        }.build()
                val call = client.newCall(request)
                call.enqueue(
                    object : Callback {
                        override fun onFailure(
                            call: Call,
                            error: IOException,
                        ) {
                            close(error)
                        }

                        override fun onResponse(
                            call: Call,
                            response: Response,
                        ) {
                            launch(Dispatchers.IO) {
                                try {
                                    response.use {
                                        if (!response.isSuccessful) {
                                            close(IOException("Run event stream returned HTTP ${response.code}."))
                                            return@launch
                                        }
                                        val source = response.body.source()
                                        var eventName: String? = null
                                        var sequence: Long? = null
                                        val data = mutableListOf<String>()
                                        while (!source.exhausted()) {
                                            val line = source.readUtf8Line() ?: break
                                            if (line.isEmpty()) {
                                                eventName?.let { name ->
                                                    val payload =
                                                        data
                                                            .joinToString("\n")
                                                            .takeIf(String::isNotBlank)
                                                            ?.let(json::parseToJsonElement)
                                                    trySend(RunEvent(name, sequence, payload))
                                                }
                                                eventName = null
                                                sequence = null
                                                data.clear()
                                            } else if (line.startsWith("event:")) {
                                                eventName = line.substringAfter(':').trim()
                                            } else if (line.startsWith("id:")) {
                                                sequence = line.substringAfter(':').trim().toLongOrNull()
                                            } else if (line.startsWith("data:")) {
                                                data += line.substringAfter(':').trimStart()
                                            }
                                        }
                                        close()
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    close(IOException("Run event stream was interrupted. Reopen the conversation to resume."))
                                }
                            }
                        }
                    },
                )
                awaitClose { call.cancel() }
            }
    }
