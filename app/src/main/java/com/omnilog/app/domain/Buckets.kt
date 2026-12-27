package com.omnilog.app.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class BucketSize { DAY, WEEK, MONTH }
enum class Aggregate { AVERAGE, SUM }

/** [value] is null when nothing was logged in the period, which is different from zero. */
data class Bucket(val start: LocalDate, val end: LocalDate, val value: Double?)

object Buckets {
    /** Keeps the number of marks in a chart readable on a phone. */
    fun sizeFor(from: LocalDate, to: LocalDate): BucketSize = when (ChronoUnit.DAYS.between(from, to) + 1) {
        in Long.MIN_VALUE..31 -> BucketSize.DAY
        in 32..183 -> BucketSize.WEEK
        else -> BucketSize.MONTH
    }

    /** Groups [values], keyed by epoch day, into gapless buckets. Averages are per logged day. */
    fun of(
        values: Map<Long, Double>, from: LocalDate, to: LocalDate, size: BucketSize, aggregate: Aggregate,
        firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    ): List<Bucket> {
        val result = mutableListOf<Bucket>()
        var start = when (size) {
            BucketSize.DAY -> from
            BucketSize.WEEK -> from.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
            BucketSize.MONTH -> from.withDayOfMonth(1)
        }
        while (!start.isAfter(to)) {
            val next = when (size) {
                BucketSize.DAY -> start.plusDays(1)
                BucketSize.WEEK -> start.plusWeeks(1)
                BucketSize.MONTH -> start.plusMonths(1)
            }
            val inside = (start.toEpochDay() until next.toEpochDay()).mapNotNull { values[it] }
            val value = when {
                inside.isEmpty() -> null
                aggregate == Aggregate.SUM -> inside.sum()
                else -> inside.average()
            }
            result += Bucket(start, next.minusDays(1), value)
            start = next
        }
        return result
    }
}
