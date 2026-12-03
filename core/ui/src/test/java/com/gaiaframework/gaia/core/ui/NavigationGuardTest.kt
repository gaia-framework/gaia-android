package com.gaiaframework.gaia.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationGuardTest {
    @Test fun `navigation is deferred until a screen releases it and stale disposal keeps the active guard`() {
        var navigations = 0
        val guard = NavigationGuard { navigations++ }
        var pending: NavigationRequest? = null
        val old = guard.register { pending = it }
        guard.back()
        assertEquals(0, navigations)
        guard.proceed(checkNotNull(pending))
        assertEquals(1, navigations)
        val current = guard.register { pending = it }
        old()
        guard.back()
        assertEquals(1, navigations)
        guard.proceed(checkNotNull(pending))
        assertEquals(2, navigations)
        current()
        guard.back()
        assertEquals(3, navigations)
    }

    @Test fun `retained requests are applied to the replacement host`() {
        var previous = 0
        var current = 0
        var request: NavigationRequest? = null
        val old = NavigationGuard { previous++ }
        old.register { request = it }
        old.back()
        val replacement = NavigationGuard { current++ }
        replacement.proceed(checkNotNull(request))
        assertEquals(0, previous)
        assertEquals(1, current)
    }
}
