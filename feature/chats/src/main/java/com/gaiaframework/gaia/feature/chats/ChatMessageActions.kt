package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage

internal fun ConversationMessage.audioActionLabel(speaking: Boolean): Int =
    when {
        speaking -> R.string.gaia_chats_stop_speech
        voice?.kind == "spoken" -> R.string.gaia_chats_play_original_audio
        else -> R.string.gaia_chats_speak_message
    }

/** Copy the answer itself, excluding hidden reasoning and structured tool/media data. */
internal fun ConversationMessage.copyableText(): String =
    content.filter { it.type == "text" }.mapNotNull { it.text?.takeIf(String::isNotBlank) }.joinToString("\n\n")
