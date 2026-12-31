package com.gaiaframework.gaia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CodeRouteTest {
    @Test
    fun githubSetupIsAnInternalRouteAndOnlyReturnsToCodeFromItsOwnFlow() {
        val setup = GaiaRoute.Integrations(fromCode = true)
        assertEquals(setup, nativeActionRoute("code/github"))
        assertFalse(nativeDeepLinkRoute("code/github", 7L) == setup)
        val result =
            com.gaiaframework.gaia.core.model.NativeExternalReturn(
                8L,
                com.gaiaframework.gaia.core.model.NativeExternalFlow.INTEGRATION,
                "github",
                com.gaiaframework.gaia.core.model.NativeExternalStatus.SUCCESS,
            )
        val returned = GaiaRoute.Integrations(result)
        assertEquals(returned.copy(fromCode = true), returned.withCodeReturn(setup))
        assertEquals(returned, returned.withCodeReturn(GaiaRoute.Integrations()))
        val other = GaiaRoute.Integrations(result.copy(provider = "google"))
        assertEquals(other, other.withCodeReturn(setup))
    }

    @Test
    fun onlyChatTaskShortcutsReturnStraightToChat() {
        val session = GaiaRoute.Code("task-1", 7L)
        assertEquals(session.copy(fromChat = true), session.markChatHandoff(GaiaRoute.Chats))
        assertEquals(session.copy(fromChat = true), session.markChatHandoff(GaiaRoute.Chat("chat/one", 123L)))
        assertEquals(session, session.markChatHandoff(GaiaRoute.More))
        assertEquals(GaiaRoute.Code(), GaiaRoute.Code().markChatHandoff(GaiaRoute.Chats))
    }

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
