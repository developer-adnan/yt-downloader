package app.ytdownloader

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private val BITRATES = listOf(320, 256, 192, 128)
private val HEIGHTS = listOf(2160, 1080, 720, 480)

/** The size of an MP3 is known up front because its bitrate is constant. */
fun mp3Size(kbps: Int, seconds: Int): String {
    val mb = kbps * seconds / 8000f
    return if (mb < 10) "%.1f MB".format(java.util.Locale.ROOT, mb) else "${mb.roundToInt()} MB"
}

@Composable
fun DownloadPanel(link: Link, info: VideoInfo?, cover: ImageBitmap?, modifier: Modifier = Modifier, onDownload: (Download) -> Unit) {
    val p = LocalPalette.current
    // Each site remembers its own last format and quality. A site used for the first time starts at MP3 320.
    val saved = LocalContext.current.getSharedPreferences("choices-${link.site}", Context.MODE_PRIVATE)
    var mp3 by remember { mutableStateOf(saved.getBoolean("mp3", true)) }
    var bitrate by remember { mutableIntStateOf(BITRATES.indexOf(saved.getInt("bitrate", 320)).coerceAtLeast(0)) }
    var height by remember { mutableIntStateOf(HEIGHTS.indexOf(saved.getInt("height", 1080)).coerceAtLeast(0)) }
    LaunchedEffect(mp3, bitrate, height) {
        saved.edit().putBoolean("mp3", mp3).putInt("bitrate", BITRATES[bitrate]).putInt("height", HEIGHTS[height]).apply()
    }
    var trimOpen by remember { mutableStateOf(false) }
    val length = info?.seconds ?: 0
    var start by remember { mutableIntStateOf(0) }
    var end by remember { mutableIntStateOf(0) }
    LaunchedEffect(length) { start = 0; end = length }
    val trimmed = length > 1 && (start > 0 || end < length)

    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(212.dp)) {
            if (cover != null) Image(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                // Fades into the backdrop so the title below stays readable on any picture.
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.verticalGradient(0.3f to Color.Black, 0.72f to Color.Transparent), blendMode = BlendMode.DstIn)
                })
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp)) {
                Text(info?.let { it.title ?: "Video" } ?: "Loading…", fontSize = 19.sp, lineHeight = 23.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(info?.error ?: if (length > 0) clock(length) else " ", color = if (info?.error != null) p.err else p.muted, fontSize = 14.sp)
            }
        }
        Column(Modifier.padding(16.dp, 12.dp, 16.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
            Segmented(listOf("MP3", "MP4"), if (mp3) 0 else 1, "format", icons = listOf(R.drawable.ic_music, R.drawable.ic_video)) { mp3 = it == 0 }
            if (mp3) Segmented(listOf("320 kbps", "256", "192", "128"), bitrate, "bitrate") { bitrate = it }
            else Segmented(listOf("4K", "1080p", "720p", "480p"), height, "height") { height = it }

            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).animateContentSize()) {
                val turn by animateFloatAsState(if (trimOpen) 180f else 0f, label = "chevron")
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(enabled = length > 1, role = Role.Button) { trimOpen = !trimOpen }
                    .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Trim", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    Text(when {
                        info == null -> ""
                        length < 2 -> "Not available for this video"
                        trimmed -> "${clock(end - start)} selected"
                        else -> "Full video"
                    }, Modifier.weight(1f), color = p.muted, fontSize = 14.sp)
                    if (length > 1) Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(18.dp).rotate(turn), tint = p.muted)
                }
                AnimatedVisibility(trimOpen && length > 1) {
                    Column(Modifier.padding(16.dp, 0.dp, 16.dp, 14.dp), Arrangement.spacedBy(12.dp)) {
                        FilmStrip(link.frames(info), length, start, end) { s, e -> start = s; end = e }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TimeField("From", start, Modifier.weight(1f)) { start = it.coerceIn(0, end - 1) }
                            TimeField("To", end, Modifier.weight(1f)) { end = it.coerceIn(start + 1, length) }
                        }
                    }
                }
            }
            val size = if (mp3 && length > 0) " · ${mp3Size(BITRATES[bitrate], end - start)}" else ""
            PrimaryButton("Download ${if (mp3) "MP3" else "MP4"}$size", Modifier.padding(top = 4.dp), enabled = info?.error == null) {
                onDownload(Download(UUID.randomUUID().toString(), link.url, info?.title ?: "Video", mp3,
                    if (mp3) BITRATES[bitrate] else HEIGHTS[height], if (trimmed) start else 0, if (trimmed) end else 0, link.thumb(info)))
            }
        }
    }
}

/** Trimmer like the one in Photos: real frames of the video between two yellow handles. */
@Composable
private fun FilmStrip(pictures: List<String?>, length: Int, start: Int, end: Int, onChange: (Int, Int) -> Unit) {
    val frames = pictures.map { rememberImage(listOfNotNull(it)) }
    val now by rememberUpdatedState(start to end)
    val yellow = Color(0xFFFFCC00)
    Canvas(Modifier.fillMaxWidth().height(58.dp)
        .semantics { contentDescription = "Trim from ${clock(start)} to ${clock(end)}. Use the time boxes below for exact values." }
        .pointerInput(length) {
            val handle = 20.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val span = size.width - 2 * handle
                val left = handle / 2 + now.first * span / length
                val right = handle * 1.5f + now.second * span / length
                // Whichever handle is nearer follows the finger, keeping its distance to it.
                val isStart = abs(down.position.x - left) <= abs(down.position.x - right)
                val grab = down.position.x - if (isStart) left else right
                drag(down.id) { change ->
                    change.consume()
                    val x = change.position.x - grab - if (isStart) handle / 2 else handle * 1.5f
                    val t = (x / span * length).roundToInt()
                    if (isStart) onChange(t.coerceIn(0, now.second - 1), now.second)
                    else onChange(now.first, t.coerceIn(now.first + 1, length))
                }
            }
        }) {
        val handle = 20.dp.toPx()
        val span = size.width - 2 * handle
        val a = handle + start * span / length
        val b = handle + end * span / length
        val strip = Path().apply { addRoundRect(RoundRect(Rect(handle, 0f, size.width - handle, size.height), CornerRadius(6.dp.toPx()))) }
        clipPath(strip) {
            drawRect(Color(0x55808080))
            val w = span / 3
            frames.forEachIndexed { i, frame ->
                if (frame == null) return@forEachIndexed
                val cropW = minOf(frame.width, (frame.height * w / size.height).toInt())
                val cropH = minOf(frame.height, (frame.width * size.height / w).toInt())
                drawImage(frame, IntOffset((frame.width - cropW) / 2, (frame.height - cropH) / 2), IntSize(cropW, cropH),
                    IntOffset((handle + i * w).toInt(), 0), IntSize(w.roundToInt() + 1, size.height.toInt()))
            }
            drawRect(Color(0x99000000), Offset.Zero, Size(a, size.height))
            drawRect(Color(0x99000000), Offset(b, 0f), Size(size.width - b, size.height))
        }
        val bar = 3.dp.toPx()
        drawRect(yellow, Offset(a - 1, 0f), Size(b - a + 2, bar))
        drawRect(yellow, Offset(a - 1, size.height - bar), Size(b - a + 2, bar))
        val r = CornerRadius(10.dp.toPx())
        drawPath(Path().apply {
            addRoundRect(RoundRect(Rect(a - handle, 0f, a, size.height), topLeft = r, bottomLeft = r))
            addRoundRect(RoundRect(Rect(b, 0f, b + handle, size.height), topRight = r, bottomRight = r))
        }, yellow)
        for (x in listOf(a - handle / 2, b + handle / 2))
            drawLine(Color(0x8C000000), Offset(x, size.height / 2 - 9.dp.toPx()), Offset(x, size.height / 2 + 9.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun TimeField(label: String, seconds: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    val p = LocalPalette.current
    val focus = LocalFocusManager.current
    var text by remember(seconds) { mutableStateOf(clock(seconds)) }
    var focused by remember { mutableStateOf(false) }
    val commit = { parseClock(text)?.let(onChange); text = clock(seconds) }
    Column(modifier) {
        Text(label, Modifier.padding(start = 4.dp, bottom = 4.dp), color = p.muted, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth().height(44.dp).clip(CircleShape).background(p.well), verticalAlignment = Alignment.CenterVertically) {
            Step("−", "$label, one second earlier") { onChange(seconds - 1) }
            BasicTextField(text, { text = it }, Modifier.weight(1f)
                .semantics { contentDescription = label }
                .onFocusChanged { if (focused && !it.isFocused) commit(); focused = it.isFocused },
                textStyle = TextStyle(p.text, 16.sp, textAlign = TextAlign.Center, fontFeatureSettings = "tnum"),
                singleLine = true, cursorBrush = SolidColor(p.fill),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { focus.clearFocus() })
            Step("+", "$label, one second later") { onChange(seconds + 1) }
        }
    }
}

@Composable
private fun Step(sign: String, description: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description }, Alignment.Center) {
        Text(sign, fontSize = 20.sp, color = LocalPalette.current.tint)
    }
}
