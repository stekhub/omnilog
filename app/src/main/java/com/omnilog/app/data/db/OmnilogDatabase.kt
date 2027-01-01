package com.omnilog.app.data.db

import androidx.room3.Database
import androidx.room3.RoomDatabase

/** [version] must match the highest file number in assets/db/migration. */
@Database(
    version = OmnilogDatabase.VERSION,
    exportSchema = false,
    entities = [
        ProfileEntity::class, FoodEntity::class, FoodEntryEntity::class, StepsDayEntity::class,
        StepSensorStateEntity::class, BodyWeightEntity::class, ExerciseEntity::class, TrainingPlanEntity::class,
        PlanExerciseEntity::class, WorkoutEntity::class, WorkoutSetEntity::class,
    ],
)
abstract class OmnilogDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun foodDao(): FoodDao
    abstract fun stepsDao(): StepsDao
    abstract fun weightDao(): WeightDao
    abstract fun trainingDao(): TrainingDao

    companion object {
        const val VERSION = 4
        const val FILE_NAME = "omnilog.db"
    }
}
