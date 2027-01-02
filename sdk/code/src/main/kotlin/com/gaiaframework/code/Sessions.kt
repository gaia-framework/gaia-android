package com.gaiaframework.code

import com.gaiaframework.code.agents.AgentTranscript
import com.gaiaframework.code.browser.BrowserActivity
import com.gaiaframework.code.browser.CodeBrowser
import com.gaiaframework.code.media.CodeAttachment
import com.gaiaframework.code.media.CodeAttachments
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class CodeCapabilities(
    val enabled: Boolean = false,
    val version: Int = 0,
    val canCreate: Boolean = false,
    val canReview: Boolean = false,
    val targets: List<CodeTarget> = emptyList(),
    val actions: Set<String> = emptySet(),
    val canPair: Boolean = false,
    val model: String? = null,
    val models: List<String> = emptyList(),
    val interactive: Boolean = false,
    val reviewScopes: Boolean = false,
    val projects: Boolean = false,
    val sideChat: Boolean = false,
    val archive: Boolean = false,
    val turnModels: Boolean = false,
    val worktreeStatus: Boolean = false,
    val routines: Boolean = false,
    val ci: Boolean = false,
    val linkedChecks: Boolean = false,
    val ranges: Boolean = false,
    val extensions: List<CodeExtension> = emptyList(),
    val mergePreview: Boolean = false,
    val rebase: Boolean = false,
    val checkBatches: Boolean = false,
    val workflows: Boolean = false,
    val questions: Boolean = false,
    val renameSessions: Boolean = false,
    val reasoningEfforts: Map<String, List<String>> = emptyMap(),
    val toolApprovals: Boolean = false,
    val sessionPermissions: Boolean = false,
    val groupedQuestions: Boolean = false,
    val steering: Boolean = false,
    val mediaInputs: Map<String, List<String>> = emptyMap(),
    val delegationModes: List<String> = emptyList(),
    val agentEdits: Boolean = false,
    val localAgentEdits: Boolean = false,
    val sharedAgentEdits: Boolean = false,
    val browserSessions: Boolean = false,
    val customBranches: Boolean = false,
    val repositoryOptional: Boolean = false,
    val webOrigin: String? = null,
    val managedRepositories: Boolean = false,
    val chatDelegation: Boolean = false,
    val chatTasks: Boolean = false,
    val chatTaskPolicy: String? = null,
    val statusTools: Boolean = false,
    val failureRecovery: Boolean = false,
) {
    fun supportsDelegation(mode: String?): Boolean = mode == null || (mode == "standard" || mode == "team") && mode in delegationModes

    fun supportsAgentEdits(
        mode: String?,
        targetId: String?,
    ): Boolean {
        if (!agentEdits || mode == null || !supportsDelegation(mode)) return false
        val target = targets.singleOrNull { it.id == targetId } ?: return false
        return !target.local || localAgentEdits
    }

    fun supportsAgentWorkspace(
        mode: String?,
        targetId: String?,
        workspace: String?,
    ): Boolean =
        workspace == null ||
            supportsAgentEdits(mode, targetId) &&
            (workspace == "isolated" || workspace == "shared" && sharedAgentEdits)

    val canChooseTurnModel get() = turnModels && models.distinct().size > 1

    fun turnModel(choice: String?): String? = choice?.takeIf { canChooseTurnModel && it in models }

    fun effortsFor(modelId: String?): List<String> =
        reasoningEfforts[modelId].orEmpty().filter { it.isNotBlank() && it == it.trim() }.distinct()

    /** A deliberate return to automatic is distinct from inheriting the previous turn. */
    fun reasoningFor(
        modelId: String?,
        choice: ReasoningChoice?,
        previous: CodeSession? = null,
    ): String? {
        val candidate =
            when {
                choice != null && choice.model == modelId -> choice.effort
                previous?.model == modelId -> previous?.reasoningEffort
                else -> null
            }
        return candidate?.takeIf { it in effortsFor(modelId) }
    }

    val canStartSession get() = canCreate && (repositoryOptional || targets.isNotEmpty())

    val initialTargetId get() = if (repositoryOptional) CHAT_TARGET else targets.firstOrNull()?.id

    val supported get() = enabled && version == 1
}

data class ReasoningChoice(
    val model: String,
    val effort: String?,
)

@Serializable
data class CodeTarget(
    val id: String,
    val name: String,
    val branch: String,
    val host: String,
    val shell: Boolean = false,
    val interactive: Boolean = false,
    val local: Boolean = false,
    val agentDebug: Boolean = false,
    val autoApproveTools: List<String> = emptyList(),
    val accessModes: List<String>? = null,
    val baseBranches: List<String> = emptyList(),
    val relatedTargetIds: List<String> = emptyList(),
)

@Serializable
data class CodeSession(
    val id: String,
    val title: String,
    val repository: String,
    val branch: String,
    val host: String,
    val model: String,
    val state: String,
    val version: Long,
    val updatedAt: String,
    val message: String? = null,
    val review: CodeReview? = null,
    val targetId: String? = null,
    val destination: String? = null,
    val commitSha: String? = null,
    val comments: List<CodeComment> = emptyList(),
    val history: List<CodeTurn> = emptyList(),
    val checkpoints: List<String> = emptyList(),
    val interruptedBase: String? = null,
    val github: Boolean = false,
    val pushed: String? = null,
    val routine: CodeRoutineRef? = null,
    val queuedPrompt: String? = null,
    val commitRevision: String? = null,
    val pullRequest: String? = null,
    val debugEvidence: List<DebugEvidence> = emptyList(),
    val question: AgentQuestion? = null,
    val compaction: ContextCompaction? = null,
    val attempt: String? = null,
    val queuedModel: String? = null,
    val reasoningEffort: String? = null,
    val queuedReasoningEffort: String? = null,
    val approval: ToolApproval? = null,
    val permissions: SessionPermissions? = null,
    val historyStart: Int = 0,
    val historyTotal: Int? = null,
    val steerable: Boolean = false,
    val steering: List<SteeringMessage> = emptyList(),
    val queuedAttachments: List<CodeAttachment> = emptyList(),
    val delegation: String? = null,
    val agentEdits: Boolean = false,
    val agentWorkspace: String? = null,
    val browserActivity: BrowserActivity? = null,
    val githubActions: Set<String>? = null,
    val pullRequestReady: Boolean = false,
    val mergedSha: String? = null,
    val relatedTasks: List<RelatedTask> = emptyList(),
    val accessMode: String? = null,
    val parentTaskId: String? = null,
    val baseBranch: String? = null,
    val chatOnly: Boolean = false,
    val suggestedTargetId: String? = null,
    val origin: String? = null,
    val draftId: String? = null,
    val attentionReason: String? = null,
    val failure: FailureEvidence? = null,
    val checkConfigured: Boolean? = null,
    val canContinue: Boolean? = null,
) {
    val turnCount get() = historyTotal ?: (historyStart + history.size)
    val active get() = state == "queued" || state == "running" || state == "stopping"
    val canQueue get() = !chatOnly && state == "running" && !attempt.isNullOrBlank() && queuedPrompt == null
    val stoppable get() = state == "queued" || state == "running"
    val openQuestion get() = question?.takeIf { state == "running" || state == "review" }
    val openApproval get() = approval?.takeIf { state == "running" }
    val resumable get() = canContinue != false && (state == "review" || state == "failed" || state == "stopped")

    /** Binds a direct follow-up to this reviewed push. It grants no GitHub permissions. */
    val reviewedGithubHead: String?
        get() {
            if (state != "review" || !github || mergedSha != null || queuedPrompt != null) return null
            if (review == null || commitRevision != null && commitRevision != review.revision) return null
            return commitSha?.takeIf { it.isNotBlank() && it == pushed }
        }

    /** A queued follow-up belongs to the next turn. Steering only targets this live attempt. */
    fun canSteer(access: CodeCapabilities?) =
        access?.supported == true &&
            access.steering &&
            steerable &&
            state == "running" &&
            !attempt.isNullOrBlank() &&
            routine == null &&
            approval == null
}

@Serializable
data class DebugEvidence(
    val label: String,
    val revision: String,
    val jpeg: String,
)

@Serializable
data class CodeRoutineRef(
    val id: String,
    val name: String,
    val kind: String,
    val revision: String,
)

@Serializable
data class TurnPage(
    val historyStart: Int,
    val historyTotal: Int,
    val history: List<CodeTurn>,
)

@Serializable
data class CodeTurn(
    val prompt: String,
    val summary: String = "",
    val model: String? = null,
    val clarifications: List<Clarification> = emptyList(),
    val activity: RunActivity? = null,
    val reasoningEffort: String? = null,
    val steering: List<SteeringMessage> = emptyList(),
    val attachments: List<CodeAttachment> = emptyList(),
)

@Serializable
data class SteeringMessage(
    val id: String,
    val prompt: String,
    val status: String,
    val at: String,
)

@Serializable
data class CodeReview(
    val revision: String,
    val diff: String,
    val truncated: Boolean = false,
    val checks: List<CodeCheck> = emptyList(),
    val base: String? = null,
    val files: List<CodeFile> = emptyList(),
) {
    val changeSummary: String get() {
        val fileCount = if (files.size == 1) "1 changed file" else "${files.size} changed files"
        val passed = checks.count { it.status == "passed" }
        val results =
            when (checks.size) {
                0 -> "No checks recorded"
                1 -> if (passed == 1) "1 check passed" else "Check has not passed"
                else -> "$passed of ${checks.size} checks passed"
            }
        return "$fileCount · $results"
    }
}

@Serializable
data class CodeCheck(
    val name: String,
    val status: String,
    val output: String? = null,
)

/** Keep the same object after uncertain delivery. A new decision needs a new request ID. */
sealed class CodeCommand(
    val requestId: String = UUID.randomUUID().toString(),
) {
    class RunRoutine(
        val routine: CodeRoutine,
        access: CodeCapabilities,
    ) : CodeCommand() {
        init {
            require(routine.ready && routine.target(access) != null)
        }
    }

    class Start(
        val targetId: String,
        val prompt: String,
        val model: String? = null,
        val allowDebug: Boolean = false,
        val reasoningEffort: String? = null,
        val permissions: SessionPermissions? = null,
        val attachmentIds: List<String> = emptyList(),
        val delegation: String? = null,
        val agentEdits: Boolean = false,
        val agentWorkspace: String? = null,
        val branchName: String? = null,
        val accessMode: String? = null,
        val baseBranch: String? = null,
        val additionalTargetIds: List<String>? = null,
        val origin: String? = null,
        val draftId: String? = null,
    ) : CodeCommand(draftId?.let { "draft-$it" } ?: UUID.randomUUID().toString()) {
        init {
            require(draftId == null || origin != null && Regex("[a-f0-9]{64}").matches(draftId))
            if (origin != null) {
                require(validConversation(origin) && targetId != CHAT_TARGET && additionalTargetIds == emptyList<String>())
            }
        }
    }

    class Turn(
        val session: CodeSession,
        val prompt: String,
        val model: String? = null,
        val allowDebug: Boolean = false,
        val reasoningEffort: String? = session.reasoningEffort.takeIf { model == null || model == session.model },
        val permissions: SessionPermissions? = null,
        val attachmentIds: List<String> = emptyList(),
        val githubHead: String? = null,
        val attach: RepositorySelection? = null,
    ) : CodeCommand() {
        init {
            require(githubHead == null || githubHead == session.reviewedGithubHead)
            require(attach == null || session.chatOnly && session.targetId == CHAT_TARGET)
            if (session.chatOnly) require(!allowDebug && permissions == null && attachmentIds.isEmpty() && githubHead == null)
        }
    }

    class Review(
        val decision: CodeDecision,
        saved: LinkedCheck? = null,
    ) : CodeCommand(saved?.requestId ?: UUID.randomUUID().toString()) {
        init {
            require(saved == null || (decision.action == CodeAction.RERUN && saved.matches(decision.session)))
        }
    }

    class Queue(
        val session: CodeSession,
        val prompt: String,
        val model: String? = null,
        val reasoningEffort: String? = session.reasoningEffort.takeIf { model == null || model == session.model },
        val attachmentIds: List<String> = emptyList(),
    ) : CodeCommand()

    class Steer(
        val session: CodeSession,
        prompt: String,
        access: CodeCapabilities,
    ) : CodeCommand() {
        val prompt = prompt.trim()

        init {
            require(session.canSteer(access) && this.prompt.length in 1..4000)
        }
    }

    class Stop(
        val session: CodeSession,
    ) : CodeCommand()
}

enum class Checkout {
    CURRENT,
    CHANGED,
    OFFLINE,
    UNVERIFIED,
    ;

    fun allows(action: CodeAction) = this == CURRENT || this == CHANGED && action == CodeAction.RERUN
}

interface CodeSessions {
    val devices: CodeDevices? get() = null
    val browser: CodeBrowser? get() = null
    val attachments: CodeAttachments? get() = null

    suspend fun rebase(
        task: CodeSession,
        access: CodeCapabilities,
        previous: RebasePlan? = null,
    ): RebasePlan

    suspend fun applyRebase(
        plan: RebasePlan,
        access: CodeCapabilities,
    ): CodeSession

    suspend fun range(
        session: CodeSession,
        access: CodeCapabilities,
        range: RevisionRange,
    ): CodeReview

    suspend fun extension(
        session: CodeSession,
        access: CodeCapabilities,
        extension: CodeExtension,
    ): GuestResult

    suspend fun merge(
        session: CodeSession,
        access: CodeCapabilities,
        path: String,
    ): MergePreview

    suspend fun resolve(
        session: CodeSession,
        access: CodeCapabilities,
        preview: MergePreview,
        content: String,
    ): CodeSession

    val handoffBinding: String? get() = null

    suspend fun checkout(
        session: CodeSession,
        access: CodeCapabilities?,
    ): Checkout

    suspend fun review(
        id: String,
        scope: ReviewScope,
    ): CodeReview

    suspend fun routines(access: CodeCapabilities): List<CodeRoutine>

    suspend fun workflow(
        access: CodeCapabilities,
        change: WorkflowChange? = null,
    ): CodeWorkflow? = throw CodeFailure(403)

    suspend fun schedule(change: ScheduleChange): List<CodeRoutine>

    suspend fun ci(
        session: CodeSession,
        access: CodeCapabilities,
    ): HostedCi

    suspend fun projects(): CodeProjects

    suspend fun changeProjects(
        version: Long,
        change: ProjectChange,
    ): CodeProjects

    suspend fun capabilities(): CodeCapabilities

    /** Null means the server predates branch discovery. Use the target's advertised choices. */
    suspend fun branches(targetId: String): CodeBranches? = null

    suspend fun repositories(
        query: String,
        page: Int,
    ): ManagedRepositories = throw CodeFailure(404)

    suspend fun changeRepository(change: RepositoryChange): Unit = throw CodeFailure(404)

    suspend fun pairing(): CodePairing

    suspend fun sessions(): List<CodeSession>

    suspend fun sessions(origin: String): List<CodeSession>

    suspend fun detail(id: String): CodeSession

    /** Ascending page at an absolute turn position in this conversation. */
    suspend fun history(
        id: String,
        start: Int,
    ): TurnPage = throw CodeFailure(404)

    suspend fun activityDetail(
        session: CodeSession,
        entry: RunEntry,
    ): ActivityDetail = throw CodeFailure(404)

    suspend fun agentTranscript(
        sessionId: String,
        activityId: String,
        agentId: String,
        before: String? = null,
    ): AgentTranscript = throw CodeFailure(404)

    suspend fun answer(
        session: CodeSession,
        access: CodeCapabilities,
        questionId: String,
        response: QuestionResponse,
    ): CodeSession = throw CodeFailure(403)

    suspend fun decide(
        session: CodeSession,
        access: CodeCapabilities,
        proposal: ToolApproval,
        decision: ToolDecision,
    ): CodeSession = throw CodeFailure(403)

    suspend fun revokePermissions(
        session: CodeSession,
        access: CodeCapabilities,
    ): CodeSession = throw CodeFailure(403)

    suspend fun rename(
        session: CodeSession,
        access: CodeCapabilities,
        title: String,
    ): CodeSession = throw CodeFailure(403)

    suspend fun submit(command: CodeCommand): CodeSession
}
