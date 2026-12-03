package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.network.ApiKeysApi
import com.gaiaframework.gaia.core.network.PersonalApiKeyDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkApiKeyRepositoryTest {
    @Test fun `refresh excludes revoked keys from the active key list`() =
        runBlocking {
            val api = mockk<ApiKeysApi>()
            coEvery { api.keys() } returns
                listOf(
                    PersonalApiKeyDto("active", "Keep", "2026-10-17T12:00:00Z"),
                    PersonalApiKeyDto("revoked", "Old", "2026-10-17T12:00:00Z", revokedAt = "2026-10-17T12:01:00Z"),
                )
            assertEquals(listOf("active"), NetworkApiKeyRepository(api).keys().map { it.id })
        }
}
