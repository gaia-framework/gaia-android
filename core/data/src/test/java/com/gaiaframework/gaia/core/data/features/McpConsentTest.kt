package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.McpApi
import com.gaiaframework.gaia.core.network.McpCompleteDto
import com.gaiaframework.gaia.core.network.McpStartDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class McpConsentTest {
    private val api = mockk<McpApi>(relaxUnitFun = true)
    private val callback = "https://links.example/integrations/native/android/callback"
    private val configuration = mockk<EnvironmentConfiguration> { every { integrationCallbackUrl } returns callback }
    private val repository = NetworkMcpRepository(api, configuration)

    @Test
    fun acceptsOnlyMatchingStateAndTheRegisteredCallback() =
        runBlocking {
            val login = "https://issuer.example/login?state=mcp-state&redirect_uri=$callback"
            coEvery { api.start("profiles") } returns McpStartDto(login, "mcp-state")
            repository.connect("profiles") {
                repository.acceptCallback("https://wrong.example/cb?state=mcp-state&code=wrong&iss=https://issuer.example")
                repository.acceptCallback("$callback?state=other&code=wrong&iss=https://issuer.example")
                repository.acceptCallback("$callback?state=mcp-state&state=other&code=wrong&iss=https://issuer.example")
                repository.acceptCallback("$callback?state=mcp-state&code=correct&iss=https://issuer.example")
            }
            val response = slot<McpCompleteDto>()
            coVerify(exactly = 1) { api.complete("profiles", capture(response)) }
            assertEquals("correct", response.captured.code)
            assertEquals("https://issuer.example", response.captured.issuer)
        }

    @Test
    fun refusesAWebCallbackBeforeLaunchingTheProvider() {
        val login = "https://issuer.example/login?state=mcp-state&redirect_uri=https://gaia.example/integrations"
        coEvery { api.start("profiles") } returns McpStartDto(login, "mcp-state")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.connect("profiles") { throw AssertionError("Unexpected browser launch") } }
        }
    }
}
