package app.ytdownloader

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The popup that slides up over the other app after Share. */
class ShareActivity : ComponentActivity() {
    private var pending: Download? = null
    // Downloads work without this permission too; only the progress notification is missing.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { begin() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val link = Links.find(intent.getStringExtra(Intent.EXTRA_TEXT))
        setContent {
            AppTheme {
                Sheet(onClosed = ::close) { dismiss ->
                    if (link == null) NotAVideo(dismiss)
                    else {
                        val info by produceState<VideoInfo?>(null) { value = lookUp(link) }
                        val cover = rememberImage(link.covers(info))
                        Box {
                            Backdrop(cover, Modifier.matchParentSize())
                            DownloadPanel(link, info, cover) { pending = it; requestThenBegin() }
                        }
                    }
                }
            }
        }
    }

    private suspend fun lookUp(link: Link): VideoInfo {
        val quick = link.youtubeId?.let { YouTube.info(it) }
        if (quick != null && quick.seconds > 0) return quick
        val full = withContext(Dispatchers.IO) { Engine.info(applicationContext, link) }
        return full.copy(title = full.title ?: quick?.title)
    }

    private fun requestThenBegin() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        else begin()
    }

    private fun begin() {
        val item = pending ?: return
        pending = null
        DownloadService.start(this, item)
        Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show()
        close()
    }

    private fun close() {
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}

@Composable
private fun NotAVideo(dismiss: () -> Unit) {
    val p = LocalPalette.current
    Box {
        Backdrop(null, Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(24.dp, 36.dp, 24.dp, 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No video found", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Share a single video from YouTube, Facebook, Instagram or TikTok. Profiles and playlists cannot be downloaded.",
                Modifier.padding(top = 6.dp, bottom = 20.dp), color = p.muted, textAlign = TextAlign.Center)
            PrimaryButton("Close", onClick = dismiss)
        }
    }
}

@Composable
private fun Sheet(onClosed: () -> Unit, content: @Composable (dismiss: () -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    var height by remember { mutableIntStateOf(0) }
    val hidden = remember { Animatable(1f) } // 0 = fully open, 1 = off screen
    val dismiss: () -> Unit = { scope.launch { hidden.animateTo(1f, tween(220)); onClosed() } }
    LaunchedEffect(height > 0) { if (height > 0) hidden.animateTo(0f, spring(dampingRatio = .86f, stiffness = 380f)) }
    BackHandler(onBack = dismiss)

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - hidden.value.coerceIn(0f, 1f) }.background(Color(0x73000000))
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = dismiss))
        Box(Modifier.align(Alignment.BottomCenter).statusBarsPadding().imePadding().padding(8.dp).navigationBarsPadding()
            .widthIn(max = 480.dp).fillMaxWidth()
            .onSizeChanged { height = it.height }
            .graphicsLayer { translationY = hidden.value.coerceAtLeast(0f) * (height + 200f) }
            .draggable(rememberDraggableState { dy -> scope.launch { hidden.snapTo((hidden.value + dy / height.coerceAtLeast(1)).coerceAtLeast(0f)) } },
                Orientation.Vertical, onDragStopped = { velocity ->
                    if (hidden.value > .25f || velocity > 1500f) dismiss() else hidden.animateTo(0f, spring(stiffness = 500f))
                })
            .clip(RoundedCornerShape(36.dp))
            // Taps on empty parts of the sheet must not reach the scrim and close it.
            .clickable(remember { MutableInteractionSource() }, null) {}) {
            Box(Modifier.verticalScroll(rememberScrollState())) { content(dismiss) }
            Box(Modifier.align(Alignment.TopCenter).padding(top = 8.dp).size(38.dp, 5.dp).clip(CircleShape).background(Color(0xB3FFFFFF)))
        }
    }
}
