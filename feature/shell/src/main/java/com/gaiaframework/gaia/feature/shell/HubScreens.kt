@file:Suppress("FunctionNaming")

package com.gaiaframework.gaia.feature.shell

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.ui.FeatureAction
import com.gaiaframework.gaia.core.ui.FeatureListScreen

@Composable
fun CreateHubScreen(onAction: (String) -> Unit) =
    FeatureListScreen(
        title = stringResource(R.string.gaia_shell_create),
        actions =
            listOf(
                FeatureAction(
                    stringResource(R.string.gaia_shell_assistants),
                    stringResource(R.string.gaia_shell_build_and_manage_specialized_assistants),
                    "assistants",
                ),
                FeatureAction("Agent Teams", "Manage specialist roles, task plans and review requirements", "agent-teams"),
                FeatureAction(
                    stringResource(R.string.gaia_shell_prompts),
                    stringResource(R.string.gaia_shell_create_reusable_prompts_with_variables),
                    "prompts",
                ),
                FeatureAction(
                    stringResource(R.string.gaia_shell_speech),
                    stringResource(R.string.gaia_shell_turn_text_into_shareable_speech),
                    "speech",
                ),
                FeatureAction(
                    stringResource(R.string.gaia_shell_transcription),
                    stringResource(R.string.gaia_shell_transcription_description),
                    "transcription",
                ),
                FeatureAction(
                    stringResource(R.string.gaia_shell_media),
                    stringResource(R.string.gaia_shell_browse_generated_images_audio_and_files),
                    "media",
                ),
            ),
        onAction = { onAction(it.route) },
    )

@Composable
fun MoreHubScreen(
    onAction: (String) -> Unit,
    onSignOut: () -> Unit,
    codeEnabled: Boolean = false,
) {
    var confirmingSignOut by rememberSaveable { mutableStateOf(false) }

    FeatureListScreen(
        title = stringResource(R.string.gaia_shell_more),
        actions = moreActions(codeEnabled),
        onAction = { action ->
            if (action.route == "sign-out") confirmingSignOut = true else onAction(action.route)
        },
    )

    if (confirmingSignOut) {
        SignOutConfirmation(
            onDismiss = { confirmingSignOut = false },
            onConfirm = {
                confirmingSignOut = false
                onSignOut()
            },
        )
    }
}

@Composable
private fun moreActions(codeEnabled: Boolean): List<FeatureAction> =
    listOfNotNull(
        FeatureAction("Projects", "Project chats, knowledge and memories", "projects"),
        if (codeEnabled) FeatureAction("Code", "Start coding tasks, follow progress and review changes", "code") else null,
        FeatureAction("Watchers", "Conditions, alerts and check history", "watchers"),
        FeatureAction("Workflows", "Design automations and review executions", "workflows"),
        FeatureAction("Tasks", "Scheduled reminders, AI work and execution history", "tasks"),
        FeatureAction(
            stringResource(R.string.gaia_shell_notifications),
            stringResource(R.string.gaia_shell_inbox_archive_and_preferences),
            "notifications",
        ),
        FeatureAction(
            stringResource(R.string.gaia_shell_integrations),
            stringResource(R.string.gaia_shell_connected_provider_accounts),
            "integrations",
        ),
        FeatureAction("Activity", "Work GAIA is doing for you", "activity"),
        FeatureAction("Insights", "Review suggestions, evidence and briefings", "insights"),
        FeatureAction("Computers", "Choose where GAIA works", "computers"),
        FeatureAction(
            stringResource(R.string.gaia_shell_connected_devices),
            stringResource(R.string.gaia_shell_fleet_events_commands_and_rules),
            "devices",
        ),
        FeatureAction(
            stringResource(R.string.gaia_shell_memory),
            stringResource(R.string.gaia_shell_review_and_manage_what_gaia_remembers),
            "memory",
        ),
        FeatureAction(
            stringResource(R.string.gaia_shell_account_access),
            stringResource(R.string.gaia_shell_identities_passkeys_totp_and_sessions),
            "account",
        ),
        FeatureAction(
            stringResource(R.string.gaia_shell_settings),
            stringResource(R.string.gaia_shell_model_voice_notifications_and_status),
            "settings",
        ),
        FeatureAction(
            stringResource(R.string.gaia_shell_api_keys),
            stringResource(R.string.gaia_shell_api_keys_description),
            "api-keys",
        ),
        FeatureAction("Sign out", "End your GAIA session on this device", "sign-out"),
    )

@Composable
private fun SignOutConfirmation(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null) },
        title = { Text("Sign out of GAIA?") },
        text = { Text("Signing out also revokes Code devices approved through this session. Running tasks continue.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Sign out", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
