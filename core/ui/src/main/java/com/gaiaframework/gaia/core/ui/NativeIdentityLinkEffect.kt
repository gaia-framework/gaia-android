package com.gaiaframework.gaia.core.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.gaiaframework.gaia.core.auth.GoogleIdentityLinkClient
import com.gaiaframework.gaia.core.auth.GoogleIdentityLinkException
import com.gaiaframework.gaia.core.model.NativeIdentityLinkRequest
import kotlinx.coroutines.CancellationException

@Composable
fun NativeIdentityLinkEffect(
    request: NativeIdentityLinkRequest?,
    onCredential: (NativeIdentityLinkRequest, String) -> Unit,
    onFailure: (String) -> Unit,
) {
    val context = LocalContext.current
    val google = remember(context) { GoogleIdentityLinkClient(context) }
    LaunchedEffect(request) {
        request ?: return@LaunchedEffect
        val activity = context.findActivity()
        if (activity == null) {
            onFailure("Account linking requires an active GAIA screen.")
            return@LaunchedEffect
        }
        try {
            val credential = try {
                google.acquireIdToken(activity, request.serverClientId)
            } finally {
                google.clearCredentialStateBestEffort()
            }
            onCredential(request, credential)
        } catch (error: CancellationException) {
            throw error
        } catch (error: GoogleIdentityLinkException) {
            onFailure(error.linkFailureMessage())
        } catch (error: IllegalArgumentException) {
            onFailure(error.linkFailureMessage())
        }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

private fun Throwable.linkFailureMessage(): String = message ?: "Account linking could not be completed."
