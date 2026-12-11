package com.recall.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.recall.app.MainActivity
import com.recall.app.R

/**
 * Privacy-preserving quick-search home screen widget (Rule 7):
 * exposes zero screenshots, OCR text, or extracted PII on the launcher surface,
 * and opens Recall's Search or Ask Recall flows behind App Lock when enabled.
 */
class RecallSearchWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { appWidgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_recall_search).apply {
                setOnClickPendingIntent(
                    R.id.widget_search_area,
                    buildLaunchIntent(context, requestCode = 1001, destination = DEST_SEARCH),
                )
                setOnClickPendingIntent(
                    R.id.widget_ask_button,
                    buildLaunchIntent(context, requestCode = 1002, destination = DEST_ASK),
                )
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun buildLaunchIntent(context: Context, requestCode: Int, destination: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_WIDGET_DESTINATION, destination)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val EXTRA_WIDGET_DESTINATION = "recall_widget_dest"
        const val DEST_SEARCH = "search"
        const val DEST_ASK = "ask"
    }
}
