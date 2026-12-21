package com.gaiaframework.gaia.core.ui.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.domain.voice.needsVoiceClarification
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.ui.ApprovalPreview
import com.gaiaframework.gaia.core.ui.DeskScheduleReview
import com.gaiaframework.gaia.core.ui.R
import com.gaiaframework.gaia.core.ui.canReviewSensitiveCalls

@Composable
internal fun VoiceActivityDetails(
    task: RunRecovery,
    onReview: (VoiceReviewAction) -> Unit,
    schedules: DeskScheduleReview?,
) {
    task.pendingApproval?.let { approval ->
        ApprovalPreview(approval, schedules)
    }
    VoiceTaskContent(task, onReview)
}

@Composable
private fun VoiceClarificationAnswer(
    task: RunRecovery,
    review: VoiceReviewState,
    onReview: (VoiceReviewAction) -> Unit,
) {
    val context = task.voiceContext ?: return
    val text = review.answerDrafts[task.run.id].orEmpty()
    val pending = task.run.id in review.unconfirmedAnswers
    Text(context.question, style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(
        value = text,
        onValueChange = { onReview(VoiceReviewAction.AnswerDraft(task.run.id, it)) },
        label = { Text(stringResource(R.string.gaia_ui_your_answer)) },
        modifier = Modifier.fillMaxWidth().testTag("voice.activity.answer"),
        maxLines = 3,
    )

    if (pending) Text(stringResource(R.string.gaia_ui_answer_pending_confirmation))
    Button(
        enabled = text.isNotBlank() && !pending && task.run.id !in review.submitting,
        onClick = { onReview(VoiceReviewAction.Answer(task.run.id, text)) },
        modifier = Modifier.testTag("voice.activity.sendAnswer"),
    ) { Text(stringResource(R.string.gaia_ui_send_answer)) }
}

@Composable
internal fun VoiceActivityActions(
    task: RunRecovery,
    review: VoiceReviewState,
    onReview: (VoiceReviewAction) -> Unit,
    schedules: DeskScheduleReview?,
) {
    if (task.isFinished()) return

    val submitting = task.run.id in review.submitting
    val uncertain = task.run.id in review.unconfirmedDecisions
    val canRespond = !submitting && !uncertain
    HorizontalDivider()
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (uncertain) {
            Text(
                stringResource(R.string.gaia_ui_waiting_for_gaia_to_confirm_the_earlier_decision),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (task.needsVoiceClarification()) VoiceClarificationAnswer(task, review, onReview)
        task.pendingApproval?.takeUnless { task.isFinished() }?.let { approval ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = canRespond,
                    onClick = { onReview(VoiceReviewAction.Reject(task.run.id, approval.approvalRequestId)) },
                ) { Text(stringResource(R.string.gaia_ui_reject)) }
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = canRespond && !task.needsVoiceClarification() && approval.canReviewSensitiveCalls(schedules?.verified),
                    onClick = { onReview(VoiceReviewAction.Approve(task.run.id, approval.approvalRequestId, schedules?.verified)) },
                ) { Text(stringResource(R.string.gaia_ui_approve)) }
            }
        }

        TextButton(enabled = !submitting, onClick = { onReview(VoiceReviewAction.Cancel(task.run.id)) }) {
            Text(stringResource(R.string.gaia_ui_cancel_task), color = MaterialTheme.colorScheme.error)
        }
    }
}
