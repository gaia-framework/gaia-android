package com.gaiaframework.gaia.core.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActiveConversationTracker
    @Inject
    constructor() {
        private val mutableConversationId = MutableStateFlow<String?>(null)
        private val mutableAppForeground = MutableStateFlow(false)
        val conversationId = mutableConversationId.asStateFlow()
        val isAppForeground get() = mutableAppForeground.value

        fun setActive(conversationId: String?) {
            mutableConversationId.value = conversationId
        }

        fun setAppForeground(foreground: Boolean) {
            mutableAppForeground.value = foreground
        }

        fun isVisible(conversationId: String): Boolean = mutableAppForeground.value && mutableConversationId.value == conversationId
    }
