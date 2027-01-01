package com.omnilog.app

import com.omnilog.app.domain.ActivityLevel
import com.omnilog.app.domain.Aggregate
import com.omnilog.app.domain.BucketSize
import com.omnilog.app.domain.Buckets
import com.omnilog.app.domain.CalorieCalculator
import com.omnilog.app.domain.Sex
import com.omnilog.app.domain.StepAccumulator
import com.omnilog.app.domain.StepReading
import com.omnilog.app.domain.Targets
import com.omnilog.app.domain.WeightGoal
import com.omnilog.app.ui.onboarding.ProfileForm
import com.omnilog.app.ui.components.Scale
import com.omnilog.app.ui.components.forInput
import com.omnilog.app.ui.components.kilos
import com.omnilog.app.ui.components.toNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class CalorieCalculatorTest {
    @Test fun `bmr follows Mifflin-St Jeor`() {
        assertEquals(1780.0, CalorieCalculator.bmr(80.0, 180.0, 30, Sex.MALE), 0.01)
        assertEquals(1345.25, CalorieCalculator.bmr(60.0, 165.0, 25, Sex.FEMALE), 0.01)
    }

    @Test fun `a day is over its goal only above five percent`() {
        assertFalse(CalorieCalculator.isOverGoal(900.0, 2000))
        assertFalse(CalorieCalculator.isOverGoal(2100.0, 2000))
        assertTrue(CalorieCalculator.isOverGoal(2101.0, 2000))
    }

    @Test fun `proposal applies activity and goal`() {
        val keep = CalorieCalculator.propose(80.0, 180.0, 30, Sex.MALE, ActivityLevel.MODERATE, WeightGoal.MAINTAIN)
        val lose = CalorieCalculator.propose(80.0, 180.0, 30, Sex.MALE, ActivityLevel.MODERATE, WeightGoal.LOSE)
        assertEquals(2760, keep.kcal)
        assertEquals(2210, lose.kcal)
    }

    @Test fun `macros add up to the calorie goal`() {
        for (kcal in listOf(1200, 2000, 3500)) for (kg in listOf(45.0, 80.0, 160.0)) {
            val t = CalorieCalculator.macrosFor(kcal, kg, WeightGoal.LOSE)
            assertEquals(kcal.toDouble(), t.proteinG * 4.0 + t.carbsG * 4 + t.fatG * 9, 12.0)
        }
    }

    @Test fun `training days put the difference in calories into carbs`() {
        val rest = Targets(2000, 150, 200, 62)
        assertEquals(Targets(2400, 150, 300, 62), CalorieCalculator.onTrainingDay(rest, 2400))
        assertEquals(Targets(1800, 150, 150, 62), CalorieCalculator.onTrainingDay(rest, 1800))
        assertEquals(0, CalorieCalculator.onTrainingDay(rest, 1000).carbsG)
        assertEquals(rest, CalorieCalculator.onTrainingDay(rest, 2000))
    }

    @Test fun `proposal never goes below the safe minimum`() {
        val t = CalorieCalculator.propose(40.0, 145.0, 80, Sex.FEMALE, ActivityLevel.SEDENTARY, WeightGoal.LOSE)
        assertEquals(1200, t.kcal)
    }
}

class ProfileFormTest {
    private val form = ProfileForm(height = "180", weight = "80", age = "30", sex = Sex.MALE)

    @Test fun `both calorie goals start at the proposal and are edited separately`() {
        val proposed = form.withProposal(form.proposal()!!)
        assertEquals(proposed.kcal, proposed.trainingKcal)
        assertNull(proposed.trainingCarbs)

        val edited = proposed.withKcal("2000").copy(trainingKcal = "2400")
        val saved = edited.toEntity()
        assertEquals(2000, saved.kcalGoal(trainingDay = false))
        assertEquals(2400, saved.kcalGoal(trainingDay = true))
        assertEquals(saved.carbsGoal + 100, saved.targets(trainingDay = true).carbsG)
        assertEquals(saved.carbsGoal + 100, edited.trainingCarbs)
        assertEquals(edited, ProfileForm.of(saved, 80.0))
    }

    @Test fun `calories burned go on top of the rest day goal and replace the training goal`() {
        val saved = form.withProposal(form.proposal()!!).withKcal("2000").copy(trainingKcal = "2400").toEntity()
        assertEquals(2320, saved.kcalGoal(trainingDay = true, burned = 320))
        val targets = saved.targets(trainingDay = true, burned = 320)
        assertEquals(listOf(2320, saved.proteinGoal, saved.carbsGoal + 80, saved.fatGoal), listOf(targets.kcal, targets.proteinG, targets.carbsG, targets.fatG))
        assertEquals(Targets(2000, saved.proteinGoal, saved.carbsGoal, saved.fatGoal), saved.targets(trainingDay = false))
    }

    @Test fun `both calorie goals are required`() {
        val valid = form.withProposal(form.proposal()!!)
        assertTrue(valid.goalsValid)
        assertFalse(valid.copy(trainingKcal = "").goalsValid)
        assertFalse(valid.copy(trainingKcal = "300").goalsValid)
        assertFalse(valid.copy(kcal = "").goalsValid)
    }
}

class WeightFormatTest {
    @Test fun `bodyweight keeps two decimals`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals(listOf("82,55", "83,90", "120,00"), listOf(82.55, 83.9, 120.0).map { it.kilos() })
            assertEquals(82.55, 82.55.forInput(2).toNumber()!!, 0.0)
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun `opening the goals does not round the saved weight`() {
        val saved = ProfileForm(height = "180", weight = "80", age = "30", sex = Sex.MALE).run { withProposal(proposal()!!) }.toEntity()
        assertEquals(82.55, ProfileForm.of(saved, 82.55).weightKg!!, 0.0)
    }
}

class StepAccumulatorTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val day = LocalDate.of(2026, 5, 10)
    private fun at(h: Int, m: Int = 0, d: LocalDate = day) = LocalDateTime.of(d, java.time.LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()
    private fun delta(last: StepReading?, now: StepReading, booted: Long = 0) = StepAccumulator.delta(last, now, booted, zone)

    @Test fun `first reading is only a baseline`() = assertEquals(emptyMap<Long, Long>(), delta(null, StepReading(5000, 1, at(9))))

    @Test fun `counts the difference on the same day`() =
        assertEquals(mapOf(day.toEpochDay() to 250L), delta(StepReading(1000, 1, at(9)), StepReading(1250, 1, at(10))))

    @Test fun `steps after a reboot start from zero`() =
        assertEquals(mapOf(day.toEpochDay() to 80L), delta(StepReading(9000, 1, at(9)), StepReading(80, 2, at(10)), at(9, 30)))

    @Test fun `steps after a reboot on the next day do not leak into the day before`() {
        val next = day.plusDays(1)
        val d = delta(StepReading(9000, 1, at(20)), StepReading(300, 2, at(9, 0, next)), at(7, 0, next))
        assertEquals(mapOf(next.toEpochDay() to 300L), d)
    }

    @Test fun `splits steps over midnight by time`() {
        val next = day.plusDays(1)
        val d = delta(StepReading(0, 1, at(23)), StepReading(400, 1, at(3, 0, next)))
        assertEquals(mapOf(day.toEpochDay() to 100L, next.toEpochDay() to 300L), d)
    }

    @Test fun `ignores a late batched reading`() {
        assertNull(delta(StepReading(1250, 1, at(10)), StepReading(1200, 1, at(9, 59))))
        assertNull(delta(StepReading(1250, 1, at(10)), StepReading(1249, 1, at(10, 1))))
    }

    @Test fun `recovers when the counter resets without a reboot`() =
        assertEquals(mapOf(day.toEpochDay() to 40L), delta(StepReading(9000, 1, at(9)), StepReading(40, 1, at(12))))

    @Test fun `no steps are lost over many days`() {
        val end = day.plusDays(5)
        val d = delta(StepReading(0, 1, at(13)), StepReading(43_211, 1, at(8, 17, end)))!!
        assertEquals(43_211L, d.values.sum())
        assertEquals(6, d.size)
    }
}

class BucketsTest {
    private val from = LocalDate.of(2026, 1, 1)

    @Test fun `days without data stay empty instead of zero`() {
        val b = Buckets.of(mapOf(from.toEpochDay() to 2000.0), from, from.plusDays(2), BucketSize.DAY, Aggregate.AVERAGE)
        assertEquals(listOf(2000.0, null, null), b.map { it.value })
    }

    @Test fun `months are averaged per logged day or summed`() {
        val values = mapOf(from.toEpochDay() to 100.0, from.plusDays(3).toEpochDay() to 300.0, from.plusMonths(1).toEpochDay() to 50.0)
        val to = from.plusMonths(1).plusDays(4)
        assertEquals(listOf(200.0, 50.0), Buckets.of(values, from, to, BucketSize.MONTH, Aggregate.AVERAGE).map { it.value })
        assertEquals(listOf(400.0, 50.0), Buckets.of(values, from, to, BucketSize.MONTH, Aggregate.SUM).map { it.value })
    }

    @Test fun `charts never get more than 32 marks up to a year`() {
        for (days in listOf(30L, 90, 183, 184, 365)) {
            val to = from.plusDays(days - 1)
            assertTrue(Buckets.of(emptyMap(), from, to, Buckets.sizeFor(from, to), Aggregate.SUM).size <= 32)
        }
    }
}

class ScaleTest {
    @Test fun `ticks are round and cover the data`() {
        assertEquals(listOf(0.0, 1000.0, 2000.0, 3000.0), Scale.of(0.0, 2400.0).ticks)
        for ((low, high) in listOf(80.2 to 83.9, 0.0 to 12_345.0, 75.0 to 75.0, 0.0 to 0.0, 0.0 to 0.4)) {
            val s = Scale.of(low, high)
            assertTrue("$low..$high -> $s", s.min <= low && s.max >= high && s.max > s.min && s.ticks.size in 2..6)
        }
    }
}
