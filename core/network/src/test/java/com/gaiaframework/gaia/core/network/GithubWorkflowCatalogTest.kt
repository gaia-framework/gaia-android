package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.GithubInstallationListDto
import com.gaiaframework.gaia.core.network.dto.GithubRepositoryListDto
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class GithubWorkflowCatalogTest {
    @Test fun workflowInstallationDiscoveryIsLinkedAndGeneralDiscoveryIsUnfiltered() =
        kotlinx.coroutines.runBlocking {
            okhttp3.mockwebserver.MockWebServer().use { server ->
                server.start()
                val api =
                    retrofit2.Retrofit
                        .Builder()
                        .baseUrl(server.url("/api/v1/"))
                        .addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
                        .build()
                        .create(IntegrationApi::class.java)
                repeat(2) { server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"installations":[]}""")) }
                api.githubAppInstallations("linked")
                api.githubAppInstallations()
                assertEquals("/api/v1/integrations/github/app/installations?scope=linked", server.takeRequest().path)
                assertEquals("/api/v1/integrations/github/app/installations", server.takeRequest().path)
                server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"repositories":[]}"""))
                api.githubAppRepositories("42")
                assertEquals("/api/v1/integrations/github/app/installations/42/repositories", server.takeRequest().path)
            }
        }

    @Test fun normalizesNumericAndLegacyInstallationIdentifiers() {
        val response = """{"installations":[{"id":132,"accountLogin":"owner"},{"installationId":"274"}]}"""
        assertEquals(listOf("132", "274"), Json.decodeFromString<GithubInstallationListDto>(response).installations.map { it.id })
    }

    @Test fun mapsAuthorizedRepositoryNamesAndStableIds() {
        val response = """{"repositories":[{"id":"77","fullName":"owner/inventory"}]}"""
        val row = Json.decodeFromString<GithubRepositoryListDto>(response).repositories.single()
        assertEquals("77", row.id)
        assertEquals("owner/inventory", row.fullName)
    }
}
