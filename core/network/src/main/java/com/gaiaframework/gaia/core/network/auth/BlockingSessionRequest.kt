package com.gaiaframework.gaia.core.network.auth

import com.gaiaframework.gaia.core.domain.auth.OAuthFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.InterruptedIOException

/** OkHttp reports IOExceptions to callers; other exceptions escape its asynchronous dispatcher. */
internal fun <T> blockingSessionRequest(block: suspend () -> T): T =
    try {
        runBlocking { block() }
    } catch (error: OAuthFailure) {
        throw IOException(error.message, error)
    } catch (error: CancellationException) {
        throw InterruptedIOException("GAIA authorization request was cancelled.").apply { initCause(error) }
    } catch (error: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException("GAIA authorization request was interrupted.").apply { initCause(error) }
    }
