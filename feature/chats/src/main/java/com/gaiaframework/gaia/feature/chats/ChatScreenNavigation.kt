package com.gaiaframework.gaia.feature.chats

/** Host navigation callbacks; conversation selection remains owned by the chat screen. */
class ChatScreenNavigation(
    val onOpenLink: ((String) -> Unit)? = null,
    val onDetailChanged: (Boolean) -> Unit = {},
    val onOpenDesktop: ((String) -> Unit)? = null,
    val onOpenIdentity: ((String?, String?) -> Unit)? = null,
)

internal fun ChatsUiState.visibleConversationId(screenIsVisible: Boolean): String? =
    selectedConversationId.takeIf { screenIsVisible && !showConversationList }
