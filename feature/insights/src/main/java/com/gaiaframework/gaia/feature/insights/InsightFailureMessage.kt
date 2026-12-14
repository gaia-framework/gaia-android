package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightIssue

internal fun InsightIssue.description() =
    when (this) {
        InsightIssue.Unsupported -> "Insights is unavailable on this server."
        InsightIssue.Offline -> "Could not verify the latest state. Reconnect and refresh before trying again."
        InsightIssue.Unavailable -> "This insight is no longer available. Refresh to return to the inbox."
        InsightIssue.Conflict -> "This changed on another device or the preview expired. Review the latest version before continuing."
        InsightIssue.Rejected -> "The server could not confirm that request. Refresh to check the latest state."
    }
