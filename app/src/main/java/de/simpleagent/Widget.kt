package de.simpleagent

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Knopf für den Startbildschirm: antippen und sprechen. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val pi = PendingIntent.getActivity(c, 6, Intent(c, RufFenster::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        ids.forEach { m.updateAppWidget(it, RemoteViews(c.packageName, R.layout.widget).apply { setOnClickPendingIntent(R.id.widget, pi) }) }
    }
}
