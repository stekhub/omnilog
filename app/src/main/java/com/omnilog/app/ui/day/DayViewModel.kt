package com.omnilog.app.ui.day

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnilog.app.data.db.FoodEntryEntity
import com.omnilog.app.data.db.ProfileEntity
import com.omnilog.app.data.repo.FoodRepository
import com.omnilog.app.data.repo.ProfileRepository
import com.omnilog.app.data.repo.TrainingRepository
import com.omnilog.app.data.repo.Workout
import com.omnilog.app.data.steps.StepRepository
import com.omnilog.app.data.steps.StepService
import com.omnilog.app.domain.Macros
import com.omnilog.app.domain.Meal
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlin.time.Duration

val FoodEntryEntity.macros get() = Macros(kcal, protein, carbs, fat)

/** [weightDay] tells whether [weightKg] was measured on this day or carried over from an earlier one. */
data class DayUi(
    val profile: ProfileEntity, val entries: List<FoodEntryEntity>, val steps: Long,
    val weightKg: Double?, val weightDay: LocalDate?, val workouts: List<Workout>,
) {
    val total = entries.fold(Macros()) { sum, e -> sum + e.macros }
    /** A day counts as a training day as soon as a training is logged on it. */
    val trainingDay = workouts.isNotEmpty()
    /** Estimated energy of the day's trainings, null without an estimate. */
    val burned = workouts.mapNotNull { it.entity.burnedKcal }.takeIf { it.isNotEmpty() }?.sum()
    val targets = profile.targets(trainingDay, burned)
    val byMeal: Map<Meal, List<FoodEntryEntity>> = entries.groupBy { it.meal }
}

@HiltViewModel
class DayViewModel @Inject constructor(
    private val profiles: ProfileRepository,
    private val foods: FoodRepository,
    private val trainings: TrainingRepository,
    private val steps: StepRepository,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {

    private val days = mutableMapOf<LocalDate, StateFlow<DayUi?>>()
    val plans = trainings.plans.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val hasStepSensor get() = steps.hasSensor
    fun hasStepPermission() = steps.hasPermission()

    fun day(date: LocalDate): StateFlow<DayUi?> = days.getOrPut(date) {
        combine(
            profiles.profile.filterNotNull(), foods.entries(date), steps.steps(date), profiles.latestWeight(date),
            trainings.workoutsOf(date),
        ) { profile, entries, steps, weight, workouts ->
            DayUi(profile, entries, steps, weight?.weightKg, weight?.day?.let(LocalDate::ofEpochDay), workouts)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    /** Live step count while the screen is visible. */
    suspend fun trackSteps() = steps.track(Duration.ZERO)
    fun startStepService() = StepService.start(context)

    fun update(entry: FoodEntryEntity) = launch { foods.update(entry) }
    fun delete(entry: FoodEntryEntity) = launch { foods.delete(entry) }
    fun restore(entry: FoodEntryEntity) = launch { foods.restore(entry) }
    fun saveWeight(day: LocalDate, kg: Double) = launch { profiles.saveWeight(day, kg) }
    fun deleteWeight(day: LocalDate) = launch { profiles.deleteWeight(day) }
    fun startWorkout(planId: Long, day: LocalDate, onStarted: (Long) -> Unit) =
        launch { onStarted(trainings.start(planId, day)) }

    fun copyTraining(id: Long, day: LocalDate, onStarted: (Long) -> Unit) = launch { onStarted(trainings.copy(id, day)) }

    /** Null if there is no training to copy yet. */
    fun latestTrainingDay(upTo: LocalDate) = trainings.latestTrainingDay(upTo).map { it?.let(LocalDate::ofEpochDay) }
    fun trainingDays(month: YearMonth) = trainings.trainingDays(month.atDay(1), month.atEndOfMonth())
    fun workoutsOf(day: LocalDate) = trainings.workoutsOf(day)

    private fun launch(block: suspend () -> Unit) { viewModelScope.launch { block() } }
}
