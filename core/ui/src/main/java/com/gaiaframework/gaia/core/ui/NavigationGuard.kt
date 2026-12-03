package com.gaiaframework.gaia.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Navigation intent retained by a screen, without retaining an Activity or navigator callback. */
interface NavigationRequest {
    data object Back : NavigationRequest
}

/** A screen can defer a request, then apply it through the current host after confirmation. */
class NavigationGuard(
    private val onNavigate: (NavigationRequest) -> Unit,
) {
    private var interceptor: ((NavigationRequest) -> Unit)? = null

    fun register(interceptor: (NavigationRequest) -> Unit): () -> Unit {
        this.interceptor = interceptor
        return { if (this.interceptor === interceptor) this.interceptor = null }
    }

    fun navigate(request: NavigationRequest) {
        interceptor?.invoke(request) ?: proceed(request)
    }

    fun proceed(request: NavigationRequest) = onNavigate(request)

    fun back() = navigate(NavigationRequest.Back)
}

val LocalNavigationGuard = staticCompositionLocalOf<NavigationGuard?> { null }
