package com.atmosphere.engine.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Отдельная конфигурация каждого сохранённого виджета. */
data class WidgetDesign(
    val id: String,
    val name: String,
    val size: String,
    val mediaType: String = "NONE",
    val mediaFileName: String? = null,
    val mediaTitle: String? = null,
    val audioEnabled: Boolean = false,
    val audioFileName: String? = null,
    val audioTitle: String? = null,
    val videoMode: String = "ON_TAP",
    val videoFps: Int = 30
)

data class WidgetMediaAsset(val fileName: String, val title: String)

object WidgetStudioStore {
    private const val PREFS = "atmosfiks_widget_studio"
    private const val KEY_DESIGNS = "saved_designs"
    private const val WIDGET_PREFIX = "widget_design_"
    private const val KEY_PENDING_DESIGNS = "pending_design_queue"
    private const val PENDING_TTL_MS = 10 * 60 * 1000L
    private const val KEY_PENDING_DESIGNS = "pending_design_queue"
    private const val PENDING_TTL_MS = 10 * 60 * 1000L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun directory(context: Context): File =
        File(context.applicationContext.filesDir, "widget_media").apply { mkdirs() }

    fun list(context: Context): List<WidgetDesign> {
        return try {
            val array = JSONArray(prefs(context).getString(KEY_DESIGNS, "[]") ?: "[]")
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    add(item.toDesign())
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun get(context: Context, id: String): WidgetDesign? =
        list(context).firstOrNull { it.id == id }

    fun getForWidget(context: Context, widgetId: Int): WidgetDesign? {
        val id = prefs(context).getString(WIDGET_PREFIX + widgetId, null) ?: return null
        return get(context, id)
    }

    fun save(context: Context, design: WidgetDesign) {
        val designs = list(context).filterNot { it.id == design.id } + design
        val array = JSONArray()
        designs.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("size", item.size)
                put("mediaType", item.mediaType)
                put("mediaFileName", item.mediaFileName)
                put("mediaTitle", item.mediaTitle)
                put("audioEnabled", item.audioEnabled)
                put("audioFileName", item.audioFileName)
                put("audioTitle", item.audioTitle)
                put("videoMode", item.videoMode)
                put("videoFps", item.videoFps)
            })
        }
        prefs(context).edit().putString(KEY_DESIGNS, array.toString()).apply()
    }

    /**
     * Регистрирует дизайн до системного запроса закрепления.
     * Очередь нужна потому, что Android может вызвать onUpdate раньше callback.
     */
    fun enqueuePending(context: Context, designId: String, size: String) {
        if (get(context, designId) == null) return
        synchronized(this) {
            val p = prefs(context)
            val old = try {
                JSONArray(p.getString(KEY_PENDING_DESIGNS, "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            val now = System.currentTimeMillis()
            val fresh = JSONArray()
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                if (now - item.optLong("createdAt", 0L) <= PENDING_TTL_MS) {
                    fresh.put(item)
                }
            }
            fresh.put(JSONObject().apply {
                put("id", designId)
                put("size", size)
                put("createdAt", now)
            })
            p.edit().putString(KEY_PENDING_DESIGNS, fresh.toString()).apply()
        }
    }

    /** Привязывает ожидающий дизайн к только что созданному Android widgetId. */
    fun claimPendingForWidget(context: Context, widgetId: Int, size: String) {
        if (getForWidget(context, widgetId) != null) return
        synchronized(this) {
            val p = prefs(context)
            val old = try {
                JSONArray(p.getString(KEY_PENDING_DESIGNS, "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            val now = System.currentTimeMillis()
            val kept = JSONArray()
            var selected: String? = null

            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val valid = id.isNotBlank() &&
                    now - item.optLong("createdAt", 0L) <= PENDING_TTL_MS &&
                    get(context, id) != null
                if (!valid) continue

                if (selected == null && item.optString("size") == size) {
                    selected = id
                } else {
                    kept.put(item)
                }
            }

            p.edit().putString(KEY_PENDING_DESIGNS, kept.toString()).apply()
            selected?.let { assignToWidget(context, it, widgetId) }
        }
    }

    fun removePendingDesign(context: Context, designId: String) {
        synchronized(this) {
            val p = prefs(context)
            val old = try {
                JSONArray(p.getString(KEY_PENDING_DESIGNS, "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            val kept = JSONArray()
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                if (item.optString("id") != designId) kept.put(item)
            }
            p.edit().putString(KEY_PENDING_DESIGNS, kept.toString()).apply()
        }
    }

    /**
     * Регистрирует дизайн до системного запроса закрепления.
     * Очередь нужна потому, что Android может вызвать onUpdate раньше callback.
     */
    fun enqueuePending(context: Context, designId: String, size: String) {
        if (get(context, designId) == null) return
        synchronized(this) {
            val p = prefs(context)
            val old = try {
                JSONArray(p.getString(KEY_PENDING_DESIGNS, "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            val now = System.currentTimeMillis()
            val fresh = JSONArray()
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                if (now - item.optLong("createdAt", 0L) <= PENDING_TTL_MS) {
                    fresh.put(item)
                }
            }
            fresh.put(JSONObject().apply {
                put("id", designId)
                put("size", size)
                put("createdAt", now)
            })
            p.edit().putString(KEY_PENDING_DESIGNS, fresh.toString()).apply()
        }
    }

    /** Привязывает ожидающий дизайн к только что созданному Android widgetId. */
    fun claimPendingForWidget(context: Context, widgetId: Int, size: String) {
        if (getForWidget(context, widgetId) != null) return
        synchronized(this) {
            val p = prefs(context)
            val old = try {
                JSONArray(p.getString(KEY_PENDING_DESIGNS, "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            val now = System.currentTimeMillis()
            val kept = JSONArray()
            var selected: String? = null

            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val valid = id.isNotBlank() &&
                    now - item.optLong("createdAt", 0L) <= PENDING_TTL_MS &&
                    get(context, id) != null
                if (!valid) continue

                if (selected == null && item.optString("size") == size) {
                    selected = id
                } else {
                    kept.put(item)
                }
            }

            p.edit().putString(KEY_PENDING_DESIGNS, kept.toString()).apply()
            selected?.let { assignToWidget(context, it, widgetId) }
        }
    }

    fun removePendingDesign(context: Context, designId: String) {
        synchronized(this) {
            val p = prefs(context)
            val old = try {
                JSONArray(p.getString(KEY_PENDING_DESIGNS, "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            val kept = JSONArray()
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                if (item.optString("id") != designId) kept.put(item)
            }
            p.edit().putString(KEY_PENDING_DESIGNS, kept.toString()).apply()
        }
    }

    fun assignToWidget(context: Context, designId: String, widgetId: Int) {
        if (get(context, designId) == null) return
        prefs(context).edit().putString(WIDGET_PREFIX + widgetId, designId).apply()
    }

    fun unassignWidget(context: Context, widgetId: Int) {
        prefs(context).edit().remove(WIDGET_PREFIX + widgetId).apply()
    }

    fun audioForWidget(context: Context, widgetId: Int): WidgetAudioFile? {
        val design = getForWidget(context, widgetId) ?: return null
        if (!design.audioEnabled) return null
        val fileName = design.audioFileName ?: return null
        if (fileFor(context, fileName)?.isFile != true) return null
        return WidgetAudioFile(fileName, design.audioTitle ?: "Аудиофайл")
    }

    fun importFile(context: Context, uri: Uri, kind: String): WidgetMediaAsset? {
        return try {
            val resolver = context.contentResolver
            val displayName = resolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else null
            }?.takeIf { it.isNotBlank() } ?: if (kind == "AUDIO") "Аудиофайл" else "Медиафайл"

            val extension = displayName.substringAfterLast('.', "bin")
                .lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "bin" }
            val target = File(directory(context), "studio_${kind.lowercase()}_${System.currentTimeMillis()}.$extension")
            val input = resolver.openInputStream(uri) ?: return null
            input.use { source -> target.outputStream().use { output -> source.copyTo(output) } }
            if (!target.isFile || target.length() == 0L) {
                target.delete()
                return null
            }
            WidgetMediaAsset(target.name, displayName)
        } catch (_: Exception) {
            null
        }
    }

    fun fileFor(context: Context, fileName: String): File? {
        val safeName = File(fileName).name
        val file = File(directory(context), safeName)
        return file.takeIf { it.isFile }
    }

    fun previewBitmap(context: Context, design: WidgetDesign): Bitmap? {
        val name = design.mediaFileName ?: return null
        val file = fileFor(context, name) ?: return null
        return if (design.mediaType == "VIDEO") {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Exception) {
                null
            } finally {
                try { retriever.release() } catch (_: Exception) { }
            }
        } else {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                val sample = if (bounds.outWidth > 720 || bounds.outHeight > 720) 4 else 1
                BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                })
            } catch (_: Exception) {
                null
            }
        }
    }

    fun delete(context: Context, designId: String) {
        removePendingDesign(context, designId)
        val before = list(context)
        val removed = before.firstOrNull { it.id == designId } ?: return
        val remaining = before.filterNot { it.id == designId }
        val array = JSONArray()
        remaining.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id); put("name", item.name); put("size", item.size)
                put("mediaType", item.mediaType); put("mediaFileName", item.mediaFileName)
                put("mediaTitle", item.mediaTitle); put("audioEnabled", item.audioEnabled)
                put("audioFileName", item.audioFileName); put("audioTitle", item.audioTitle)
                put("videoMode", item.videoMode)
                put("videoFps", item.videoFps)
            })
        }
        val editor = prefs(context).edit().putString(KEY_DESIGNS, array.toString())
        prefs(context).all.keys.filter { it.startsWith(WIDGET_PREFIX) }.forEach { key ->
            if (prefs(context).getString(key, null) == designId) editor.remove(key)
        }
        editor.apply()

        val stillUsed = remaining.flatMap {
            listOfNotNull(it.mediaFileName, it.audioFileName)
        }.toSet()
        listOfNotNull(removed.mediaFileName, removed.audioFileName)
            .filterNot { it in stillUsed }
            .forEach { fileFor(context, it)?.delete() }
    }

    private fun JSONObject.toDesign() = WidgetDesign(
        id = optString("id"),
        name = optString("name", "Мой виджет"),
        size = optString("size", "2x2"),
        mediaType = optString("mediaType", "NONE"),
        mediaFileName = nullableString("mediaFileName"),
        mediaTitle = nullableString("mediaTitle"),
        audioEnabled = optBoolean("audioEnabled", false),
        audioFileName = nullableString("audioFileName"),
        audioTitle = nullableString("audioTitle"),
        videoMode = optString("videoMode", "ON_TAP"),
        videoFps = optInt("videoFps", 30).coerceIn(1, 240)
    )

    private fun JSONObject.nullableString(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }
}
