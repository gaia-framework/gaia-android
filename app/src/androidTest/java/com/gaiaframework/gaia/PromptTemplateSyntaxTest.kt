package com.gaiaframework.gaia

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gaiaframework.gaia.core.model.PromptTemplateSyntax
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PromptTemplateSyntaxTest {
    @Test
    fun variableBracesCompileAndRenderOnAndroidRuntime() {
        val template = "Say hello to {{name}}."

        assertEquals(listOf("name"), PromptTemplateSyntax.variables(template))
        assertEquals("Say hello to GAIA.", PromptTemplateSyntax.render(template, mapOf("name" to "GAIA")))
    }
}
