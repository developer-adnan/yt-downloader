package app.ytdownloader

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.InputStream

/** Where finished files go: a folder the user picked, or the phone's Music, Movies and Pictures folders. */
object SaveFolder {
    private fun prefs(context: Context) = context.getSharedPreferences("save", Context.MODE_PRIVATE)

    fun get(context: Context): Uri? = prefs(context).getString("folder", null)?.let(Uri::parse)

    /** Folders picked earlier stay allowed, because files saved there are still opened from the list. */
    fun set(context: Context, tree: Uri?) {
        if (tree != null) context.contentResolver.takePersistableUriPermission(tree,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        prefs(context).edit().putString("folder", tree?.toString()).apply()
    }

    /** Where the folder picker opens. Without this it opens wherever it was last, such as a WhatsApp folder. */
    fun start(tree: Uri?): Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",
        tree?.let(DocumentsContract::getTreeDocumentId) ?: "primary:Music")

    /** For example "Music/Songs". An SD card's id is shown as "SD card". */
    fun label(tree: Uri): String {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val path = id.substringAfter(':')
        return if (id.startsWith("primary:")) path else if (path.isEmpty()) "SD card" else "SD card/$path"
    }

    fun save(context: Context, tree: Uri, name: String, mime: String, input: InputStream): Uri {
        val resolver = context.contentResolver
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val uri = runCatching { DocumentsContract.createDocument(resolver, folder, mime, name) }.getOrNull()
            ?: error("Could not save to the folder you chose. Change the folder and tap retry.")
        try {
            resolver.openOutputStream(uri)!!.use { out -> input.use { it.copyTo(out) } }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
        return uri
    }
}

/** Saves a file to the user's folder, or else where players and the gallery look. */
fun saveToLibrary(context: Context, name: String, mime: String, input: InputStream): Uri {
    SaveFolder.get(context)?.let { return SaveFolder.save(context, it, name, mime, input) }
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
