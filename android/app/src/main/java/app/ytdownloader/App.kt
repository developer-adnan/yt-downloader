package app.ytdownloader

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        Downloads.load(this)
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(PROGRESS, "Download progress", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(FINISHED, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT),
        ))
        // Get yt-dlp ready while the user is still choosing, so the download starts sooner.
        scope.launch { runCatching { Engine.prepare(this@App) } }
    }

    companion object {
        const val PROGRESS = "progress"
        const val FINISHED = "finished"
    }
}
