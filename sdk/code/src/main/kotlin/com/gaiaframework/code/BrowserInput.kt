package com.gaiaframework.code

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/** Bounded input for a running, isolated browser. No URL, script or arbitrary protocol command. */
sealed class BrowserInput(
    private val operation: String,
) {
    class Text(
        internal val text: String,
    ) : BrowserInput("text") {
        init {
            require(validText(text))
        }
    }

    class Key(
        internal val key: String,
    ) : BrowserInput("key") {
        init {
            require(key in keys)
        }
    }

    class Scroll(
        internal val x: Int,
        internal val y: Int,
        internal val deltaX: Int,
        internal val deltaY: Int,
        internal val viewport: BrowserViewport = BrowserViewport.legacy,
    ) : BrowserInput("scroll") {
        init {
            require(viewport.contains(x, y))
            require(deltaX in -1200..1200 && deltaY in -1200..1200)
            require(deltaX != 0 || deltaY != 0)
        }
    }

    class Resize(
        internal val viewport: BrowserViewport,
    ) : BrowserInput("resize")

    object Back : BrowserInput("back")

    object Forward : BrowserInput("forward")

    object Reload : BrowserInput("reload")

    internal fun writeTo(builder: JsonObjectBuilder) {
        builder.put("operation", operation)
        when (this) {
            is Text -> builder.put("text", text)
            is Key -> builder.put("key", key)
            is Resize -> {
                builder.put("width", viewport.width)
                builder.put("height", viewport.height)
            }
            is Scroll -> {
                builder.put("x", x)
                builder.put("y", y)
                builder.put("deltaX", deltaX)
                builder.put("deltaY", deltaY)
            }
            Back, Forward, Reload -> Unit
        }
    }

    companion object {
        const val MAX_TEXT = 1024

        private val keys =
            setOf(
                "Enter",
                "Tab",
                "Shift+Tab",
                "Escape",
                "Backspace",
                "Delete",
                "ArrowUp",
                "ArrowDown",
                "ArrowLeft",
                "ArrowRight",
                "Home",
                "End",
                "PageUp",
                "PageDown",
                "Space",
            )

        fun supportedKeys(): List<String> = keys.toList()

        fun validText(text: String): Boolean =
            text.length in 1..MAX_TEXT &&
                text.none { it.isISOControl() } &&
                text.toByteArray().toString(Charsets.UTF_8) == text
    }
}
