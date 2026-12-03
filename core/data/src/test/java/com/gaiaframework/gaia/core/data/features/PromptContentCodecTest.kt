package com.gaiaframework.gaia.core.data.features

import org.junit.Assert.assertEquals
import org.junit.Test

class PromptContentCodecTest {
    @Test
    fun `variable braces round trip without platform dependent regular expression syntax`() {
        val template = "Say hello to {{name}} and {{name}} again."

        val encoded = PromptContentCodec.encode(template)

        assertEquals(template, PromptContentCodec.decode(encoded))
        assertEquals(listOf("name"), PromptContentCodec.variables(template))
    }
}
