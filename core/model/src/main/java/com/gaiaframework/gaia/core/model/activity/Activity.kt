package com.gaiaframework.gaia.core.model.activity

enum class ActivitySection { Now, Monitoring, History }

enum class DelegatedPermission { Track, Prepare, Review, Selected, Release }

enum class AssignmentCommand(
    val feedbackLabel: String? = null,
    private val feedbackCode: String? = null,
) {
    Check,
    Pause,
    Resume,
    Stop,
    Confirm,
    Approve,
    Reject,
    Authorize,
    Audit,
    Acknowledge,
    WrongResult("Wrong result", "wrong_result"),
    AlreadyResolved("Already resolved", "already_resolved"),
    BadTiming("Bad timing", "bad_timing"),
    WrongContext("Wrong context", "wrong_context"),
    ;

    val wireName: String get() = feedbackCode ?: name.lowercase()
}

data class ActivityCounts(
    val needsYou: Int,
    val active: Int,
    val asOf: String,
    val partial: List<String> = emptyList(),
)

private val knownReleaseActions = setOf("branch", "apply-patch", "merge", "tag", "draft-release", "publish", "rerun", "dispatch")

data class DelegationMetrics(
    val pendingNotifications: Long,
    val oldestPendingSeconds: Long,
    val retries: Long,
    val duplicateChangesBlocked: Long,
    val completed: Long,
    val failed: Long,
    val uncertain: Long,
)

data class DelegationCapabilities(
    val enabled: Boolean,
    val mode: String,
    val context: Boolean,
    val maxSteps: Int,
    val frozen: Boolean = false,
    val policyRevision: Long? = null,
    val workflows: Boolean = false,
    val reminders: Boolean = false,
    val drafts: Boolean = false,
    val selectedReminders: Boolean = false,
    val dailyChangeLimit: Int? = null,
    val dailyChangesUsed: Int? = null,
    val ownerDailyLimit: Int? = null,
    val contextAvailable: Boolean? = null,
    val contextAllowed: Boolean? = null,
    val releases: Boolean = false,
    val releaseActions: List<String> = emptyList(),
    val resolverAvailable: Boolean = false,
    val metrics: DelegationMetrics? = null,
) {
    private val releaseVerbs get() = releaseActions.filter { it in knownReleaseActions }
    private val canApproveAny get() = !frozen && (workflows || reminders || drafts || releaseVerbs.isNotEmpty())

    fun canApprove(kind: String?): Boolean =
        enabled &&
            mode == "execute" &&
            !frozen &&
            when (kind) {
                "workflow" -> workflows
                "draft-pr" -> drafts
                "remind" -> reminders
                else -> kind in releaseVerbs
            }

    val permissions: List<DelegatedPermission>
        get() =
            when {
                !enabled || maxSteps < 1 -> emptyList()
                mode == "execute" && canApproveAny ->
                    buildList {
                        add(DelegatedPermission.Track)
                        add(DelegatedPermission.Prepare)
                        add(DelegatedPermission.Review)
                        if (selectedReminders && reminders) add(DelegatedPermission.Selected)
                        if (releases && (drafts || releaseVerbs.isNotEmpty())) add(DelegatedPermission.Release)
                    }
                mode == "execute" -> listOf(DelegatedPermission.Track, DelegatedPermission.Prepare)
                mode == "prepare" -> listOf(DelegatedPermission.Track, DelegatedPermission.Prepare)
                mode == "observe" -> listOf(DelegatedPermission.Track)
                else -> emptyList()
            }
}

class AppointmentChoice(
    val label: String,
    val title: String,
    val startsAt: String,
)

class AppointmentChoices(
    val items: List<AppointmentChoice>,
    val incomplete: Boolean,
)

data class ActivityPage(
    val items: List<ActivityItem>,
    val nextCursor: String?,
    val counts: ActivityCounts,
    val partial: List<String>,
)

data class ActivityItem(
    val id: String,
    val source: String,
    val sourceId: String,
    val title: String,
    val status: String,
    val detail: String,
    val updatedAt: String,
    val revision: Long,
    val needsYou: Boolean,
    val conversationId: String? = null,
    val projectId: String? = null,
    val assistantId: String? = null,
    val nextCheckAt: String? = null,
    val done: Int? = null,
    val total: Int? = null,
    val changeLimit: Int? = null,
    val changesUsed: Int? = null,
)

data class Assignment(
    val item: ActivityItem,
    val objective: String,
    val permission: String,
    val expiresAt: String,
    val steps: List<AssignmentStep>,
    val events: List<AssignmentEvent>,
    val result: String?,
    val actions: Set<AssignmentCommand>,
    val canStart: Boolean,
    val replaces: AssignmentReference? = null,
    val goalId: String? = null,
)

data class AssignmentStep(
    val label: String,
    val kind: String,
    val status: String,
    val detail: String,
    val verifiedAt: String?,
    val version: Long? = null,
    val executionId: String? = null,
    val authorizedAt: String? = null,
    val dependsOn: List<Int>? = null,
    val patch: String? = null,
)

data class AssignmentEvent(
    val at: String,
    val message: String,
)

data class AssignmentDraft(
    val objective: String,
    val permission: DelegatedPermission,
    val steps: List<String>,
    val expiresAt: String? = null,
    val projectId: String? = null,
    val assistantId: String? = null,
    val goalId: String? = null,
    val replaces: AssignmentReference? = null,
    val changeLimit: Int? = null,
)

class ActivityHandoff(
    val code: String,
    val expiresAt: String,
)
