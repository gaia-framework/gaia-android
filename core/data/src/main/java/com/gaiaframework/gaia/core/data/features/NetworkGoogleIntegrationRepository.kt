package com.gaiaframework.gaia.core.data.features

import android.content.Context
import androidx.core.content.FileProvider
import com.gaiaframework.gaia.core.domain.features.GoogleIntegrationRepository
import com.gaiaframework.gaia.core.model.ConnectedCapabilities
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.GoogleDownloadLink
import com.gaiaframework.gaia.core.model.GoogleIntegrationAccount
import com.gaiaframework.gaia.core.model.GoogleIntegrationAccounts
import com.gaiaframework.gaia.core.model.GoogleIntegrationStart
import com.gaiaframework.gaia.core.model.GoogleIntegrationTransaction
import com.gaiaframework.gaia.core.model.IntegrationCalendar
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.network.GoogleIntegrationApi
import com.gaiaframework.gaia.core.network.di.GoogleIntegrationHttpClient
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationDefaultDto
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationStartDto
import com.gaiaframework.gaia.core.network.dto.IntegrationDefaultCalendarDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLDecoder
import javax.inject.Inject

class NetworkGoogleIntegrationRepository
    @Inject
    constructor(
        private val api: GoogleIntegrationApi,
        @GoogleIntegrationHttpClient private val downloadClient: OkHttpClient,
        private val configuration: EnvironmentConfiguration,
        @ApplicationContext private val context: Context,
    ) : GoogleIntegrationRepository {
        private val exports = PrivateMediaExports(File(context.cacheDir, "google_exports"))
        private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        override suspend fun accounts(): GoogleIntegrationAccounts {
            val result = api.accounts()
            return GoogleIntegrationAccounts(
                result.accounts.map {
                    val permissions = it.accountPermissions()
                    GoogleIntegrationAccount(
                        it.providerAccountId,
                        it.providerAccountUsername,
                        it.email,
                        it.displayName,
                        permissions.granted,
                        permissions.enabled,
                        it.reconnectRequired,
                        permissions.isDefaultFor,
                        it.revocationPending,
                        it.preferredCalendarId,
                        reportedMissing = permissions.missing,
                    )
                },
                result.defaults.withContactDefault(
                    result.accounts.singleOrNull { it.deskPermissions?.isDefaultFor?.contains("contacts") == true }?.providerAccountId,
                ),
            )
        }

        override suspend fun start(
            capabilities: List<String>,
            redirectUri: String,
            providerAccountId: String?,
        ): GoogleIntegrationStart {
            val allowed = ConnectedCapabilities.google
            require(capabilities.isNotEmpty() && capabilities.all { it in allowed })
            val result = api.start(GoogleIntegrationStartDto(capabilities, redirectUri, providerAccountId))
            val url = java.net.URI(result.url)
            check(result.txnId.isNotBlank() && url.scheme == "https" && url.host != null && url.userInfo == null) {
                "Invalid authorization response"
            }
            return GoogleIntegrationStart(result.txnId, result.url)
        }

        override suspend fun transaction(txnId: String): GoogleIntegrationTransaction {
            val result = api.transaction(txnId)
            return GoogleIntegrationTransaction(result.txnId, result.provider, result.status, result.providerAccountId, result.error)
        }

        override suspend fun capabilities(
            id: String,
            enabledCapabilities: List<String>,
            includeDesk: Boolean,
        ) = api.capabilities(id, GoogleIntegrationCapabilitiesDto(enabledCapabilities, capabilityVersion = if (includeDesk) 2 else null))

        override suspend fun default(
            service: String,
            providerAccountId: String,
        ) = api.default(service, GoogleIntegrationDefaultDto(providerAccountId))

        override suspend fun calendars(id: String): List<IntegrationCalendar> {
            val calendars = mutableListOf<IntegrationCalendar>()
            val seen = mutableSetOf<String>()
            var pageToken: String? = null
            do {
                val page = api.calendars(id, pageToken)
                calendars += page.calendars.map { IntegrationCalendar(it.id, it.name, it.timeZone, it.primary, it.canWrite) }
                pageToken = page.nextPageToken?.takeIf { it.isNotBlank() }
                check(pageToken == null || seen.add(pageToken)) { "Repeated calendar page" }
            } while (pageToken != null)
            return calendars.distinctBy { it.id }
        }

        override suspend fun defaultCalendar(
            id: String,
            calendarId: String,
        ) = api.defaultCalendar(id, IntegrationDefaultCalendarDto(calendarId))

        override suspend fun disconnect(id: String) = api.disconnect(id)

        override suspend fun download(id: String): MediaExport =
            withContext(Dispatchers.IO) {
                require(GoogleDownloadLink.id("/integrations/google/downloads/$id") == id)
                val session = exports.session()
                var destination = exports.prepare(session, "google-download.bin")
                var completed = false
                try {
                    val url =
                        configuration.apiBaseUrl
                            .toHttpUrl()
                            .newBuilder()
                            .addPathSegments("integrations/google/downloads")
                            .addPathSegment(id)
                            .build()
                    val metadata =
                        downloadPrivateMedia(
                            downloadClient,
                            Request.Builder().url(url).build(),
                            destination,
                            GoogleDownloadLink.MAX_BYTES,
                        )
                    val fileName = googleDownloadFileName(metadata.contentDisposition)
                    val named = File(destination.parentFile, fileName)
                    if (named != destination) {
                        check(destination.renameTo(named))
                        destination = named
                    }
                    exports.complete(session, destination)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", destination)
                    val result = MediaExport(uri.toString(), fileName, metadata.mimeType ?: "application/octet-stream")
                    completed = true
                    val exported = destination
                    cleanup.launch {
                        delay(PrivateMediaExports.LIFETIME_MS)
                        exports.remove(exported)
                    }
                    result
                } finally {
                    if (!completed) exports.remove(destination)
                }
            }

        override suspend fun clearDownloads() = withContext(Dispatchers.IO) { exports.clean(true) }
    }

internal fun googleDownloadFileName(disposition: String?): String {
    val header = disposition.orEmpty()
    val encoded =
        Regex("(?:^|;)\\s*filename\\*=UTF-8''([^;]*)", RegexOption.IGNORE_CASE)
            .find(header)
            ?.groupValues
            ?.get(1)
    val decoded = encoded?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
    val quoted =
        Regex("(?:^|;)\\s*filename=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
            .find(header)
            ?.groupValues
            ?.get(1)
    return GoogleDownloadLink.safeFileName(decoded ?: quoted)
}
