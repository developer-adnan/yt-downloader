package app.ytdownloader

import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var app by rememberSaveable { mutableIntStateOf(0) }
        val statuses = rememberStatuses(WhatsApp.entries[app])
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("YT Downloader", Modifier.padding(4.dp, 12.dp, 4.dp, 8.dp), fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Segmented(listOf("Downloads", "Statuses"), tab, "tab") { tab = it }
            }
            if (tab == 1) {
                item { Segmented(WhatsApp.entries.map { it.label }, app, "app") { app = it } }
                statusItems(statuses)
                return@LazyColumn
            }
            item { LinkBox() }
            if (items.isEmpty()) item {
                Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(20.dp)) {
                    Text("Nothing here yet", fontWeight = FontWeight.SemiBold)
                    Text("In YouTube, Facebook, Instagram or TikTok, tap Share on a video and choose YT Downloader. You can also paste a link above.",
                        Modifier.padding(top = 4.dp), color = p.muted)
                }
            }
            items(items, key = { it.id }) { Row(it, Modifier.animateItem()) }
            item { EngineRow() }
        }
    }

    @Composable
    private fun LinkBox() {
        val p = LocalPalette.current
        var link by remember { mutableStateOf("") }
        val go = { openLink(link); if (Links.find(link) != null) link = "" }
        Row(Modifier.fillMaxWidth().height(54.dp).glass(CircleShape).padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (link.isEmpty()) Text("Video link", color = p.muted)
                BasicTextField(link, { link = it }, Modifier.fillMaxWidth(), textStyle = TextStyle(p.text, 15.sp), singleLine = true,
                    cursorBrush = SolidColor(p.fill), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions { go() })
            }
            LinkText(if (link.isEmpty()) "Paste" else "Open") {
                if (link.isEmpty()) getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.let { link = it.toString() }
                if (link.isEmpty()) toast("Copy a video link first") else go()
            }
        }
    }

    @Composable
    private fun Row(item: Download, modifier: Modifier) {
        val p = LocalPalette.current
        val thumb = rememberImage(listOfNotNull(item.thumb))
        Row(modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp))
            .clickable(item.status == Status.DONE, onClickLabel = "Open") { launch(DownloadService.openIntent(item)) }
            .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp, 50.dp).clip(RoundedCornerShape(12.dp)).background(p.well)) {
                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(DownloadService.statusText(item), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                    color = if (item.status == Status.FAILED) p.err else p.muted)
                if (item.status.active) {
                    val bar = Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp)
                    if (item.percent >= 0) LinearProgressIndicator({ item.percent / 100f }, bar, color = p.fill, trackColor = p.line, drawStopIndicator = {})
                    else LinearProgressIndicator(bar, color = p.fill, trackColor = p.line)
                }
            }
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

    @Composable
    private fun RoundIcon(icon: Int, label: String, onClick: () -> Unit) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
            Icon(painterResource(icon), label, Modifier.size(20.dp), tint = LocalPalette.current.text)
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
            else LinkText("Update") {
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
