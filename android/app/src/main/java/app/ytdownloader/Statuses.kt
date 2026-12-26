package app.ytdownloader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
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

enum class WhatsApp(val label: String, val folder: String) {
    PERSONAL("WhatsApp", "Android/media/com.whatsapp/WhatsApp"),
    BUSINESS("WA Business", "Android/media/com.whatsapp.w4b/WhatsApp Business"),
}

data class StatusFile(val uri: Uri, val name: String, val mime: String, val time: Long) {
    val isVideo get() = mime.startsWith("video/")
}

/** Statuses that WhatsApp has already put on this phone, which it does once you view them. */
object Statuses {
    private const val STORAGE = "com.android.externalstorage.documents"

    fun startFolder(app: WhatsApp): Uri = DocumentsContract.buildDocumentUri(STORAGE, "primary:${app.folder}")

    /** The WhatsApp folder the user allowed, if any. */
    fun allowed(context: Context, app: WhatsApp): Uri? = context.contentResolver.persistedUriPermissions
        .find { it.isReadPermission && accepts(app, it.uri) }?.uri

    fun accepts(app: WhatsApp, tree: Uri): Boolean =
        tree.authority == STORAGE && DocumentsContract.getTreeDocumentId(tree) == "primary:${app.folder}"

    fun list(context: Context, tree: Uri): List<StatusFile> {
        val root = DocumentsContract.getTreeDocumentId(tree)
        // With two accounts in one WhatsApp, each has its own folder under accounts/.
        val accounts = children(context, tree, "$root/accounts").map { it.first }
        return (listOf(root) + accounts).flatMap { base ->
            children(context, tree, "$base/Media/.Statuses").map { it.second }
        }.filter { it.mime.startsWith("image/") || it.isVideo }.sortedByDescending { it.time }
    }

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

class StatusState(val app: WhatsApp, val allowed: Boolean, val files: List<StatusFile>?, val ask: () -> Unit)

@Composable
fun rememberStatuses(app: WhatsApp): StatusState {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { version++; onPauseOrDispose {} } // new statuses may have been viewed meanwhile
    val tree = remember(app, version) { Statuses.allowed(context, app) }
    val files by produceState<List<StatusFile>?>(null, app, version) {
        value = tree?.let { withContext(Dispatchers.IO) { Statuses.list(context, it) } }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (Statuses.accepts(app, uri)) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            version++
        } else Toast.makeText(context, "Please choose the folder ${app.folder}", Toast.LENGTH_LONG).show()
    }
    return StatusState(app, tree != null, files) {
        runCatching { picker.launch(Statuses.startFolder(app)) }
            .onFailure { Toast.makeText(context, "This phone has no folder picker", Toast.LENGTH_LONG).show() }
    }
}

fun LazyListScope.statusItems(state: StatusState) {
    val files = state.files
    when {
        !state.allowed -> item {
            Note("Allow access to ${state.app.label}", "A folder opens next. Tap “Use this folder” at the bottom, then “Allow”. You only do this once.") {
                PrimaryButton("Choose folder", Modifier.padding(top = 16.dp), onClick = state.ask)
            }
        }
        files == null -> {}
        files.isEmpty() -> item { Note("No statuses yet", "View a status in ${state.app.label} first, then come back. They disappear after 24 hours.") }
        else -> items(files.chunked(3), key = { it.first().uri.toString() }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { StatusCell(it, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Note(title: String, text: String, extra: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(20.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(text, Modifier.padding(top = 4.dp), color = LocalPalette.current.muted)
        extra()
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
    Box(modifier.aspectRatio(.66f).glass(RoundedCornerShape(20.dp)).clickable(onClickLabel = "View") {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(view) }.onFailure { toast("No app can show this file") }
    }) {
        picture?.let { Image(it, if (file.isVideo) "Video status" else "Photo status", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (file.isVideo) Icon(painterResource(R.drawable.ic_video), null, Modifier.padding(8.dp).clip(CircleShape).background(Color(0x80000000)).padding(5.dp).size(18.dp), tint = Color.White)
        Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(44.dp).clip(CircleShape).background(if (saved) Color(0xFF1D7A3A) else LocalPalette.current.fill)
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
}
