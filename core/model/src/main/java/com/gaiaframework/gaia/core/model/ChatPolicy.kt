package com.gaiaframework.gaia.core.model

enum class WorkUpdates(
    val wire: String,
) {
    Inherit("inherit"),
    OnRequest("on_request"),
}

data class ChatDefaults(
    val fresh: Boolean,
    val workUpdatesSupported: Boolean,
)

// Omission still requests the server's own policy-filtered defaults.
// An explicit selection must stay explicit even if policy removes every tool.
// Mirrors the server's FreshChatPolicy. Server-side authorization remains authoritative.
private val retainedTools =
    setOf(
        "get_adaptive_identity",
        "search_self_memories",
        "get_self_memory",
        "propose_self_memory",
        "delegation",
        "get_briefing",
        "plan_next_steps",
        "use_routine",
        "list_activity",
        "find_work",
        "control_tracking",
        "get_delegation",
        "propose_delegation",
        "propose_routine",
        "explain_outcome",
        "request_delegation_change",
        "find_desk_items",
        "prepare_desk_item",
        "prepare_desk_mail",
        "prepare_desk_action",
        "list_mail_tracking",
        "track_mail_reply",
        "schedule_mail_briefing",
        "cancel_mail_tracking",
        "insights",
        "list_insights",
        "get_insight_briefing",
        "review_situations",
        "track_situation_update",
        "start_situation",
        "show_insight",
        "record_insight_feedback",
        "preview_insight_action",
        "apply_insight_automation",
        "read_linked_commitment",
        "memory",
        "create_memory",
        "query_memory",
        "search_memories",
        "update_memory",
        "delete_memory",
        "conversationRecall",
        "search_conversations",
        "get_recent_conversations",
        "get_conversation_history",
        "summarize_conversations",
        "knowledgeGraph",
        "store_user_fact",
        "get_user_facts",
    )

fun List<String>.allowedChatTools(fresh: Boolean?): List<String> = if (fresh == false) this else filterNot { it in retainedTools }

fun List<String>.voiceTools(fresh: Boolean?): List<String>? = takeIf { it.isNotEmpty() }?.allowedChatTools(fresh)
