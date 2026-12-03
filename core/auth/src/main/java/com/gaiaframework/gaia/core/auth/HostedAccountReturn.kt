package com.gaiaframework.gaia.core.auth

import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HostedAccountReturn @Inject constructor(
    private val configuration: EnvironmentConfiguration,
    private val sessions: SessionManager,
) {
    class Attempt(val id: Long, val redirectUrl: String)

    private var nextAttemptId = 0L
    private data class Pending(val id: Long, val provider: String, val state: String, val sessionGeneration: Long, val expires: Instant)

    private var pending: Pending? = null

    @Synchronized
    fun begin(provider: String, callback: String): Attempt {
        checkNotNull(configuration.confirmedIssuer)
        require(callback == configuration.accountAccessCallbackUrl)
        val session = sessions.state.value as? AuthSessionState.SignedIn ?: error("Sign in to link an account.")
        val state = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        val id = ++nextAttemptId
        pending = Pending(id, provider, state, session.sessionGeneration, Instant.now().plusSeconds(1800))
        return Attempt(id, "$callback?client_state=$state&native_mode=self_hosted")
    }

    @Synchronized
    fun consume(provider: String?, state: String?): Long? {
        val attempt = pending ?: return null
        if (provider != attempt.provider || state != attempt.state) return null
        val session = sessions.state.value as? AuthSessionState.SignedIn
        if (session?.sessionGeneration != attempt.sessionGeneration || Instant.now() >= attempt.expires) return null

        pending = null
        return attempt.id
    }
}
