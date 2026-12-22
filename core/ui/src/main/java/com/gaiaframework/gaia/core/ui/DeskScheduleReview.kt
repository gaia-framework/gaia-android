package com.gaiaframework.gaia.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.approvalPreviewErrors
import com.gaiaframework.gaia.core.model.desk.scheduleCancellations
import kotlinx.coroutines.CancellationException

fun interface DeskScheduleLookup {
    suspend fun load(approval: PendingRunApproval): VerifiedDeskSchedules?
}

val LocalDeskScheduleLookup = staticCompositionLocalOf<DeskScheduleLookup?> { null }

class DeskScheduleReview internal constructor(
    val verified: VerifiedDeskSchedules?,
    private val loading: Boolean,
    private val retry: (() -> Unit)?,
) {
    @Composable
    internal fun Notice() {
        if (loading) {
            Text(stringResource(R.string.desk_checking_schedule))
        } else {
            Text(stringResource(R.string.desk_schedule_unavailable), color = MaterialTheme.colorScheme.error)
            retry?.let { TextButton(it) { Text(stringResource(R.string.desk_retry_schedule)) } }
        }
    }
}

@Composable
fun rememberDeskScheduleReview(approval: PendingRunApproval?): DeskScheduleReview? {
    if (approval == null || approval.scheduleCancellations.isEmpty() || approval.approvalPreviewErrors.isNotEmpty()) return null
    val lookup = LocalDeskScheduleLookup.current ?: return DeskScheduleReview(null, false, null)
    var attempt by remember(approval, lookup) { mutableIntStateOf(0) }
    var loading by remember(approval, lookup, attempt) { mutableStateOf(true) }
    var verified by remember(approval, lookup, attempt) { mutableStateOf<VerifiedDeskSchedules?>(null) }
    LaunchedEffect(approval, lookup, attempt) {
        verified =
            runCatching { lookup.load(approval) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.takeIf { it.matches(approval) }
        loading = false
    }
    return DeskScheduleReview(verified, loading) { attempt++ }
}
