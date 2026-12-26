package app.ytdownloader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object YouTube {
    private val LENGTH = Regex(""""lengthSeconds":"(\d+)"""")

    fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"
    fun art(id: String, name: String) = "https://i.ytimg.com/vi/$id/$name.jpg"

    /** Title and length for the popup, much faster than asking yt-dlp. Whatever cannot be read is left empty. */
    suspend fun info(id: String): VideoInfo = withContext(Dispatchers.IO) {
        coroutineScope {
            val title = async {
                runCatching {
                    val url = "https://www.youtube.com/oembed?format=json&url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3D$id"
                    JSONObject(open(url).inputStream.bufferedReader().use { it.readText() }).getString("title")
                }.getOrNull()
            }
            val seconds = async { runCatching { length(id) }.onFailure { android.util.Log.w("YTDownloader", "length", it) }.getOrDefault(0) }
            VideoInfo(title.await(), seconds.await())
        }
    }

    /** Reads the watch page only as far as the length, to save mobile data. */
    private fun length(id: String): Int {
        val connection = open(watchUrl(id))
        connection.inputStream.bufferedReader().use { reader ->
            val chunk = CharArray(16 * 1024)
            var tail = ""
            while (true) {
                val n = reader.read(chunk)
                if (n < 0) return 0
                val text = tail + String(chunk, 0, n)
                LENGTH.find(text)?.let { return it.groupValues[1].toInt() }
                tail = text.takeLast(64)
            }
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 8000
        setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36")
        setRequestProperty("Accept-Language", "en")
        setRequestProperty("Cookie", "SOCS=CAI") // skips the consent page shown in some countries
    }
}

/** 95 -> 1:35, 3725 -> 1:02:05 */
fun clock(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s) else "%d:%02d".format(java.util.Locale.ROOT, m, s)
}

/** Accepts 90, 1:30 or 0:01:30. */
fun parseClock(text: String): Int? {
    if (!Regex("""\d{1,6}(:\d{1,2}){0,2}""").matches(text.trim())) return null
    return text.trim().split(":").fold(0) { total, part -> total * 60 + part.toInt() }
}
