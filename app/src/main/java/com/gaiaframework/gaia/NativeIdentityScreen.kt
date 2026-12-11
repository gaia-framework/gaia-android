package com.gaiaframework.gaia

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.gaiaframework.gaia.feature.memory.identity.IdentityScreen
import com.gaiaframework.gaia.feature.memory.identity.IdentityViewModel

@Composable
internal fun NativeIdentityScreen(
    assistantId: String?,
    projectId: String?,
    openRoute: (String) -> Unit,
) {
    SessionContent { owner ->
        val model = hiltViewModel<IdentityViewModel>(viewModelStoreOwner = owner, key = "identity:${assistantId ?: "builtin"}:$projectId")
        IdentityScreen(assistantId, if (assistantId == null) "GAIA" else "Assistant", model, projectId) { conversation, message ->
            openRoute("chat/${android.net.Uri.encode(conversation)}?messageId=${android.net.Uri.encode(message)}")
        }
    }
}
