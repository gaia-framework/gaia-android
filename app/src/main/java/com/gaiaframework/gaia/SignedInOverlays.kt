package com.gaiaframework.gaia

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.ui.LocalOpenToolSettings
import com.gaiaframework.gaia.core.ui.NavigationGuard
import com.gaiaframework.gaia.feature.integrations.desk.DeskOverlay

@Composable
internal fun SignedInOverlays(
    navigation: NavigationGuard,
    imageDraft: Pair<String, SavedImageReference>?,
    dismissImage: () -> Unit,
) {
    imageDraft?.let { draft -> NativeImageDraftChat(draft.first, draft.second, dismissImage) }
    val tools = { navigation.navigate(GaiaNavigationRequest.Destination(GaiaRoute.DeskTools)) }
    CompositionLocalProvider(LocalOpenToolSettings provides tools) {
        DeskOverlay { prompt ->
            val chat = GaiaRoute.Chat("chat/new", requestGeneration = System.nanoTime(), deskPrompt = prompt)
            navigation.navigate(GaiaNavigationRequest.Destination(chat))
        }
    }
}
