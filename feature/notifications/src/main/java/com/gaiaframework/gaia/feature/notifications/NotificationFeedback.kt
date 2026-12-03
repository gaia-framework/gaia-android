package com.gaiaframework.gaia.feature.notifications

internal fun NotificationResult.messageResource(): Int =
    when (this) {
        NotificationResult.READ -> R.string.gaia_notifications_read_success
        NotificationResult.UNREAD -> R.string.gaia_notifications_unread_success
        NotificationResult.ALL_READ -> R.string.gaia_notifications_all_read_success
        NotificationResult.ARCHIVED -> R.string.gaia_notifications_archive_success
        NotificationResult.DELETED -> R.string.gaia_notifications_delete_success
        NotificationResult.PREFERENCES_SAVED -> R.string.gaia_notifications_preferences_success
        NotificationResult.FAILED -> R.string.gaia_notifications_action_failed
    }
