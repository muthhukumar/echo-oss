package com.muthukumar.echo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.muthukumar.echo.ime.EchoImeService

/**
 * Home-screen widget: phrase of the day (from the phrasebook, or a recent natural correction) and
 * the number of cards due. The app and the reminder worker save a snapshot; the widget only draws it,
 * so it never needs the network.
 */
class PhraseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, views(context))
        Reminders.refreshSoon(context)
    }

    companion object {
        private const val PREFS = "echo_widget"

        fun save(context: Context, due: Int, phrase: String?, from: String?) {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (p.getInt("due", -1) == due && p.getString("phrase", null) == phrase && p.getString("from", null) == from) return
            p.edit().putInt("due", due).putString("phrase", phrase).putString("from", from).apply()
            updateAll(context)
        }

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PhraseWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        private fun views(context: Context): RemoteViews {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val due = p.getInt("due", 0)
            val phrase = p.getString("phrase", null)
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EchoImeService.EXTRA_SCREEN, if (due > 0) "review" else "home")
            val pi = PendingIntent.getActivity(context, 7, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return RemoteViews(context.packageName, R.layout.widget_phrase).apply {
                setTextViewText(R.id.widget_phrase, phrase ?: context.getString(R.string.widget_empty))
                setTextViewText(R.id.widget_from, p.getString("from", null) ?: "")
                setTextViewText(R.id.widget_due, if (due == 1) "1 due" else "$due due")
                setViewVisibility(R.id.widget_due, if (due > 0) android.view.View.VISIBLE else android.view.View.GONE)
                setOnClickPendingIntent(R.id.widget_root, pi)
            }
        }
    }
}
