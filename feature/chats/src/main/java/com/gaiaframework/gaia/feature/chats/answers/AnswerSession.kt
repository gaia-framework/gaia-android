package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import com.gaiaframework.gaia.core.domain.chat.AnswerRepository
import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.features.ScheduledTaskRepository
import com.gaiaframework.gaia.core.domain.features.WorkflowRepository
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject

class AnswerAccount
    @Inject
    constructor(
        val repository: AnswerRepository,
        val tasks: ScheduledTaskRepository,
        val devices: ConnectedDeviceRepository,
        val workflows: WorkflowRepository,
        val media: MediaRepository,
    )

internal class AnswerSession(
    val conversation: String?,
    private val scope: CoroutineScope,
    private val repository: AnswerRepository?,
    val account: AnswerAccount? = null,
) {
    private val stores = mutableMapOf<Pair<String, String>, AnswerStore>()

    fun store(
        row: String,
        part: Part,
    ): AnswerStore = stores.getOrPut(row to part.invocation) { AnswerStore(scope, repository) }
}

internal val LocalAnswers = staticCompositionLocalOf<AnswerSession?> { null }

/** Additional account access is explicitly granted by the host, never inferred from the answer. */
@Composable
fun AnswerHistory(
    conversation: String,
    repository: AnswerRepository,
    account: AnswerAccount? = null,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val session = remember(conversation, repository, account) { AnswerSession(conversation, scope, repository, account) }
    CompositionLocalProvider(LocalAnswers provides session, content = content)
}
