package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

@Composable
internal fun Connected(
    node: Block,
    original: Block,
) {
    Label(node.label)
    val account = LocalAnswers.current?.account
    when {
        node.kind != "button" -> Resources(node.kind, account)
        // Classify only the original literal. An interpolated field cannot opt into an account mutation.
        original.value == "create_tasks" -> Reminders(node.items, account)
        else -> DraftReview((listOf(node.value) + node.items.map { it.line() }).filter(String::isNotBlank).joinToString("\n"))
    }
}

@Composable
private fun DraftReview(prompt: String) {
    val add = LocalAnswerActions.current.addDraft
    var review by remember(prompt) { mutableStateOf(false) }
    OutlinedButton({ review = true }, enabled = prompt.isNotBlank()) { Text("Review message") }
    if (review) {
        AlertDialog(
            onDismissRequest = { review = false },
            title = { Text("Suggested message") },
            text = {
                Column(
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(prompt)
                    Hint(if (add == null) "Finish your current draft and attachments first." else "Edit in chat before sending.")
                }
            },
            confirmButton = {
                Button({
                    add?.invoke(prompt)
                    review = false
                }, enabled = add != null) { Text("Add to composer") }
            },
            dismissButton = { TextButton({ review = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Reminders(
    items: List<AnswerItem>,
    account: AnswerAccount?,
) {
    var show by remember { mutableStateOf(false) }
    OutlinedButton({ show = !show }, enabled = account != null) { Text(if (show) "Hide reminders" else "Review reminders") }
    if (show && account != null) {
        Hint("Each reminder sends one message in a separate conversation. No AI task will run.")
        items.forEachIndexed { index, item -> key(index) { Reminder(item.line(), account) } }
    }
}

private enum class ReminderStatus { Ready, Saving, Saved, Unknown }

@Composable
private fun Reminder(
    initial: String,
    account: AnswerAccount,
) {
    val scope = rememberCoroutineScope()
    var edited by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf(ReminderStatus.Ready) }
    var date by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("") }
    val zone = ZoneId.systemDefault()
    val local = runCatching { LocalDateTime.parse(date + "T" + time) }.getOrNull()
    val text = edited ?: initial
    val valid = local.validReminder(zone) && text.isNotBlank()
    if (status != ReminderStatus.Ready) {
        ReminderResult(status, text)
        return
    }

    OutlinedTextField(text, { edited = it }, label = { Text("Reminder message") })
    DateField("Reminder date", date) { date = it }
    OutlinedTextField(time, { time = it.take(5) }, label = { Text("Time (HH:mm) · " + zone.id) }, singleLine = true)
    if (time.length == 5 && !local.validReminder(zone)) Hint("Choose a future date and time.")
    Button(
        onClick = {
            if (status == ReminderStatus.Ready && local.validReminder(zone)) {
                edited = text
                status = ReminderStatus.Saving
                scope.launch { status = account.saveReminder(text, requireNotNull(local), zone) }
            }
        },
        enabled = valid,
    ) { Text("Save one-time reminder") }
}

@Composable
private fun ReminderResult(
    status: ReminderStatus,
    text: String,
) {
    when (status) {
        ReminderStatus.Saving -> Hint("Saving reminder…")
        ReminderStatus.Saved -> Hint("Reminder saved · $text")
        ReminderStatus.Unknown -> Hint("Couldn’t confirm the reminder. Check Tasks before trying again.")
        ReminderStatus.Ready -> Unit
    }
}

private fun LocalDateTime?.validReminder(zone: ZoneId) =
    this != null && atZone(zone).toLocalDateTime() == this && isAfter(LocalDateTime.now())

private suspend fun AnswerAccount.saveReminder(
    text: String,
    local: LocalDateTime,
    zone: ZoneId,
): ReminderStatus =
    try {
        tasks.save(null, ScheduledTaskDraft(text = text, localTime = local, timezone = zone.id))
        ReminderStatus.Saved
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ReminderStatus.Unknown
    }
