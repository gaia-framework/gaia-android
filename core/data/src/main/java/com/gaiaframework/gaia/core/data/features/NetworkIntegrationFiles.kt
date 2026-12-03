package com.gaiaframework.gaia.core.data.features

import androidx.webkit.URLUtilCompat
import com.gaiaframework.gaia.core.domain.features.IntegrationFile
import com.gaiaframework.gaia.core.domain.features.IntegrationFiles
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.IntegrationDownload
import com.gaiaframework.gaia.core.network.di.IntegrationDownloadHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject

class NetworkIntegrationFiles
    @Inject
    constructor(
        configuration: EnvironmentConfiguration,
        @param:IntegrationDownloadHttpClient client: OkHttpClient,
    ) : IntegrationFiles {
        override val endpoint = configuration.apiBaseUrl.trimEnd('/')
        private val downloads =
            client
                .newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

        override suspend fun fetch(file: IntegrationDownload): IntegrationFile =
            runInterruptible(Dispatchers.IO) {
                val request = Request.Builder().url(endpoint + file.path).build()
                downloads.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Download unavailable")
                    val body = response.body
                    val mime = body.contentType()?.let { it.type + "/" + it.subtype } ?: "application/octet-stream"
                    if (body.contentLength() > MAX_BYTES || body.source().request(MAX_BYTES + 1)) throw IOException("File is too large")
                    val disposition = response.header("Content-Disposition")
                    val name = disposition?.let(URLUtilCompat::getFilenameFromContentDisposition) ?: "download.bin"
                    IntegrationFile(
                        body.bytes(),
                        name
                            .substringAfterLast('/')
                            .substringAfterLast('\\')
                            .replace(Regex("""[\p{Cc}\p{Cf}]"""), "_")
                            .trim(' ', '.')
                            .take(200)
                            .ifBlank { "download.bin" },
                        mime,
                    )
                }
            }

        private companion object {
            const val MAX_BYTES = 10L * 1024 * 1024
        }
    }
