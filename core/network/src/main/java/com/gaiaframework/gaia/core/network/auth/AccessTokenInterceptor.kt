package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.AuthSessionState
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

internal data class RequestSession(
    val generation: Long?,
) {
    fun requireCurrent(sessions: SessionManager) {
        if (generation == null || generation != (sessions.state.value as? AuthSessionState.SignedIn)?.sessionGeneration) {
            throw IOException("This request belongs to a closed sign-in session.")
        }
    }
}

@Singleton
class AccessTokenInterceptor
    @Inject
    constructor(
        private val sessions: SessionManager,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val origin = chain.request().tag(RequestSession::class.java)
            origin?.requireCurrent(sessions)
            val token = blockingSessionRequest { sessions.accessToken() }
            origin?.requireCurrent(sessions)
            val request =
                if (token.isNullOrBlank()) {
                    chain.request()
                } else {
                    chain
                        .request()
                        .newBuilder()
                        .header("Authorization", "Bearer $token")
                        .build()
                }
            return chain.proceed(request)
        }
    }
