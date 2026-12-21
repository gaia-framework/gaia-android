package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.calendarReviews
import com.gaiaframework.gaia.core.model.envelopePreviewErrors
import com.gaiaframework.gaia.core.model.mailPreviewErrors
import com.gaiaframework.gaia.core.ui.ApprovalPreview
import com.gaiaframework.gaia.core.ui.canReviewSensitiveCalls
import com.gaiaframework.gaia.core.ui.rememberDeskScheduleReview

@Composable
fun RunApprovalCard(
    approval: PendingRunApproval,
    submitting: Boolean,
    onApprove: (VerifiedDeskSchedules?) -> Unit,
    onReject: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Approval required", style = MaterialTheme.typography.titleMedium)
            Text(approval.summary)
            val schedules = rememberDeskScheduleReview(approval)
            ApprovalPreview(approval, schedules)
            approval.calendarReviews.forEach { review ->
                Text(review.text, style = MaterialTheme.typography.bodyMedium)
            }
            (approval.envelopePreviewErrors + approval.mailPreviewErrors).forEach { error ->
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            approval.payload?.let { payload ->
                var showEnvelope by remember(approval.approvalRequestId) { mutableStateOf(false) }
                TextButton(
                    onClick = { showEnvelope = !showEnvelope },
                ) { Text(if (showEnvelope) "Hide approval envelope" else "View approval envelope") }
                if (showEnvelope) SelectionContainer { Text(approvalPayloadText(payload), style = MaterialTheme.typography.bodySmall) }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onApprove(schedules?.verified) },
                    enabled = !submitting && approval.canReviewSensitiveCalls(schedules?.verified),
                ) { Text(if (submitting) "Checking…" else "Approve") }
                TextButton(onClick = onReject, enabled = !submitting) { Text("Reject") }
            }
        }
    }
}
