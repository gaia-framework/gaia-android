package com.gaiaframework.gaia.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ChatCompanion { Off, Activity, Expressive }

@Serializable
enum class BackgroundCompanion { Off, Important, All }

@Serializable
enum class CompanionStyle { Balanced, Calm, Lively }

@Serializable
data class CompanionPreferences(
    val enabled: Boolean = true,
    val auto: Boolean = false,
    val style: CompanionStyle = CompanionStyle.Balanced,
    val still: Boolean = false,
    val personalize: Boolean = false,
    val text: ChatCompanion = ChatCompanion.Off,
    val background: BackgroundCompanion = BackgroundCompanion.Off,
)

data class CompanionRun(
    val run: Run,
    val hasText: Boolean,
)
