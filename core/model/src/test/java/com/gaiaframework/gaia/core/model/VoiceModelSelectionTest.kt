package com.gaiaframework.gaia.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceModelSelectionTest {
    private val first = VoiceModel("openai:first", "First", "openai", "first")
    private val preferred = first.copy(id = "openai:preferred", providerModel = "preferred")
    private val other = first.copy(id = "other:preferred", provider = "other", providerModel = "preferred")
    private val models = listOf(first, other, preferred)

    @Test fun inheritedChoiceUsesTheAdvertisedDefaultWithinItsProvider() {
        assertEquals(preferred, resolveVoiceModel(models, "openai", "", "preferred"))
        assertEquals(first, resolveVoiceModel(models, "openai", "", "missing"))
    }

    @Test fun explicitSelectionWinsAndUnknownExplicitIdsRemainUnresolved() {
        assertEquals(first, resolveVoiceModel(models, "openai", "first", "preferred"))
        assertNull(resolveVoiceModel(models, "openai", "missing", "preferred"))
        assertNull(resolveVoiceModel(models, "missing-provider", "", "preferred"))
    }
}
