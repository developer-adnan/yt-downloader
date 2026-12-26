package app.ytdownloader

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.Uri
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Runs downloads one after another and keeps them going after YouTube and the popup are closed. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val cancelled: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val queue = ArrayDeque<String>() // main thread only
    private var current: String? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(ID)
        val item = id?.let { Downloads[it] }
        if (intent?.action == CANCEL) {
            if (id != null) cancel(id)
            if (current == null) stopSelf()
            return START_NOT_STICKY
        }
        startForeground(PROGRESS_ID, progress(item), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (item != null) queue.addLast(item.id)
        if (current == null) next()
        return START_NOT_STICKY
    }

    private fun next() {
        val item = queue.removeFirstOrNull()?.let { Downloads[it] ?: return next() }
        current = item?.id
        if (item == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        scope.launch {
            work(item)
            launch(Dispatchers.Main) { next() }
        }
    }

    private fun work(item: Download) {
        val dir = File(cacheDir, "job-${item.id}").apply { deleteRecursively(); mkdirs() }
        var shown = 0L
        try {
            val file = Engine.download(this, item, dir) { status, percent ->
                if (item.id in cancelled) return@download
                val changed = Downloads[item.id]?.status != status
                Downloads.edit(item.id) { it.copy(status = status, percent = percent) }
                // Android drops notifications that are updated too often.
                val now = System.currentTimeMillis()
                if (changed || now - shown > 500) { shown = now; manager.notify(PROGRESS_ID, progress(Downloads[item.id])) }
            }
            if (item.id in cancelled) return
            val uri = saveToLibrary(this, file.name, if (item.mp3) "audio/mpeg" else "video/mp4", file.inputStream())
            Downloads.edit(item.id) { it.copy(status = Status.DONE, percent = 100, uri = uri.toString(),
                // Started before the title was known: the file name has it.
                title = if (it.title == "Video") file.nameWithoutExtension else it.title) }
            Downloads[item.id]?.let { manager.notify(it.id.hashCode(), finished(it)) }
        } catch (e: Exception) {
            if (item.id in cancelled || e is YoutubeDL.CanceledException) return
            Downloads.edit(item.id) { it.copy(status = Status.FAILED, error = explain(e.message)) }
            Downloads[item.id]?.let { manager.notify(it.id.hashCode(), failed(it)) }
        } finally {
            dir.deleteRecursively()
            if (cancelled.remove(item.id)) Downloads.remove(item.id)
        }
    }

    private fun cancel(id: String) {
        if (id == current) {
            cancelled += id
            scope.launch { Engine.cancel(id) }
        } else {
            queue.remove(id)
            Downloads.remove(id)
        }
    }

    private fun builder(channel: String, item: Download?) = Notification.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_download)
        .setColor(getColor(R.color.brand))
        .setContentTitle(item?.title ?: "Downloading")
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))

    private fun progress(item: Download?): Notification {
        val percent = item?.percent ?: -1
        return builder(App.PROGRESS, item)
            .setContentText(item?.let(::statusText))
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior31()
            .apply { if (item != null) addAction(action("Cancel", PendingIntent.getService(this@DownloadService, item.id.hashCode(), cancelIntent(this@DownloadService, item.id), PendingIntent.FLAG_IMMUTABLE))) }
            .build()
    }

    private fun Notification.Builder.setForegroundServiceBehavior31() = apply {
        if (android.os.Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
    }

    private fun finished(item: Download): Notification {
        fun open(intent: Intent, code: Int) = PendingIntent.getActivity(this, item.id.hashCode() + code, intent, PendingIntent.FLAG_IMMUTABLE)
        return builder(App.FINISHED, item)
            .setContentText("Downloaded · ${item.label}")
            .setAutoCancel(true)
            .setContentIntent(open(openIntent(item), 1))
            .addAction(action("Open", open(openIntent(item), 1)))
            .addAction(action("Share", open(shareIntent(item), 2)))
            .build()
    }

    private fun failed(item: Download) = builder(App.FINISHED, item)
        .setContentText("Download failed: ${item.error}").setAutoCancel(true).build()

    private fun action(title: String, intent: PendingIntent) =
        Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_download), title, intent).build()

    /** Android 15+ limits this kind of service to six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        current?.let { id ->
            Downloads.edit(id) { it.copy(status = Status.FAILED, error = "Stopped by Android after 6 hours. Tap retry.") }
            scope.launch { Engine.cancel(id) }
        }
        stopSelf()
    }

    override fun onDestroy() { scope.cancel() }

    companion object {
        private const val ID = "id"
        private const val CANCEL = "cancel"
        private const val PROGRESS_ID = 1

        fun start(context: Context, item: Download) {
            Downloads.add(item)
            context.startForegroundService(Intent(context, DownloadService::class.java).putExtra(ID, item.id))
        }

        fun cancelIntent(context: Context, id: String): Intent =
            Intent(context, DownloadService::class.java).setAction(CANCEL).putExtra(ID, id)

        fun openIntent(item: Download): Intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(item.uri), if (item.mp3) "audio/mpeg" else "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

        fun shareIntent(item: Download): Intent {
            val uri = Uri.parse(item.uri)
            val send = Intent(Intent.ACTION_SEND).setType(if (item.mp3) "audio/mpeg" else "video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri(null, uri)
            return Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        fun statusText(item: Download): String = when (item.status) {
            Status.QUEUED -> "Waiting"
            Status.PREPARING -> "Getting ready"
            Status.DOWNLOADING -> if (item.percent >= 0) "Downloading ${item.percent}%" else "Downloading"
            Status.CONVERTING -> "Converting"
            Status.DONE -> item.label
            Status.FAILED -> item.error ?: "Download failed"
        }

        /** Turns yt-dlp's output into one readable line. */
        fun explain(message: String?): String {
            android.util.Log.w("YTDownloader", message ?: "no message")
            val line = message?.lines()?.lastOrNull { it.startsWith("ERROR") } ?: message?.lines()?.firstOrNull { it.isNotBlank() }
            return when {
                line == null -> "Download failed"
                "unable to obtain file audio codec" in line -> "This video has no sound, so there is no MP3 to make. Choose MP4."
                "not a bot" in line.lowercase() -> "YouTube is asking this device to prove it is not a bot. Try again later or on another network."
                "ip address is blocked" in line.lowercase() -> "TikTok does not allow this video on your network or in your country."
                listOf("log in", "login", "logged-in", "cookies", "empty media response", "private").any { it in line.lowercase() } ->
                    "This video is private or needs a login. Only public videos can be downloaded."
                "no video" in line.lowercase() -> "There is no video in this post."
                "Unable to download" in line || "resolve host" in line || "Failed to resolve" in line -> "No internet connection, or the site did not respond"
                else -> line.replace(Regex("""^ERROR:\s*(\[[^]]+]\s*)?([\w-]{11}:\s*)?"""), "").take(200)
            }
        }
    }
}
