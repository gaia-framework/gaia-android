package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.auth.SessionManager
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionAuthenticator
    @Inject
    constructor(
        private val sessions: SessionManager,
    ) : Authenticator {
        override fun authenticate(
            route: Route?,
            response: Response,
        ): Request? {
            if (responseCount(response) > 1) return null
            val origin = response.request.tag(RequestSession::class.java)
            origin?.requireCurrent(sessions)
            val rejectedToken = response.request.header("Authorization")?.removePrefix("Bearer ")
            val token = blockingSessionRequest { sessions.refreshAfterUnauthorized(rejectedToken) } ?: return null
            origin?.requireCurrent(sessions)
            return response.request
                .newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        }

        private fun responseCount(response: Response): Int {
            var current: Response? = response
            var count = 0
            while (current != null) {
                count += 1
                current = current.priorResponse
            }
            return count
        }
    }
