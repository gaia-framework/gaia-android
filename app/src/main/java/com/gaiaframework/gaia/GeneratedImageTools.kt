package com.gaiaframework.gaia

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.feature.media.ChatLayerAction

@Composable
internal fun GeneratedImageTools(reference: SavedImageReference) {
    if (reference.generationModel != null) {
        SessionContent { owner ->
            ChatLayerAction(reference, hiltViewModel(viewModelStoreOwner = owner))
        }
    }
}
