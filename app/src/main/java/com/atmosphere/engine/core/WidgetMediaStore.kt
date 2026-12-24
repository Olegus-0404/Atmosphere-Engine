package com.atmosphere.engine.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

data class WidgetAudioFile(val fileName: String, val title: String)

object WidgetMediaStore {
    private const val PREFS = "atmosfiks_widget_media"
    private const val KEY_PENDING_FILE = "pending_audio_file"
    private const val KEY_PENDING_TITLE = "pending_audio_title"
    private const val KEY_PLAYING_WIDGET = "playing_widget_id"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun directory(context: Context): File =
        File(context.applicationContext.filesDir, "widget_media").apply { mkdirs() }

    fun pendingTitle(context: Context): String? =
        prefs(context).getString(KEY_PENDING_TITLE, null)

    fun importAudio(context: Context, uri: Uri): String? {
        return try {
            val resolver = context.contentResolver
            val displayName = resolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }?.takeIf { it.isNotBlank() } ?: "Аудиофайл"

            val extension = displayName.substringAfterLast('.', "audio")
                .lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "audio" }

            val target = File(
                directory(context),
                "widget_audio_" + System.currentTimeMillis() + "." + extension
            )
            val input = resolver.openInputStream(uri) ?: return null
            input.use { source ->
                target.outputStream().use { output -> source.copyTo(output) }
            }
            if (!target.isFile || target.length() == 0L) {
                target.delete()
                return null
            }

            prefs(context).edit()
                .putString(KEY_PENDING_FILE, target.name)
                .putString(KEY_PENDING_TITLE, displayName)
                .apply()
            displayName
        } catch (_: Exception) {
            null
        }
    }

    fun assignPendingToWidget(context: Context, widgetId: Int) {
        val p = prefs(context)
        val fileName = p.getString(KEY_PENDING_FILE, null) ?: return
        val title = p.getString(KEY_PENDING_TITLE, "Аудиофайл") ?: "Аудиофайл"
        if (fileFor(context, fileName)?.isFile != true) return
        p.edit()
            .putString("widget_" + widgetId + "_file", fileName)
            .putString("widget_" + widgetId + "_title", title)
            .apply()
    }

    fun getForWidget(context: Context, widgetId: Int): WidgetAudioFile? {
        WidgetStudioStore.audioForWidget(context, widgetId)?.let { return it }
        val p = prefs(context)
        val name = p.getString("widget_" + widgetId + "_file", null) ?: return null
        val title = p.getString("widget_" + widgetId + "_title", "Аудиофайл") ?: "Аудиофайл"
        return if (fileFor(context, name)?.isFile == true) WidgetAudioFile(name, title) else null
    }

    fun fileFor(context: Context, fileName: String): File? {
        val file = File(directory(context), File(fileName).name)
        return if (file.isFile) file else null
    }

    fun isPlaying(context: Context, widgetId: Int): Boolean =
        prefs(context).getInt(KEY_PLAYING_WIDGET, -1) == widgetId

    fun setPlaying(context: Context, widgetId: Int, playing: Boolean) {
        val editor = prefs(context).edit()
        if (playing) editor.putInt(KEY_PLAYING_WIDGET, widgetId)
        else if (prefs(context).getInt(KEY_PLAYING_WIDGET, -1) == widgetId) {
            editor.remove(KEY_PLAYING_WIDGET)
        }
        editor.apply()
    }
}
