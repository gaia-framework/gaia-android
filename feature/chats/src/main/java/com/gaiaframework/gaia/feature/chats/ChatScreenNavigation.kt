package com.gaiaframework.gaia.feature.chats

/** Host navigation and the optional in-app Desk starter. Chat owns conversation selection. */
class ChatScreenNavigation(
    val onOpenLink: ((String) -> Unit)? = null,
    val onDetailChanged: (Boolean) -> Unit = {},
    val onOpenDesktop: ((String) -> Unit)? = null,
    val onOpenIdentity: ((String?, String?) -> Unit)? = null,
    val deskPrompt: String? = null,
)

internal fun ChatsUiState.visibleConversationId(screenIsVisible: Boolean): String? =
    selectedConversationId.takeIf { screenIsVisible && !showConversationList }
