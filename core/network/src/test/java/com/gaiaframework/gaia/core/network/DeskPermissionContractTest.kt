package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationAccountDto
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationAccountDto
import com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationCapabilitiesDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DeskPermissionContractTest {
    private val base =
        """
        "providerAccountId":"one",
        "providerAccountUsername":"owner",
        "grantedCapabilities":["calendar.read"],
        "enabledCapabilities":["calendar.read"],
        "isDefaultFor":["calendar"]
        """.trimIndent()
    private val extra =
        """
        "deskPermissions":{
          "granted":["contacts.read","contacts.read"],
          "enabled":["contacts.read","contacts.write"],
          "missing":["contacts.write"],
          "isDefaultFor":["contacts"]
        }
        """.trimIndent()

    @Test
    fun legacyAndVersionTwoResponsesKeepScopesAndDefaultsSeparate() {
        val legacy = Json.decodeFromString<MicrosoftIntegrationAccountDto>("{$base}").accountPermissions()
        assertEquals(listOf("calendar.read"), legacy.enabled)
        val google = Json.decodeFromString<GoogleIntegrationAccountDto>("{$base,$extra}").accountPermissions()
        val microsoft = Json.decodeFromString<MicrosoftIntegrationAccountDto>("{$base,$extra}").accountPermissions()
        assertEquals(google, microsoft)
        assertEquals(listOf("calendar.read", "contacts.read"), google.granted)
        assertEquals(listOf("calendar.read", "contacts.read", "contacts.write"), google.enabled)
        assertEquals(listOf("contacts.write"), google.missing)
        assertEquals(listOf("calendar", "contacts"), google.isDefaultFor)
    }

    @Test
    fun legacyPermissionWritesOmitVersionAndDeskRemovalSendsItEvenWithNoEnabledScopes() {
        val old = """{"enabledCapabilities":["calendar.read"]}"""
        val removal = """{"enabledCapabilities":[],"capabilityVersion":2}"""
        val legacy = listOf("calendar.read")
        assertEquals(old, Json.encodeToString(GoogleIntegrationCapabilitiesDto(legacy)))
        assertEquals(old, Json.encodeToString(MicrosoftIntegrationCapabilitiesDto(legacy)))
        assertEquals(removal, Json.encodeToString(GoogleIntegrationCapabilitiesDto(emptyList(), 2)))
        assertEquals(removal, Json.encodeToString(MicrosoftIntegrationCapabilitiesDto(emptyList(), 2)))
    }

    @Test
    fun contradictoryGrantAndMissingPermissionFailsClosed() {
        val json = "{$base,$extra,\"missingCapabilities\":[\"contacts.read\"]}"
        val account = Json.decodeFromString<GoogleIntegrationAccountDto>(json)
        assertFalse("contacts.read" in account.accountPermissions().granted)
    }
}
