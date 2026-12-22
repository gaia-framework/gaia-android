package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.feature.integrations.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun LazyListScope.messageLinks(
    input: DeskInput,
    account: DeskAccount?,
    model: DeskViewModel,
    enabled: Boolean,
) {
    if (account?.canReply != true) return
    val messages = input.originalMessages()
    messages.forEachIndexed { index, message ->
        item {
            val ordinal = (index + 1).takeIf { messages.size > 1 }
            DeskMessageLink(account, message, model, enabled, ordinal)
        }
    }
}

internal fun DeskInput.originalMessages(): List<String> =
    when {
        isReply -> listOfNotNull(resourceId)
        kind == "summary" || kind == "organize" -> ids.orEmpty().take(10)
        else -> emptyList()
    }

@Composable
internal fun DeskMessageLink(
    account: DeskAccount,
    message: String,
    model: DeskViewModel,
    enabled: Boolean,
    index: Int? = null,
) {
    if (!account.canReply || message.isBlank()) return
    key(account, message, enabled) {
        val scope = rememberCoroutineScope()
        val owner = LocalLifecycleOwner.current
        val links = LocalUriHandler.current
        var loading by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        val mail = stringResource(account.mailLabel)
        val label = messageLabel(mail, index)
        Column {
            TextButton(
                enabled = enabled && !loading,
                onClick = {
                    failed = false
                    loading = true
                    scope.launch {
                        try {
                            val url = model.messageLink(account, message)
                            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) links.openUri(url)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            loading = false
                        }
                    }
                },
            ) { Text(if (loading) stringResource(R.string.desk_opening_mail, mail) else label) }
            if (failed) Text(stringResource(R.string.desk_mail_unavailable, mail), color = MaterialTheme.colorScheme.error)
        }
    }
}

private val DeskAccount.mailLabel get() = if (provider == "google") R.string.desk_gmail else R.string.desk_outlook

@Composable
private fun messageLabel(
    mail: String,
    index: Int?,
) = if (index == null) stringResource(R.string.desk_open_mail, mail) else stringResource(R.string.desk_open_message, index, mail)
