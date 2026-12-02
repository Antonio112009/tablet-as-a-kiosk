package app.tabletkiosk.state

import android.content.Context
import app.tabletkiosk.Graph
import app.tabletkiosk.log.Level
import java.io.File
import java.util.zip.ZipInputStream

/** Screensaver media in the app's own folder (spec 10.2). */
class MediaLibrary(context: Context) {

    val dir = File(context.filesDir, "media").apply { mkdirs() }
    private val allowed = setOf("jpg", "jpeg", "png", "webp", "mp4", "m4v")

    fun list(): List<Map<String, Any>> = files().map { mapOf("name" to it.name, "size" to it.length(), "video" to isVideo(it.name)) }

    fun files(): List<File> = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun file(name: String): File? = File(dir, File(name).name).takeIf { it.exists() && it.parentFile == dir }

    fun totalBytes(): Long = files().sumOf { it.length() }

    fun isVideo(name: String) = name.substringAfterLast('.').lowercase() in setOf("mp4", "m4v")

    fun mime(name: String) = when (name.substringAfterLast('.').lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "mp4", "m4v" -> "video/mp4"
        else -> "application/octet-stream"
    }

    /** Adds an uploaded file or the contents of a ZIP; returns the stored names. */
    fun add(source: File, originalName: String): List<String> {
        val limit = Graph.config.current.int("screensaver.mediaLimitMb") * 1024L * 1024L
        val ext = originalName.substringAfterLast('.', "").lowercase()
        val saved = mutableListOf<String>()
        if (ext == "zip") {
            ZipInputStream(source.inputStream()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = File(e.name).name
                    if (e.isDirectory || name.substringAfterLast('.', "").lowercase() !in allowed) continue
                    val target = File(dir, safeName(name))
                    var budget = limit - totalBytes()
                    target.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = zip.read(buf)
                            if (n <= 0) break
                            budget -= n
                            if (budget < 0) break
                            out.write(buf, 0, n)
                        }
                    }
                    if (budget < 0) { target.delete(); error("media limit reached") }
                    saved += target.name
                }
            }
        } else {
            require(ext in allowed) { "unsupported file type .$ext" }
            require(totalBytes() + source.length() <= limit) { "media limit reached" }
            val target = File(dir, safeName(originalName))
            source.copyTo(target, overwrite = true)
            saved += target.name
        }
        source.delete()
        Graph.log.log(Level.INFO, "settings", "media_added", "Media added: ${saved.joinToString()}")
        return saved
    }

    fun delete(name: String) {
        file(name)?.delete()
        Graph.log.log(Level.INFO, "settings", "media_deleted", "Media deleted: $name")
    }

    private fun safeName(name: String): String =
        File(name).name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(80).ifBlank { "file" }
}
