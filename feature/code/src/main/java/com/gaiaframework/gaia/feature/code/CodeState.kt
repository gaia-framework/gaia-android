package com.gaiaframework.gaia.feature.code

import com.gaiaframework.code.CHAT_TARGET
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.HostedCi
import com.gaiaframework.code.ReasoningChoice
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.validTaskBranch

internal data class CodeState(
    val catalog: List<CodeRoutine>? = null,
    val hosted: HostedCi? = null,
    val permissions: CodeCapabilities? = null,
    val sessions: List<CodeSession> = emptyList(),
    val detail: CodeSession? = null,
    val projects: CodeProjects? = null,
    val scope: ReviewScope = ReviewScope.BRANCH,
    val diff: CodeReview? = null,
    val viewingNew: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val uncertain: CodeCommand? = null,
    val draft: String = "",
    val branchName: String = "",
    val targetId: String? = null,
    val chosenModel: String? = null,
    val reasoningChoice: ReasoningChoice? = null,
    val browser: SessionBrowser = SessionBrowser(),
    val status: TaskStatus = TaskStatus.ALL,
    val checkout: Checkout = Checkout.CURRENT,
    val reconnecting: Boolean = false,
) {
    val showComposer get() = viewingNew || (detail?.resumable == true && detail.openQuestion == null)
    val composerModel get() = chosenModel ?: detail?.model ?: permissions?.model ?: permissions?.models?.singleOrNull()
    val reasoningEffort get() = permissions?.reasoningFor(composerModel, reasoningChoice, detail)
    val emptyLabel get() = if (sessions.isEmpty()) "No coding sessions yet." else "No matching sessions."
    val enabled get() = permissions?.supported == true
    val creating get() = permissions?.canStartSession == true
    val choosingWorkspace get() = creating && permissions?.repositoryOptional == true && (viewingNew || detail?.chatOnly == true)
    val attaching get() = detail?.chatOnly == true && targetId != null && targetId != CHAT_TARGET
    val chatting get() = targetId == CHAT_TARGET || detail?.chatOnly == true && !attaching
    val canAttach get() = detail?.resumable == true && choosingWorkspace
    private val validChoice get() =
        when {
            chatting -> !viewingNew || choosingWorkspace
            viewingNew || attaching ->
                creating && permissions?.targets?.any { it.id == targetId } == true && (viewingNew || choosingWorkspace)
            else -> true
        }
    val requestedBranch get() = branchName.trim().ifEmpty { null }
    val validBranch: Boolean
        get() {
            val name = requestedBranch ?: return true
            val target = permissions?.targets?.singleOrNull { it.id == targetId } ?: return false
            return permissions.customBranches && validTaskBranch(name, target.branch)
        }
    val locked get() = busy || uncertain != null
    val canSend get() = showComposer && !locked && draft.isNotBlank() && validChoice && validBranch

    fun canRetry(turn: CodeCommand.Turn): Boolean {
        val workspace = turn.attach ?: return true
        return canAttach && validChoice && validBranch && workspace.targetId == targetId && workspace.branchName == requestedBranch
    }

    fun canRetry(start: CodeCommand.Start): Boolean {
        val access = permissions ?: return false
        if (!access.canCreate || !validChoice) return false
        return start.targetId == targetId && validBranch && start.branchName == requestedBranch
    }

    val pollable get() = !locked && (detail?.active == true || detail?.state in setOf("review", "blocked")) && error == null
    val canScope get() = !locked && permissions?.reviewScopes == true && detail?.state == "review" && detail.review != null
    val mayDecide get() = scope == ReviewScope.BRANCH && !locked && error == null
    val canPair get() = enabled && permissions?.canPair == true
}
