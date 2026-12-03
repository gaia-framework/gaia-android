package com.gaiaframework.gaia

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertTrue

/** Two distinct real image uploads; caption validation does not establish spoken accuracy. */
internal class NativeVoiceTwoImageJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
) {
    fun verify() {
        val model = fixture.viewModel
        val previousRevision = model.sessionState.value.acceptedTextRevision

        compose.onNodeWithText("Type to GAIA").performScrollTo().performTextInput("   ")
        compose.onNodeWithContentDescription("Attach images").performScrollTo().performClick()

        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("2 images attached").fetchSemanticsNodes().isNotEmpty()
        }
        // The composer clears; the saved image-only caption remains visible.

        compose.onNode(hasContentDescription("Send") and isEnabled()).performScrollTo().performClick()

        compose.waitUntil(15_000) {
            val current = model.sessionState.value
            current.acceptedTextRevision > previousRevision &&
                current.typedInputs.any { it.text.isBlank() && it.imageMediaIds.distinct().size == 2 }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Remove images").fetchSemanticsNodes().isEmpty()
        }

        compose.onNodeWithText("Type to GAIA").performScrollTo().performTextInput(
            "Read the verification codes in both images I just sent. Give both exact codes from the images without calling tools.",
        )
        compose.onNode(hasContentDescription("Send") and isEnabled()).performScrollTo().performClick()

        compose.waitUntil(60_000) {
            val captions =
                model.sessionState.value.captions
                    .filter { it.speaker == "assistant" }
                    .joinToString(" ") { it.text }
            val normalized = normalize(captions)
            Regex("lantern926(?![0-9])").containsMatchIn(normalized) && Regex("orchid417(?![0-9])").containsMatchIn(normalized)
        }

        assertTrue(model.sessionState.value.acceptedTextRevision > previousRevision)

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Remove images").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun normalize(text: String): String {
        val digits = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

        return text
            .lowercase(java.util.Locale.ROOT)
            .replace(Regex("""\b(?:dash|hyphen)\b"""), "")
            .replace(Regex("""\b(?:zero|one|two|three|four|five|six|seven|eight|nine)\b""")) { digits.indexOf(it.value).toString() }
            .replace(Regex("[^a-z0-9]"), "")
    }
}
