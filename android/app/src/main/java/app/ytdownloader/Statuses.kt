package app.ytdownloader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.text.format.DateUtils
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [folders]: where the app keeps its files, the current place first and then the one from before Android 11. */
enum class WhatsApp(val label: String, val id: String, val folders: List<String>) {
    PERSONAL("WhatsApp", "com.whatsapp", listOf("Android/media/com.whatsapp/WhatsApp", "WhatsApp")),
    BUSINESS("WA Business", "com.whatsapp.w4b", listOf("Android/media/com.whatsapp.w4b/WhatsApp Business", "WhatsApp Business")),
}

data class StatusFile(val uri: Uri, val name: String, val mime: String, val time: Long) {
    val isVideo get() = mime.startsWith("video/")
}

/** Statuses that WhatsApp has already put on this phone, which it does once you view them. */
object Statuses {
    private const val STORAGE = "com.android.externalstorage.documents"

    fun startFolder(app: WhatsApp): Uri = DocumentsContract.buildDocumentUri(STORAGE, "primary:${app.folders[0]}")

    /** The folders the user allowed that can hold this app's statuses. */
    fun allowed(context: Context, app: WhatsApp): List<Uri> = context.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && accepts(app, it.uri) }.map { it.uri }

    fun accepts(app: WhatsApp, tree: Uri): Boolean =
        tree.authority == STORAGE && statusFolders(app, DocumentsContract.getTreeDocumentId(tree)) { emptyList() }.isNotEmpty()

    /**
     * Status folders reachable from [root], the folder the user picked. That may be the WhatsApp folder, one above it,
     * or its Media or .Statuses folder. Empty means the wrong folder was picked.
     */
    fun statusFolders(app: WhatsApp, root: String, subfolders: (String) -> List<String>): List<String> {
        fun reaches(folder: String) = folder == root || folder.startsWith(if (root.endsWith(":")) root else "$root/")
        return app.folders.map { "primary:$it" }.flatMap { base ->
            when {
                // With two accounts in one WhatsApp, each has its own folder under accounts/.
                reaches(base) -> (listOf(base) + subfolders("$base/accounts")).map { "$it/Media/.Statuses" }
                reaches("$base/Media/.Statuses") -> listOf("$base/Media/.Statuses")
                else -> emptyList()
            }
        }
    }

    fun list(context: Context, app: WhatsApp, trees: List<Uri>): List<StatusFile> = trees.flatMap { tree ->
        statusFolders(app, DocumentsContract.getTreeDocumentId(tree)) { id -> children(context, tree, id).map { it.first } }
            .flatMap { children(context, tree, it) }
    }.distinctBy { it.first }.map { it.second }.filter { it.mime.startsWith("image/") || it.isVideo }.sortedByDescending { it.time }

    fun installed(context: Context, app: WhatsApp) = context.packageManager.getLaunchIntentForPackage(app.id) != null

    fun picture(context: Context, file: StatusFile): Bitmap? =
        runCatching { context.contentResolver.loadThumbnail(file.uri, Size(360, 560), null) }.getOrNull()
            ?: if (!file.isVideo) null else runCatching {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(context, file.uri)
                    reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 560)
                } finally { reader.release() }
            }.getOrNull()

    private fun children(context: Context, tree: Uri, id: String): List<Pair<String, StatusFile>> = runCatching {
        context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED), null, null, null)
            ?.use { c ->
                buildList {
                    while (c.moveToNext()) add(c.getString(0) to StatusFile(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)),
                        c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getLong(3)))
                }
            }
    }.getOrNull().orEmpty() // the folder does not exist
}

class StatusState(val app: WhatsApp, val installed: Boolean, val allowed: Boolean, val files: List<StatusFile>?, val ask: () -> Unit, val open: () -> Unit)

@Composable
fun rememberStatuses(app: WhatsApp): StatusState = key(app) { // so one app's statuses never show under the other
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { version++; onPauseOrDispose {} } // new statuses may have been viewed meanwhile
    val trees = remember(version) { Statuses.allowed(context, app) }
    val installed = remember(version) { Statuses.installed(context, app) }
    val files by produceState<List<StatusFile>?>(null, version) {
        value = withContext(Dispatchers.IO) { Statuses.list(context, app, trees) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (Statuses.accepts(app, uri)) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // This one replaces the earlier choice, unless that is also used for something else.
            trees.filter { it != uri && it != SaveFolder.get(context) && WhatsApp.entries.none { other -> other != app && Statuses.accepts(other, it) } }
                .forEach { context.contentResolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            version++
        } else Toast.makeText(context, "Wrong folder. Choose ${app.folders[0]}", Toast.LENGTH_LONG).show()
    }
    StatusState(app, installed, trees.isNotEmpty(), files, ask = {
        runCatching { picker.launch(Statuses.startFolder(app)) }
            .onFailure { Toast.makeText(context, "This phone has no folder picker", Toast.LENGTH_LONG).show() }
    }, open = { context.packageManager.getLaunchIntentForPackage(app.id)?.let(context::startActivity) })
}

fun LazyListScope.statusItems(state: StatusState) {
    val files = state.files
    val name = state.app.label
    when {
        !state.allowed && !state.installed -> item {
            Note(R.drawable.ic_status, "$name is not on this phone", "Copies made with Dual Apps or a work profile are kept apart by Android, so their statuses cannot be read here.") {
                LinkText("Choose folder anyway", onClick = state.ask)
            }
        }
        !state.allowed -> item {
            Note(R.drawable.ic_status, "Allow access to $name", "A folder opens next. Tap “Use this folder” at the bottom, then “Allow”. WhatsApp and WA Business each need this once.") {
                PrimaryButton("Choose folder", Modifier.padding(top = 18.dp), onClick = state.ask)
            }
        }
        files == null -> {}
        files.isEmpty() -> item {
            Note(R.drawable.ic_status, "No statuses yet", "View a status in $name until it has fully loaded, then come back. Statuses disappear after 24 hours.") {
                if (state.installed) PrimaryButton("Open $name", Modifier.padding(top = 18.dp), onClick = state.open)
                LinkText("Choose folder again", Modifier.padding(top = 4.dp), onClick = state.ask)
            }
        }
        else -> {
            item {
                Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (files.size == 1) "1 status" else "${files.size} statuses", Modifier.weight(1f), color = LocalPalette.current.muted, fontSize = 14.sp)
                    LinkText("Change folder", onClick = state.ask)
                }
            }
            items(files.chunked(3), key = { it.first().uri.toString() }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { StatusCell(it, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            }
        }
    }
}

@Composable
private fun StatusCell(file: StatusFile, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember(file.uri) { mutableStateOf(false) }
    val picture by produceState<ImageBitmap?>(null, file.uri) {
        value = withContext(Dispatchers.IO) { Statuses.picture(context, file)?.asImageBitmap() }
    }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    Column(modifier) {
    Box(Modifier.aspectRatio(.72f).glass(RoundedCornerShape(18.dp)).clickable(onClickLabel = "View") {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(view) }.onFailure { toast("No app can show this file") }
    }) {
        picture?.let { Image(it, if (file.isVideo) "Video status" else "Photo status", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (file.isVideo) Icon(painterResource(R.drawable.ic_play), null, Modifier.align(Alignment.Center).clip(CircleShape).background(Color(0x80000000)).padding(9.dp).size(20.dp), tint = Color.White)
        Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(44.dp).clip(CircleShape).background(if (saved) Color(0xFF1D7A3A) else Color(0x99000000))
            .clickable(enabled = !saved, role = Role.Button) {
                scope.launch {
                    val done = withContext(Dispatchers.IO) { runCatching { saveToLibrary(context, file.name, file.mime, context.contentResolver.openInputStream(file.uri)!!) } }
                    saved = done.isSuccess
                    toast(if (saved) "Saved to the gallery" else "Could not save. The status may have expired.")
                }
            }, Alignment.Center) {
            Icon(painterResource(if (saved) R.drawable.ic_check else R.drawable.ic_download), if (saved) "Saved" else "Save", Modifier.size(20.dp), tint = Color.White)
        }
    }
        // WhatsApp's file names are random codes and do not say who posted, so the kind and time stand in for a name.
        Text(if (file.isVideo) "Video" else "Photo", Modifier.padding(6.dp, 6.dp, 6.dp, 0.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(DateUtils.getRelativeDateTimeString(context, file.time, DateUtils.MINUTE_IN_MILLIS, DateUtils.DAY_IN_MILLIS * 2, 0).toString().substringBefore(","),
            Modifier.padding(horizontal = 6.dp), color = LocalPalette.current.muted, fontSize = 12.sp, maxLines = 1)
    }
}
