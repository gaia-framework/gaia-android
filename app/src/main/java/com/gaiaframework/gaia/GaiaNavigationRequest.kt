package com.gaiaframework.gaia

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavKey
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.ui.LocalNavigationGuard
import com.gaiaframework.gaia.core.ui.NavigationGuard
import com.gaiaframework.gaia.core.ui.NavigationRequest

internal sealed interface GaiaNavigationRequest : NavigationRequest {
    data class Destination(
        val route: GaiaRoute,
        val replaceRoot: Boolean = false,
    ) : GaiaNavigationRequest

    data class ImageDraft(
        val image: SavedImageReference,
    ) : GaiaNavigationRequest

    data class RestoreChat(
        val path: String,
    ) : GaiaNavigationRequest
}

// Returning to the list can leave its original detail destination on the stack.
// A fresh generation asks ChatsScreen to select the conversation again, without
// pushing another copy of the same detail route on every restore.
internal fun MutableList<NavKey>.restoreChat(
    path: String,
    generation: Long = System.nanoTime(),
) {
    val existing = indexOfLast { it is GaiaRoute.Chat && it.initialRoute == path }
    val route = GaiaRoute.Chat(path, generation)
    if (existing < 0) {
        add(route)
    } else {
        while (lastIndex > existing) removeAt(lastIndex)
        this[existing] = route
    }
}

/** Rebind retained requests to this host; root Back delegates only after the Settings handler is disabled. */
@Composable
internal fun GaiaNavigationHost(
    backStack: MutableList<NavKey>,
    onImageDraft: (SavedImageReference) -> Unit,
    content: @Composable (NavigationGuard) -> Unit,
) {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val openImageDraft by rememberUpdatedState(onImageDraft)
    var forwardingRootBack by rememberSaveable { mutableStateOf(false) }
    val navigation =
        remember(backStack) {
            NavigationGuard { request ->
                when (request) {
                    NavigationRequest.Back -> backStack.popDestination { forwardingRootBack = true }
                    is GaiaNavigationRequest.Destination ->
                        if (request.replaceRoot) backStack.replaceWith(request.route) else backStack.navigateTo(request.route)
                    is GaiaNavigationRequest.ImageDraft -> openImageDraft(request.image)
                    is GaiaNavigationRequest.RestoreChat -> backStack.restoreChat(request.path)
                }
            }
        }
    CompositionLocalProvider(LocalNavigationGuard provides navigation.takeUnless { forwardingRootBack }) {
        content(navigation)
    }
    LaunchedEffect(forwardingRootBack) {
        if (forwardingRootBack) {
            dispatcher?.onBackPressed()
            forwardingRootBack = false
        }
    }
}
