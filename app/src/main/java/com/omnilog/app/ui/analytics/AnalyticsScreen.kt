package com.omnilog.app.ui.analytics

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.TableRows
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.omnilog.app.R
import com.omnilog.app.data.repo.FoodRepository
import com.omnilog.app.data.repo.ProfileRepository
import com.omnilog.app.data.repo.TrainingRepository
import com.omnilog.app.data.steps.StepRepository
import com.omnilog.app.domain.Aggregate
import com.omnilog.app.domain.Bucket
import com.omnilog.app.domain.BucketSize
import com.omnilog.app.domain.Buckets
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.ChartPoint
import com.omnilog.app.ui.components.ChartStyle
import com.omnilog.app.ui.components.EmptyHint
import com.omnilog.app.ui.components.IconBadge
import com.omnilog.app.ui.components.TimeChart
import com.omnilog.app.ui.components.grouped
import com.omnilog.app.ui.components.kilos
import com.omnilog.app.ui.theme.metrics
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject

enum class Range(@param:StringRes val label: Int, val days: Long?) {
    MONTH(R.string.range_30, 30), QUARTER(R.string.range_90, 90), YEAR(R.string.range_year, 365), ALL(R.string.range_all, null)
}

sealed interface VolumeScope {
    data object Overall : VolumeScope
    data class Plan(val id: Long, val name: String) : VolumeScope
    data class Exercise(val id: Long, val name: String) : VolumeScope
}

/**
 * [average] is per logged day, [total] over the whole range. [goals] holds the average goal of each bucket's logged days,
 * for values whose goal depends on the day.
 */
data class Series(
    val buckets: List<Bucket>, val size: BucketSize, val average: Double, val total: Double, val change: Double,
    val goals: List<Double?>? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    private val foods: FoodRepository, private val steps: StepRepository, private val profiles: ProfileRepository,
    private val trainings: TrainingRepository,
) : ViewModel() {
    private val _range = MutableStateFlow(Range.MONTH)
    val range = _range.asStateFlow()
    private val _scope = MutableStateFlow<VolumeScope>(VolumeScope.Overall)
    val scope = _scope.asStateFlow()

    val profile = profiles.profile.state()
    val plans = trainings.plans.map { list -> list.map { VolumeScope.Plan(it.id, it.name) } }.state()
    val exercises = trainings.exercises.map { list -> list.map { VolumeScope.Exercise(it.id, it.name) } }.state()

    val calories = _range.flatMapLatest { range ->
        load(range, Aggregate.AVERAGE, { a, b ->
            combine(profiles.profile, trainings.gymDays(a, b)) { profile, gym ->
                val training = gym.toSet()
                profile?.let { { day: Long -> it.kcalGoal(day in training).toDouble() } }
            }
        }) { a, b -> foods.macrosPerDay(a, b).map { l -> l.associate { it.day to it.kcal } } }
    }.state()
    val weight = series(Aggregate.AVERAGE) { a, b -> profiles.weightPerDay(a, b).map { l -> l.associate { it.day to it.value } } }
    val stepSeries = series(Aggregate.AVERAGE) { a, b -> steps.stepsPerDay(a, b).map { l -> l.associate { it.day to it.value } } }
    val volume = combine(_range, _scope, ::Pair).flatMapLatest { (range, scope) ->
        load(range, Aggregate.SUM) { a, b ->
            trainings.volumePerDay(a, b, (scope as? VolumeScope.Plan)?.id, (scope as? VolumeScope.Exercise)?.id)
                .map { l -> l.associate { it.day to it.value } }
        }
    }.state()

    fun setRange(range: Range) { _range.value = range }
    fun setScope(scope: VolumeScope) { _scope.value = scope }

    private fun series(aggregate: Aggregate, source: (LocalDate, LocalDate) -> Flow<Map<Long, Double>>) =
        _range.flatMapLatest { load(it, aggregate, source = source) }.state()

    /** [goalOf] gives the goal of a day, for goals that are not the same every day. */
    private fun load(
        range: Range, aggregate: Aggregate, goalOf: (LocalDate, LocalDate) -> Flow<((Long) -> Double)?> = { _, _ -> flowOf(null) },
        source: (LocalDate, LocalDate) -> Flow<Map<Long, Double>>,
    ): Flow<Series?> {
        val to = LocalDate.now()
        val from = range.days?.let { to.minusDays(it - 1) } ?: LocalDate.of(2000, 1, 1)
        return combine(source(from, to), goalOf(from, to)) { values, goal ->
            if (values.isEmpty()) return@combine null
            val start = if (range.days == null) LocalDate.ofEpochDay(values.keys.min()) else from
            val size = Buckets.sizeFor(start, to)
            val ordered = values.toSortedMap().values
            fun buckets(of: Map<Long, Double>) =
                Buckets.of(of, start, to, size, aggregate, WeekFields.of(Locale.getDefault()).firstDayOfWeek)
            Series(
                buckets(values), size, values.values.average(), values.values.sum(), ordered.last() - ordered.first(),
                goal?.let { of -> buckets(values.mapValues { of(it.key) }).map { it.value } },
            )
        }
    }

    private fun <T> Flow<T>.state() = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun AnalyticsScreen(viewModel: AnalyticsViewModel = hiltViewModel()) {
    val range by viewModel.range.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val calories by viewModel.calories.collectAsStateWithLifecycle()
    val weight by viewModel.weight.collectAsStateWithLifecycle()
    val steps by viewModel.stepSeries.collectAsStateWithLifecycle()
    val volume by viewModel.volume.collectAsStateWithLifecycle()
    val colors = MaterialTheme.metrics

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_analytics), style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Range.entries.forEach {
                        FilterChip(it == range, { viewModel.setRange(it) }, { Text(stringResource(it.label)) })
                    }
                }
            }
            item {
                val unit = stringResource(R.string.kcal)
                ChartCard(
                    stringResource(R.string.calories), Icons.Rounded.LocalFireDepartment, colors.calories, calories, ChartStyle.BARS,
                    { "${it.grouped()} $unit" }, { stringResource(R.string.avg_per_day) }, { it.average },
                    goals = calories?.goals,
                    goalLabel = profile?.let {
                        if (it.kcalGoal == it.trainingKcalGoal) stringResource(R.string.goal_label, it.kcalGoal.grouped())
                        else stringResource(R.string.goal_label_training, it.kcalGoal.grouped(), it.trainingKcalGoal.grouped())
                    },
                )
            }
            item {
                ChartCard(
                    stringResource(R.string.bodyweight), Icons.Rounded.MonitorWeight, colors.weight, weight, ChartStyle.LINE,
                    { "${it.kilos()} kg" },
                    { s -> stringResource(R.string.weight_change, (if (s.change > 0) "+" else "") + s.change.kilos()) },
                    { s -> s.buckets.last { it.value != null }.value!! },
                )
            }
            item {
                ChartCard(
                    stringResource(R.string.steps), Icons.AutoMirrored.Rounded.DirectionsWalk, colors.steps, steps, ChartStyle.BARS,
                    { it.grouped() }, { stringResource(R.string.avg_per_day) }, { it.average },
                    goals = profile?.let { p -> steps?.buckets?.map { p.stepGoal.toDouble() } },
                    goalLabel = profile?.let { stringResource(R.string.goal_label, it.stepGoal.grouped()) },
                )
            }
            item {
                ChartCard(
                    stringResource(R.string.training_volume), Icons.Rounded.FitnessCenter, colors.training, volume, ChartStyle.BARS,
                    { "${it.grouped()} kg" }, { stringResource(R.string.total_in_range) }, { it.total },
                    filter = { ScopePicker(viewModel) },
                )
            }
        }
    }
}

@Composable
private fun ScopePicker(viewModel: AnalyticsViewModel) {
    val scope by viewModel.scope.collectAsStateWithLifecycle()
    val plans by viewModel.plans.collectAsStateWithLifecycle()
    val exercises by viewModel.exercises.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val overall = stringResource(R.string.overall)
    val label = when (val s = scope) {
        VolumeScope.Overall -> overall
        is VolumeScope.Plan -> s.name
        is VolumeScope.Exercise -> s.name
    }
    Box {
        FilterChip(scope != VolumeScope.Overall, { open = true }, { Text(label, maxLines = 1) }, trailingIcon = {
            Icon(Icons.Rounded.ArrowDropDown, stringResource(R.string.change_scope))
        })
        DropdownMenu(open, { open = false }) {
            fun pick(s: VolumeScope) { viewModel.setScope(s); open = false }
            DropdownMenuItem({ Text(overall) }, { pick(VolumeScope.Overall) })
            if (!plans.isNullOrEmpty()) MenuHeader(stringResource(R.string.plans))
            plans?.forEach { DropdownMenuItem({ Text(it.name) }, { pick(it) }) }
            if (!exercises.isNullOrEmpty()) MenuHeader(stringResource(R.string.exercises))
            exercises?.forEach { DropdownMenuItem({ Text(it.name) }, { pick(it) }) }
        }
    }
}

@Composable
private fun MenuHeader(text: String) {
    HorizontalDivider()
    Text(
        text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
private fun ChartCard(
    title: String, icon: ImageVector, color: Color, series: Series?, style: ChartStyle, format: (Double) -> String,
    caption: @Composable (Series) -> String, headline: (Series) -> Double, goals: List<Double?>? = null,
    goalLabel: String? = null, filter: (@Composable () -> Unit)? = null,
) {
    var asTable by rememberSaveable { mutableStateOf(false) }
    AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp, 14.dp, 16.dp, 16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            IconBadge(icon, color, size = 36.dp)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (series != null) IconButton({ asTable = !asTable }) {
                Icon(
                    if (asTable) Icons.AutoMirrored.Rounded.ShowChart else Icons.Rounded.TableRows,
                    stringResource(if (asTable) R.string.show_chart else R.string.show_table),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        filter?.invoke()
        if (series == null) {
            EmptyHint(stringResource(R.string.no_data))
            return@AppCard
        }
        var selected by remember(series) { mutableStateOf<Int?>(null) }
        val points = remember(series, goals) { series.toPoints(goals) }
        val point = selected?.let { points[it] }
        // Differing goals cannot all be named in the chart, so the selected one is named here.
        val pointLabel = point?.goal?.takeIf { goal -> points.any { it.goal != null && it.goal != goal } }
            ?.let { "${point.label} · ${stringResource(R.string.goal_label, it.grouped())}" } ?: point?.label
        Column(Modifier.padding(top = 8.dp)) {
            Text(
                if (point == null) format(headline(series)) else point.value?.let(format) ?: stringResource(R.string.no_value),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                pointLabel ?: caption(series), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (asTable) {
            Column(Modifier.heightIn(max = 190.dp).verticalScroll(rememberScrollState())) {
                points.asReversed().filter { it.value != null }.forEach {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween) {
                        Text(it.label, style = MaterialTheme.typography.bodyMedium)
                        Text(format(it.value!!), style = MaterialTheme.typography.bodyMedium)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        } else {
            TimeChart(
                points, style, color, selected, { selected = it },
                stringResource(R.string.chart_description, title, format(headline(series))), goalLabel = goalLabel,
            )
            val note = when (series.size) {
                BucketSize.DAY -> null
                BucketSize.WEEK -> if (style == ChartStyle.BARS && goals == null) R.string.sum_per_week else R.string.avg_per_week
                BucketSize.MONTH -> if (style == ChartStyle.BARS && goals == null) R.string.sum_per_month else R.string.avg_per_month
            }
            note?.let {
                Text(
                    stringResource(it), Modifier.padding(top = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

private fun Series.toPoints(goals: List<Double?>?): List<ChartPoint> {
    val dayMonth = DateTimeFormatter.ofPattern("d MMM")
    val month = DateTimeFormatter.ofPattern("MMM yyyy")
    val every = ((buckets.size + 3) / 4).coerceAtLeast(1)
    return buckets.mapIndexed { i, b ->
        val label = when (size) {
            BucketSize.DAY -> b.start.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
            BucketSize.WEEK -> "${b.start.format(dayMonth)} – ${b.end.format(dayMonth)}"
            BucketSize.MONTH -> b.start.format(month)
        }
        val axis = b.start.format(if (size == BucketSize.MONTH) DateTimeFormatter.ofPattern("MMM yy") else dayMonth)
        // Counted from the end, so the latest period is always named.
        ChartPoint(label, axis.takeIf { (buckets.lastIndex - i) % every == 0 }, b.value, goals?.getOrNull(i))
    }
}
