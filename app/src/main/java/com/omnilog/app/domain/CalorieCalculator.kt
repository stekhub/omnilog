package com.omnilog.app.domain

import kotlin.math.max
import kotlin.math.roundToInt

data class Targets(val kcal: Int, val proteinG: Int, val carbsG: Int, val fatG: Int)

object CalorieCalculator {
    private const val TOLERANCE = 1.05

    /** True once a day is more than 5 % above its goal. Eating less than the goal never counts as missing it. */
    fun isOverGoal(kcal: Double, goal: Int) = kcal > goal * TOLERANCE

    /** Basal metabolic rate, Mifflin-St Jeor equation. */
    fun bmr(weightKg: Double, heightCm: Double, age: Int, sex: Sex): Double =
        10 * weightKg + 6.25 * heightCm - 5 * age + if (sex == Sex.MALE) 5 else -161

    fun propose(
        weightKg: Double, heightCm: Double, age: Int, sex: Sex, activity: ActivityLevel, goal: WeightGoal,
    ): Targets {
        val tdee = bmr(weightKg, heightCm, age, sex) * activity.factor
        // Common lower bounds for unsupervised diets.
        val floor = if (sex == Sex.MALE) 1500.0 else 1200.0
        val kcal = (max(tdee * goal.kcalFactor, floor) / 10).roundToInt() * 10
        return macrosFor(kcal, weightKg, goal)
    }

    /** Splits a calorie goal into macros: protein by bodyweight, fat at 28 % of energy, carbs take the rest. */
    fun macrosFor(kcal: Int, weightKg: Double, goal: WeightGoal): Targets {
        val perKg = if (goal == WeightGoal.MAINTAIN) 1.6 else 1.8
        val protein = (weightKg * perKg).coerceAtMost(kcal * 0.35 / 4)
        val fat = kcal * 0.28 / 9
        val carbs = max(0.0, (kcal - protein * 4 - fat * 9) / 4)
        return Targets(kcal, protein.roundToInt(), carbs.roundToInt(), fat.roundToInt())
    }

    /** Protein and fat stay the same on training days. Carbs take the difference in calories. */
    fun onTrainingDay(rest: Targets, kcal: Int): Targets =
        rest.copy(kcal = kcal, carbsG = max(0, rest.carbsG + ((kcal - rest.kcal) / 4.0).roundToInt()))
}
