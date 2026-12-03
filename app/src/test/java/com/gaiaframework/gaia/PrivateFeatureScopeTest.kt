package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.AuthSessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PrivateFeatureScopeTest {
    @Test fun `refresh keeps a private feature owner but another sign in cannot reuse it`() {
        val initial = AuthSessionState.SignedIn(100, 1, "session-one")
        assertEquals(privateFeatureScope(initial), privateFeatureScope(initial.copy(accessTokenExpiresAtEpochSeconds = 200)))
        assertNotEquals(privateFeatureScope(initial), privateFeatureScope(initial.copy(authorizationSessionId = "session-two")))
        assertNotEquals(privateFeatureScope(initial), privateFeatureScope(AuthSessionState.SignedOut))
    }
}
