package com.omnilog.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.omnilog.app.R
import com.omnilog.app.data.db.ProfileEntity
import com.omnilog.app.data.repo.FoodRepository
import com.omnilog.app.data.repo.ProfileRepository
import com.omnilog.app.data.repo.TrainingRepository
import com.omnilog.app.data.steps.StepRepository
import com.omnilog.app.domain.CalorieCalculator
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.GaugeRing
import com.omnilog.app.ui.components.ProgressLine
import com.omnilog.app.ui.components.compact
import com.omnilog.app.ui.components.full
import com.omnilog.app.ui.components.grouped
import com.omnilog.app.ui.theme.metrics
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import javax.inject.Inject

data class MonthUi(
    val kcal: Map<Long, Double> = emptyMap(), val steps: Map<Long, Double> = emptyMap(), val gym: Map<Long, Int?> = emptyMap(),
    val profile: ProfileEntity? = null,
) {
    val stepGoal get() = profile?.stepGoal
    fun kcalGoal(day: Long) = profile?.kcalGoal(trainingDay = day in gym, burned = gym[day])
}

@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val foods: FoodRepository, private val steps: StepRepository,
    private val trainings: TrainingRepository, private val profiles: ProfileRepository,
) : ViewModel() {
    private val months = mutableMapOf<YearMonth, StateFlow<MonthUi>>()

    fun month(month: YearMonth): StateFlow<MonthUi> = months.getOrPut(month) {
        val from = month.atDay(1)
        val to = month.atEndOfMonth()
        combine(
            foods.macrosPerDay(from, to), steps.stepsPerDay(from, to), trainings.trainingDays(from, to), profiles.profile,
        ) { food, steps, gym, profile ->
            MonthUi(
                food.associate { it.day to it.kcal }, steps.associate { it.day to it.value }, gym, profile,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonthUi())
    }
}

private val FIRST_MONTH: YearMonth = YearMonth.of(2000, 1)

@Composable
fun CalendarScreen(onOpenDay: (LocalDate) -> Unit, viewModel: CalendarViewModel = hiltViewModel()) {
    val today = LocalDate.now()
    val count = ChronoUnit.MONTHS.between(FIRST_MONTH, YearMonth.from(today)).toInt() + 1
    val pager = rememberPagerState(count - 1) { count }
    val scope = rememberCoroutineScope()
    val shown = FIRST_MONTH.plusMonths(pager.currentPage.toLong())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(shown.format(DateTimeFormatter.ofPattern("LLLL yyyy")), style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = pager.currentPage > 0) {
                        Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.previous_month))
                    }
                    IconButton(
                        { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = pager.currentPage < count - 1,
                    ) { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.next_month)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        HorizontalPager(pager, Modifier.fillMaxSize().padding(padding), verticalAlignment = Alignment.Top, key = { it }) { page ->
            val month = FIRST_MONTH.plusMonths(page.toLong())
            val ui by viewModel.month(month).collectAsStateWithLifecycle()
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                MonthGrid(month) { date, modifier -> DayCell(date, today, ui, modifier, onOpenDay) }
                Legend()
                MonthSummary(ui)
            }
        }
    }
}

/** Weekday names and one [cell] per day, in the week layout of the phone's region. */
@Composable
fun MonthGrid(month: YearMonth, cell: @Composable (LocalDate, Modifier) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val firstDayOfWeek = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weekdays = remember(firstDayOfWeek) { (0L..6L).map { firstDayOfWeek.plus(it) } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            weekdays.forEach { d: DayOfWeek ->
                Text(
                    d.getDisplayName(TextStyle.SHORT_STANDALONE, locale), Modifier.weight(1f).padding(vertical = 6.dp),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val offset = Math.floorMod(month.atDay(1).dayOfWeek.value - firstDayOfWeek.value, 7)
        val cells = List(offset) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0..6) {
                    val date = week.getOrNull(i)
                    if (date == null) Box(Modifier.weight(1f)) else cell(date, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, today: LocalDate, ui: MonthUi, modifier: Modifier, onOpenDay: (LocalDate) -> Unit) {
    val key = date.toEpochDay()
    val kcal = ui.kcal[key]
    val steps = ui.steps[key]
    val gym = key in ui.gym
    val future = date.isAfter(today)
    val colors = MaterialTheme.metrics
    val shape = MaterialTheme.shapes.small
    val goal = ui.kcalGoal(key)
    val over = if (kcal != null && goal != null) CalorieCalculator.isOverGoal(kcal, goal) else null
    val background = if (future) Color.Transparent else dayColor(over)
    val description = listOfNotNull(
        date.full(), kcal?.let { stringResource(R.string.kcal_value, it.grouped()) },
        over?.let { stringResource(if (it) R.string.over_goal else R.string.within_goal) },
        steps?.let { count ->
            ui.stepGoal?.let { stringResource(R.string.steps_of_goal, count.grouped(), it.grouped()) }
                ?: stringResource(R.string.steps_value, count.grouped())
        },
        stringResource(R.string.gym_day).takeIf { gym },
    ).joinToString()

    Column(
        modifier.heightIn(min = 88.dp).clip(shape)
            .background(background)
            .then(if (date == today) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(enabled = !future) { onOpenDay(date) }
            .alpha(if (future) 0.4f else 1f)
            .clearAndSetSemantics { contentDescription = description }
            .padding(vertical = 5.dp),
        Arrangement.spacedBy(1.dp), Alignment.CenterHorizontally,
    ) {
        if (kcal != null && goal != null) {
            GaugeRing((kcal / goal).toFloat(), colors.calories, Modifier.size(30.dp), 3.dp, 360f) { DayNumber(date) }
        } else {
            Box(Modifier.size(30.dp), Alignment.Center) { DayNumber(date) }
        }
        CellValue(kcal?.grouped(), colors.calories)
        CellValue(steps?.compact(), colors.steps)
        val stepGoal = ui.stepGoal
        Box(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 2.dp).height(4.dp)) {
            if (steps != null && stepGoal != null) ProgressLine((steps / stepGoal).toFloat(), colors.steps, height = 4.dp)
        }
        Box(Modifier.size(14.dp)) {
            if (gym) Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(14.dp), tint = colors.training)
        }
    }
}

/** Green for a day within its calorie goal, red for one [over] it, neutral without any food logged. */
@Composable
private fun dayColor(over: Boolean?): Color {
    val neutral = MaterialTheme.colorScheme.surfaceContainerLow
    val tint = when (over) {
        null -> return neutral
        true -> MaterialTheme.metrics.over
        false -> MaterialTheme.metrics.calories
    }
    return tint.copy(alpha = 0.22f).compositeOver(neutral)
}

@Composable
private fun DayNumber(date: LocalDate) = Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge)

@Composable
private fun CellValue(text: String?, color: Color) {
    Row(Modifier.heightIn(min = 13.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
        if (text != null) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(color))
            Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun Legend() {
    val colors = MaterialTheme.metrics
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        LegendItem(stringResource(R.string.calories)) { Box(Modifier.size(8.dp).clip(CircleShape).background(colors.calories)) }
        LegendItem(stringResource(R.string.steps)) { Box(Modifier.size(8.dp).clip(CircleShape).background(colors.steps)) }
        LegendItem(stringResource(R.string.gym_day)) {
            Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(14.dp), tint = colors.training)
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        LegendItem(stringResource(R.string.within_goal)) { DaySwatch(over = false) }
        LegendItem(stringResource(R.string.over_goal)) { DaySwatch(over = true) }
    }
}

@Composable
private fun DaySwatch(over: Boolean) = Box(Modifier.size(14.dp).clip(MaterialTheme.shapes.extraSmall).background(dayColor(over)))

@Composable
private fun LegendItem(label: String, mark: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        mark()
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MonthSummary(ui: MonthUi) {
    val none = stringResource(R.string.no_value)
    AppCard(Modifier.fillMaxWidth()) {
        Row {
            SummaryItem(ui.kcal.values.averageOrNull()?.grouped() ?: none, stringResource(R.string.avg_kcal), Modifier.weight(1f))
            SummaryItem(ui.steps.values.averageOrNull()?.grouped() ?: none, stringResource(R.string.avg_steps), Modifier.weight(1f))
            SummaryItem(ui.gym.size.toString(), stringResource(R.string.gym_days), Modifier.weight(1f))
        }
    }
}

private fun Collection<Double>.averageOrNull() = if (isEmpty()) null else average()

@Composable
private fun SummaryItem(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
