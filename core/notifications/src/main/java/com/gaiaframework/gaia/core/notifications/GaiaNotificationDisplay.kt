package com.gaiaframework.gaia.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat

private const val CHANNEL_ID = "gaia_updates"

internal fun NotificationManager.canPostGaiaUpdates(): Boolean =
    canPostGaiaUpdates(areNotificationsEnabled(), getNotificationChannel(CHANNEL_ID)?.importance)

internal fun canPostGaiaUpdates(
    appEnabled: Boolean,
    importance: Int?,
) = appEnabled && importance != NotificationManager.IMPORTANCE_NONE

fun Context.postGaiaNotification(
    id: String,
    title: String,
    body: String,
    deepLink: Uri,
    insightBinding: String? = null,
): Boolean {
    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "GAIA updates", NotificationManager.IMPORTANCE_DEFAULT))
    if (!manager.canPostGaiaUpdates()) return false
    val launchIntent =
        packageManager.getLaunchIntentForPackage(packageName)?.apply {
            action = Intent.ACTION_VIEW
            data = deepLink
            if (insightBinding != null) putExtra(INSIGHT_TAP_BINDING, insightBinding)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        } ?: return false
    val policy =
        if (insightBinding == null) {
            PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_CANCEL_CURRENT
        }
    val pendingIntent =
        PendingIntent.getActivity(
            this,
            id.hashCode(),
            launchIntent,
            policy or PendingIntent.FLAG_IMMUTABLE,
        )
    val code = isCodeAlertLink(deepLink)
    val activityTag = insightBinding?.takeIf { isActivityLink(deepLink) || code }
    val notification =
        NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setVisibility(if (code) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(activityTag != null)
            .setContentIntent(pendingIntent)
            .build()
    return try {
        // String hashes may collide. Distinct bound assignment alerts need distinct system identities.
        manager.notify(activityTag, id.hashCode(), notification)
        true
    } catch (_: SecurityException) {
        // Android can revoke notification permission while the network checks are running.
        false
    }
}
