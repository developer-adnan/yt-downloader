package app.ytdownloader

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Status { QUEUED, PREPARING, DOWNLOADING, CONVERTING, DONE, FAILED;
    val active get() = this != DONE && this != FAILED
}

data class Download(
    val id: String,
    val url: String,
    val title: String,
    val mp3: Boolean,
    val quality: Int, // kbps for MP3, maximum height for MP4
    val start: Int = 0,
    val end: Int = 0, // 0 = no trim
    val thumb: String? = null,
    val status: Status = Status.QUEUED,
    val percent: Int = -1, // -1 = not known
    val uri: String? = null,
    val error: String? = null,
) {
    val trimmed get() = end > 0
    val label get() = (if (mp3) "MP3 · $quality kbps" else "MP4 · ${if (quality == 2160) "4K" else "${quality}p"}") +
        if (trimmed) " · ${clock(start)}–${clock(end)}" else ""
}

/** The list of downloads, newest first. Kept in a small file so it survives restarts. */
object Downloads {
    private val state = MutableStateFlow<List<Download>>(emptyList())
    val items: StateFlow<List<Download>> = state
    private lateinit var file: File

    fun load(context: Context) {
        file = File(context.filesDir, "downloads.json")
        state.value = runCatching { decode(file.readText()) }.getOrDefault(emptyList())
            // Anything still "running" was cut off when the app was last closed.
            .map { if (it.status.active) it.copy(status = Status.FAILED, error = "Interrupted. Tap retry.") else it }
    }

    operator fun get(id: String) = state.value.find { it.id == id }

    fun add(download: Download) { state.update { listOf(download) + it }; save() }
    fun remove(id: String) { state.update { list -> list.filter { it.id != id } }; save() }

    fun edit(id: String, change: (Download) -> Download) {
        val before = get(id)?.status
        state.update { list -> list.map { if (it.id == id) change(it) else it } }
        if (get(id)?.status != before) save() // progress alone is not worth writing to disk
    }

    @Synchronized private fun save() { runCatching { file.writeText(encode(state.value)) } }

    fun encode(list: List<Download>): String = JSONArray(list.take(100).map {
        JSONObject().put("id", it.id).put("url", it.url).put("title", it.title).put("mp3", it.mp3)
            .put("quality", it.quality).put("start", it.start).put("end", it.end).put("status", it.status.name)
            .put("thumb", it.thumb).put("uri", it.uri).put("error", it.error)
    }).toString()

    fun decode(text: String): List<Download> {
        val array = JSONArray(text)
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            Download(o.getString("id"), o.getString("url"), o.getString("title"), o.getBoolean("mp3"),
                o.getInt("quality"), o.getInt("start"), o.getInt("end"),
                o.optString("thumb").ifEmpty { null }, Status.valueOf(o.getString("status")), -1,
                o.optString("uri").ifEmpty { null }, o.optString("error").ifEmpty { null })
        }
    }
}
