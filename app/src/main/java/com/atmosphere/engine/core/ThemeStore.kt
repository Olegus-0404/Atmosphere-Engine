package com.atmosphere.engine.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SavedTheme(
    val id: String,
    val name: String,
    val source: String,
    val rainEnabled: Boolean,
    val createdAt: Long
)

object ThemeStore {
    private val preferenceNames = listOf(
        "atmosphere_settings",
        "atmosfiks_widget_studio",
        "atmosfiks_widget_media"
    )

    private fun root(context: Context) =
        File(context.applicationContext.filesDir, "saved_themes").apply { mkdirs() }

    private fun folder(context: Context, id: String) =
        File(root(context), File(id).name)

    private fun assetDir(context: Context, name: String) =
        File(context.applicationContext.filesDir, name)

    private fun copyFolder(source: File, target: File) {
        if (!source.exists()) return
        source.copyRecursively(target, overwrite = true)
    }

    private fun encodePreferences(context: Context): JSONObject {
        val result = JSONObject()
        preferenceNames.forEach { name ->
            val values = JSONObject()
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (key, value) ->
                val item = JSONObject()
                when (value) {
                    is String -> item.put("type", "string").put("value", value)
                    is Int -> item.put("type", "int").put("value", value)
                    is Long -> item.put("type", "long").put("value", value)
                    is Float -> item.put("type", "float").put("value", value.toDouble())
                    is Boolean -> item.put("type", "boolean").put("value", value)
                    is Set<*> -> {
                        item.put("type", "set")
                        item.put("value", JSONArray(value.filterIsInstance<String>()))
                    }
                }
                if (item.has("type")) values.put(key, item)
            }
            result.put(name, values)
        }
        return result
    }

    private fun restorePreferences(context: Context, data: JSONObject) {
        preferenceNames.forEach { name ->
            val values = data.optJSONObject(name) ?: JSONObject()
            val editor = context.getSharedPreferences(
                name, Context.MODE_PRIVATE
            ).edit().clear()

            val keys = values.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = values.optJSONObject(key) ?: continue
                when (item.optString("type")) {
                    "string" -> editor.putString(key, item.optString("value"))
                    "int" -> editor.putInt(key, item.optInt("value"))
                    "long" -> editor.putLong(key, item.optLong("value"))
                    "float" -> editor.putFloat(key, item.optDouble("value").toFloat())
                    "boolean" -> editor.putBoolean(key, item.optBoolean("value"))
                    "set" -> {
                        val array = item.optJSONArray("value") ?: JSONArray()
                        val set = buildSet {
                            for (i in 0 until array.length()) {
                                add(array.optString(i))
                            }
                        }
                        editor.putStringSet(key, set)
                    }
                }
            }
            editor.apply()
        }
    }

    fun create(context: Context, rawName: String): SavedTheme? {
        return try {
            val id = UUID.randomUUID().toString()
            val name = rawName.trim().ifBlank {
                "Тема " + SimpleDateFormat(
                    "dd.MM.yyyy HH:mm", Locale.getDefault()
                ).format(Date())
            }
            val dir = folder(context, id)
            if (!dir.mkdirs()) return null

            val settings = context.getSharedPreferences(
                "atmosphere_settings", Context.MODE_PRIVATE
            )
            val icon = IconSwitcher.current(context).name

            val snapshot = JSONObject().apply {
                put("id", id)
                put("name", name)
                put("createdAt", System.currentTimeMillis())
                put("icon", icon)
                put("preferences", encodePreferences(context))
            }

            snapshot.put(
                "source",
                settings.getString("source_type", "NONE") ?: "NONE"
            )
            snapshot.put(
                "rainEnabled",
                settings.getBoolean("rain_enabled", false)
            )

            copyFolder(assetDir(context, "media"), File(dir, "media"))
            copyFolder(assetDir(context, "widget_media"), File(dir, "widget_media"))

            File(dir, "theme.json").writeText(snapshot.toString(2))
            readTheme(dir)
        } catch (_: Exception) {
            null
        }
    }

    private fun readTheme(dir: File): SavedTheme? {
        return try {
            val json = JSONObject(File(dir, "theme.json").readText())
            SavedTheme(
                id = json.getString("id"),
                name = json.optString("name", "Тема"),
                source = json.optString("source", "NONE"),
                rainEnabled = json.optBoolean("rainEnabled", false),
                createdAt = json.optLong("createdAt")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun list(context: Context): List<SavedTheme> =
        root(context).listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { readTheme(it) }
            ?.sortedByDescending { it.createdAt }
            ?: emptyList()

    fun rename(context: Context, id: String, newName: String): Boolean {
        return try {
            val file = File(folder(context, id), "theme.json")
            if (!file.isFile || newName.isBlank()) return false
            val json = JSONObject(file.readText())
            json.put("name", newName.trim())
            file.writeText(json.toString(2))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun delete(context: Context, id: String): Boolean {
        val dir = folder(context, id)
        if (!dir.isDirectory) return false
        return dir.deleteRecursively()
    }

    fun apply(context: Context, id: String): Boolean {
        return try {
            val dir = folder(context, id)
            val file = File(dir, "theme.json")
            if (!file.isFile) return false

            val json = JSONObject(file.readText())
            val prefs = json.optJSONObject("preferences") ?: return false

            copyFolder(File(dir, "media"), assetDir(context, "media"))
            copyFolder(File(dir, "widget_media"), assetDir(context, "widget_media"))

            restorePreferences(context, prefs)

            val iconName = json.optString("icon", AppIcon.DARK.name)
            val icon = runCatching { AppIcon.valueOf(iconName) }
                .getOrDefault(AppIcon.DARK)
            IconSwitcher.select(context, icon)
            true
        } catch (_: Exception) {
            false
        }
    }
}
