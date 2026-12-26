package app.ytdownloader

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Update(val version: String, val url: String, val size: Long, val sha256: String)

sealed interface UpdateState {
    data object None : UpdateState
    data object Checking : UpdateState
    data class Available(val update: Update, val error: String? = null) : UpdateState
    data class Loading(val update: Update, val percent: Int) : UpdateState
    data class Ready(val update: Update, val file: File) : UpdateState
}

/**
 * Finds newer releases of this app on GitHub and downloads them. Android then asks the user to install,
 * and only accepts an APK signed with the same key as the installed app.
 */
object Updates {
    private const val LATEST = "https://api.github.com/repos/developer-adnan/yt-downloader/releases/latest"
    private const val DOWNLOADS = "https://github.com/developer-adnan/yt-downloader/releases/download/"
    private const val EVERY = 6 * 60 * 60 * 1000L

    private val flow = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = flow
    private var checked = 0L
    private var job: Job? = null

    fun version(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    fun isNewer(version: String, than: String): Boolean {
        val (a, b) = listOf(version, than).map { v -> v.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 } }
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    /** [onResult] gets one line for the user when they asked for the check themselves. */
    fun check(context: Context, scope: CoroutineScope, onResult: ((String) -> Unit)? = null) {
        if (flow.value != UpdateState.None) return
        if (onResult == null && System.currentTimeMillis() - checked < EVERY) return
        flow.value = UpdateState.Checking
        scope.launch {
            val found = runCatching { latest(version(context)) }
            if (found.isSuccess) checked = System.currentTimeMillis()
            val update = found.getOrNull()
            if (update == null) folder(context).deleteRecursively() // left over from an update that is now installed
            flow.value = update?.let { UpdateState.Available(it) } ?: UpdateState.None
            if (found.isFailure) onResult?.invoke("Could not check. Try again later.")
            else if (update == null) onResult?.invoke("You have the latest version")
        }
    }

    fun download(context: Context, scope: CoroutineScope) {
        val update = (flow.value as? UpdateState.Available)?.update ?: return
        flow.value = UpdateState.Loading(update, 0)
        job = scope.launch {
            val file = File(folder(context), "${update.version}.apk")
            try {
                file.parentFile!!.mkdirs()
                val hash = MessageDigest.getInstance("SHA-256")
                val c = open(update.url)
                try {
                    c.inputStream.use { input ->
                        file.outputStream().use { out ->
                            val buffer = ByteArray(1 shl 16)
                            var done = 0L
                            while (true) {
                                ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n); hash.update(buffer, 0, n)
                                done += n
                                flow.value = UpdateState.Loading(update, (done * 100 / update.size).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                } finally { c.disconnect() }
                check(hash.digest().joinToString("") { "%02x".format(it) } == update.sha256) { "wrong checksum" }
                flow.value = UpdateState.Ready(update, file)
            } catch (e: Exception) {
                file.delete()
                flow.value = UpdateState.Available(update, if (e is CancellationException) null else "Download failed. Check your internet and storage.")
            }
        }
    }

    fun cancel() { job?.cancel() }

    fun installIntent(context: Context, file: File): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.update", file), "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private fun folder(context: Context) = File(context.cacheDir, "update")

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15000; readTimeout = 20000 }

    /** The newest release if it is newer than [installed] and has a file for this phone. */
    private fun latest(installed: String): Update? {
        val c = open(LATEST)
        val release = try { JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
        val version = release.getString("tag_name").removePrefix("v")
        if (!isNewer(version, installed)) return null
        val name = if ("arm64-v8a" in Build.SUPPORTED_ABIS) "YT-Downloader.apk" else "YT-Downloader-old-phones-32bit.apk"
        val assets = release.getJSONArray("assets")
        val asset = (0 until assets.length()).map(assets::getJSONObject).find { it.getString("name") == name } ?: return null
        val url = asset.getString("browser_download_url")
        val digest = asset.optString("digest")
        if (!url.startsWith(DOWNLOADS) || !digest.startsWith("sha256:")) return null
        return Update(version, url, asset.getLong("size"), digest.removePrefix("sha256:"))
    }
}
