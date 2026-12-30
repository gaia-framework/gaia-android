package com.gaiaframework.code.browser

import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.DebugRuntime
import kotlinx.serialization.Serializable
import java.net.URI

private val webEntry = Regex("""\.(html?|[cm]?[jt]sx?)$""", RegexOption.IGNORE_CASE)

/** Browser control stays available during agent work as well as review. */
fun CodeCapabilities.supportsBrowser(task: CodeSession): Boolean =
    supported &&
        task.accessMode != "read" &&
        browserSessions &&
        interactive &&
        canReview &&
        task.routine == null &&
        targets.singleOrNull { it.id == task.targetId }?.interactive == true

/** Only opening a new workspace snapshot depends on review. Existing tabs remain usable. */
val CodeSession.workspacePreviewReady: Boolean get() = state == "review" && review != null

@Serializable
data class BrowserActivity(
    val target: String,
    val controller: String,
    val title: String,
    val count: Int,
)

@Serializable
data class BrowserTarget(
    val id: String,
    val label: String,
    val kind: String,
    val origins: List<String> = emptyList(),
    val hint: String? = null,
) {
    val connected get() = kind == "chrome" || kind == "computer"
    val available get() = id.isNotBlank() && label.isNotBlank() && (connected || kind == "workspace" || kind == "private")

    fun accepts(address: String): Boolean {
        if (address.isBlank() || address != address.trim() || address.any { it == '\\' || it.isISOControl() }) return false
        if (kind == "workspace") {
            return DebugRuntime.safePath(address) && webEntry.containsMatchIn(address)
        }
        if (address.length > 2048 || origins.isEmpty()) return false
        val site = origin(address) ?: return false
        return origins.any { origin(it) == site }
    }

    private fun origin(address: String): Pair<String, Int>? {
        val url = runCatching { URI(address) }.getOrNull() ?: return null
        val scheme = url.scheme?.lowercase() ?: return null
        val host = url.host?.lowercase() ?: return null
        if (scheme != "https" || url.rawUserInfo != null || url.port > 65535) return null
        return host to if (url.port < 0) 443 else url.port
    }
}

@Serializable
data class BrowserTab(
    val id: String,
    val title: String,
    val active: Boolean,
)

@Serializable
data class BrowserEvent(
    val id: String,
    val title: String,
    val at: String,
    val actor: String,
)

@Serializable
class BrowserSession(
    val id: String,
    val version: Long,
    val targetId: String,
    val kind: String,
    val label: String,
    val controller: String,
    val address: String,
    val width: Int,
    val height: Int,
    val jpeg: String? = null,
    val actions: Set<String> = emptySet(),
    val tabs: List<BrowserTab> = emptyList(),
    val events: List<BrowserEvent> = emptyList(),
    val agentAllowed: Boolean = false,
) {
    val human get() = controller == "human"
    val viewport get() = BrowserViewport(width, height)
    val activeTab get() = tabs.singleOrNull { it.active }

    fun allows(op: String): Boolean =
        op in actions &&
            when (op) {
                "close" -> true
                "takeover" -> controller == "agent"
                "release" -> human && agentAllowed
                "newTab", "closeTab", "navigate" -> human && kind != "chrome"
                else -> human
            }

    internal fun checked(): BrowserSession {
        require(id.isNotBlank() && version >= 0 && targetId.isNotBlank())
        require(controller in setOf("human", "agent") && BrowserViewport.valid(width, height))
        require(jpeg == null || jpeg.length <= 2_800_000)
        return this
    }
}

@Serializable
data class BrowserCatalog(
    val targets: List<BrowserTarget>,
    val session: BrowserSession? = null,
)
