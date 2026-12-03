package com.gaiaframework.gaia.feature.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import com.gaiaframework.gaia.core.model.IdentityLinkResult
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.ui.NativeIdentityLinkEffect
import com.gaiaframework.gaia.core.ui.rememberHostedAuthTab

@Composable
internal fun AccountScreenEffects(
    state: AccountUiState,
    passkeyCredentials: PasskeyCredentialManager,
    callbackUrl: String,
    parseBrowserReturn: (String) -> NativeExternalReturn?,
    onAction: (AccountAction) -> Unit,
) {
    PasskeyEffects(state, passkeyCredentials, onAction)
    key(state.hostedAttemptId) {
        val browser = rememberHostedAuthTab(
            callbackUrl,
            onReturn = { uri ->
                val result = parseBrowserReturn(uri)
                onAction(
                    if (result != null) AccountAction.ExternalReturn(result)
                    else AccountAction.ExternalBrowserFailed("This account return link is invalid or expired. Try again."),
                )
            },
            onDismiss = { onAction(AccountAction.ExternalReturn()) },
            onFailure = { onAction(AccountAction.ExternalBrowserFailed(it)) },
        )
        LaunchedEffect(state.pendingIdentityLink) {
            state.pendingIdentityLink?.externalUrl()?.let { url ->
                onAction(AccountAction.ExternalLinkOpened)
                browser(url)
            }
        }
    }
    NativeIdentityLinkEffect(
        request = state.nativeIdentityLink,
        onCredential = { request, credential ->
            onAction(
                AccountAction.CompleteNativeIdentityLink(
                    provider = request.provider,
                    linkToken = request.linkToken,
                    credential = credential,
                ),
            )
        },
        onFailure = { message -> onAction(AccountAction.NativeIdentityLinkFailed(message)) },
    )
}

@Composable
private fun PasskeyEffects(
    state: AccountUiState,
    passkeyCredentials: PasskeyCredentialManager,
    onAction: (AccountAction) -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(state.passkeyRequest?.challengeToken) {
        state.passkeyRequest?.let { request ->
            runCatching { passkeyCredentials.createPasskey(context, request.requestJson) }
                .onSuccess { response ->
                    onAction(AccountAction.CompletePasskey(request.challengeToken, response))
                }.onFailure { error ->
                    onAction(AccountAction.PasskeyFailed(error.message ?: "Passkey creation was cancelled."))
                }
        }
    }
    LaunchedEffect(state.passkeyVerificationRequest?.challengeToken) {
        state.passkeyVerificationRequest?.let { request ->
            runCatching { passkeyCredentials.verifyPasskey(context, request.requestJson) }
                .onSuccess { response ->
                    onAction(AccountAction.CompletePasskeyVerification(request.challengeToken, response))
                }.onFailure { error ->
                    onAction(AccountAction.PasskeyFailed(error.message ?: "Passkey verification was cancelled."))
                }
        }
    }
}

private fun IdentityLinkResult.externalUrl(): String? =
    when (this) {
        is IdentityLinkResult.HostedProvider -> authorizationUrl
        is IdentityLinkResult.ProviderRedirect -> authorizationUrl
        is IdentityLinkResult.NativeCredential -> null
    }
