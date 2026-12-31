package com.gaiaframework.code.browser

import com.gaiaframework.code.BrowserInput
import com.gaiaframework.code.BrowserViewport
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/** A gesture or control binds to a specific observed session and version. No automatic replay. */
class BrowserCommand private constructor(
    val op: String,
    internal val fields: JsonObjectBuilder.(BrowserSession) -> Unit = {},
) {
    companion object {
        val takeover = BrowserCommand("takeover")
        val release = BrowserCommand("release")
        val close = BrowserCommand("close")
        val back = BrowserCommand("back")
        val forward = BrowserCommand("forward")
        val reload = BrowserCommand("reload")

        fun click(
            x: Int,
            y: Int,
        ) = BrowserCommand("click") {
            require(it.viewport.contains(x, y))
            put("x", x)
            put("y", y)
        }

        fun scroll(
            x: Int,
            y: Int,
            dx: Int,
            dy: Int,
        ) = BrowserCommand("scroll") {
            BrowserInput.Scroll(x, y, dx, dy, it.viewport)
            put("x", x)
            put("y", y)
            put("deltaX", dx)
            put("deltaY", dy)
        }

        fun key(key: String) =
            BrowserCommand("key") {
                require(key in BrowserInput.supportedKeys())
                put("key", key)
            }

        fun text(value: String) =
            BrowserCommand("text") {
                require(BrowserInput.validText(value))
                put("text", value)
            }

        fun resize(viewport: BrowserViewport) =
            BrowserCommand("resize") {
                put("width", viewport.width)
                put("height", viewport.height)
            }

        fun navigate(
            target: BrowserTarget,
            address: String,
            newTab: Boolean,
        ) = BrowserCommand(if (newTab) "newTab" else "navigate") {
            require(it.targetId == target.id && it.kind == target.kind && target.accepts(address))
            put("address", address)
        }

        fun tab(
            id: String,
            close: Boolean,
        ) = BrowserCommand(if (close) "closeTab" else "selectTab") {
            require(id.isNotBlank() && it.tabs.singleOrNull { tab -> tab.id == id } != null)
            put("tabId", id)
        }
    }
}
