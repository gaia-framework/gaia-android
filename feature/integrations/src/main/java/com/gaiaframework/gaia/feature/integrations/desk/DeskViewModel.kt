package com.gaiaframework.gaia.feature.integrations.desk

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.DeskConflict
import com.gaiaframework.gaia.core.domain.features.DeskRepository
import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.DeskResults
import com.gaiaframework.gaia.core.model.desk.canApprove
import com.gaiaframework.gaia.core.model.desk.canDecide
import com.gaiaframework.gaia.core.model.desk.downloadable
import com.gaiaframework.gaia.core.model.desk.validReview
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject
import javax.inject.Provider

@HiltViewModel
internal class DeskViewModel
    @Inject
    constructor(
        private val repositories: Provider<DeskRepository>,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(DeskState())
        val state = mutable.asStateFlow()
        private val current get() = mutable.value
        var owner: Long? = null
            private set
        private var activeRepository: DeskRepository? = null
        private val repository get() = checkNotNull(activeRepository)

        fun session(generation: Long?) {
            if (generation == owner) return
            close()
            owner = generation
            activeRepository = generation?.let { repositories.get() }
        }

        fun close() {
            viewModelScope.coroutineContext.cancelChildren()
            mutable.value = DeskState()
        }

        fun open(id: String?) {
            if (owner == null || current.busy) return
            mutable.value = DeskState(open = true)
            load(id)
        }

        fun load(id: String?) {
            if (current.briefings != null) return briefing(BriefingAction.Refresh)
            if (current.followUps != null) return follow(FollowAction.Refresh)
            if (current.editor != null) return
            perform(DeskIssue.LOAD) {
                coroutineScope {
                    val selected = id?.let { async { repository.item(it) } }
                    DeskState(open = true, home = repository.home(), review = selected?.await())
                }
            }
        }

        fun back() {
            if (current.busy) return
            if (current.followUps != null || current.briefings != null) {
                mutable.value = current.copy(followUps = null, briefings = null, issue = null, locked = false)
                return
            }
            val draft = current.editor
            when {
                draft?.search != null -> edit(draft.copy(search = null))
                draft != null -> {
                    mutable.value = current.copy(editor = null, issue = null, locked = current.locked && current.review != null)
                }
                current.review != null -> {
                    mutable.value = current.copy(review = null, issue = null, locked = false)
                    load(null)
                }
                else -> close()
            }
        }

        fun edit(draft: DeskEditor) {
            if (current.busy || (current.locked && current.editor == null)) return
            mutable.value = current.copy(editor = draft, issue = null)
        }

        val verifySchedules: suspend (Long, PendingRunApproval) -> VerifiedDeskSchedules? = { generation, approval ->
            activeRepository?.let { source ->
                VerifiedDeskSchedules.load(approval, source) { generation == owner && activeRepository === source }
            }
        }

        suspend fun messageLink(
            account: DeskAccount,
            messageId: String,
        ): String {
            val snapshot = current
            val source = repository
            check(snapshot.open && !snapshot.busy && !snapshot.locked && account.canReply)
            val result = source.messageLink(account.provider, requireNotNull(account.id), messageId)
            currentCoroutineContext().ensureActive()
            check(current === snapshot && activeRepository === source)
            return result
        }

        fun addDeviceEmail(
            target: DeskInput,
            address: String,
        ) {
            val draft = current.editor ?: return
            val input = draft.input
            // A device lookup may finish after more typing or a change of mailbox or thread.
            if (draft.search != null || input.kind != target.kind || input.kind !in setOf("draft", "send")) return
            if (input.provider != target.provider || input.providerAccountId != target.providerAccountId) return
            if (input.resourceId != target.resourceId || input.version != target.version) return
            edit(draft.copy(input = input.copy(to = (input.to.orEmpty() + address).distinct())))
        }

        fun briefing(action: BriefingAction) {
            if (!current.canManageSchedules || current.followUps != null) return
            if ((current.briefings == null || current.locked) && action != BriefingAction.Refresh) return
            if (current.briefings == null) mutable.value = current.copy(briefings = DeskBriefings())
            perform(DeskIssue.BRIEFING) {
                copy(briefings = requireNotNull(briefings).apply(action, repository), locked = false)
            }
        }

        fun follow(action: FollowAction) {
            if (!current.canManageSchedules || current.briefings != null) return
            if ((current.followUps == null || current.locked) && action != FollowAction.Refresh) return
            if (current.followUps == null) mutable.value = current.copy(followUps = FollowUpState())
            perform(DeskIssue.FOLLOW_UP) {
                copy(followUps = requireNotNull(followUps).apply(action, repository), locked = false)
            }
        }

        fun search() {
            val draft = current.editor ?: return
            val lookup = draft.search ?: return
            val account = lookup.account
            perform(DeskIssue.SEARCH) {
                val results =
                    if (account.provider == "local") {
                        val query = lookup.query.trim()
                        home.privateLookup(lookup.purpose, query)
                    } else {
                        repository.search(lookup.purpose.source, account.provider, requireNotNull(account.id), lookup.query.trim())
                    }
                copy(editor = draft.copy(search = lookup.copy(results = results)))
            }
        }

        fun checkDraft(item: DeskItem) {
            if (current.review != item || current.editor != null || current.busy) return
            mutable.value = current.copy(draftStatus = null)
            perform(DeskIssue.DRAFT) { copy(draftStatus = repository.checkDraft(item)) }
        }

        fun prepare() {
            if (current.locked) return
            val draft = current.editor ?: return
            val previous = current.review
            if (previous?.status == "pending" && !previous.canApprove(Instant.now())) {
                mutable.value = current.copy(issue = DeskIssue.CHANGED, locked = true)
                return
            }
            val input = draft.preparedInput()
            if (!input.validReview() || !current.home.resolvesAttachment(input.attachmentId) || draft.blockedMessages.isNotEmpty()) {
                mutable.value = current.copy(issue = DeskIssue.INVALID)
                return
            }
            perform(DeskIssue.SAVE) {
                val item = repository.prepare(input, review?.takeIf { it.status == "pending" })
                copy(review = item, editor = null, locked = false, draftStatus = null)
            }
        }

        fun decide(
            viewed: DeskItem,
            approve: Boolean,
        ) {
            if (current.locked || viewed != current.review || current.editor != null) return
            if (!viewed.canDecide(approve, Instant.now())) {
                mutable.value = current.copy(issue = DeskIssue.INVALID)
                return
            }
            perform(DeskIssue.CHECK) {
                val result = repository.decide(viewed, approve)
                val updated =
                    if (result.downloadable) {
                        home.copy(
                            items = listOf(result) + home.items.filterNot { it.id == result.id },
                        )
                    } else {
                        home
                    }
                copy(review = result, home = updated, locked = result.status == "pending")
            }
        }

        suspend fun download(viewed: DeskItem): ByteArray {
            val snapshot = current
            val source = repository
            check(snapshot.open && !snapshot.busy && !snapshot.locked && snapshot.review == viewed)
            val bytes = source.download(viewed)
            if (current !== snapshot || activeRepository !== source || !currentCoroutineContext().isActive) {
                bytes.fill(0)
                throw CancellationException("The export review is no longer active.")
            }
            return bytes
        }

        fun exportFailed() {
            mutable.value = current.copy(issue = DeskIssue.EXPORT)
        }

        // Keep the reviewed data visible after a conflict. Never submit again on resume or reload.
        private fun perform(
            failure: DeskIssue,
            task: suspend DeskState.() -> DeskState,
        ) {
            if (owner == null || !current.open || current.busy) return
            val snapshot = current.copy(issue = null)
            mutable.value = snapshot.copy(busy = true)
            viewModelScope.launch {
                val updated =
                    runCatching { snapshot.task() }.getOrElse {
                        if (it is CancellationException) throw it
                        val error = it.deskIssue(failure)
                        snapshot.copy(issue = error, locked = snapshot.requiresRefresh(failure, error))
                    }
                currentCoroutineContext().ensureActive()
                mutable.value = updated.copy(busy = false)
            }
        }
    }

internal fun Throwable.deskIssue(fallback: DeskIssue): DeskIssue {
    if (this is DeskConflict) return DeskIssue.CHANGED
    if (this !is GaiaServiceException || statusCode !in setOf(400, 403)) return fallback
    return when (errorCode) {
        "desk_google_people_disabled" -> DeskIssue.PEOPLE
        "desk_google_docs_disabled" -> DeskIssue.DOCS
        "desk_onedrive_license_required" -> DeskIssue.DRIVE
        else -> fallback
    }
}

private fun DeskState.requiresRefresh(
    operation: DeskIssue,
    error: DeskIssue,
): Boolean =
    when {
        locked || error == DeskIssue.CHANGED -> true
        operation == DeskIssue.LOAD -> review?.status == "pending"
        else -> operation in setOf(DeskIssue.CHECK, DeskIssue.FOLLOW_UP, DeskIssue.BRIEFING)
    }

private val DeskState.canManageSchedules get() = open && !busy && editor == null && review == null

internal fun DeskViewModel.leaveForMail(launch: () -> Unit) {
    val current = state.value
    if (!current.canManageSchedules || current.followUps != null || current.briefings != null) return
    close()
    launch()
}

private fun DeskHome.privateLookup(
    purpose: Lookup,
    query: String,
): DeskResults {
    val candidates =
        when (purpose) {
            Lookup.FILES ->
                items.filter { it.downloadable }.map {
                    DeskEntry(it.id, it.input.title, deskTime(it.createdAt), kind = "document")
                }
            Lookup.PERSON, Lookup.RECORD -> contacts
            else -> emptyList()
        }
    return DeskResults(candidates.filter { it.matches(query) }, partial = false)
}

private fun DeskEntry.matches(query: String) =
    (listOfNotNull(title, detail, email, alias, phone, relationship) + otherEmails.orEmpty()).any {
        it.contains(query, ignoreCase = true)
    }

internal fun newDeskInput(kind: String) =
    DeskInput(
        kind = kind,
        provider = if (kind in setOf("contact", "draft", "document", "compare")) "local" else "",
        title = "",
        format = "text".takeIf { kind == "document" },
    )
