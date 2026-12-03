package com.gaiaframework.gaia.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountIdentity

@Composable
internal fun SignInMethodsSection(
    identities: List<AccountIdentity>,
    capabilities: AccountAccessCapabilities?,
    busy: Boolean,
    onAction: (AccountAction) -> Unit,
    onDialog: (AccountDialog) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AccountSectionHeader(
            title = "Sign-in methods",
            description = "Use any linked method below to authenticate the same GAIA account.",
        )
        SIGN_IN_IDENTITY_PROVIDERS.forEach { provider ->
            IdentityProviderCard(
                state =
                    IdentityProviderCardState(
                        provider = provider,
                        identities = identities.forProvider(provider.id),
                        enabled = provider.isEnabled(capabilities),
                        busy = busy,
                    ),
                onLink = {
                    if (provider.id == "email") {
                        onDialog(AccountDialog.AddEmail)
                    } else {
                        onAction(AccountAction.LinkIdentity(provider.id))
                    }
                },
                onUnlink = { identity -> onDialog(AccountDialog.UnlinkIdentity(identity)) },
            )
        }
    }
}

@Composable
internal fun ExternalAccountsSection(
    identities: List<AccountIdentity>,
    busy: Boolean,
    onAction: (AccountAction) -> Unit,
    onDialog: (AccountDialog) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AccountSectionHeader(
            title = "Linked external accounts",
            description = "Connect messaging identities for assistant and integration experiences. These are not GAIA sign-in methods.",
        )
        EXTERNAL_ACCOUNT_PROVIDERS.forEach { provider ->
            IdentityProviderCard(
                state =
                    IdentityProviderCardState(
                        provider = provider,
                        identities = identities.forProvider(provider.id),
                        enabled = true,
                        busy = busy,
                    ),
                onLink = { onAction(AccountAction.LinkIdentity(provider.id)) },
                onUnlink = { identity -> onDialog(AccountDialog.UnlinkIdentity(identity)) },
            )
        }
    }
}

@Composable
internal fun AuditIdentitySection(
    identities: List<AccountIdentity>,
    onDialog: (AccountDialog) -> Unit,
) {
    val auditIdentities = identities.auditOnly()
    if (auditIdentities.isEmpty()) return
    AccountSectionHeader(
        title = "System and audit identities",
        description = "Additional identity records retained by GAIA for compatibility or auditing.",
    )
    AccountCard("Identity records") {
        auditIdentities.forEach { identity ->
            LinkedIdentityRow(identity) { selected -> onDialog(AccountDialog.UnlinkIdentity(selected)) }
        }
    }
}

@Composable
private fun AccountSectionHeader(
    title: String,
    description: String,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun IdentityProviderCard(
    state: IdentityProviderCardState,
    onLink: () -> Unit,
    onUnlink: (AccountIdentity) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IdentityProviderHeader(state)
            LinkedIdentityList(state.identities, onUnlink)
            IdentityProviderAction(state, onLink)
        }
    }
}

@Composable
private fun IdentityProviderHeader(state: IdentityProviderCardState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ProviderAvatar(state.provider)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(state.provider.title, style = MaterialTheme.typography.titleMedium)
            Text(
                state.provider.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ConnectionBadge(state.statusLabel, linked = state.identities.isNotEmpty())
        }
    }
}

@Composable
private fun LinkedIdentityList(
    identities: List<AccountIdentity>,
    onUnlink: (AccountIdentity) -> Unit,
) {
    if (identities.isEmpty()) {
        Text(
            stringResource(R.string.gaia_account_not_connected),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        identities.forEach { identity -> LinkedIdentityRow(identity, onUnlink) }
    }
}

@Composable
private fun IdentityProviderAction(
    state: IdentityProviderCardState,
    onLink: () -> Unit,
) {
    if (!state.canLink) return
    if (state.identities.isEmpty()) {
        Button(onClick = onLink, enabled = !state.busy) { Text(state.actionLabel) }
    } else {
        OutlinedButton(onClick = onLink, enabled = !state.busy) { Text(state.actionLabel) }
    }
}

@Composable
private fun ProviderAvatar(provider: AccountIdentityProvider) {
    Surface(
        modifier = Modifier.size(42.dp).clip(CircleShape),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(
                provider.title.take(1),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ConnectionBadge(
    label: String,
    linked: Boolean,
) {
    Surface(
        shape = CircleShape,
        color = if (linked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (linked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun LinkedIdentityRow(
    identity: AccountIdentity,
    onUnlink: (AccountIdentity) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                identity.email ?: identity.displayName ?: identity.provider.providerDisplayName(),
                style = MaterialTheme.typography.bodyMedium,
            )
            val secondary = identity.displayName?.takeUnless { it == identity.email }
            secondary?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (identity.unlinkable) {
            TextButton(
                onClick = { onUnlink(identity) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.gaia_account_unlink))
            }
        } else {
            Spacer(modifier = Modifier.size(1.dp))
        }
    }
}

private data class IdentityProviderCardState(
    val provider: AccountIdentityProvider,
    val identities: List<AccountIdentity>,
    val enabled: Boolean,
    val busy: Boolean,
) {
    val statusLabel: String
        get() =
            when {
                !enabled -> "Unavailable"
                identities.isEmpty() -> "Available"
                else -> "${identities.size} linked"
            }

    val canLink: Boolean
        get() = enabled && (provider.id != "email" || identities.isEmpty()) && allowAnotherIdentity

    private val allowAnotherIdentity: Boolean
        get() = identities.isEmpty() || provider.category == AccountIdentityCategory.SIGN_IN

    val actionLabel: String
        get() =
            when {
                provider.id == "email" -> "Add email sign-in"
                identities.isEmpty() -> "Link ${provider.title}"
                else -> "Add another ${provider.title}"
            }
}
