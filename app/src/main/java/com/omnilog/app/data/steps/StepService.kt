package com.omnilog.app.data.steps

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.omnilog.app.MainActivity
import com.omnilog.app.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes

/**
 * Keeps the step counter registered in the background. Android demands a notification for that. The app does not ask for
 * the notification permission, so Android 13 and later hide it. Older versions show a plain one without step counts.
 */
@AndroidEntryPoint
class StepService : LifecycleService() {

    @Inject lateinit var steps: StepRepository
    private var started = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!steps.canTrack()) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH.takeIf { SDK_34 } ?: 0,
            )
        } catch (e: RuntimeException) { // Not allowed from the background. The periodic worker still records steps.
            Log.w(TAG, "Could not enter the foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            lifecycleScope.launch { steps.track(1.minutes) }
        }
        return START_STICKY
    }

    private fun notification() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_steps)
        .setContentTitle(getString(R.string.steps_channel))
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )
        .setOngoing(true)
        .setSilent(true)
        .setShowWhen(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .build()

    companion object {
        private const val TAG = "StepService"
        private const val CHANNEL = "steps"
        private const val NOTIFICATION_ID = 1
        private const val SYNC_WORK = "step-sync"
        private val SDK_34 = android.os.Build.VERSION.SDK_INT >= 34

        /** Starts tracking if the permission is granted. Safe to call at any time. */
        fun start(context: Context) {
            val channel = NotificationChannel(
                CHANNEL, context.getString(R.string.steps_channel), NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                SYNC_WORK, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<StepSyncWorker>(15, TimeUnit.MINUTES).build(),
            )
            try {
                ContextCompat.startForegroundService(context, Intent(context, StepService::class.java))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Could not start from the background", e)
            }
        }
    }
}

/** Safety net for phones that kill the service: reads the counter every 15 minutes. */
@HiltWorker
class StepSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val steps: StepRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (steps.canTrack()) steps.syncOnce()
        return Result.success()
    }
}

/** Restarts tracking after a reboot or an app update. */
@AndroidEntryPoint
class StepBootReceiver : BroadcastReceiver() {
    @Inject lateinit var steps: StepRepository

    override fun onReceive(context: Context, intent: Intent) {
        val expected = intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (expected && steps.canTrack()) StepService.start(context)
    }
}
