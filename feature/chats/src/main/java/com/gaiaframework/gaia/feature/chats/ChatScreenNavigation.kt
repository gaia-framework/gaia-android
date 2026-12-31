package com.gaiaframework.gaia.feature.chats

import androidx.compose.runtime.Composable
import com.gaiaframework.code.CodeCapabilities

/** Host navigation and the optional in-app Desk starter. Chat owns conversation selection. */
class ChatScreenNavigation(
    val onOpenLink: ((String) -> Unit)? = null,
    val onDetailChanged: (Boolean) -> Unit = {},
    val onOpenDesktop: ((String) -> Unit)? = null,
    val onOpenIdentity: ((String?, String?) -> Unit)? = null,
    val deskPrompt: String? = null,
    val code: ChatCodeNavigation? = null,
)

class ChatCodeNavigation(
    val openCode: (String?) -> Unit,
    val manageGithub: () -> Unit,
    val taskPanel: (@Composable (origin: String, id: String, back: () -> Unit) -> Unit)? = null,
    val companion: @Composable (String, String?, CodeCapabilities) -> Unit = { _, _, _ -> },
)

internal fun ChatsUiState.visibleConversationId(screenIsVisible: Boolean): String? =
    selectedConversationId.takeIf { screenIsVisible && !showConversationList }
