package com.omnilog.app.ui.day

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.omnilog.app.R
import com.omnilog.app.data.db.FoodEntryEntity
import com.omnilog.app.data.repo.Workout
import com.omnilog.app.domain.Macros
import com.omnilog.app.domain.Meal
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.GaugeRing
import com.omnilog.app.ui.components.IconBadge
import com.omnilog.app.ui.components.ProgressLine
import com.omnilog.app.ui.components.full
import com.omnilog.app.ui.components.grouped
import com.omnilog.app.ui.components.icon
import com.omnilog.app.ui.components.kilos
import com.omnilog.app.ui.components.label
import com.omnilog.app.ui.components.short
import com.omnilog.app.ui.components.title
import com.omnilog.app.ui.theme.metrics
import kotlinx.coroutines.launch
import java.time.LocalDate

private sealed interface Sheet {
    data class Entry(val entry: FoodEntryEntity) : Sheet
    data object Weight : Sheet
    data object PickPlan : Sheet
    data class CopyTraining(val latest: LocalDate) : Sheet
}

@Composable
fun DayScreen(
    day: LocalDate, onDayChange: (LocalDate) -> Unit, onOpenCalendar: () -> Unit,
    onAddFood: (LocalDate, Meal) -> Unit, onAiMeal: (LocalDate, fromText: Boolean) -> Unit,
    onOpenWorkout: (Long) -> Unit, onCreatePlan: () -> Unit, viewModel: DayViewModel = hiltViewModel(),
) {
    var today by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var stepPermission by remember { mutableStateOf(viewModel.hasStepPermission()) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // One page per day, page number = epoch day.
    val pager = rememberPagerState(day.toEpochDay().toInt()) { today.toInt() + 1 }
    val currentDay by rememberUpdatedState(day)
    val changeDay by rememberUpdatedState(onDayChange)

    LifecycleResumeEffect(Unit) {
        val now = LocalDate.now().toEpochDay()
        if (now != today) { // The app was left open over midnight.
            today = now
            changeDay(LocalDate.ofEpochDay(now))
        }
        stepPermission = viewModel.hasStepPermission()
        onPauseOrDispose { }
    }
    LaunchedEffect(day, today) { if (pager.settledPage != day.toEpochDay().toInt()) pager.scrollToPage(day.toEpochDay().toInt()) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            if (page.toLong() != currentDay.toEpochDay() && !pager.isScrollInProgress) changeDay(LocalDate.ofEpochDay(page.toLong()))
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(stepPermission) {
        if (stepPermission) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.trackSteps() }
    }
    val stepsDenied = stringResource(R.string.steps_denied)
    val askForSteps = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        stepPermission = granted
        if (granted) viewModel.startStepService() else scope.launch { snackbar.showSnackbar(stepsDenied) }
    }
    val removed = stringResource(R.string.entry_removed)
    val undo = stringResource(R.string.undo)

    fun remove(entry: FoodEntryEntity) {
        viewModel.delete(entry)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(removed, undo) == SnackbarResult.ActionPerformed) viewModel.restore(entry)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onOpenCalendar).padding(horizontal = 4.dp)) {
                        Text(day.title(), style = MaterialTheme.typography.titleLarge)
                        Text(
                            day.full(), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (day.toEpochDay() != today) {
                        TextButton({ onDayChange(LocalDate.ofEpochDay(today)) }) { Text(stringResource(R.string.today)) }
                    }
                    IconButton({ onDayChange(day.minusDays(1)) }) {
                        Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.previous_day))
                    }
                    IconButton({ onDayChange(day.plusDays(1)) }, enabled = day.toEpochDay() < today) {
                        Icon(Icons.Rounded.ChevronRight, stringResource(R.string.next_day))
                    }
                    IconButton(onOpenCalendar) { Icon(Icons.Rounded.CalendarMonth, stringResource(R.string.open_calendar)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = { AiButtons { fromText -> onAiMeal(day, fromText) } },
        floatingActionButtonPosition = FabPosition.Center, // keeps the + buttons on the right free
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        HorizontalPager(pager, Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), key = { it }) { page ->
            val date = LocalDate.ofEpochDay(page.toLong())
            val state by viewModel.day(date).collectAsStateWithLifecycle()
            state?.let { ui ->
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, padding.calculateBottomPadding() + 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { CalorieCard(ui) }
                    item {
                        Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                            StepsCard(
                                ui, Modifier.weight(1f).fillMaxHeight(), viewModel.hasStepSensor, stepPermission,
                            ) { askForSteps.launch(Manifest.permission.ACTIVITY_RECOGNITION) }
                            WeightCard(ui, date, Modifier.weight(1f).fillMaxHeight()) { sheet = Sheet.Weight }
                        }
                    }
                    items(Meal.entries, key = { it.name }) { meal ->
                        MealCard(
                            meal, ui.byMeal[meal].orEmpty(), onAdd = { onAddFood(date, meal) },
                            onOpen = { sheet = Sheet.Entry(it) },
                        )
                    }
                    item { TrainingCard(ui.workouts, ui.burned, onAdd = { sheet = Sheet.PickPlan }, onOpen = onOpenWorkout) }
                }
            }
        }
    }

    val ui by viewModel.day(day).collectAsStateWithLifecycle()
    val plans by viewModel.plans.collectAsStateWithLifecycle()
    val latestTraining by remember(day) { viewModel.latestTrainingDay(day) }.collectAsStateWithLifecycle(null)
    when (val open = sheet) {
        is Sheet.Entry -> EntrySheet(
            open.entry, onDismiss = { sheet = null }, onSave = { viewModel.update(it); sheet = null },
            onDelete = { sheet = null; remove(open.entry) },
        )
        Sheet.Weight -> WeightSheet(
            initial = ui?.weightKg, measuredToday = ui?.weightDay == day, onDismiss = { sheet = null },
            onSave = { viewModel.saveWeight(day, it); sheet = null },
            onDelete = { viewModel.deleteWeight(day); sheet = null },
        )
        Sheet.PickPlan -> PlanSheet(
            plans.orEmpty(), onDismiss = { sheet = null },
            onPick = { sheet = null; viewModel.startWorkout(it, day, onOpenWorkout) },
            onCreate = { sheet = null; onCreatePlan() },
            onCopy = latestTraining?.let { latest -> { sheet = Sheet.CopyTraining(latest) } },
        )
        is Sheet.CopyTraining -> CopyTrainingSheet(
            open.latest, viewModel::trainingDays, viewModel::workoutsOf, onDismiss = { sheet = null },
            onCopy = { sheet = null; viewModel.copyTraining(it, day, onOpenWorkout) },
        )
        null -> Unit
    }
}

/** One floating pill with both ways to let the AI estimate a meal. */
@Composable
private fun AiButtons(onClick: (fromText: Boolean) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.medium, shadowElevation = 6.dp) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            AiButton(Icons.Rounded.PhotoCamera, stringResource(R.string.ai_photo)) { onClick(false) }
            VerticalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.35f))
            AiButton(Icons.Rounded.AutoAwesome, stringResource(R.string.ai_text)) { onClick(true) }
        }
    }
}

@Composable
private fun AiButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 14.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
private fun CalorieCard(ui: DayUi) {
    val goal = ui.targets.kcal
    val left = goal - ui.total.kcal
    val colors = MaterialTheme.metrics
    val goalLabel = when {
        ui.burned != null -> R.string.goal_training_day
        ui.profile.trainingKcalGoal == ui.profile.kcalGoal -> R.string.goal
        ui.trainingDay -> R.string.goal_training_day
        else -> R.string.goal_rest_day
    }
    AppCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
            GaugeRing((ui.total.kcal / goal).toFloat(), colors.calories, Modifier.size(152.dp)) {
                Amount(
                    kotlin.math.abs(left).grouped(), null, MaterialTheme.typography.displayMedium.copy(fontSize = 40.sp),
                    Modifier.padding(horizontal = 24.dp),
                )
                Text(
                    stringResource(if (left >= 0) R.string.kcal_left else R.string.kcal_over),
                    Modifier.padding(horizontal = 30.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(10.sp, MaterialTheme.typography.bodyMedium.fontSize, 0.5.sp),
                    color = if (left >= 0) MaterialTheme.colorScheme.onSurfaceVariant else colors.over,
                )
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
                CalorieStat(stringResource(R.string.eaten), ui.total.kcal)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                CalorieStat(
                    stringResource(goalLabel), goal,
                    ui.burned?.let { stringResource(R.string.goal_plus_burned, ui.profile.kcalGoal.grouped(), it.grouped()) },
                )
            }
        }
        Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(16.dp)) {
            MacroGauge(stringResource(R.string.protein), ui.total.protein, ui.targets.proteinG, colors.protein, Modifier.weight(1f))
            MacroGauge(stringResource(R.string.carbs), ui.total.carbs, ui.targets.carbsG, colors.carbs, Modifier.weight(1f))
            MacroGauge(stringResource(R.string.fat), ui.total.fat, ui.targets.fatG, colors.fat, Modifier.weight(1f))
        }
    }
}

@Composable
private fun CalorieStat(label: String, kcal: Number, detail: String? = null) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Amount(kcal.grouped(), stringResource(R.string.kcal), MaterialTheme.typography.headlineMedium)
        detail?.let { Caption(it) }
    }
}

@Composable
private fun MacroGauge(label: String, value: Double, goal: Int, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(
            label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val style = MaterialTheme.typography.titleLarge
        // Fixed height, so that the three bars stay level when one of the numbers has to shrink.
        Box(Modifier.height(with(LocalDensity.current) { style.lineHeight.toDp() }), Alignment.CenterStart) {
            Amount(
                value.grouped(), stringResource(R.string.of_grams, goal.grouped()), style, Modifier.wrapContentHeight(unbounded = true),
            )
        }
        Spacer(Modifier.height(6.dp))
        ProgressLine(if (goal > 0) (value / goal).toFloat() else 0f, color)
    }
}

/** A number with a smaller, quieter [unit]. Always one line: it shrinks when the space or a large font leaves no room. */
@Composable
private fun Amount(value: String, unit: String?, style: TextStyle, modifier: Modifier = Modifier) {
    val quiet = SpanStyle(
        MaterialTheme.colorScheme.onSurfaceVariant, 0.58.em, FontWeight.Medium, letterSpacing = 0.em,
    )
    Text(
        buildAnnotatedString {
            append(value)
            if (unit != null) withStyle(quiet) { append(" $unit") }
        },
        modifier, style = style.copy(fontFeatureSettings = "tnum"), maxLines = 1,
        autoSize = TextAutoSize.StepBased(10.sp, style.fontSize, 0.5.sp),
    )
}

@Composable
private fun StepsCard(ui: DayUi, modifier: Modifier, hasSensor: Boolean, hasPermission: Boolean, onEnable: () -> Unit) {
    val color = MaterialTheme.metrics.steps
    AppCard(modifier, padding = PaddingValues(16.dp)) {
        IconBadge(Icons.AutoMirrored.Rounded.DirectionsWalk, color)
        Spacer(Modifier.height(12.dp))
        Text(ui.steps.grouped(), style = MaterialTheme.typography.headlineMedium)
        when {
            !hasSensor -> Caption(stringResource(R.string.no_step_sensor))
            !hasPermission -> TextButton(onEnable, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.enable_steps)) }
            else -> {
                Caption(stringResource(R.string.of_steps, ui.profile.stepGoal.grouped()))
                Spacer(Modifier.height(10.dp))
                ProgressLine(ui.steps.toFloat() / ui.profile.stepGoal, color)
            }
        }
    }
}

@Composable
private fun WeightCard(ui: DayUi, date: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    AppCard(modifier, onClick, PaddingValues(16.dp)) {
        IconBadge(Icons.Rounded.MonitorWeight, MaterialTheme.metrics.weight)
        Spacer(Modifier.height(12.dp))
        Text(
            ui.weightKg?.let { stringResource(R.string.kilograms, it.kilos()) } ?: stringResource(R.string.no_value),
            style = MaterialTheme.typography.headlineMedium, maxLines = 1,
            autoSize = TextAutoSize.StepBased(10.sp, MaterialTheme.typography.headlineMedium.fontSize, 0.5.sp),
        )
        Caption(
            when (ui.weightDay) {
                null -> stringResource(R.string.add_weight)
                date -> stringResource(R.string.bodyweight)
                else -> stringResource(R.string.weight_from, ui.weightDay.full())
            },
        )
    }
}

@Composable
private fun Caption(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun MealCard(meal: Meal, entries: List<FoodEntryEntity>, onAdd: () -> Unit, onOpen: (FoodEntryEntity) -> Unit) {
    val total = entries.fold(Macros()) { sum, e -> sum + e.macros }
    val name = stringResource(meal.label)
    AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(top = 14.dp, bottom = if (entries.isEmpty()) 14.dp else 6.dp)) {
        CardHeader(
            icon = { IconBadge(meal.icon, MaterialTheme.metrics.calories) }, title = name,
            subtitle = if (entries.isEmpty()) stringResource(R.string.nothing_logged)
            else stringResource(R.string.kcal_value, total.kcal.grouped()),
            addLabel = stringResource(R.string.add_to, name), onAdd = onAdd,
        )
        entries.forEachIndexed { i, entry ->
            if (i == 0) Spacer(Modifier.height(8.dp))
            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ListRow(
                title = entry.name,
                subtitle = listOfNotNull(
                    entry.amountG?.let { stringResource(R.string.grams, it.short(0)) },
                    stringResource(R.string.macro_line, entry.protein.short(0), entry.carbs.short(0), entry.fat.short(0)),
                ).joinToString(" · "),
                value = entry.kcal.grouped(), onClick = { onOpen(entry) },
            )
        }
    }
}

@Composable
private fun TrainingCard(workouts: List<Workout>, burned: Int?, onAdd: () -> Unit, onOpen: (Long) -> Unit) {
    AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(top = 14.dp, bottom = if (workouts.isEmpty()) 14.dp else 6.dp)) {
        CardHeader(
            icon = { IconBadge(Icons.Rounded.FitnessCenter, MaterialTheme.metrics.training) },
            title = stringResource(R.string.training),
            subtitle = if (workouts.isEmpty()) stringResource(R.string.no_training)
            else listOfNotNull(
                stringResource(R.string.volume_value, workouts.sumOf { it.volume }.grouped()),
                burned?.let { stringResource(R.string.burned_value, it.grouped()) },
            ).joinToString(" · "),
            addLabel = stringResource(R.string.add_training), onAdd = onAdd,
        )
        workouts.forEachIndexed { i, workout ->
            if (i == 0) Spacer(Modifier.height(8.dp))
            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ListRow(
                title = workout.entity.planName,
                subtitle = workout.exercises.filter { it.sets.isNotEmpty() }.joinToString { it.exercise.name }
                    .ifEmpty { workout.entity.note.trim().ifEmpty { stringResource(R.string.no_sets_yet) } },
                value = pluralStringResource(R.plurals.sets, workout.setCount, workout.setCount),
                onClick = { onOpen(workout.entity.id) },
            )
        }
    }
}

@Composable
private fun CardHeader(icon: @Composable () -> Unit, title: String, subtitle: String, addLabel: String, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Caption(subtitle)
        }
        FilledTonalIconButton(onAdd) { Icon(Icons.Rounded.Add, addLabel) }
    }
}

@Composable
private fun ListRow(title: String, subtitle: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
