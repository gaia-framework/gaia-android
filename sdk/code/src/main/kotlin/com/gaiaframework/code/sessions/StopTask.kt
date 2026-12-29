package com.gaiaframework.code

import java.io.IOException

/** A newer snapshot can describe the same work. Legacy backends only provide a version. */
fun CodeSession.sameWorkAs(rendered: CodeSession): Boolean {
    if (id != rendered.id || targetId != rendered.targetId || host != rendered.host || version < rendered.version) return false
    return if (rendered.attempt.isNullOrBlank()) {
        attempt.isNullOrBlank() && version == rendered.version
    } else {
        attempt == rendered.attempt
    }
}

/**
 * Bind Stop to the work the user saw. Read after a lost acknowledgement, conflict or
 * unexpected running response. Only retry that exact request, once, if the same job is active.
 * The caller displays the returned snapshot, which can also be a completed or newer job.
 */
suspend fun CodeSessions.stopAndRefresh(command: CodeCommand.Stop): CodeSession {
    val task = command.session
    require(task.stoppable)
    var retry = false
    while (true) {
        val acknowledgement = submitStop(command)
        if (acknowledgement != null && (!acknowledgement.stoppable || !acknowledgement.sameWorkAs(task))) {
            return acknowledgement
        }
        val current = detail(task.id)
        if (current.version < (acknowledgement?.version ?: task.version)) throw CodeFailure(409)
        if (retry || !current.stoppable || !current.sameWorkAs(task)) return current
        retry = true
    }
}

private suspend fun CodeSessions.submitStop(command: CodeCommand.Stop): CodeSession? =
    try {
        submit(command)
    } catch (error: CodeFailure) {
        if (error.status !in setOf(408, 409) && error.status < 500) throw error
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        // A truncated or mismatched response doesn't tell us whether the server accepted Stop.
        null
    }
