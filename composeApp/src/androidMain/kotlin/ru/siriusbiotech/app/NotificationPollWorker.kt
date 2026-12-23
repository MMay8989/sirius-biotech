package ru.siriusbiotech.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ru.siriusbiotech.app.data.AndroidAppRepository
import ru.siriusbiotech.app.data.ApiException

/**
 * Background fallback for demo builds without Firebase. WorkManager runs this
 * periodically (Android minimum 15 minutes) plus an immediate one-off check
 * when the app goes to background. No foreground service/ongoing notification.
 */
class NotificationPollWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val repo = AndroidAppRepository(applicationContext)
        if (!repo.hasStoredSession()) return Result.success()
        if (repo.isForegroundActive()) return Result.success()
        if (!repo.isNetworkAvailable()) return Result.retry()
        return try {
            val profile = repo.getProfile()
            val initialized = repo.hasSeenNotificationState(profile.id)
            val seen = repo.getSeenNotificationIds(profile.id).toMutableSet()
            val items = repo.getServerNotifications()
            val settings = repo.getNotificationSettings()
            val newOnes = items.filter { item ->
                !item.read && item.id !in seen && initialized &&
                    when (item.kind) {
                        "chat", "group" -> settings.messages
                        "meeting" -> settings.meetings
                        "program" -> settings.program
                        "news" -> settings.news
                        else -> true
                    }
            }
            newOnes.forEach { item ->
                if (repo.claimNotificationDelivery(item.id)) {
                    repo.showSystemNotification(item.title, item.body)
                }
            }
            val changed = seen.addAll(items.map { it.id })
            if (changed || !initialized) {
                repo.saveSeenNotificationIds(profile.id, seen)
            }
            Result.success()
        } catch (e: ApiException) {
            if (e.code == 401 || e.code == 403) Result.success() else Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
