package com.omnilog.app.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import com.omnilog.app.domain.ActivityLevel
import com.omnilog.app.domain.CalorieCalculator
import com.omnilog.app.domain.EntrySource
import com.omnilog.app.domain.FoodSource
import com.omnilog.app.domain.Meal
import com.omnilog.app.domain.Sex
import com.omnilog.app.domain.Targets
import com.omnilog.app.domain.WeightGoal

// The schema is owned by assets/db/migration/*.sql. Room validates these entities against it on open.

@Entity(tableName = "profile")
data class ProfileEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "height_cm") val heightCm: Double,
    @ColumnInfo(name = "birth_year") val birthYear: Int,
    val sex: Sex,
    val activity: ActivityLevel,
    val goal: WeightGoal,
    /** For days without training. */
    @ColumnInfo(name = "kcal_goal") val kcalGoal: Int,
    @ColumnInfo(name = "protein_goal_g") val proteinGoal: Int,
    @ColumnInfo(name = "carbs_goal_g") val carbsGoal: Int,
    @ColumnInfo(name = "fat_goal_g") val fatGoal: Int,
    @ColumnInfo(name = "step_goal") val stepGoal: Int,
    @ColumnInfo(name = "training_kcal_goal", defaultValue = "0") val trainingKcalGoal: Int,
) {
    /** Calories [burned] according to an estimate go on top of the rest day goal and replace the training day goal. */
    fun kcalGoal(trainingDay: Boolean, burned: Int? = null) = when {
        burned != null -> kcalGoal + burned
        trainingDay -> trainingKcalGoal
        else -> kcalGoal
    }

    fun targets(trainingDay: Boolean, burned: Int? = null): Targets =
        CalorieCalculator.onTrainingDay(Targets(kcalGoal, proteinGoal, carbsGoal, fatGoal), kcalGoal(trainingDay, burned))
}

@Entity(
    tableName = "food",
    indices = [Index("source", "external_id", unique = true), Index("last_used_at")],
)
data class FoodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: FoodSource,
    @ColumnInfo(name = "external_id") val externalId: String,
    val name: String,
    val brand: String?,
    @ColumnInfo(name = "kcal_100g") val kcal: Double,
    @ColumnInfo(name = "protein_100g") val protein: Double,
    @ColumnInfo(name = "carbs_100g") val carbs: Double,
    @ColumnInfo(name = "fat_100g") val fat: Double,
    @ColumnInfo(name = "serving_g") val servingG: Double?,
    @ColumnInfo(name = "image_url") val imageUrl: String?,
    val favorite: Boolean,
    @ColumnInfo(name = "last_amount_g") val lastAmountG: Double?,
    @ColumnInfo(name = "last_used_at") val lastUsedAt: Long?,
)

@Entity(
    tableName = "food_entry",
    foreignKeys = [ForeignKey(
        entity = FoodEntity::class, parentColumns = ["id"], childColumns = ["food_id"], onDelete = ForeignKey.SET_NULL,
    )],
    indices = [Index("day"), Index("food_id")],
)
data class FoodEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Long,
    val meal: Meal,
    @ColumnInfo(name = "food_id") val foodId: Long?,
    val source: EntrySource,
    val name: String,
    @ColumnInfo(name = "amount_g") val amountG: Double?,
    val kcal: Double,
    @ColumnInfo(name = "protein_g") val protein: Double,
    @ColumnInfo(name = "carbs_g") val carbs: Double,
    @ColumnInfo(name = "fat_g") val fat: Double,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(tableName = "steps_day")
data class StepsDayEntity(@PrimaryKey val day: Long, val steps: Long)

@Entity(tableName = "step_sensor_state")
data class StepSensorStateEntity(
    @PrimaryKey val id: Int = 1,
    val counter: Long,
    @ColumnInfo(name = "boot_count") val bootCount: Int,
    @ColumnInfo(name = "read_at") val readAt: Long,
)

@Entity(tableName = "body_weight")
data class BodyWeightEntity(
    @PrimaryKey val day: Long,
    @ColumnInfo(name = "weight_kg") val weightKg: Double,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(tableName = "exercise", indices = [Index("name", unique = true)])
data class ExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
)

@Entity(tableName = "training_plan")
data class TrainingPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(
    tableName = "plan_exercise",
    primaryKeys = ["plan_id", "exercise_id"],
    foreignKeys = [
        ForeignKey(
            entity = TrainingPlanEntity::class, parentColumns = ["id"], childColumns = ["plan_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exercise_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("exercise_id")],
)
data class PlanExerciseEntity(
    @ColumnInfo(name = "plan_id") val planId: Long,
    @ColumnInfo(name = "exercise_id") val exerciseId: Long,
    val position: Int,
)

@Entity(
    tableName = "workout",
    foreignKeys = [ForeignKey(
        entity = TrainingPlanEntity::class, parentColumns = ["id"], childColumns = ["plan_id"],
        onDelete = ForeignKey.SET_NULL,
    )],
    indices = [Index("day"), Index("plan_id")],
)
data class WorkoutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Long,
    @ColumnInfo(name = "plan_id") val planId: Long?,
    @ColumnInfo(name = "plan_name") val planName: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(defaultValue = "") val note: String = "",
    /** Estimated energy on top of resting, null without an estimate. */
    @ColumnInfo(name = "burned_kcal") val burnedKcal: Int? = null,
    @ColumnInfo(name = "burned_note", defaultValue = "") val burnedNote: String = "",
)

@Entity(
    tableName = "workout_set",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutEntity::class, parentColumns = ["id"], childColumns = ["workout_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exercise_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("workout_id"), Index("exercise_id")],
)
data class WorkoutSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "workout_id") val workoutId: Long,
    @ColumnInfo(name = "exercise_id") val exerciseId: Long,
    val position: Int,
    val reps: Int,
    @ColumnInfo(name = "weight_kg") val weightKg: Double,
)
