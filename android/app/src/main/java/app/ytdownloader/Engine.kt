package app.ytdownloader

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Process
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.roundToInt

/** yt-dlp and ffmpeg on the phone. */
object Engine {
    private const val DAY = 24 * 60 * 60 * 1000L
    // Running yt-dlp reads, installing it writes: it is never replaced while in use.
    private val lock = ReentrantReadWriteLock()

    /** Unpacks yt-dlp on first use and refreshes it every few days, because YouTube keeps changing. */
    fun prepare(context: Context) = lock.write {
        init(context)
        if (System.currentTimeMillis() - lastCheck(context) > 3 * DAY) runCatching { fetchUpdate(context) }
        Unit
    }

    /** Returns true when a newer version was installed. */
    fun update(context: Context): Boolean = lock.write { init(context); fetchUpdate(context) }

    fun version(context: Context): String = YoutubeDL.version(context) ?: "2025.11.12"

    private fun init(context: Context) {
        YoutubeDL.init(context)
        FFmpeg.init(context)
    }

    private fun prefs(context: Context) = context.getSharedPreferences("engine", Context.MODE_PRIVATE)
    private fun lastCheck(context: Context) = prefs(context).getLong("checked", 0)

    private fun fetchUpdate(context: Context): Boolean {
        val result = YoutubeDL.updateYoutubeDL(context)
        prefs(context).edit().putLong("checked", System.currentTimeMillis()).apply()
        return result == YoutubeDL.UpdateStatus.DONE
    }

    /** Facebook puts "9.9K views · 339 reactions | " in front of titles. */
    private const val VIEWS = """^[\d.,]+[KMB]? (views|reactions)[^|]{0,60}\| """

    /** Title, length and cover, asked from yt-dlp. Works for every site but takes a few seconds. */
    fun info(context: Context, link: Link): VideoInfo = try {
        prepare(context)
        val out = lock.read {
            YoutubeDL.execute(YoutubeDLRequest(link.url).addCommands(listOf("--no-playlist", "--playlist-items", "1", "--dump-json"))).out
        }
        val json = JSONObject(out.lineSequence().first { it.startsWith("{") })
        val seconds = json.optDouble("duration", 0.0).takeIf { it > 0 }?.roundToInt()
            ?: json.optJSONArray("formats")?.let { it.optJSONObject(it.length() - 1)?.optString("url") }?.let(::fileSeconds) ?: 0
        VideoInfo(json.optString("title").replace(Regex(VIEWS), "").ifEmpty { null }, seconds, json.optString("thumbnail").ifEmpty { null })
    } catch (e: Exception) {
        VideoInfo(null, 0, error = DownloadService.explain(e.message))
    }

    /** Instagram does not say how long a video is; the file itself does. */
    private fun fileSeconds(url: String): Int = runCatching {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(url, emptyMap())
            (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000f).roundToInt()
        } finally { reader.release() }
    }.getOrDefault(0)

    /** Downloads into [dir] and returns the finished file. */
    fun download(context: Context, item: Download, dir: File, onProgress: (Status, Int) -> Unit): File {
        onProgress(Status.PREPARING, -1)
        prepare(context)
        return try {
            run(item, dir, onProgress)
        } catch (e: com.yausername.youtubedl_android.YoutubeDLException) {
            // "Illegal instruction": some processors report features the fast video encoder cannot really use.
            if ("code -4" in e.message.orEmpty()) {
                dir.listFiles()?.forEach { it.delete() }
                return run(item, dir, onProgress, listOf("--downloader-args", "ffmpeg_o:-x264-params asm=0"))
            }
            // A failure often means YouTube changed something. Try once more if a newer yt-dlp exists.
            val updated = System.currentTimeMillis() - lastCheck(context) > DAY / 24 &&
                runCatching { update(context) }.getOrDefault(false)
            if (!updated) throw e
            dir.listFiles()?.forEach { it.delete() }
            run(item, dir, onProgress)
        }
    }

    private fun run(item: Download, dir: File, onProgress: (Status, Int) -> Unit, extra: List<String> = emptyList()): File = lock.read {
        onProgress(Status.DOWNLOADING, -1)
        var best = 0
        YoutubeDL.execute(YoutubeDLRequest(item.url).addCommands(options(item, dir) + extra), item.id) { _, _, line ->
            if (line.startsWith("POST")) onProgress(Status.CONVERTING, -1)
            percent(line, item.mp3)?.let { best = maxOf(best, it); onProgress(Status.DOWNLOADING, best) }
        }
        dir.listFiles()?.find { it.extension == if (item.mp3) "mp3" else "mp4" } ?: error("The finished file is missing")
    }

    fun options(item: Download, dir: File): List<String> = buildList {
        addAll(listOf("--no-playlist", "--playlist-items", "1", "--replace-in-metadata", "title", VIEWS, "", "--no-mtime", "--newline", "--progress",
            "--progress-template", "download:PROG %(info.vcodec)s %(progress._percent_str)s",
            "--progress-template", "postprocess:POST"))
        val tag: String
        if (item.mp3) {
            tag = "${item.quality}kbps"
            // TikTok lists the post's music track separately; the video itself has the sound people hear.
            val source = if ("tiktok.com/" in item.url) "b/ba" else "ba/b"
            addAll(listOf("-f", source, "-x", "--audio-format", "mp3", "--audio-quality", "${item.quality}K",
                // Cover picture, title and artist inside the file, for music players.
                "--parse-metadata", "%(title)s:%(meta_title)s", "--embed-metadata", "--embed-thumbnail", "--convert-thumbnails", "jpg"))
        } else {
            tag = "${item.quality}p"
            addAll(listOf("-f", "bv*+ba/b",
                // "res" is the shorter side, so upright videos get the right quality too.
                // At equal quality prefer H.264 + AAC, which every phone can play.
                "-S", "res:${item.quality},fps,vcodec:h264,acodec:aac", "--merge-output-format", "mp4", "--remux-video", "mp4"))
        }
        if (item.trimmed) addAll(listOf("--download-sections", "*${item.start}-${item.end}", "--force-keyframes-at-cuts"))
        val trim = if (item.trimmed) " ${clock(item.start)}-${clock(item.end)}".replace(':', '.') else ""
        addAll(listOf("-o", "${dir.absolutePath}/%(title).100B $tag$trim.%(ext)s"))
    }

    private val PROGRESS = Regex("""^PROG (\S+)\s+([\d.]+)%""")

    fun percent(line: String, mp3: Boolean): Int? {
        val (codec, value) = PROGRESS.find(line)?.destructured ?: return null
        val pct = value.toFloat()
        // MP4 downloads the video first, then the much smaller audio.
        return (if (mp3) pct else if (codec == "none") 90 + pct * 0.1f else pct * 0.9f).toInt()
    }

    fun cancel(id: String) {
        YoutubeDL.destroyProcessById(id)
        // yt-dlp's own ffmpeg child outlives it otherwise. Only one download runs at a time, so this is always ours.
        File("/proc").listFiles { f -> f.name.all(Char::isDigit) }?.forEach { p ->
            val command = runCatching { File(p, "cmdline").readText() }.getOrDefault("")
            if (command.substringBefore('\u0000').endsWith("/libffmpeg.so")) Process.killProcess(p.name.toInt())
        }
    }
}
