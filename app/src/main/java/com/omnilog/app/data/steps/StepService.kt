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
import com.omnilog.app.data.repo.ProfileRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes

/** Keeps the step counter registered in the background and shows today's steps in a quiet notification. */
@AndroidEntryPoint
class StepService : LifecycleService() {

    @Inject lateinit var steps: StepRepository
    @Inject lateinit var profiles: ProfileRepository
    private var started = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!steps.canTrack()) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(0, null), ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH.takeIf { SDK_34 } ?: 0,
            )
        } catch (e: RuntimeException) { // Not allowed from the background. The periodic worker still records steps.
            Log.w(TAG, "Could not enter the foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            lifecycleScope.launch { steps.track(1.minutes) }
            lifecycleScope.launch { updateNotification() }
        }
        return START_STICKY
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun updateNotification() {
        val today = flow {
            while (true) {
                emit(LocalDate.now())
                delay(1.minutes)
            }
        }.distinctUntilChanged()
        val manager = getSystemService(NotificationManager::class.java)
        combine(today.flatMapLatest { steps.steps(it) }, profiles.profile) { count, profile -> count to profile?.stepGoal }
            .distinctUntilChanged()
            .collect { (count, goal) -> manager.notify(NOTIFICATION_ID, notification(count, goal)) }
    }

    private fun notification(count: Long, goal: Int?) = NotificationCompat.Builder(this, CHANNEL).run {
        val number = NumberFormat.getIntegerInstance()
        setSmallIcon(R.drawable.ic_steps)
        setContentTitle(getString(R.string.steps_notification_title, number.format(count)))
        goal?.let {
            setContentText(getString(R.string.steps_notification_goal, number.format(it)))
            setProgress(it, count.toInt().coerceAtMost(it), false)
        }
        setContentIntent(
            PendingIntent.getActivity(
                this@StepService, 0, Intent(this@StepService, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        setOngoing(true)
        setSilent(true)
        setShowWhen(false)
        setCategory(NotificationCompat.CATEGORY_STATUS)
        build()
    }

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
