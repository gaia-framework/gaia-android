package com.gaiaframework.code

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class DebugAction(
    val wire: String,
    val title: String,
    val feature: String? = null,
) {
    START("start", "Start debugger"),
    RESTART("restart", "Restart"),
    BREAKPOINTS("breakpoints", "Update breakpoints"),
    NEXT("next", "Step over"),
    STEP_IN("stepIn", "Step in"),
    STEP_OUT("stepOut", "Step out"),
    CONTINUE("continue", "Continue"),
    PAUSE("pause", "Pause"),
    STOP("stop", "Stop debugger"),
    THREAD("thread", "Select thread", "threads"),
    FRAME("frame", "Select frame"),
    EXPAND("expand", "Inspect", "variables"),
    WATCH("watch", "Watch", "watches"),
    EXCEPTIONS("exceptions", "Pause on exceptions", "exceptions"),
    CAPTURE("capture", "Capture page", "browser"),
    CLICK("click", "Click", "browser"),
    BROWSER_INPUT("browserInput", "Interact with page", "browserInput"),
    ;

    fun available(debug: DebugSnapshot?) =
        when (this) {
            START -> debug?.active != true
            STOP -> debug?.active == true
            PAUSE, CLICK -> debug?.state == "running"
            BROWSER_INPUT -> debug?.state == "running" && debug.runtime == "browser" && debug.browserInput != false
            BREAKPOINTS, EXCEPTIONS, RESTART, CAPTURE -> debug?.paused == true || debug?.state == "running"
            else -> debug?.paused == true
        }
}

class DebugRequest(
    val action: DebugAction,
    val runtime: DebugRuntime? = null,
    val path: String? = null,
    lines: Collection<Int> = emptyList(),
    val mode: String? = null,
    conditions: Map<Int, String> = emptyMap(),
    val frameId: Int? = null,
    val threadId: Int? = null,
    val reference: Int? = null,
    val expression: String? = null,
    val enabled: Boolean? = null,
    val x: Int? = null,
    val y: Int? = null,
    val breakpointPath: String? = null,
    val input: BrowserInput? = null,
    val viewport: BrowserViewport? = null,
) {
    val lines = lines.distinct().sorted()
    val conditions = conditions.toMap()

    init {
        require(this.lines.size <= MAX_BREAKPOINTS && this.lines.all { it in 1..MAX_LINE })
        if (action == DebugAction.START) {
            require(runtime != null && path != null && runtime.valid(path))
            if (breakpointPath != null) require(this.lines.isNotEmpty() && runtime.validSource(path, breakpointPath))
            require(mode == null || (mode in setOf("run", "test") && mode in runtime.modes))
        } else {
            require(runtime == null && mode == null && breakpointPath == null)
            if (path != null) require(action == DebugAction.BREAKPOINTS && DebugRuntime.safePath(path))
            require(action == DebugAction.BREAKPOINTS || this.lines.isEmpty())
        }
        require(
            conditions.isEmpty() ||
                action == DebugAction.BREAKPOINTS ||
                (action == DebugAction.START && "conditional" in requireNotNull(runtime).features),
        )
        require(conditions.all { (n, value) -> n in this.lines && validCondition(value) })
        require((action == DebugAction.THREAD) == (threadId != null) && (threadId == null || threadId >= 0))
        require((action == DebugAction.FRAME) == (frameId != null) && (frameId == null || frameId >= 0))
        require((action == DebugAction.EXPAND) == (reference != null) && (reference == null || reference > 0))
        require((action == DebugAction.WATCH) == (expression != null) && (expression == null || validWatch(expression)))
        require((action == DebugAction.EXCEPTIONS) == (enabled != null))
        require((action == DebugAction.BROWSER_INPUT) == (input != null))
        if (viewport != null && action != DebugAction.CLICK) {
            require(action == DebugAction.START && runtime?.id == "browser" && "browserViewport" in runtime.features)
        }
        if (action == DebugAction.CLICK) {
            require(x != null && y != null && (viewport ?: BrowserViewport.legacy).contains(x, y))
        } else {
            require(x == null && y == null)
        }
    }

    fun allowed(
        debug: DebugSnapshot?,
        adapters: List<DebugRuntime>?,
    ): Boolean {
        if (!action.available(debug)) return false
        val catalog = adapters ?: DebugRuntime.legacy
        if (action == DebugAction.START) {
            return runtime in catalog &&
                (adapters != null || (mode == null && conditions.isEmpty() && breakpointPath == null))
        }
        if (action == DebugAction.STOP) return true
        val selected = catalog.find { it.id == debug?.runtime } ?: return false
        if (action.feature != null && action.feature !in selected.features) return false
        if (!acceptsViewport(debug, selected)) return false
        if (conditions.isNotEmpty() && "conditional" !in selected.features) return false
        if (adapters == null && (path != null || action == DebugAction.RESTART)) return false
        return hasTarget(debug)
    }

    private fun acceptsViewport(
        debug: DebugSnapshot?,
        selected: DebugRuntime,
    ): Boolean =
        when {
            action == DebugAction.CLICK -> debug?.viewport == (viewport ?: BrowserViewport.legacy)
            input is BrowserInput.Scroll -> debug?.viewport == input.viewport
            input is BrowserInput.Resize -> "browserViewport" in selected.features && debug?.resizable == true
            else -> true
        }

    private fun hasTarget(debug: DebugSnapshot?): Boolean =
        when (action) {
            DebugAction.FRAME -> debug?.frames?.any { it.id == frameId } == true
            DebugAction.THREAD -> debug?.threads?.any { it.id == threadId } == true
            DebugAction.EXPAND -> debug != null && (debug.variables + debug.expanded + debug.watches).any { it.reference == reference }
            else -> true
        }

    fun payload(
        id: String,
        sequence: Long,
    ) = buildJsonObject {
        require(id.isNotBlank() && sequence >= 0)
        put("id", id)
        put("sequence", sequence)
        put("op", "debug")
        put("action", action.wire)
        runtime?.let { put("runtime", it.id) }
        path?.let { put("path", it) }
        mode?.let { put("mode", it) }
        breakpointPath?.let { put("breakpointPath", it) }
        if (action == DebugAction.START && viewport != null) {
            put("width", viewport.width)
            put("height", viewport.height)
        }
        if (action == DebugAction.START || action == DebugAction.BREAKPOINTS) {
            put("lines", buildJsonArray { lines.forEach { add(it) } })
            if (conditions.isNotEmpty()) {
                put("conditions", buildJsonArray { lines.forEach { add(conditions[it].orEmpty()) } })
            }
        }
        frameId?.let { put("frameId", it) }
        threadId?.let { put("threadId", it) }
        reference?.let { put("reference", it) }
        expression?.let { put("expression", it) }
        enabled?.let { put("enabled", it) }
        x?.let { put("x", it) }
        y?.let { put("y", it) }
        input?.writeTo(this)
    }

    companion object {
        const val MAX_BREAKPOINTS = 64
        const val MAX_LINE = 1000000
        private val watch = Regex("""[a-zA-Z_$][a-zA-Z0-9_$]*(?:\.[a-zA-Z_$][a-zA-Z0-9_$]*){0,5}""")
        private val condition =
            Regex("""[a-zA-Z_$][a-zA-Z0-9_$]* *(?:==|!=|<=|>=|<|>) *(?:-?\d+(?:\.\d+)?|true|false|True|False|"[\w .-]*")""")

        fun validWatch(value: String) = value.length <= 120 && watch.matches(value)

        fun validCondition(value: String) = value.length <= 120 && condition.matches(value)
    }
}
