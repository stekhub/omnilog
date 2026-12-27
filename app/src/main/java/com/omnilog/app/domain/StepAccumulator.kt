package com.omnilog.app.domain

import java.time.Instant
import java.time.ZoneId

/** One reading of the hardware step counter, which reports the total since the last boot. */
data class StepReading(val counter: Long, val bootCount: Int, val at: Long)

/** Turns raw cumulative counter readings into steps per calendar day. */
object StepAccumulator {

    /** Readings that arrive this much later with a lower count mean the counter itself was reset. */
    private const val RESET_AFTER_MS = 10 * 60 * 1000L

    /**
     * Steps to add per epoch day between [last] and [now], or null if [now] must be ignored because a newer reading
     * was already recorded (batched sensor events can arrive out of order).
     * Steps taken over midnight are split between the days in proportion to the elapsed time.
     */
    fun delta(last: StepReading?, now: StepReading, bootedAt: Long, zone: ZoneId): Map<Long, Long>? {
        if (last == null) return emptyMap() // The first reading ever is only the baseline.
        val rebooted = now.bootCount != last.bootCount
        val reset = !rebooted && now.counter < last.counter
        if (reset && now.at < last.at + RESET_AFTER_MS) return null

        val steps = if (rebooted || reset) now.counter else now.counter - last.counter
        if (steps <= 0) return emptyMap()
        val from = if (rebooted) maxOf(last.at, bootedAt) else last.at
        return split(steps, minOf(from, now.at), now.at, zone)
    }

    private fun split(steps: Long, from: Long, to: Long, zone: ZoneId): Map<Long, Long> {
        val firstDay = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        val lastDay = Instant.ofEpochMilli(to).atZone(zone).toLocalDate()
        if (!firstDay.isBefore(lastDay)) return mapOf(lastDay.toEpochDay() to steps)

        val span = (to - from).toDouble()
        val result = linkedMapOf<Long, Long>()
        var assigned = 0L
        var day = firstDay
        while (day.isBefore(lastDay)) {
            val start = maxOf(from, day.atStartOfDay(zone).toInstant().toEpochMilli())
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val share = (steps * ((end - start) / span)).toLong()
            if (share > 0) result[day.toEpochDay()] = share
            assigned += share
            day = day.plusDays(1)
        }
        if (steps > assigned) result[lastDay.toEpochDay()] = steps - assigned
        return result
    }
}
