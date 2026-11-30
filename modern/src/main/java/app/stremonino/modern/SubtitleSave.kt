package app.stremonino.modern

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Saves a subtitle file where VLC can read it ([SubtitleFile]), replacing the last one. Android 10
 * and newer: Download/Stremonino (VLC reads it with its storage access); older: this app's folder
 * on the device storage (readable by VLC there).
 */
object SubtitleSave {
    fun save(c: Context, name: String, bytes: ByteArray): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 29) viaMediaStore(c, name, bytes) else {
            val dir = File(c.getExternalFilesDir(null), "subtitles").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            File(dir, name).apply { writeBytes(bytes) }.absolutePath
        }
    }.getOrNull()

    @android.annotation.TargetApi(29)
    private fun viaMediaStore(c: Context, name: String, bytes: ByteArray): String? {
        val r = c.contentResolver
        val coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val folder = Environment.DIRECTORY_DOWNLOADS + "/Stremonino/"
        // The last ones this app saved (it only sees its own).
        runCatching { r.delete(coll, MediaStore.MediaColumns.RELATIVE_PATH + "=?", arrayOf(folder)) }
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/x-subrip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        }
        val uri = r.insert(coll, v) ?: return null
        r.openOutputStream(uri)?.use { it.write(bytes) } ?: return null
        @Suppress("DEPRECATION")
        return File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Stremonino/$name").absolutePath
    }
}
