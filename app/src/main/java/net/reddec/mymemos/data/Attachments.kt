package net.reddec.mymemos.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Files live beside the database: pending uploads, downloaded originals and prefetched
 * thumbnails. A name is the only thing stored in SQLite, so the cache is easy to reason about
 * and easy to wipe.
 */
class Attachments(private val context: Context) {

    private val dir = File(context.filesDir, "attachments").apply { mkdirs() }

    fun file(name: String): File = File(dir, name)

    fun thumbTarget(uid: String): File = File(dir, "t-$uid.jpg")

    fun cachedTarget(uid: String, filename: String): File = File(dir, "c-$uid-${safeFileName(filename)}")

    /** A fresh file the camera or the microphone writes into; it becomes a pending attachment. */
    fun captureTarget(prefix: String, extension: String): File {
        val uid = UUID.randomUUID().toString().replace("-", "").take(20)
        return File(dir, "$prefix-$uid.$extension")
    }

    fun delete(name: String?) {
        if (name.isNullOrBlank()) return
        runCatching { file(name).delete() }
    }

    /** Copies a picked or shared file in byte for byte: the server stores what you chose. */
    fun import(uri: Uri): NewAttachment? {
        val resolver = context.contentResolver
        val uid = UUID.randomUUID().toString().replace("-", "").take(20)
        val meta = resolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                (if (nameIndex >= 0) cursor.getString(nameIndex) else null) to
                    (if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else 0L)
            } else {
                null
            }
        }
        val filename = meta?.first?.takeIf { it.isNotBlank() } ?: "shared-file"
        var mime = resolver.getType(uri) ?: guessMime(filename)

        val source = File(dir, "p-$uid")
        try {
            resolver.openInputStream(uri)?.use { input ->
                source.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            } ?: return null
        } catch (e: IOException) {
            source.delete()
            return null
        }
        if (source.length() > MAX_UPLOAD) {
            source.delete()
            throw IOException("Files over 20 MB are not supported")
        }

        return NewAttachment(uid, filename, mime, source.length(), source.name)
    }

    fun totalBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** Wipes cached pictures, keeping the files a queued memo still has to upload. */
    fun clear(keep: Set<String>) {
        dir.listFiles()?.forEach { file -> if (file.name !in keep) file.delete() }
    }


    private fun guessMime(filename: String): String = when (filename.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic", "heif" -> "image/heic"
        "mp4" -> "video/mp4"
        "pdf" -> "application/pdf"
        "txt", "md" -> "text/plain"
        "mp3" -> "audio/mpeg"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    private companion object {
        const val MAX_UPLOAD = 20L * 1024 * 1024
    }
}
