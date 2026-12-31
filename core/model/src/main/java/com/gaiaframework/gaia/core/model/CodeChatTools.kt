package com.gaiaframework.gaia.core.model

/** Chat-specific tools never belong in persisted settings or a custom assistant's tool list. */
object CodeChatTools {
    const val GROUP = "gaiaCodeChat"
    const val DRAFT = "prepare_code_task"
    const val STATUS = "get_code_task_status"

    private val queries =
        mapOf(
            "list_code_targets" to "Find approved repositories",
            "list_code_tasks" to "Find tasks in this chat",
            STATUS to "Check task status",
            "get_code_task_results" to "Read task results",
        )
    private val mutations =
        mapOf(
            "start_code_task" to "Start coding task",
            "continue_code_task" to "Continue coding task",
            "stop_code_task" to "Stop coding task",
        )
    val confirm = queries.keys + mutations.keys
    val automatic = queries.keys + mutations.keys.map { "${it}_automatic" }
    val all = confirm + automatic + DRAFT + GROUP

    // Older deployments expose status as an independent read-only tool.
    fun reserved(name: String): Boolean = name.trim().let { it != STATUS && it in all }

    fun label(name: String?): String? {
        if (name == null) return null
        if (name == DRAFT) return "Draft coding task"
        return queries[name] ?: mutations[name.removeSuffix("_automatic")]
    }
}

fun reservedChatTool(name: String) = PresentationTool.reserved(name) || CodeChatTools.reserved(name)
