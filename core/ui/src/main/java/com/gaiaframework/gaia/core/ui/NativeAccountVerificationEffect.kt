package com.gaiaframework.gaia.core.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.gaiaframework.gaia.core.auth.GoogleIdentityLinkClient
import com.gaiaframework.gaia.core.model.NativeAccountVerification
import kotlinx.coroutines.CancellationException

@Composable
fun NativeAccountVerificationEffect(
    request: NativeAccountVerification?,
    onCredential: (NativeAccountVerification, String) -> Unit,
    onFailure: () -> Unit,
) {
    val context = LocalContext.current
    val google = remember(context) { GoogleIdentityLinkClient(context) }
    LaunchedEffect(request) {
        request ?: return@LaunchedEffect
        try {
            val activity = checkNotNull(context.verificationActivity())
            val credential =
                try {
                    google.acquireIdToken(activity, request.serverClientId, requireNotNull(request.challenge.nonce))
                } finally {
                    google.clearCredentialStateBestEffort()
                }
            onCredential(request, credential)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            onFailure()
        }
    }
}

private tailrec fun Context.verificationActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.verificationActivity()
        else -> null
    }
