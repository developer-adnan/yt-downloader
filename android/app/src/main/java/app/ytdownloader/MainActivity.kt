package app.ytdownloader

import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                Box(Modifier.fillMaxSize()) {
                    Backdrop(null, Modifier.matchParentSize())
                    Home()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Updates.check(applicationContext, (application as App).scope)
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    /** Opens the same popup that Share opens. */
    private fun openLink(link: String) {
        if (Links.find(link) == null) return toast("That is not a link to a video")
        startActivity(Intent(this, ShareActivity::class.java).putExtra(Intent.EXTRA_TEXT, link))
    }

    private fun launch(intent: Intent) = runCatching { startActivity(intent) }.onFailure { toast("The file could not be opened. It may have been deleted.") }

    @Composable
    private fun Home() {
        val p = LocalPalette.current
        val items by Downloads.items.collectAsState()
        val update by Updates.state.collectAsState()
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var app by rememberSaveable { mutableIntStateOf(0) }
        val downloadsList = rememberLazyListState()
        val statusList = rememberLazyListState()
        val statuses = rememberStatuses(WhatsApp.entries[app])
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
            // Each tab keeps its own scroll position.
            LazyColumn(Modifier.fillMaxSize(), if (tab == 0) downloadsList else statusList,
                PaddingValues(16.dp, 8.dp, 16.dp, bottom + 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(if (tab == 0) "Downloads" else "Statuses", Modifier.padding(4.dp, 12.dp, 4.dp, 6.dp).semantics { heading() },
                        fontSize = 34.sp, fontWeight = FontWeight.Bold)
                }
                if (tab == 1) {
                    item { Segmented(WhatsApp.entries.map { it.label }, app, "app") { app = it } }
                    statusItems(statuses)
                    return@LazyColumn
                }
                if (update != UpdateState.None && update != UpdateState.Checking) item(key = "update") { UpdateCard(update) }
                item { LinkBox() }
                item { FolderRow() }
                if (items.isEmpty()) item {
                    Note(R.drawable.ic_download, "Nothing here yet", "In YouTube, Facebook, Instagram or TikTok, tap Share on a video and choose YT Downloader.")
                } else item { Text("Recent", Modifier.padding(4.dp, 10.dp, 4.dp, 0.dp).semantics { heading() }, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                items(items.chunked(2), key = { it.first().id }) { pair ->
                    Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
                        pair.forEach { key(it.id) { Card(it, Modifier.weight(1f).fillMaxHeight()) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                item { EngineRow() }
                item { AppRow(update) }
            }
            TabBar(tab, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + 12.dp)) { tab = it }
        }
    }

    /** Floats above the list. Nearly solid, so the rows passing under it do not show through the labels. */
    @Composable
    private fun TabBar(selected: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
        val p = LocalPalette.current
        Row(modifier.shadow(14.dp, CircleShape).background(p.bg).glass(CircleShape).padding(5.dp).selectableGroup()) {
            listOf("Downloads" to R.drawable.ic_download, "Statuses" to R.drawable.ic_status).forEachIndexed { i, (text, icon) ->
                val on = i == selected
                val color = if (on) p.tint else p.muted
                Column(Modifier.width(118.dp).height(54.dp).clip(CircleShape).background(if (on) p.fill.copy(alpha = .14f) else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onSelect(i) }, Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(painterResource(icon), null, Modifier.size(22.dp), tint = color)
                    Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    @Composable
    private fun LinkBox() {
        val p = LocalPalette.current
        var link by remember { mutableStateOf("") }
        val go = { openLink(link); if (Links.find(link) != null) link = "" }
        Row(Modifier.fillMaxWidth().height(60.dp).glass(CircleShape).padding(start = 18.dp, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_link), null, Modifier.size(22.dp), tint = p.muted)
            Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                if (link.isEmpty()) Text("Video link", color = p.muted, fontSize = 16.sp)
                BasicTextField(link, { link = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Video link" }, textStyle = TextStyle(p.text, 16.sp), singleLine = true,
                    cursorBrush = SolidColor(p.fill), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions { go() })
            }
            Pill(if (link.isEmpty()) "Paste" else "Open") {
                if (link.isEmpty()) getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.let { link = it.toString() }
                if (link.isEmpty()) toast("Copy a video link first") else go()
            }
        }
    }

    @Composable
    private fun FolderRow() {
        val p = LocalPalette.current
        var folder by remember { mutableStateOf(SaveFolder.get(this)) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) { SaveFolder.set(this, uri); folder = uri }
        }
        Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(22.dp), tint = p.muted)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text("Save to", color = p.muted, fontSize = 12.sp)
                Text(folder?.let(SaveFolder::label) ?: "Music and Movies", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            }
            if (folder != null) LinkText("Reset") { SaveFolder.set(this@MainActivity, null); folder = null }
            LinkText("Change") { runCatching { picker.launch(SaveFolder.start(folder)) }.onFailure { toast("This phone has no folder picker") } }
        }
    }

    /** Picture on top, name below. */
    @Composable
    private fun Card(item: Download, modifier: Modifier) {
        val p = LocalPalette.current
        val thumb = rememberImage(listOfNotNull(item.thumb))
        Column(modifier.glass(RoundedCornerShape(24.dp))
            .clickable(item.status == Status.DONE, onClickLabel = "Open") { launch(DownloadService.openIntent(item)) }.padding(7.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.35f).clip(RoundedCornerShape(18.dp)).background(p.well), Alignment.Center) {
                Icon(painterResource(if (item.mp3) R.drawable.ic_music else R.drawable.ic_video), null, Modifier.size(30.dp), tint = p.muted)
                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Text(if (item.mp3) "MP3" else "MP4", Modifier.align(Alignment.TopStart).padding(7.dp).clip(CircleShape).background(Color(0xA6000000)).padding(9.dp, 3.dp),
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Text(item.title, Modifier.padding(6.dp, 8.dp, 6.dp, 0.dp), minLines = 2, maxLines = 2, fontSize = 14.sp, lineHeight = 18.sp,
                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            if (item.status.active) {
                val bar = Modifier.fillMaxWidth().padding(6.dp, 8.dp, 6.dp, 0.dp).height(4.dp)
                if (item.percent >= 0) LinearProgressIndicator({ item.percent / 100f }, bar, color = p.fill, trackColor = p.line, drawStopIndicator = {})
                else LinearProgressIndicator(bar, color = p.fill, trackColor = p.line)
            }
            if (item.status == Status.FAILED) Text(DownloadService.statusText(item), Modifier.padding(6.dp, 4.dp, 6.dp, 0.dp), color = p.err,
                fontSize = 12.sp, lineHeight = 16.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(start = 6.dp), Arrangement.End, Alignment.CenterVertically) {
                if (item.status != Status.FAILED) Text(if (item.status == Status.DONE) item.label.substringAfter(" · ") else DownloadService.statusText(item),
                    Modifier.weight(1f), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2)
                when {
                    item.status.active -> RoundIcon(R.drawable.ic_close, "Cancel") { startService(DownloadService.cancelIntent(this@MainActivity, item.id)) }
                    item.status == Status.DONE -> RoundIcon(R.drawable.ic_share, "Share") { launch(DownloadService.shareIntent(item)) }
                    else -> {
                        RoundIcon(R.drawable.ic_retry, "Retry") {
                            Downloads.remove(item.id)
                            DownloadService.start(this@MainActivity, item.copy(status = Status.QUEUED, error = null))
                        }
                        RoundIcon(R.drawable.ic_close, "Remove") { Downloads.remove(item.id) }
                    }
                }
            }
        }
    }

    @Composable
    private fun RoundIcon(icon: Int, label: String, onClick: () -> Unit) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
            Icon(painterResource(icon), label, Modifier.size(20.dp), tint = LocalPalette.current.text)
        }
    }

    @Composable
    private fun UpdateCard(state: UpdateState) {
        val p = LocalPalette.current
        val scope = (application as App).scope
        Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).background(p.fill.copy(alpha = .12f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun Words(title: String, text: String, color: Color = p.muted, bar: Int? = null) {
                Column(Modifier.weight(1f).padding(start = 4.dp, end = 10.dp)) {
                    Text(title, fontWeight = FontWeight.Bold)
                    Text(text, color = color, fontSize = 13.sp)
                    if (bar != null) LinearProgressIndicator({ bar / 100f }, Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp), color = p.fill, trackColor = p.line, drawStopIndicator = {})
                }
            }
            when (state) {
                is UpdateState.Available -> {
                    Words("Version ${state.update.version} is available", state.error ?: "${state.update.size / 1_000_000} MB", if (state.error != null) p.err else p.muted)
                    Pill(if (state.error != null) "Try again" else "Update") { Updates.download(applicationContext, scope) }
                }
                is UpdateState.Loading -> {
                    Words("Downloading version ${state.update.version}", "${state.percent}%", bar = state.percent)
                    RoundIcon(R.drawable.ic_close, "Cancel") { Updates.cancel() }
                }
                is UpdateState.Ready -> {
                    Words("Version ${state.update.version} is ready", "Your downloads and settings stay.")
                    Pill("Install") {
                        // Installing closes the app, which would cut off a running download.
                        if (Downloads.items.value.any { it.status.active }) toast("Wait for your downloads to finish first")
                        else launch(Updates.installIntent(this@MainActivity, state.file))
                    }
                }
                else -> {}
            }
        }
    }

    @Composable
    private fun Pill(text: String, onClick: () -> Unit) {
        Box(Modifier.height(46.dp).clip(CircleShape).background(LocalPalette.current.fill).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp), Alignment.Center) { Text(text, color = Color.White, fontWeight = FontWeight.SemiBold) }
    }

    @Composable
    private fun AppRow(state: UpdateState) {
        val p = LocalPalette.current
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("App version ${remember { Updates.version(this@MainActivity) }}", Modifier.weight(1f), color = p.muted, fontSize = 13.sp)
            if (state == UpdateState.Checking) Text("Checking…", Modifier.padding(8.dp, 12.dp), color = p.muted, fontSize = 14.sp)
            else if (state == UpdateState.None) LinkText("Check for update") {
                Updates.check(applicationContext, (application as App).scope) { runOnUiThread { toast(it) } }
            }
        }
    }

    /** These sites change often; a newer yt-dlp is the usual fix when downloads stop working. */
    @Composable
    private fun EngineRow() {
        val p = LocalPalette.current
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        var version by remember { mutableStateOf(Engine.version(this)) }
        Row(Modifier.fillMaxWidth().padding(4.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Download engine $version", Modifier.weight(1f), color = p.muted, fontSize = 13.sp)
            if (busy) Text("Updating…", Modifier.padding(8.dp, 12.dp), color = p.muted, fontSize = 14.sp)
            else LinkText("Update engine") {
                busy = true
                scope.launch {
                    val result = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Engine.update(applicationContext) } }
                    toast(result.fold({ if (it) "Engine updated" else "Already up to date" }, { "Update failed. Check your internet." }))
                    version = Engine.version(applicationContext)
                    busy = false
                }
            }
        }
    }
}
