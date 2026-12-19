package com.atmosphere.engine.core

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * Хранилище пользовательских материалов. Выбранный файл копируется
 * в приватную папку приложения: так доступ не пропадает после
 * перезапуска, а удаление или перемещение оригинала ничего не ломает.
 */
object MediaStorage {

    private fun dir(context: Context): File {
        val directory = File(context.applicationContext.filesDir, "media")
        directory.mkdirs()
        return directory
    }

    fun fileFor(context: Context, name: String?): File? {
        if (name.isNullOrEmpty()) return null
        val file = File(dir(context), File(name).name)
        return if (file.isFile) file else null
    }

    /** Вызывать только из фонового потока. Возвращает true при успехе. */
    fun importPhoto(context: Context, uri: Uri): Boolean {
        val directory = dir(context)
        val temp = File(directory, "photo_tmp")

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return false
            input.use { source ->
                temp.outputStream().use { target -> source.copyTo(target) }
            }

            // Проверяем, что файл действительно удаётся прочитать как картинку.
            val probe = ImageLoader.decodePreview(temp, 256)
            if (probe == null) {
                temp.delete()
                return false
            }
            probe.recycle()

            val store = SettingsStore(context)
            val previous = store.loadSource()

            val version = System.currentTimeMillis()
            val target = File(directory, "photo_$version")
            if (!temp.renameTo(target)) {
                temp.delete()
                return false
            }

            store.saveSource(
                SourceSettings(SourceType.PHOTO, version, target.name)
            )

            previous.fileName?.let { File(directory, File(it).name).delete() }
            return true
        } catch (e: Exception) {
            temp.delete()
            return false
        }
    }


    /** Импорт видео в приватное хранилище приложения. */
    fun importVideo(context: Context, uri: Uri): Boolean {
        val directory = dir(context)
        val temp = File(directory, "video_tmp")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return false
            input.use { source ->
                temp.outputStream().use { target -> source.copyTo(target) }
            }
            if (!temp.isFile || temp.length() < 1024L) {
                temp.delete()
                return false
            }
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(temp.absolutePath)
                val duration = retriever.extractMetadata(
                    android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
                )?.toLongOrNull() ?: 0L
                val frame = retriever.getFrameAtTime(0L)
                if (duration <= 0L || frame == null) {
                    frame?.recycle()
                    temp.delete()
                    return false
                }
                frame.recycle()
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
            val previous = SettingsStore(context).loadSource()
            val version = System.currentTimeMillis()
            val target = File(directory, "video_$version.mp4")
            if (!temp.renameTo(target)) {
                temp.delete()
                return false
            }
            SettingsStore(context).saveSource(
                SourceSettings(SourceType.VIDEO, version, target.name)
            )
            previous.fileName?.let { File(directory, File(it).name).delete() }
            return true
        } catch (_: Exception) {
            temp.delete()
            return false
        }
    }

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        SettingsStore(context).clearSource()
    }
}
