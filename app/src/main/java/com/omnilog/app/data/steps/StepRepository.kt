package com.omnilog.app.data.steps

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.omnilog.app.data.db.StepSensorStateEntity
import com.omnilog.app.data.db.StepsDao
import com.omnilog.app.domain.StepAccumulator
import com.omnilog.app.domain.StepReading
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Singleton
class StepRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: StepsDao,
) {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val mutex = Mutex()

    val hasSensor get() = sensor != null
    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) ==
        PackageManager.PERMISSION_GRANTED
    fun canTrack() = hasSensor && hasPermission()

    fun steps(day: LocalDate): Flow<Long> = dao.steps(day.toEpochDay()).map { it ?: 0L }
    fun stepsPerDay(from: LocalDate, to: LocalDate) = dao.perDay(from.toEpochDay(), to.toEpochDay())

    /**
     * Records steps for as long as it is collected. The chip counts on its own; [latency] only says how long it may
     * hold readings back so the phone can keep sleeping.
     */
    suspend fun track(latency: Duration) = readings(latency).collect(::record)

    /** Reads the counter once. The sensor reports its current value right after registration. */
    suspend fun syncOnce() {
        withTimeoutOrNull(10.seconds) { readings(Duration.ZERO).firstOrNull() }?.let { record(it) }
    }

    suspend fun record(reading: StepReading) = mutex.withLock {
        val last = dao.state()?.let { StepReading(it.counter, it.bootCount, it.readAt) }
        val bootedAt = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val delta = StepAccumulator.delta(last, reading, bootedAt, ZoneId.systemDefault()) ?: return@withLock
        dao.record(
            delta, StepSensorStateEntity(counter = reading.counter, bootCount = reading.bootCount, readAt = reading.at),
        )
    }

    private fun readings(latency: Duration): Flow<StepReading> = callbackFlow {
        if (!canTrack()) {
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val age = (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
                val at = System.currentTimeMillis() - age.coerceAtLeast(0)
                trySend(StepReading(event.values[0].toLong(), bootCount(), at))
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, latency.inWholeMicroseconds.toInt())
        awaitClose { sensors.unregisterListener(listener) }
    }.buffer(Channel.UNLIMITED)

    private fun bootCount() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
}
