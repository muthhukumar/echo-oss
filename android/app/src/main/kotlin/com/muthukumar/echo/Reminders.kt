package com.muthukumar.echo

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.muthukumar.echo.data.learn.LearningRepository
import com.muthukumar.echo.data.settings.SettingsRepository
import com.muthukumar.echo.ime.EchoImeService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * The daily review reminder: a one-off WorkManager job at the chosen time that posts "N cards due"
 * (only when something is due) and schedules the next day. It also refreshes the widget.
 */
object Reminders {
    private const val DAILY = "echo-reminder"
    private const val REFRESH = "echo-widget-refresh"
    const val CHANNEL = "review"

    fun schedule(context: Context, enabled: Boolean, minutes: Int) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) { wm.cancelUniqueWork(DAILY); return }
        val now = LocalDateTime.now()
        var at = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60))
        if (!at.isAfter(now.plusSeconds(30))) at = at.plusDays(1)
        val work = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(Duration.between(now, at).toMillis(), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.NOTIFY to true))
            .build()
        wm.enqueueUniqueWork(DAILY, ExistingWorkPolicy.REPLACE, work)
        Log.i("EchoReminder", "next reminder at $at")
    }

    /** Recount due cards for the widget, without a notification. */
    fun refreshSoon(context: Context) {
        val work = OneTimeWorkRequestBuilder<ReminderWorker>().setInputData(workDataOf(ReminderWorker.NOTIFY to false)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(REFRESH, ExistingWorkPolicy.KEEP, work)
    }

    fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.reminder_channel_description)
        })
    }

    fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notify(context: Context, due: Int) {
        if (!canNotify(context)) return
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EchoImeService.EXTRA_SCREEN, "review")
        val pi = PendingIntent.getActivity(context, 8, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val minutes = ((due * 30) / 60).coerceAtLeast(1)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (due == 1) "1 card due" else "$due cards due")
            .setContentText("About $minutes minute${if (minutes == 1) "" else "s"}. Try your own fix first, then compare.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(context).notify(1, n) } catch (e: SecurityException) { Log.w("EchoReminder", "no permission", e) }
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun learning(): LearningRepository; fun settings(): SettingsRepository }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        val settings = deps.settings().settings.first()
        val notify = inputData.getBoolean(NOTIFY, false)
        try {
            val s = deps.learning().summary(settings.newCardsPerDay)
            if (s != null) {
                PhraseWidget.save(applicationContext, s.due, s.phrase, s.phraseFrom)
                if (notify && settings.reminderEnabled && s.due > 0) Reminders.notify(applicationContext, s.due)
            }
        } catch (t: Throwable) {
            Log.w("EchoReminder", "reminder failed", t)
        } finally {
            if (notify) Reminders.schedule(applicationContext, settings.reminderEnabled, settings.reminderMinutes)
        }
        return Result.success()
    }

    companion object { const val NOTIFY = "notify" }
}
