package com.gaiaframework.gaia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CodeRouteTest {
    @Test
    fun onlyInternalActionsCanAddressACodeSession() {
        assertEquals(GaiaRoute.Code("abc_X-2", 7L), nativeActionRoute("code?session=abc_X-2", 7L))
        assertEquals(GaiaRoute.Code(), nativeActionRoute("code"))
        assertFalse(nativeDeepLinkRoute("code?session=abc_X-2", 7L) is GaiaRoute.Code)
        listOf("", "../other", "id&session=other", "x%2Fz", "x#frag", "z".repeat(129)).forEach {
            assertFalse(nativeActionRoute("code?session=$it") is GaiaRoute.Code)
        }
    }
}
