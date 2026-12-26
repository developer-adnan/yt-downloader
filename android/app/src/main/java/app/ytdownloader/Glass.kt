package app.ytdownloader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Same palette as the browser extension. */
class Palette(
    val dark: Boolean, val bg: Color, val scrim: Color, val text: Color, val muted: Color, val line: Color,
    val glass: Color, val edge: Color, val edgeLow: Color, val well: Color, val pill: Color,
    val fill: Color, val tint: Color, val ok: Color, val err: Color,
)

private val Light = Palette(false, Color(0xFFE9EEF8), Color(0xB3F4F6FB), Color.Black, Color(0xFF47474D), Color(0x1A000000),
    Color(0x80FFFFFF), Color(0xE6FFFFFF), Color(0x59FFFFFF), Color(0x73FFFFFF), Color(0xE6FFFFFF),
    Color(0xFF0071E3), Color(0xFF0056B3), Color(0xFF0F5F28), Color(0xFFB00010))
private val Dark = Palette(true, Color(0xFF11141C), Color(0xB30C0E14), Color.White, Color(0xFFD0D0D6), Color(0x24FFFFFF),
    Color(0x802A2D36), Color(0x59FFFFFF), Color(0x1FFFFFFF), Color(0x1FFFFFFF), Color(0x47FFFFFF),
    Color(0xFF0A78EC), Color(0xFF8CC6FF), Color(0xFF5FE886), Color(0xFFFFA39D))

val LocalPalette = staticCompositionLocalOf { Light }

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val p = if (isSystemInDarkTheme()) Dark else Light
    val scheme = if (p.dark) darkColorScheme(primary = p.tint, onSurface = p.text) else lightColorScheme(primary = p.fill, onSurface = p.text)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalPalette provides p, LocalContentColor provides p.text,
            LocalTextStyle provides TextStyle(fontSize = 15.sp, fontFeatureSettings = "tnum"), content = content)
    }
}

/** A pane of glass: see-through fill with a rim that catches light at the top left and bottom right. */
@Composable
fun Modifier.glass(shape: Shape): Modifier {
    val p = LocalPalette.current
    return this.clip(shape).background(p.glass)
        .border(1.dp, Brush.linearGradient(0f to p.edge, 0.35f to p.edgeLow, 0.65f to p.edgeLow, 1f to p.edge), shape)
}

/** What the glass sits on: the video's own picture, blurred, or a soft gradient when there is none. */
@Composable
fun Backdrop(art: ImageBitmap?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(modifier.background(p.bg)) {
        if (art != null) {
            // Shrunk to a few pixels first, so it also looks blurred on Android 11 and older, which ignore blur().
            val tiny = remember(art) { Bitmap.createScaledBitmap(art.asAndroidBitmap(), 12, 7, true).asImageBitmap() }
            Image(tiny, null, Modifier.matchParentSize().blur(36.dp), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High)
        } else Canvas(Modifier.matchParentSize()) {
            drawRect(Brush.radialGradient(listOf(Color(0xFF4DA3FF), Color.Transparent), Offset(size.width * .2f, size.height * .1f), size.width * .9f))
            drawRect(Brush.radialGradient(listOf(Color(0xFF8F7BFF), Color.Transparent), Offset(size.width * .9f, size.height * .85f), size.width * .9f))
        }
        Box(Modifier.matchParentSize().background(p.scrim))
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, label: String, modifier: Modifier = Modifier, icons: List<Int>? = null, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    BoxWithConstraints(modifier.fillMaxWidth().height(46.dp).glass(CircleShape).padding(3.dp)) {
        val width = maxWidth / options.size
        val x by animateDpAsState(width * selected, spring(dampingRatio = .72f, stiffness = 500f), label = label)
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.roundToPx(), 0) }.width(width).fillMaxHeight()
            .shadow(if (p.dark) 0.dp else 2.dp, CircleShape).clip(CircleShape).background(p.pill))
        Row(Modifier.fillMaxSize().selectableGroup()) {
            options.forEachIndexed { i, text ->
                Row(Modifier.width(width).fillMaxHeight().clip(CircleShape).selectable(i == selected, role = Role.RadioButton) { onSelect(i) },
                    Arrangement.Center, Alignment.CenterVertically) {
                    if (icons != null) {
                        Icon(painterResource(icons[i]), null, Modifier.size(18.dp), tint = p.text)
                        Spacer(Modifier.width(7.dp))
                    }
                    Text(text, fontSize = 14.sp, maxLines = 1, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = .55f), Color.White.copy(alpha = .1f)))
    Box(modifier.fillMaxWidth().height(54.dp).clip(CircleShape).background(p.fill.copy(alpha = if (enabled) 1f else .4f)).border(1.dp, rim, CircleShape)
        .clickable(enabled, role = Role.Button, onClick = onClick), Alignment.Center) {
        Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun LinkText(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(text, modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(8.dp, 12.dp),
        color = LocalPalette.current.tint, fontSize = 14.sp, fontWeight = FontWeight.Medium)
}

/** A card with an icon, for screens that have nothing to list yet. */
@Composable
fun Note(icon: Int, title: String, text: String, extra: @Composable ColumnScope.() -> Unit = {}) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(28.dp)).padding(20.dp, 28.dp, 20.dp, 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(p.fill.copy(alpha = .14f)), Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(30.dp), tint = p.tint)
        }
        Text(title, Modifier.padding(top = 14.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(text, Modifier.padding(top = 6.dp), color = p.muted, lineHeight = 21.sp, textAlign = TextAlign.Center)
        extra()
    }
}

private val images = android.util.LruCache<String, ImageBitmap>(40)

/** Loads the first address that gives a real picture. YouTube answers with a 120 px placeholder when one is missing. */
@Composable
fun rememberImage(urls: List<String>): ImageBitmap? {
    val key = urls.firstOrNull() ?: return null
    val cache = LocalContext.current.cacheDir
    var image by remember(key) { mutableStateOf(images[key]) }
    LaunchedEffect(key) {
        if (image == null) image = withContext(Dispatchers.IO) {
            urls.firstNotNullOfOrNull { url -> runCatching { load(url, cache) }.getOrNull()?.takeIf { it.width > 120 }?.asImageBitmap() }
        }?.also { images.put(key, it) }
    }
    return image
}

/** Kept on disk, because Instagram, Facebook and TikTok picture addresses stop working after a while. */
private fun load(url: String, cache: File): Bitmap? {
    val file = File(File(cache, "covers").apply { mkdirs() }, UUID.nameUUIDFromBytes(url.toByteArray()).toString())
    if (!file.exists()) {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000 }
        val part = File.createTempFile("cover", null, file.parentFile)
        try { c.inputStream.use { input -> part.outputStream().use(input::copyTo) }; part.renameTo(file) } finally { part.delete() }
    }
    return BitmapFactory.decodeFile(file.path)
}
