package com.omnilog.app.ui.nav

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.omnilog.app.R
import com.omnilog.app.domain.Meal
import com.omnilog.app.ui.ai.AiMealScreen
import com.omnilog.app.ui.analytics.AnalyticsScreen
import com.omnilog.app.ui.calendar.CalendarScreen
import com.omnilog.app.ui.day.DayScreen
import com.omnilog.app.ui.food.AddFoodScreen
import com.omnilog.app.ui.onboarding.GoalsScreen
import com.omnilog.app.ui.onboarding.OnboardingScreen
import com.omnilog.app.ui.options.OptionsScreen
import com.omnilog.app.ui.options.PlanEditorScreen
import com.omnilog.app.ui.options.PlansScreen
import com.omnilog.app.ui.workout.WorkoutScreen
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable data object DayKey : NavKey
@Serializable data object CalendarKey : NavKey
@Serializable data object AnalyticsKey : NavKey
@Serializable data object OptionsKey : NavKey
@Serializable data class AddFoodKey(val day: Long, val meal: Meal) : NavKey
/** Without a [meal] the person picks one when saving. */
@Serializable data class AiMealKey(val day: Long, val meal: Meal? = null, val fromText: Boolean = false) : NavKey
@Serializable data class WorkoutKey(val id: Long) : NavKey
@Serializable data object GoalsKey : NavKey
@Serializable data object PlansKey : NavKey
@Serializable data class PlanEditorKey(val id: Long?) : NavKey

private enum class Tab(val key: NavKey, val icon: ImageVector, @param:StringRes val label: Int) {
    DAY(DayKey, Icons.Rounded.Today, R.string.tab_day),
    CALENDAR(CalendarKey, Icons.Rounded.CalendarMonth, R.string.tab_calendar),
    ANALYTICS(AnalyticsKey, Icons.Rounded.Insights, R.string.tab_analytics),
    OPTIONS(OptionsKey, Icons.Rounded.Tune, R.string.tab_options),
}

@Composable
fun AppRoot(onboarded: Boolean) {
    if (!onboarded) {
        OnboardingScreen()
        return
    }
    // The day screen is always the root. The other tabs sit on top of it, so "back" leads to the day.
    val backStack = rememberNavBackStack(DayKey)
    var selectedDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var aiSavedTo by rememberSaveable { mutableStateOf<Meal?>(null) }
    val current = backStack.lastOrNull()
    val currentTab = Tab.entries.firstOrNull { it.key == current }

    fun back() { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }
    fun open(key: NavKey) { if (backStack.last() != key) backStack.add(key) }
    fun openTab(key: NavKey) {
        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        if (key != DayKey) backStack.add(key)
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val inner = if (currentTab != null) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier
        Box(Modifier.weight(1f).then(inner)) {
            NavDisplay(
                backStack = backStack,
                onBack = ::back,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider {
                    entry<DayKey> {
                        DayScreen(
                            day = LocalDate.ofEpochDay(selectedDay),
                            onDayChange = { selectedDay = it.toEpochDay() },
                            onOpenCalendar = { openTab(CalendarKey) },
                            onAddFood = { day, meal -> open(AddFoodKey(day.toEpochDay(), meal)) },
                            onAiMeal = { day, fromText -> open(AiMealKey(day.toEpochDay(), fromText = fromText)) },
                            onOpenWorkout = { open(WorkoutKey(it)) },
                            onCreatePlan = { open(PlanEditorKey(null)) },
                        )
                    }
                    entry<CalendarKey> {
                        CalendarScreen(onOpenDay = { selectedDay = it.toEpochDay(); openTab(DayKey) })
                    }
                    entry<AnalyticsKey> { AnalyticsScreen() }
                    entry<OptionsKey> {
                        OptionsScreen(onOpenGoals = { open(GoalsKey) }, onOpenPlans = { open(PlansKey) })
                    }
                    entry<AddFoodKey> { key ->
                        AddFoodScreen(
                            LocalDate.ofEpochDay(key.day), key.meal, aiSavedTo, { aiSavedTo = null }, onBack = ::back,
                            onAiMeal = { meal, fromText -> open(AiMealKey(key.day, meal, fromText)) },
                        )
                    }
                    entry<AiMealKey> { key ->
                        AiMealScreen(
                            LocalDate.ofEpochDay(key.day), key.meal, key.fromText, onBack = ::back,
                            // With a meal it was opened from the adding screen, which then confirms the save.
                            onSaved = { back(); if (key.meal != null) aiSavedTo = it },
                            onOpenOptions = { openTab(OptionsKey) },
                        )
                    }
                    entry<WorkoutKey> { key -> WorkoutScreen(key.id, onBack = ::back, onOpenOptions = { openTab(OptionsKey) }) }
                    entry<GoalsKey> { GoalsScreen(onBack = ::back) }
                    entry<PlansKey> { PlansScreen(onBack = ::back, onEdit = { open(PlanEditorKey(it)) }) }
                    entry<PlanEditorKey> { key -> PlanEditorScreen(key.id, onBack = ::back) }
                },
            )
        }
        AnimatedVisibility(currentTab != null, enter = expandVertically(), exit = shrinkVertically()) {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = tab == currentTab, onClick = { openTab(tab.key) },
                        icon = { Icon(tab.icon, null) }, label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        }
    }
}
