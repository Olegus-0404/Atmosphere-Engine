package com.atmosphere.engine

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.atmosphere.engine.core.WidgetMediaStore
import com.atmosphere.engine.core.WidgetStudioStore

open class BaseAtmosfiksWidgetProvider : AppWidgetProvider() {
    protected open val studioSize: String? = null

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            if (WidgetStudioStore.getForWidget(context, id) == null) {
                studioSize?.let { WidgetStudioStore.claimPendingForWidget(context, id, it) }
            }
            updateWidget(context, manager, id)
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        if (WidgetStudioStore.getForWidget(context, appWidgetId) == null) {
            studioSize?.let { WidgetStudioStore.claimPendingForWidget(context, appWidgetId, it) }
        }
        updateWidget(context, manager, appWidgetId)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetStudioStore.unassignWidget(context, it) }
        super.onDeleted(context, appWidgetIds)
    }

    fun refresh(context: Context, id: Int) {
        updateWidget(context, AppWidgetManager.getInstance(context), id)
    }

    private fun updateWidget(context: Context, manager: AppWidgetManager, id: Int) {
        val options = manager.getAppWidgetOptions(id)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val views = RemoteViews(context.packageName, R.layout.atmosfiks_widget)
        val design = WidgetStudioStore.getForWidget(context, id)
            ?: WidgetStudioStore.list(context).singleOrNull()?.also {
                WidgetStudioStore.assignToWidget(context, it.id, id)
            }

        if (design != null) {
            views.setTextViewText(R.id.widget_title, design.name)
            val mediaLabel = when (design.mediaType) {
                "VIDEO" -> if (design.videoMode == "AUTO") "Видео · автоматический цикл" else "Видео · по нажатию"
                "PHOTO" -> "Фото"
                else -> "Виджет Atmosfiks"
            }
            views.setTextViewText(R.id.widget_subtitle, mediaLabel)
            val isMediaWidget = design.mediaType == "VIDEO" || design.mediaType == "PHOTO"
            val bitmap = WidgetStudioStore.previewBitmap(context, design)
            if (bitmap != null) {
                views.setImageViewBitmap(R.id.widget_preview, bitmap)
                views.setViewVisibility(R.id.widget_preview, View.VISIBLE)
            } else {
                views.setViewVisibility(
                    R.id.widget_preview,
                    if (isMediaWidget) View.VISIBLE else View.GONE
                )
            }

            // Фото и видео используют всю площадь виджета.
            if (isMediaWidget) {
                views.setViewVisibility(R.id.widget_title, View.GONE)
                views.setViewVisibility(R.id.widget_subtitle, View.GONE)
                views.setViewVisibility(R.id.widget_audio, View.GONE)
                views.setViewVisibility(R.id.widget_stop, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_title, View.VISIBLE)
                views.setViewVisibility(R.id.widget_subtitle, View.VISIBLE)
            }

            val audio = WidgetStudioStore.audioForWidget(context, id)
            if (design.mediaType == "VIDEO") {
                val rootIntent = Intent(context, WidgetVideoActivity::class.java)
                    .putExtra(WidgetVideoActivity.EXTRA_DESIGN_ID, design.id)
                val rootPending = PendingIntent.getActivity(
                    context, id * 31 + 1, rootIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, rootPending)
            } else if (audio != null) {
                val rootIntent = Intent(context, WidgetAudioService::class.java).apply {
                    action = WidgetAudioService.ACTION_TOGGLE
                    putExtra(WidgetAudioService.EXTRA_WIDGET_ID, id)
                }
                val rootPending = PendingIntent.getForegroundService(
                    context, id * 31 + 1, rootIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, rootPending)
            } else {
                val rootPending = PendingIntent.getActivity(
                    context, id * 31 + 1, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, rootPending)
            }
            val description = if (design.mediaType == "VIDEO" && design.videoMode == "AUTO") {
                "atmosfiks_widget_video:${design.id}"
            } else "Виджет Atmosfiks: ${design.name}"
            views.setContentDescription(R.id.widget_root, description)

            if (audio != null && !isMediaWidget) {
                val toggleIntent = Intent(context, WidgetAudioService::class.java).apply {
                    action = WidgetAudioService.ACTION_TOGGLE
                    putExtra(WidgetAudioService.EXTRA_WIDGET_ID, id)
                }
                val togglePending = PendingIntent.getForegroundService(
                    context, id * 31 + 2, toggleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_audio, togglePending)
                views.setTextViewText(R.id.widget_audio, if (WidgetMediaStore.isPlaying(context, id)) "♫  Пауза" else "♫  Воспроизвести")
                views.setViewVisibility(R.id.widget_audio, View.VISIBLE)
                val stopIntent = Intent(context, WidgetAudioService::class.java).apply {
                    action = WidgetAudioService.ACTION_STOP
                    putExtra(WidgetAudioService.EXTRA_WIDGET_ID, id)
                }
                val stopPending = PendingIntent.getForegroundService(
                    context, id * 31 + 3, stopIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_stop, stopPending)
                views.setTextViewText(R.id.widget_stop, "■")
                views.setViewVisibility(R.id.widget_stop, if (width >= 120 && height >= 100) View.VISIBLE else View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_audio, View.GONE)
                views.setViewVisibility(R.id.widget_stop, View.GONE)
            }
            manager.updateAppWidget(id, views)
            return
        }

        // Совместимость с виджетами, созданными до Widget Studio.
        views.setViewVisibility(R.id.widget_preview, View.GONE)
        views.setViewVisibility(R.id.widget_audio, View.GONE)
        val audio = WidgetMediaStore.getForWidget(context, id)
        val configured = audio != null && WidgetMediaStore.fileFor(context, audio.fileName)?.isFile == true
        if (configured) {
            views.setTextViewText(R.id.widget_title, audio!!.title)
            views.setTextViewText(
                R.id.widget_subtitle,
                context.getString(if (WidgetMediaStore.isPlaying(context, id)) R.string.widget_audio_playing else R.string.widget_audio_tap_to_play)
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
            views.setViewVisibility(R.id.widget_stop, if (width >= 120 && height >= 100) View.VISIBLE else View.GONE)
        } else {
            views.setTextViewText(R.id.widget_title, "Виджет не настроен")
            views.setTextViewText(R.id.widget_subtitle, "Открой Widget Studio и добавь сохранённый дизайн")
            val openPending = PendingIntent.getActivity(
                context, id, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)
            views.setViewVisibility(R.id.widget_stop, View.GONE)
        }
        manager.updateAppWidget(id, views)
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val providers = listOf(
                Widget1x1Provider::class.java, Widget2x1Provider::class.java,
                Widget2x2Provider::class.java, Widget4x1Provider::class.java,
                Widget4x2Provider::class.java, Widget4x4Provider::class.java
            )
            providers.forEach { provider ->
                val ids = manager.getAppWidgetIds(ComponentName(context, provider))
                ids.forEach { BaseAtmosfiksWidgetProvider().refresh(context, it) }
            }
        }
    }
}

class Widget1x1Provider : BaseAtmosfiksWidgetProvider() { override val studioSize = "1x1" }
class Widget2x1Provider : BaseAtmosfiksWidgetProvider() { override val studioSize = "2x1" }
class Widget2x2Provider : BaseAtmosfiksWidgetProvider() { override val studioSize = "2x2" }
class Widget4x1Provider : BaseAtmosfiksWidgetProvider() { override val studioSize = "4x1" }
class Widget4x2Provider : BaseAtmosfiksWidgetProvider() { override val studioSize = "4x2" }
class Widget4x4Provider : BaseAtmosfiksWidgetProvider() { override val studioSize = "4x4" }
