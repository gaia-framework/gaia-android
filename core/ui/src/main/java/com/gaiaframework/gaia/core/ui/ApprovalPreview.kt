package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.desk.DeskTrackingApproval
import com.gaiaframework.gaia.core.model.desk.deskTrackingApproval
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
fun ApprovalPreview(
    approval: PendingRunApproval,
    schedules: DeskScheduleReview? = null,
) {
    val calls = approval.reviewCalls()
    if (!calls.hasCompleteToolIdentities()) {
        Text(stringResource(R.string.approval_incomplete_preview), color = MaterialTheme.colorScheme.error)
    }
    if (calls == null) {
        approval.payload?.let { ApprovalJson(it) }
        return
    }
    calls.forEachIndexed { index, element ->
        val call = element as? JsonObject ?: return@forEachIndexed
        key(approval.approvalRequestId, call["providerCallId"], index) { ApprovalCall(call, schedules) }
    }
}

@Composable
private fun ApprovalCall(
    call: JsonObject,
    schedules: DeskScheduleReview?,
) {
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ApprovalCallHeader(call)
            val display = call["displayArguments"] as? JsonObject
            val preview = reviewedCall(call, schedules?.verified)
            val arguments = display?.get("value") ?: if (preview?.complete != false) call["requestedPayloadPreview"] else null
            if (preview == null) {
                arguments?.let { ApprovalArguments(it) }
            } else if (preview.complete) {
                preview.fields.forEach { (label, value) ->
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    SelectionContainer { Text(value) }
                }
            } else {
                IncompleteApproval(call, schedules)
            }
            arguments?.let { ApprovalJson(it) }
        }
    }
}

@Composable
private fun IncompleteApproval(
    call: JsonObject,
    schedules: DeskScheduleReview?,
) {
    if (schedules != null && call.deskTrackingApproval() is DeskTrackingApproval.Cancel) {
        schedules.Notice()
    } else {
        Text(stringResource(R.string.approval_incomplete_preview), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun ApprovalCallHeader(call: JsonObject) {
    Text(call.text("toolName") ?: "Tool", style = MaterialTheme.typography.titleSmall)
    call.text("summary")?.takeIf(String::isNotBlank)?.let { summary ->
        SelectionContainer { Text(summary, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun ApprovalArguments(arguments: JsonElement) {
    if (arguments is JsonObject && arguments.isNotEmpty()) {
        arguments.forEach { (name, argument) ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = MaterialTheme.typography.labelMedium)
                SelectionContainer { Text(if (argument is JsonPrimitive) argument.content else argument.toString()) }
            }
        }
    } else {
        SelectionContainer { Text(arguments.toString()) }
    }
}

@Composable
private fun ApprovalJson(value: JsonElement) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = {
        expanded = !expanded
    }) { Text(if (expanded) stringResource(R.string.gaia_ui_hide_json_details) else stringResource(R.string.gaia_ui_json_details)) }

    if (expanded) {
        val json = remember { Json { prettyPrint = true } }
        SelectionContainer { Text(json.encodeToString(JsonElement.serializer(), value), style = MaterialTheme.typography.bodySmall) }
    }
}
