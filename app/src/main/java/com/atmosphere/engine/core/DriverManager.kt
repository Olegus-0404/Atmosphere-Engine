package com.atmosphere.engine.core

import android.content.Context
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipException
import java.util.zip.ZipFile

data class DriverInfo(
    val id: String,
    val name: String,
    val description: String,
    val author: String,
    val driverVersion: String,
    val libraryName: String,
    val minApi: Int
)

enum class DriverError {
    OPEN_FAILED,
    NOT_ZIP,
    NO_META,
    BAD_META,
    NO_LIBRARY,
    BAD_ELF,
    TOO_BIG,
    MIN_API,
    EXTRACT_FAILED
}

data class DriverImportResult(
    val driver: DriverInfo? = null,
    val error: DriverError? = null,
    val minApi: Int = 0
)

/**
 * Хранилище пользовательских Vulkan-драйверов (формат adrenotools:
 * meta.json и нативная библиотека). Драйвер проверяется и сохраняется
 * в приватной папке приложения. Подключение к рендеру появится вместе
 * с Vulkan-движком.
 */
object DriverManager {

    private const val MAX_BYTES = 150L * 1024L * 1024L
    private const val MAX_META_BYTES = 64L * 1024L

    private fun root(context: Context): File {
        val directory = File(context.applicationContext.filesDir, "drivers")
        directory.mkdirs()
        return directory
    }

    fun list(context: Context): List<DriverInfo> {
        val dirs = root(context).listFiles() ?: return emptyList()
        return dirs
            .filter { it.isDirectory }
            .mapNotNull { readInfo(it) }
            .sortedBy { it.name.lowercase() }
    }

    fun delete(context: Context, id: String) {
        File(root(context), File(id).name).deleteRecursively()
    }

    private fun readInfo(dir: File): DriverInfo? {
        val meta = File(dir, "meta.json")
        if (!meta.isFile) return null
        return try {
            parseMeta(dir.name, meta.readText())
        } catch (e: Exception) {
            null
        }
    }

    private fun parseMeta(id: String, text: String): DriverInfo? {
        val json = JSONObject(text)
        val library = json.optString("libraryName")

        if (library.isEmpty() ||
            library.contains('/') ||
            library.contains('\\') ||
            library.contains("..") ||
            !library.endsWith(".so")
        ) {
            return null
        }

        return DriverInfo(
            id = id,
            name = json.optString("name").ifBlank { library },
            description = json.optString("description"),
            author = json.optString("author"),
            driverVersion = json.optString("driverVersion"),
            libraryName = library,
            minApi = json.optInt("minApi", 0)
        )
    }

    private fun fail(error: DriverError, minApi: Int = 0) =
        DriverImportResult(error = error, minApi = minApi)

    /** Вызывать только из фонового потока. */
    fun import(context: Context, uri: Uri): DriverImportResult {
        val temp = File(context.cacheDir, "driver_import.zip")
        var created: File? = null

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return fail(DriverError.OPEN_FAILED)

            var total = 0L
            input.use { source ->
                temp.outputStream().use { target ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) return fail(DriverError.TOO_BIG)
                        target.write(buffer, 0, read)
                    }
                }
            }

            ZipFile(temp).use { zip ->
                val entries = zip.entries().toList()

                val metaEntry = entries
                    .filter {
                        !it.isDirectory &&
                            it.name.substringAfterLast('/') == "meta.json"
                    }
                    .minByOrNull { entry -> entry.name.count { it == '/' } }
                    ?: return fail(DriverError.NO_META)

                if (metaEntry.size > MAX_META_BYTES) {
                    return fail(DriverError.BAD_META)
                }

                val prefix = metaEntry.name.removeSuffix("meta.json")
                val metaText = zip.getInputStream(metaEntry).use {
                    it.readBytes().toString(Charsets.UTF_8)
                }

                val id = "drv_${System.currentTimeMillis()}"
                val info = try {
                    parseMeta(id, metaText)
                } catch (e: Exception) {
                    null
                } ?: return fail(DriverError.BAD_META)

                if (info.minApi > Build.VERSION.SDK_INT) {
                    return fail(DriverError.MIN_API, info.minApi)
                }

                val libraryEntry = zip.getEntry(prefix + info.libraryName)
                if (libraryEntry == null || libraryEntry.isDirectory) {
                    return fail(DriverError.NO_LIBRARY)
                }
                if (libraryEntry.size > MAX_BYTES) {
                    return fail(DriverError.TOO_BIG)
                }

                // Имена файлов на диске фиксированные (meta.json и
                // проверенное имя библиотеки), поэтому путь из архива
                // никогда не используется при записи.
                val dir = File(root(context), id)
                dir.mkdirs()
                created = dir

                File(dir, "meta.json").writeText(metaText)

                val libraryFile = File(dir, info.libraryName)
                zip.getInputStream(libraryEntry).use { source ->
                    libraryFile.outputStream().use { target ->
                        source.copyTo(target)
                    }
                }

                if (!isArm64Elf(libraryFile)) {
                    dir.deleteRecursively()
                    return fail(DriverError.BAD_ELF)
                }

                libraryFile.setReadOnly()
                return DriverImportResult(driver = info)
            }
        } catch (e: ZipException) {
            created?.deleteRecursively()
            return fail(DriverError.NOT_ZIP)
        } catch (e: Exception) {
            created?.deleteRecursively()
            return fail(DriverError.EXTRACT_FAILED)
        } finally {
            temp.delete()
        }
    }

    private fun isArm64Elf(file: File): Boolean {
        val header = ByteArray(20)
        val read = file.inputStream().use { it.read(header) }
        if (read < 20) return false

        return header[0] == 0x7F.toByte() &&
            header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[4] == 2.toByte() &&
            header[18] == 0xB7.toByte() &&
            header[19] == 0.toByte()
    }
}
