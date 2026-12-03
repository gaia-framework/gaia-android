@file:Suppress("FunctionNaming")

package com.gaiaframework.gaia.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle

class GaiaQuickActionsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { QuickActions(context) }
    }
}

class GaiaQuickActionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GaiaQuickActionsWidget()
}

@Composable
private fun QuickActions(context: Context) {
    Column(
        GlanceModifier.fillMaxSize()
            .background(ColorProvider(Color(0xFFF6FAFC), Color(0xFF07182F)))
            .padding(16.dp),
    ) {
        Text(
            "GAIA",
            style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, color = ColorProvider(Color(0xFF0C1A33), Color.White)),
        )
        Row(GlanceModifier.padding(top = 16.dp)) {
            Action(context, "New chat", "gaia://chat/new")
            Action(context, "Camera", "gaia://chat/camera")
            Action(context, "Voice", "gaia://voice/call")
        }
    }
}

@Composable
private fun Action(context: Context, label: String, uri: String) {
    Text(
        label,
        modifier = GlanceModifier.padding(end = 16.dp).clickable(actionStartActivity(intent(context, uri))),
        style = TextStyle(color = ColorProvider(Color(0xFF006874), Color(0xFF20C9DF)), fontWeight = FontWeight.Medium),
    )
}

private fun intent(context: Context, uri: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        .setClassName(context.packageName, "com.gaiaframework.gaia.MainActivity")
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

