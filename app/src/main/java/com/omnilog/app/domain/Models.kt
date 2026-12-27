package com.omnilog.app.domain

enum class Meal { BREAKFAST, LUNCH, DINNER, SNACK;
    companion object {
        /** Sensible default meal for the current hour of day. */
        fun forHour(hour: Int): Meal = when (hour) {
            in 4..10 -> BREAKFAST
            in 11..14 -> LUNCH
            in 17..21 -> DINNER
            else -> SNACK
        }
    }
}

enum class Sex { FEMALE, MALE }

/** Physical activity level, used as the multiplier on the basal metabolic rate. */
enum class ActivityLevel(val factor: Double) {
    SEDENTARY(1.2), LIGHT(1.375), MODERATE(1.55), HIGH(1.725)
}

enum class WeightGoal(val kcalFactor: Double) { LOSE(0.80), MAINTAIN(1.0), GAIN(1.10) }

enum class FoodSource { OFF, USDA, CUSTOM }

enum class EntrySource { FOOD, MANUAL, AI }

data class Macros(val kcal: Double = 0.0, val protein: Double = 0.0, val carbs: Double = 0.0, val fat: Double = 0.0) {
    operator fun plus(o: Macros) = Macros(kcal + o.kcal, protein + o.protein, carbs + o.carbs, fat + o.fat)
    operator fun times(f: Double) = Macros(kcal * f, protein * f, carbs * f, fat * f)
}

/** A food as returned by a search source or the local library. Nutrition is per 100 g. */
data class FoodItem(
    val id: Long? = null,
    val source: FoodSource,
    val externalId: String,
    val name: String,
    val brand: String? = null,
    val per100g: Macros,
    val servingG: Double? = null,
    val imageUrl: String? = null,
    val favorite: Boolean = false,
    val lastAmountG: Double? = null,
) {
    val key get() = "$source:$externalId"
    fun macrosFor(grams: Double) = per100g * (grams / 100.0)
}
