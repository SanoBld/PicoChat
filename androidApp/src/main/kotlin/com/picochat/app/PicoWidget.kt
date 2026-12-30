package com.picochat.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Home screen widget: a bar to start a chat, the dictation or a chat with the web search. */
class PicoWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_bar)
        views.setOnClickPendingIntent(R.id.widget_new, open(context, "com.picochat.app.NEW_CHAT"))
        views.setOnClickPendingIntent(R.id.widget_voice, open(context, "com.picochat.app.VOICE"))
        views.setOnClickPendingIntent(R.id.widget_web, open(context, "com.picochat.app.WEB"))
        for (id in ids) manager.updateAppWidget(id, views)
    }

    private fun open(context: Context, action: String): PendingIntent = PendingIntent.getActivity(
        context,
        action.hashCode(),
        Intent(action, null, context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
