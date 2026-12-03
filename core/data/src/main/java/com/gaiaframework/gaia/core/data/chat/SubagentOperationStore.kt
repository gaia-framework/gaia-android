package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.chat.PendingSubagentOperation
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

/** Retains only the current uncertain admission in memory, never in persistent storage. */
@Singleton
class SubagentOperationStore private constructor(
    private val currentScope: () -> String?,
    scopeChanges: Flow<String?>,
) {
    @Inject
    constructor(session: SessionManager, configuration: EnvironmentConfiguration) : this(
        { scope(session.state.value, configuration.apiBaseUrl) },
        session.state.map { scope(it, configuration.apiBaseUrl) }.distinctUntilChanged(),
    )

    constructor(scope: StateFlow<String?>) : this({ scope.value }, scope)

    private var pending: Operation? = null
    val authorizationScope: Flow<String?> = scopeChanges.onEach { discardOtherScope(currentScope()) }

    @Synchronized
    internal fun acquire(
        intent: PendingSubagentOperation,
        proposedKey: String,
    ): Operation {
        val owner = currentScope()
        discardOtherScope(owner)
        check(owner != null) { "Sign in before submitting subagent work." }
        val previous = pending
        check(previous == null || previous.intent == intent) {
            "Previous subagent work is not confirmed. Retry the same instruction before submitting different work."
        }
        return previous ?: Operation(owner, intent, proposedKey).also { pending = it }
    }

    @Synchronized
    internal fun acknowledge(operation: Operation) {
        if (pending === operation) pending = null
    }

    @Synchronized
    private fun discardOtherScope(scope: String?) {
        if (pending?.scope != scope) pending = null
    }

    @Synchronized
    fun pendingOperation(): PendingSubagentOperation? {
        discardOtherScope(currentScope())
        return pending?.let { it.intent.copy(idempotencyKey = it.key) }
    }

    internal class Operation(
        val scope: String,
        val intent: PendingSubagentOperation,
        val key: String,
    )

    private companion object {
        fun scope(
            state: AuthSessionState,
            endpoint: String,
        ): String? =
            (state as? AuthSessionState.SignedIn)?.let {
                val session = it.authorizationSessionId.ifBlank { "generation:${it.generation}" }
                "${endpoint.trimEnd('/')}|$session"
            }
    }
}
