package com.atmosphere.engine

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.atmosphere.engine.core.WidgetMediaStore

open class BaseAtmosfiksWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateWidget(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle
    ) {
        updateWidget(context, manager, appWidgetId)
    }

    fun refresh(context: Context, id: Int) {
        updateWidget(context, AppWidgetManager.getInstance(context), id)
    }

    private fun updateWidget(context: Context, manager: AppWidgetManager, id: Int) {
        val options = manager.getAppWidgetOptions(id)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val audio = WidgetMediaStore.getForWidget(context, id)
        val configured = audio != null &&
            WidgetMediaStore.fileFor(context, audio.fileName)?.isFile == true
        val views = RemoteViews(context.packageName, R.layout.atmosfiks_widget)

        if (configured) {
            views.setTextViewText(R.id.widget_title, audio!!.title)
            views.setTextViewText(
                R.id.widget_subtitle,
                context.getString(
                    if (WidgetMediaStore.isPlaying(context, id))
                        R.string.widget_audio_playing
                    else R.string.widget_audio_tap_to_play
                )
            )

            val toggleIntent = Intent(context, WidgetAudioService::class.java).apply {
                action = WidgetAudioService.ACTION_TOGGLE
                putExtra(WidgetAudioService.EXTRA_WIDGET_ID, id)
            }
            val togglePending = PendingIntent.getForegroundService(
                context, id * 2 + 1, toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, togglePending)

            val stopIntent = Intent(context, WidgetAudioService::class.java).apply {
                action = WidgetAudioService.ACTION_STOP
                putExtra(WidgetAudioService.EXTRA_WIDGET_ID, id)
            }
            val stopPending = PendingIntent.getForegroundService(
                context, id * 2 + 2, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_stop, stopPending)
            views.setTextViewText(R.id.widget_stop, context.getString(R.string.widget_audio_stop))
            views.setViewVisibility(
                R.id.widget_stop,
                if (width >= 120 && height >= 100) View.VISIBLE else View.GONE
            )
        } else {
            views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_name))
            views.setTextViewText(
                R.id.widget_subtitle, context.getString(R.string.widget_audio_not_assigned)
            )
            val openPending = PendingIntent.getActivity(
                context, id, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)
            views.setViewVisibility(R.id.widget_stop, View.GONE)
        }
        manager.updateAppWidget(id, views)
    }
}

class Widget1x1Provider : BaseAtmosfiksWidgetProvider()
class Widget2x1Provider : BaseAtmosfiksWidgetProvider()
class Widget2x2Provider : BaseAtmosfiksWidgetProvider()
class Widget4x1Provider : BaseAtmosfiksWidgetProvider()
class Widget4x2Provider : BaseAtmosfiksWidgetProvider()
class Widget4x4Provider : BaseAtmosfiksWidgetProvider()
