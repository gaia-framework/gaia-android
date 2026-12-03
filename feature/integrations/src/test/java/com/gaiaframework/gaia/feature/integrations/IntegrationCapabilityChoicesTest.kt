package com.gaiaframework.gaia.feature.integrations

import com.gaiaframework.gaia.core.model.IntegrationCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class IntegrationCapabilityChoicesTest {
    @Test
    fun `groups retain all provider permissions including future services`() {
        listOf(
            linkedMapOf("gmail" to "Gmail", "drive" to "Google Drive", "calendar" to "Calendar"),
            linkedMapOf("outlook" to "Outlook", "onedrive" to "OneDrive", "calendar" to "Calendar"),
        ).forEach { services ->
            val mail = services.keys.first()
            val files = services.keys.elementAt(1)
            val capabilities =
                listOf(
                    IntegrationCapability("$mail.read", "Read mail"),
                    IntegrationCapability("$mail.send", "Send mail"),
                    IntegrationCapability("$files.read", "Read files"),
                    IntegrationCapability("calendar.read", "Read calendar"),
                    IntegrationCapability("calendar.write", "Change calendar"),
                    IntegrationCapability("future.read", "Future service"),
                )

            val groups = integrationCapabilityGroups(capabilities, services)

            assertEquals(services.values.toList() + "Other access", groups.map { it.label })
            assertEquals(capabilities, groups.flatMap { it.capabilities })
            assertSame(capabilities.first(), groups.first().capabilities.first())
        }
    }

    @Test
    fun `empty catalog has no empty service headings`() {
        assertEquals(emptyList<IntegrationCapabilityGroup>(), integrationCapabilityGroups(emptyList(), mapOf("gmail" to "Gmail")))
    }
}
