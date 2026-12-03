package com.gaiaframework.gaia.core.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.browser.auth.AuthTabIntent
import androidx.compose.runtime.Composable

@Composable
fun rememberHostedAuthTab(
    callbackUrl: String,
    onReturn: (String) -> Unit,
    onDismiss: () -> Unit,
    onFailure: (String) -> Unit,
): (String) -> Unit {
    val launcher = rememberLauncherForActivityResult(AuthTabIntent.AuthenticateUserResultContract()) { result ->
        when (result.resultCode) {
            AuthTabIntent.RESULT_OK -> result.resultUri?.let { onReturn(it.toString()) }
                ?: onFailure("The browser did not return a sign-in link. Try again.")
            // Browsers using the Custom Tab fallback can deliver the App Link separately.
            AuthTabIntent.RESULT_CANCELED -> onDismiss()
            else -> onFailure("The browser could not verify the return link for this app. Check the connection and try again.")
        }
    }
    return { url ->
        val callback = Uri.parse(callbackUrl)
        try {
            AuthTabIntent.Builder().build().launch(launcher, Uri.parse(url), requireNotNull(callback.host), requireNotNull(callback.path))
        } catch (_: ActivityNotFoundException) {
            onFailure("Install a browser to continue.")
        }
    }
}
