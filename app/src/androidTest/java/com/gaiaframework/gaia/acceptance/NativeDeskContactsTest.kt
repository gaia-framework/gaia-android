package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkDeskRepository
import com.gaiaframework.gaia.core.network.GoogleIntegrationApi
import com.gaiaframework.gaia.core.network.MicrosoftIntegrationApi
import com.gaiaframework.gaia.core.network.di.DeskNetworkModule
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in test with one synthetic account for each provider and a local contact fixture. */
class NativeDeskContactsTest {
    @Test
    fun nestedPermissionsPermitExplicitAddressBookLookup() {
        val bridge = InstrumentationRegistry.getArguments().getString("nativeDeskContactsBridge")
        assumeTrue("Requires a disposable fixture with simulated contacts", bridge != null)
        runBlocking {
            val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
            try {
                val api = DeskNetworkModule.desk(connection.configuration, connection.client)
                val desk = NetworkDeskRepository(api)
                val google =
                    connection.retrofit
                        .create(GoogleIntegrationApi::class.java)
                        .accounts()
                        .accounts
                        .single()
                val microsoft =
                    connection.retrofit
                        .create(MicrosoftIntegrationApi::class.java)
                        .accounts()
                        .accounts
                        .single()
                for (permission in listOf(google.accountPermissions(), microsoft.accountPermissions())) {
                    check("contacts.read" in permission.enabled && "contacts.read" in permission.granted)
                }
                val selected = mapOf("google" to google.providerAccountId, "microsoft" to microsoft.providerAccountId)
                if (InstrumentationRegistry.getArguments().getString("nativeDeskBriefings") == "true") {
                    val schedules = desk.briefings()
                    check(schedules.isNotEmpty())
                    schedules.forEach { row ->
                        check(selected[row.schedule.provider] == row.schedule.providerAccountId)
                        check(row.status in setOf("scheduled", "available", "unavailable"))
                        if (row.status == "available") check(requireNotNull(row.unread) >= 0)
                    }
                }
                for ((provider, id) in selected) {
                    val result = desk.search("contacts", provider, id, "")
                    check(result.entries.any { it.kind == "contact" && !it.version.isNullOrBlank() && !it.email.isNullOrBlank() })
                }
            } finally {
                connection.close()
            }
        }
    }
}
