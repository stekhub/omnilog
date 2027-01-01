package com.omnilog.app.data.repo

import com.omnilog.app.data.db.SetRow
import com.omnilog.app.data.db.TrainingDao
import com.omnilog.app.data.db.WorkoutEntity
import com.omnilog.app.data.db.WorkoutSetEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class ExerciseRef(val id: Long, val name: String)
data class Plan(val id: Long, val name: String, val exercises: List<ExerciseRef>)
data class ExerciseLog(val exercise: ExerciseRef, val sets: List<SetRow>)

data class Workout(val entity: WorkoutEntity, val exercises: List<ExerciseLog>) {
    val volume get() = exercises.sumOf { log -> log.sets.sumOf { it.reps * it.weightKg } }
    val setCount get() = exercises.sumOf { it.sets.size }
}

@Singleton
class TrainingRepository @Inject constructor(private val dao: TrainingDao) {

    val plans: Flow<List<Plan>> = combine(dao.plans(), dao.planExercises()) { plans, rows ->
        val byPlan = rows.groupBy { it.planId }
        plans.map { p -> Plan(p.id, p.name, byPlan[p.id].orEmpty().map { ExerciseRef(it.exerciseId, it.name) }) }
    }
    val exercises = dao.exercises()

    fun workoutsOf(day: LocalDate): Flow<List<Workout>> =
        combine(dao.workouts(day.toEpochDay()), dao.setsOfDay(day.toEpochDay()), plans) { workouts, sets, plans ->
            workouts.map { w -> assemble(w, sets.filter { it.workoutId == w.id }, plans) }
        }

    fun workout(id: Long): Flow<Workout?> =
        combine(dao.workout(id), dao.setsOfWorkout(id), plans) { w, sets, plans -> w?.let { assemble(it, sets, plans) } }

    /** The plan's exercises in plan order, followed by logged exercises that have since left the plan. */
    private fun assemble(workout: WorkoutEntity, sets: List<SetRow>, plans: List<Plan>): Workout {
        val planned = plans.firstOrNull { it.id == workout.planId }?.exercises.orEmpty()
        val logged = sets.map { ExerciseRef(it.exerciseId, it.exerciseName) }
        val byExercise = sets.groupBy { it.exerciseId }
        return Workout(
            workout,
            (planned + logged).distinctBy { it.id }.map { ExerciseLog(it, byExercise[it.id].orEmpty()) },
        )
    }

    suspend fun savePlan(id: Long?, name: String, exercises: List<String>) =
        dao.savePlan(id, name.trim(), exercises.map { it.trim() }.filter { it.isNotEmpty() }, System.currentTimeMillis())
    suspend fun deletePlan(id: Long) = dao.deletePlan(id)

    /** Creates a training that starts with the sets of the previous one. */
    suspend fun start(planId: Long, day: LocalDate) = dao.startWorkout(planId, day.toEpochDay(), System.currentTimeMillis())
    /** Creates a training on [day] with the sets and notes of an earlier one. */
    suspend fun copy(id: Long, day: LocalDate) = dao.copyWorkout(id, day.toEpochDay(), System.currentTimeMillis())
    fun latestTrainingDay(upTo: LocalDate) = dao.latestTrainingDay(upTo.toEpochDay())
    suspend fun deleteWorkout(id: Long) = dao.deleteWorkout(id)

    suspend fun addSet(workoutId: Long, exerciseId: Long, reps: Int, weightKg: Double) = dao.insertSets(
        listOf(
            WorkoutSetEntity(
                workoutId = workoutId, exerciseId = exerciseId, position = dao.nextPosition(workoutId),
                reps = reps, weightKg = weightKg,
            ),
        ),
    )
    suspend fun updateSet(id: Long, reps: Int, weightKg: Double) = dao.updateSet(id, reps, weightKg)
    suspend fun deleteSet(id: Long) = dao.deleteSet(id)

    suspend fun updateNote(id: Long, note: String) = dao.updateNote(id, note)
    suspend fun setBurned(id: Long, kcal: Int, note: String) = dao.updateBurned(id, kcal, note)
    suspend fun removeBurned(id: Long) = dao.updateBurned(id, null, "")

    /** Days with training. The value is the estimated energy burned, null without an estimate. */
    fun trainingDays(from: LocalDate, to: LocalDate): Flow<Map<Long, Int?>> =
        dao.trainingDays(from.toEpochDay(), to.toEpochDay()).map { days -> days.associate { it.day to it.burned } }
    fun volumePerDay(from: LocalDate, to: LocalDate, planId: Long?, exerciseId: Long?) =
        dao.volumePerDay(from.toEpochDay(), to.toEpochDay(), planId, exerciseId)
}
