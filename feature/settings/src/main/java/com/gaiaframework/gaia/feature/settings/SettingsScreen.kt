package com.gaiaframework.gaia.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.designsystem.GaiaIconTile
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationStatus
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.SystemAvailability
import com.gaiaframework.gaia.core.ui.companion.CompanionSettings

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
    onOpenIdentity: (() -> Unit)? = null,
    onOpenInsights: (() -> Unit)? = null,
    openDeskTools: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showTools by rememberSaveable(openDeskTools) { mutableStateOf(openDeskTools) }
    SettingsContent(state, viewModel::onAction, modifier, onOpenIdentity, onOpenInsights)
    if (showTools && !state.isLoading) {
        ToolFunctionPicker(state, viewModel::onAction, initialQuery = DESK_TOOL_QUERY) { showTools = false }
    }
}

@Composable
fun SettingsContent(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
    modifier: Modifier = Modifier,
    onOpenIdentity: (() -> Unit)? = null,
    onOpenInsights: (() -> Unit)? = null,
) {
    SettingsLeaveGuard(state, onAction)
    Column(modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            GaiaHeading(stringResource(R.string.gaia_settings_settings))
            if (state.isLoading) {
                CircularProgressIndicator()
            } else {
                CompanionSettings()
                SettingsSections(state, onAction)
                onOpenInsights?.let { OutlinedButton(onClick = it) { Text("Insights settings") } }
                onOpenIdentity?.let { OutlinedButton(onClick = it) { Text("GAIA identity") } }
            }
        }
        if (!state.isLoading) SettingsSaveBar(state, onAction)
    }
}

@Composable
private fun SettingsSections(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val gap = Arrangement.spacedBy(18.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val expanded = maxWidth >= 840.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (expanded) {
            Row(horizontalArrangement = gap) {
                Column(Modifier.weight(1f), verticalArrangement = gap) {
                    ModelSettings(state, onAction)
                    VoiceSettings(state, onAction)
                }
                Column(Modifier.weight(1f), verticalArrangement = gap) {
                    GeneralSettingsSections(state, onAction)
                }
            }
        } else {
            Column(verticalArrangement = gap) {
                ModelSettings(state, onAction)
                VoiceSettings(state, onAction)
                GeneralSettingsSections(state, onAction)
            }
        }
    }
}

@Composable
private fun GeneralSettingsSections(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    DisplaySettings(state.settings, !state.isSaving, onAction)
    NativeToolSettings(state, onAction)
    NotificationSettings(state.settings, state.pushRegistration.status, state.pushRegistration.message, !state.isSaving, onAction)
    SystemStatus(state) { onAction(SettingsAction.CheckStatus) }
}

@Composable
private fun DisplaySettings(
    settings: AppSettings,
    enabled: Boolean,
    onAction: (SettingsAction) -> Unit,
) {
    SettingsCard("General", Icons.Outlined.Tune) {
        SettingSwitch(stringResource(R.string.gaia_settings_provider_streaming), settings.providerStreamingEnabled, enabled) {
            onAction(SettingsAction.Edit(settings.copy(providerStreamingEnabled = it)))
        }
        SettingSwitch("Show run status and duration", settings.showRunStatusAndDuration, enabled) {
            onAction(SettingsAction.Edit(settings.copy(showRunStatusAndDuration = it)))
        }
        SettingSwitch("Show reasoning", settings.showReasoning, enabled) {
            onAction(SettingsAction.Edit(settings.copy(showReasoning = it)))
        }
        SettingSwitch("Show intermediate messages", settings.showIntermediateMessages, enabled) {
            onAction(SettingsAction.Edit(settings.copy(showIntermediateMessages = it)))
        }
        SettingSwitch("Show tool invocations", settings.showToolInvocations, enabled) {
            onAction(SettingsAction.Edit(settings.copy(showToolInvocations = it)))
        }
    }
}

@Composable
private fun NotificationSettings(
    settings: AppSettings,
    registrationStatus: PushRegistrationStatus,
    registrationMessage: String?,
    enabled: Boolean,
    onAction: (SettingsAction) -> Unit,
) {
    SettingsCard("Notifications", Icons.Outlined.Notifications) {
        SettingSwitch("Push notifications", settings.pushNotificationsEnabled, enabled) {
            onAction(SettingsAction.Edit(settings.copy(pushNotificationsEnabled = it)))
        }
        Text(
            stringResource(R.string.gaia_settings_notification_requirements),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text =
                when (registrationStatus) {
                    PushRegistrationStatus.IDLE -> "Push delivery: waiting for sign-in"
                    PushRegistrationStatus.SYNCING -> "Push delivery: registering…"
                    PushRegistrationStatus.REGISTERED -> "Push delivery: device registered"
                    PushRegistrationStatus.DISABLED -> "Push delivery: disabled"
                    PushRegistrationStatus.UNAVAILABLE -> "Push delivery: unavailable in this build"
                    PushRegistrationStatus.ERROR -> registrationMessage ?: "Push delivery: registration failed"
                },
            style = MaterialTheme.typography.bodySmall,
            color =
                if (registrationStatus == PushRegistrationStatus.ERROR) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
        )
    }
}

private fun SystemAvailability.summaryResource(): Int =
    when (this) {
        SystemAvailability.READY -> R.string.gaia_settings_status_ready
        SystemAvailability.NOT_READY -> R.string.gaia_settings_status_not_ready
        SystemAvailability.REACHABLE -> R.string.gaia_settings_status_reachable
        SystemAvailability.UNVERIFIED -> R.string.gaia_settings_status_unverified
    }

@Composable
private fun SystemStatus(
    state: SettingsUiState,
    check: () -> Unit,
) {
    SettingsCard("System status", Icons.Outlined.MonitorHeart) {
        Text(stringResource(R.string.gaia_settings_environment_value, state.environment))
        Text(stringResource(R.string.gaia_settings_api_value, state.apiBaseUrl), style = MaterialTheme.typography.bodySmall)
        val status = state.systemStatus
        when {
            state.isCheckingStatus -> Text(stringResource(R.string.gaia_settings_checking_gaia))
            state.statusError != null -> Text(state.statusError, color = MaterialTheme.colorScheme.error)
            status != null -> {
                Text(stringResource(status.availability.summaryResource()), style = MaterialTheme.typography.titleSmall)
                if (status.httpStatus !in 200..299) {
                    Text(stringResource(R.string.gaia_settings_status_http, status.httpStatus), style = MaterialTheme.typography.bodySmall)
                }
                status.version?.let { Text(stringResource(R.string.gaia_settings_version_value, it)) }
                Text(stringResource(R.string.gaia_settings_latency_ms, status.latencyMillis), style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedButton(onClick = check, enabled = !state.isCheckingStatus) { Text(stringResource(R.string.gaia_settings_check_again)) }
        Text(stringResource(R.string.gaia_settings_theme_follows_android_system_settings))
    }
}

@Composable
internal fun SettingsCard(
    title: String,
    image: ImageVector,
    content: @Composable () -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GaiaIconTile(image)
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            content()
        }
    }
}

@Composable
private fun SettingSwitch(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
