package com.gaiaframework.code

import kotlinx.serialization.Serializable

@Serializable
data class DebugSnapshot(
    val state: String,
    val runtime: String,
    val path: String,
    val line: Int? = null,
    val reason: String? = null,
    val output: String = "",
    val breakpoints: List<Int> = emptyList(),
    val frames: List<DebugFrame> = emptyList(),
    val variables: List<DebugVariable> = emptyList(),
    val points: List<DebugPoint>? = null,
    val threads: List<DebugThread> = emptyList(),
    val threadId: Int? = null,
    val frameId: Int? = null,
    val exception: String? = null,
    val screenshot: String? = null,
    val page: String? = null,
    val breakOnExceptions: Boolean = false,
    val watches: List<DebugVariable> = emptyList(),
    val expanded: List<DebugVariable> = emptyList(),
    val browserInput: Boolean? = null,
    val viewportWidth: Int? = null,
    val viewportHeight: Int? = null,
) {
    val resizable get() = viewportWidth != null && viewportHeight != null && BrowserViewport.valid(viewportWidth, viewportHeight)
    val viewport get() =
        when {
            viewportWidth == null && viewportHeight == null -> BrowserViewport.legacy
            resizable -> BrowserViewport(requireNotNull(viewportWidth), requireNotNull(viewportHeight))
            else -> null
        }
    val active get() = state != "ended" && state != "error"
    val paused get() = state == "paused"

    val selectedFrame get() = frameId?.let { selected -> frames.find { it.id == selected } } ?: frames.firstOrNull()
    val sourcePath get() = (selectedFrame?.path ?: path).takeIf(DebugRuntime::safePath)
    val sourceLine get() = (selectedFrame?.line ?: line)?.takeIf { sourcePath != null && it > 0 }
}

@Serializable
data class DebugFrame(
    val name: String,
    val path: String,
    val line: Int,
    val id: Int? = null,
)

@Serializable
data class DebugVariable(
    val name: String,
    val value: String,
    val reference: Int? = null,
)

@Serializable
data class DebugThread(
    val id: Int,
    val name: String,
)

@Serializable
data class DebugPoint(
    val path: String,
    val line: Int,
    val condition: String? = null,
)

@Serializable
data class DebugRuntime(
    val id: String,
    val label: String,
    val extensions: List<String>,
    val features: List<String> = emptyList(),
    val modes: List<String> = listOf("run"),
) {
    fun valid(path: String): Boolean = safePath(path) && extensions.any { it.startsWith(".") && path.endsWith(it) }

    fun initialSources(entry: String): List<String> =
        when {
            id == "browser" && entry.endsWith(".html") -> listOf(".js", ".jsx", ".ts", ".tsx", ".mjs")
            id.startsWith("dotnet") && (entry.endsWith(".csproj") || entry.endsWith(".dll")) -> listOf(".cs")
            else -> emptyList()
        }

    fun validSource(
        entry: String,
        source: String,
    ): Boolean = safePath(source) && initialSources(entry).any(source::endsWith)

    companion object {
        val NODE = DebugRuntime("node", "Node.js", listOf(".js", ".cjs", ".mjs"))
        val PYTHON = DebugRuntime("python", "Python", listOf(".py"))
        val legacy = listOf(NODE, PYTHON)
        private val restricted =
            Regex(
                """\.{1,2}|\.git|\.env(?:\..*)?|\.ssh|\.npmrc|\.netrc|id_rsa|.*\.(?:key|pem|pfx|p12)""",
                RegexOption.IGNORE_CASE,
            )

        fun safePath(path: String): Boolean {
            if (path.length !in 1..511 || path.any { it == '\\' || it == ':' || it.isISOControl() }) return false
            return path.split('/').none { it.isBlank() || it.matches(restricted) }
        }
    }
}
