package com.atmosphere.engine

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews

open class BaseAtmosfiksWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray
    ) {
        ids.forEach { updateWidget(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        updateWidget(context, manager, appWidgetId)
    }

    private fun updateWidget(
        context: Context,
        manager: AppWidgetManager,
        id: Int
    ) {
        val options = manager.getAppWidgetOptions(id)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)

        val views = RemoteViews(context.packageName, R.layout.atmosfiks_widget)
        views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_name))
        views.setTextViewText(
            R.id.widget_subtitle,
            context.getString(R.string.widget_dimensions, width, height)
        )

        val intent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, pending)
        manager.updateAppWidget(id, views)
    }
}

class Widget1x1Provider : BaseAtmosfiksWidgetProvider()
class Widget2x1Provider : BaseAtmosfiksWidgetProvider()
class Widget2x2Provider : BaseAtmosfiksWidgetProvider()
class Widget4x1Provider : BaseAtmosfiksWidgetProvider()
class Widget4x2Provider : BaseAtmosfiksWidgetProvider()
class Widget4x4Provider : BaseAtmosfiksWidgetProvider()
