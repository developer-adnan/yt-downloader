package app.ytdownloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.InputStream

/** Copies a file into the phone's Music, Movies or Pictures folder, where players and the gallery look. */
fun saveToLibrary(context: Context, name: String, mime: String, input: InputStream): Uri {
    val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
    val (table, folder) = when (mime.substringBefore('/')) {
        "audio" -> MediaStore.Audio.Media.getContentUri(volume) to "Music/YT-Tool"
        "image" -> MediaStore.Images.Media.getContentUri(volume) to "Pictures/YT-Tool"
        else -> MediaStore.Video.Media.getContentUri(volume) to "Movies/YT-Tool"
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(table, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }) ?: error("Could not save the file")
    try {
        resolver.openOutputStream(uri)!!.use { out -> input.use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    return uri
}
