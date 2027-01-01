package com.omnilog.app.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import com.omnilog.app.domain.FoodSource
import kotlinx.coroutines.flow.Flow

data class DayMacros(val day: Long, val kcal: Double, val protein: Double, val carbs: Double, val fat: Double)
/** A day with training. [burned] is the sum of its estimates, null if it has none. */
data class TrainingDay(val day: Long, val burned: Int?)
data class DayValue(val day: Long, val value: Double)
data class SetRow(
    val id: Long, val workoutId: Long, val exerciseId: Long, val exerciseName: String,
    val position: Int, val reps: Int, val weightKg: Double,
)
data class PlanExerciseRow(val planId: Long, val exerciseId: Long, val name: String, val position: Int)

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profile WHERE id = 1") fun observe(): Flow<ProfileEntity?>
    @Upsert suspend fun save(profile: ProfileEntity)
}

@Dao
interface FoodDao {
    @Query("SELECT * FROM food_entry WHERE day = :day ORDER BY created_at, id")
    fun entries(day: Long): Flow<List<FoodEntryEntity>>

    @Query("""SELECT day, SUM(kcal) AS kcal, SUM(protein_g) AS protein, SUM(carbs_g) AS carbs, SUM(fat_g) AS fat
        FROM food_entry WHERE day BETWEEN :from AND :to GROUP BY day ORDER BY day""")
    fun macrosPerDay(from: Long, to: Long): Flow<List<DayMacros>>

    @Insert suspend fun insertEntries(entries: List<FoodEntryEntity>)
    @Update suspend fun updateEntry(entry: FoodEntryEntity)
    @Query("DELETE FROM food_entry WHERE id = :id") suspend fun deleteEntry(id: Long)

    @Query("""SELECT * FROM food WHERE last_used_at IS NOT NULL
        AND (:q = '' OR name LIKE '%' || :q || '%' OR brand LIKE '%' || :q || '%')
        ORDER BY last_used_at DESC LIMIT 50""")
    fun recent(q: String): Flow<List<FoodEntity>>

    @Query("""SELECT * FROM food WHERE favorite = 1
        AND (:q = '' OR name LIKE '%' || :q || '%' OR brand LIKE '%' || :q || '%') ORDER BY name COLLATE NOCASE""")
    fun favorites(q: String): Flow<List<FoodEntity>>

    @Query("SELECT * FROM food WHERE source = :source AND external_id = :externalId")
    suspend fun find(source: FoodSource, externalId: String): FoodEntity?

    @Insert suspend fun insert(food: FoodEntity): Long
    @Update suspend fun update(food: FoodEntity)
}

@Dao
interface StepsDao {
    @Query("SELECT steps FROM steps_day WHERE day = :day") fun steps(day: Long): Flow<Long?>

    @Query("SELECT day, CAST(steps AS REAL) AS value FROM steps_day WHERE day BETWEEN :from AND :to ORDER BY day")
    fun perDay(from: Long, to: Long): Flow<List<DayValue>>

    @Query("SELECT * FROM step_sensor_state WHERE id = 1") suspend fun state(): StepSensorStateEntity?
    @Upsert suspend fun saveState(state: StepSensorStateEntity)

    @Query("""INSERT INTO steps_day (day, steps) VALUES (:day, :steps)
        ON CONFLICT(day) DO UPDATE SET steps = steps + excluded.steps""")
    suspend fun add(day: Long, steps: Long)

    /** Adds the steps and moves the sensor baseline together, so a crash can never count steps twice. */
    @Transaction
    suspend fun record(perDay: Map<Long, Long>, state: StepSensorStateEntity) {
        perDay.forEach { (day, steps) -> add(day, steps) }
        saveState(state)
    }
}

@Dao
interface WeightDao {
    @Query("SELECT * FROM body_weight WHERE day <= :day ORDER BY day DESC LIMIT 1")
    fun latestUpTo(day: Long): Flow<BodyWeightEntity?>

    @Query("SELECT day, weight_kg AS value FROM body_weight WHERE day BETWEEN :from AND :to ORDER BY day")
    fun perDay(from: Long, to: Long): Flow<List<DayValue>>

    @Upsert suspend fun save(weight: BodyWeightEntity)
    @Query("DELETE FROM body_weight WHERE day = :day") suspend fun delete(day: Long)
}

@Dao
interface TrainingDao {
    // Plans
    @Query("SELECT * FROM training_plan ORDER BY name COLLATE NOCASE") fun plans(): Flow<List<TrainingPlanEntity>>
    @Query("SELECT * FROM training_plan WHERE id = :id") suspend fun plan(id: Long): TrainingPlanEntity?

    @Query("""SELECT pe.plan_id AS planId, pe.exercise_id AS exerciseId, e.name AS name, pe.position AS position
        FROM plan_exercise pe JOIN exercise e ON e.id = pe.exercise_id ORDER BY pe.plan_id, pe.position""")
    fun planExercises(): Flow<List<PlanExerciseRow>>

    @Query("""SELECT pe.plan_id AS planId, pe.exercise_id AS exerciseId, e.name AS name, pe.position AS position
        FROM plan_exercise pe JOIN exercise e ON e.id = pe.exercise_id WHERE pe.plan_id = :planId ORDER BY pe.position""")
    suspend fun exercisesOf(planId: Long): List<PlanExerciseRow>

    @Insert suspend fun insertPlan(plan: TrainingPlanEntity): Long
    @Update suspend fun updatePlan(plan: TrainingPlanEntity)
    @Query("DELETE FROM training_plan WHERE id = :id") suspend fun deletePlan(id: Long)
    @Query("DELETE FROM plan_exercise WHERE plan_id = :planId") suspend fun clearPlanExercises(planId: Long)
    @Insert suspend fun insertPlanExercises(rows: List<PlanExerciseEntity>)

    @Query("SELECT * FROM exercise WHERE name = :name") suspend fun exerciseByName(name: String): ExerciseEntity?
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertExercise(exercise: ExerciseEntity): Long
    @Query("SELECT * FROM exercise ORDER BY name") fun exercises(): Flow<List<ExerciseEntity>>

    /** Replaces a plan's name and exercises. Exercises are shared by name, so their history carries over. */
    @Transaction
    suspend fun savePlan(id: Long?, name: String, exerciseNames: List<String>, now: Long): Long {
        val existing = id?.let { plan(it) }
        val planId = if (existing == null) {
            insertPlan(TrainingPlanEntity(name = name, createdAt = now))
        } else {
            updatePlan(existing.copy(name = name))
            existing.id
        }
        clearPlanExercises(planId)
        val ids = exerciseNames.map { exerciseByName(it)?.id ?: insertExercise(ExerciseEntity(name = it)) }.distinct()
        insertPlanExercises(ids.mapIndexed { i, exerciseId -> PlanExerciseEntity(planId, exerciseId, i) })
        return planId
    }

    // Workouts
    @Query("SELECT * FROM workout WHERE day = :day ORDER BY created_at") fun workouts(day: Long): Flow<List<WorkoutEntity>>
    @Query("SELECT * FROM workout WHERE id = :id") fun workout(id: Long): Flow<WorkoutEntity?>

    @Query("""SELECT s.id AS id, s.workout_id AS workoutId, s.exercise_id AS exerciseId, e.name AS exerciseName,
        s.position AS position, s.reps AS reps, s.weight_kg AS weightKg
        FROM workout_set s JOIN exercise e ON e.id = s.exercise_id JOIN workout w ON w.id = s.workout_id
        WHERE w.day = :day ORDER BY s.workout_id, s.position, s.id""")
    fun setsOfDay(day: Long): Flow<List<SetRow>>

    @Query("""SELECT s.id AS id, s.workout_id AS workoutId, s.exercise_id AS exerciseId, e.name AS exerciseName,
        s.position AS position, s.reps AS reps, s.weight_kg AS weightKg
        FROM workout_set s JOIN exercise e ON e.id = s.exercise_id
        WHERE s.workout_id = :workoutId ORDER BY s.position, s.id""")
    fun setsOfWorkout(workoutId: Long): Flow<List<SetRow>>

    @Query("SELECT * FROM workout WHERE id = :id") suspend fun workoutById(id: Long): WorkoutEntity?

    @Insert suspend fun insertWorkout(workout: WorkoutEntity): Long
    @Query("DELETE FROM workout WHERE id = :id") suspend fun deleteWorkout(id: Long)
    @Query("UPDATE workout SET note = :note WHERE id = :id") suspend fun updateNote(id: Long, note: String)
    @Query("UPDATE workout SET burned_kcal = :kcal, burned_note = :note WHERE id = :id")
    suspend fun updateBurned(id: Long, kcal: Int?, note: String)

    @Insert suspend fun insertSets(sets: List<WorkoutSetEntity>)
    @Query("UPDATE workout_set SET reps = :reps, weight_kg = :weightKg WHERE id = :id")
    suspend fun updateSet(id: Long, reps: Int, weightKg: Double)
    @Query("DELETE FROM workout_set WHERE id = :id") suspend fun deleteSet(id: Long)
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM workout_set WHERE workout_id = :workoutId")
    suspend fun nextPosition(workoutId: Long): Int

    /** Sets of one exercise from the most recent training that has any, preferring trainings of the same plan. */
    @Query("""SELECT * FROM workout_set WHERE exercise_id = :exerciseId AND workout_id = (
            SELECT w.id FROM workout w JOIN workout_set s ON s.workout_id = w.id
            WHERE s.exercise_id = :exerciseId AND w.day <= :day
            ORDER BY (w.plan_id IS NOT NULL AND w.plan_id = :planId) DESC, w.day DESC, w.created_at DESC LIMIT 1)
        ORDER BY position, id""")
    suspend fun previousSets(exerciseId: Long, planId: Long, day: Long): List<WorkoutSetEntity>

    @Transaction
    suspend fun startWorkout(planId: Long, day: Long, now: Long): Long {
        val plan = checkNotNull(plan(planId)) { "Plan $planId does not exist" }
        val previous = exercisesOf(planId).flatMap { previousSets(it.exerciseId, planId, day) }
        val workoutId = insertWorkout(WorkoutEntity(day = day, planId = planId, planName = plan.name, createdAt = now))
        insertSets(previous.mapIndexed { i, s -> s.copy(id = 0, workoutId = workoutId, position = i) })
        return workoutId
    }

    @Query("SELECT * FROM workout_set WHERE workout_id = :workoutId ORDER BY position, id")
    suspend fun rawSets(workoutId: Long): List<WorkoutSetEntity>

    /** Copies sets and notes, but not the estimate of calories burned, which belongs to the original. */
    @Transaction
    suspend fun copyWorkout(id: Long, day: Long, now: Long): Long {
        val source = checkNotNull(workoutById(id)) { "Workout $id does not exist" }
        val copy = insertWorkout(source.copy(id = 0, day = day, createdAt = now, burnedKcal = null, burnedNote = ""))
        insertSets(rawSets(id).map { it.copy(id = 0, workoutId = copy) })
        return copy
    }

    /** The latest day with training up to [day], or the latest of all if there is none before it. */
    @Query("SELECT COALESCE((SELECT MAX(day) FROM workout WHERE day <= :day), (SELECT MAX(day) FROM workout))")
    fun latestTrainingDay(day: Long): Flow<Long?>

    // Statistics
    @Query("SELECT day, SUM(burned_kcal) AS burned FROM workout WHERE day BETWEEN :from AND :to GROUP BY day")
    fun trainingDays(from: Long, to: Long): Flow<List<TrainingDay>>

    @Query("""SELECT w.day AS day, SUM(s.reps * s.weight_kg) AS value FROM workout_set s JOIN workout w ON w.id = s.workout_id
        WHERE w.day BETWEEN :from AND :to AND (:planId IS NULL OR w.plan_id = :planId)
        AND (:exerciseId IS NULL OR s.exercise_id = :exerciseId) GROUP BY w.day ORDER BY w.day""")
    fun volumePerDay(from: Long, to: Long, planId: Long?, exerciseId: Long?): Flow<List<DayValue>>
}
