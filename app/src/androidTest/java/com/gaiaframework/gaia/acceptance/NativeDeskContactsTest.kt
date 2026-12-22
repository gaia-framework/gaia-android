package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkDeskRepository
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.canApprove
import com.gaiaframework.gaia.core.network.GoogleIntegrationApi
import com.gaiaframework.gaia.core.network.MicrosoftIntegrationApi
import com.gaiaframework.gaia.core.network.di.DeskNetworkModule
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.Instant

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
                    if (InstrumentationRegistry.getArguments().getString("nativeDeskMail") == "true") {
                        checkMailReview(desk, provider, id)
                    }
                }
            } finally {
                connection.close()
            }
        }
    }

    // Only an explicitly selected synthetic provider. Never approve an email, even when testing stale reviews.
    private suspend fun checkMailReview(
        desk: NetworkDeskRepository,
        provider: String,
        accountId: String,
    ) {
        val request =
            DeskInput(
                "send",
                provider,
                "Android review",
                accountId,
                body = "Private synthetic review. Do not deliver.",
                to = listOf("reviewer@controlled.example"),
            )
        val original = desk.prepare(request, null)
        check(original.canApprove(Instant.now()))
        val draft = desk.prepare(request.copy(kind = "draft"), original)
        check(draft.id == original.id && draft.revision > original.revision && draft.digest != original.digest)
        check(desk.item(original.id) == draft)
        val revised = desk.prepare(request.copy(title = "Updated Android review"), draft)
        check(revised.revision > draft.revision && revised.digest != original.digest)
        check(desk.decide(revised, false).status == "cancelled")
        val messageId =
            if (provider == "google") {
                desk
                    .search("mail", provider, accountId, "Release")
                    .entries
                    .first()
                    .id
            } else {
                requireNotNull(InstrumentationRegistry.getArguments().getString("nativeDeskOutlookMessage"))
            }
        check(desk.messageLink(provider, accountId, messageId).isNotBlank())
    }
}
