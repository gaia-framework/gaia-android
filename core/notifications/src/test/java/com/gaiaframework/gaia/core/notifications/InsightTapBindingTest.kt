package com.gaiaframework.gaia.core.notifications

import android.app.NotificationManager
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightTapBindingTest {
    private val server =
        EnvironmentConfiguration(
            "development",
            "https://example.invalid/api/v1/",
            "https://example.invalid/",
            "client",
            "",
            "",
            "",
            confirmedIssuer = "https://example.invalid",
            serverGeneration = "selected-profile",
        )
    private val owner = AuthSessionState.SignedIn(123L, 2L, "original-session")
    private val link = "gaia://insights/abc?notificationId=notice"

    @Test fun firstDeliveryCanCreateTheChannelButAnExplicitBlockPreventsPosting() {
        assertTrue(canPostGaiaUpdates(true, null))
        assertTrue(canPostGaiaUpdates(true, NotificationManager.IMPORTANCE_DEFAULT))
        assertFalse(canPostGaiaUpdates(true, NotificationManager.IMPORTANCE_NONE))
        assertFalse(canPostGaiaUpdates(false, NotificationManager.IMPORTANCE_DEFAULT))
    }

    @Test fun restoredSessionRetainsAnOpaqueBindingOnlyForTheOriginalTap() {
        val binding = requireNotNull(server.insightTapBinding(owner, link))
        val restored = owner.copy(generation = 1L, sessionGeneration = 1L, accessTokenExpiresAtEpochSeconds = 456L)
        assertEquals(binding, server.insightTapBinding(restored, link))
        assertFalse(binding.contains(owner.authorizationSessionId))
        assertFalse(binding.contains(link))
        assertNotEquals(binding, server.insightTapBinding(owner.copy(authorizationSessionId = "another-session"), link))
        assertNotEquals(binding, server.copy(serverGeneration = "reselected").insightTapBinding(owner, link))
        assertNotEquals(binding, server.copy(confirmedIssuer = "https://other.invalid").insightTapBinding(owner, link))
        assertNotEquals(binding, server.copy(apiBaseUrl = "https://other.invalid/api/v1/").insightTapBinding(owner, link))
        assertNotEquals(binding, server.insightTapBinding(owner, link.replace("abc", "xyz")))
        assertNotEquals(binding, server.insightTapBinding(owner, link.replace("notice", "another")))
    }

    @Test fun incompleteIdentityCannotBindOrValidateATap() {
        assertNull(server.insightTapBinding(owner.copy(authorizationSessionId = ""), link))
        assertNull(server.copy(serverGeneration = null).insightTapBinding(owner, link))
        assertNull(server.copy(confirmedIssuer = null).insightTapBinding(owner, link))
    }

    @Test fun decodedHostAndInternalScopeNamesCannotSkipTheTapGuard() {
        for (value in listOf("insights", "insights/abc", " /insights/abc ", "insights-project", "insights-assistant/abc")) {
            assertTrue(value.isInsightRoutePrefix())
        }
        assertFalse("chat/insights".isInsightRoutePrefix())
        assertFalse("insights-other".isInsightRoutePrefix())
    }
}
