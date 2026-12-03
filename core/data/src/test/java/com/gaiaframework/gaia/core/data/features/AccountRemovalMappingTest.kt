package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.network.dto.AccountProfileDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountRemovalMappingTest {
    @Test fun `current user role survives transport mapping with backwards compatible absence`() {
        val json = Json { ignoreUnknownKeys = true }
        val owner = json.decodeFromString<AccountProfileDto>("""{"id":"fixture","email":"fixture@example.invalid","role":"owner"}""")
        assertEquals("owner", AccountJsonMapper.profile(owner).role)
        assertNull(AccountJsonMapper.profile(AccountProfileDto("fixture")).role)
    }
}
