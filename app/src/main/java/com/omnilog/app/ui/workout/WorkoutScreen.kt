package com.omnilog.app.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnilog.app.data.db.SetRow
import com.omnilog.app.data.remote.AnalysisError
import com.omnilog.app.data.remote.AnalysisException
import com.omnilog.app.data.remote.Body
import com.omnilog.app.data.remote.TrainingAnalyzer
import com.omnilog.app.data.repo.ExerciseLog
import com.omnilog.app.data.repo.ProfileRepository
import com.omnilog.app.data.repo.TrainingRepository
import com.omnilog.app.data.repo.Workout
import com.omnilog.app.data.settings.SettingsRepository
import com.omnilog.app.R
import com.omnilog.app.ui.ai.message
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.BackButton
import com.omnilog.app.ui.components.EmptyHint
import com.omnilog.app.ui.components.filterNumber
import com.omnilog.app.ui.components.forInput
import com.omnilog.app.ui.components.full
import com.omnilog.app.ui.components.grouped
import com.omnilog.app.ui.components.toNumber
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class BurnUi(val running: Boolean = false, val error: AnalysisError? = null, val nothingFound: Boolean = false)
data class DayGoal(val rest: Int, val burned: Int)

@HiltViewModel(assistedFactory = WorkoutViewModel.Factory::class)
class WorkoutViewModel @AssistedInject constructor(
    @Assisted private val id: Long, private val trainings: TrainingRepository, private val profiles: ProfileRepository,
    private val settings: SettingsRepository, private val analyzer: TrainingAnalyzer,
) : ViewModel() {
    @AssistedFactory interface Factory { fun create(id: Long): WorkoutViewModel }

    val workout = trainings.workout(id).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val hasKey = settings.hasClaudeKey.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _burn = MutableStateFlow(BurnUi())
    val burn = _burn.asStateFlow()

    /** Rest day goal and energy burned on the day of this training, which can have other trainings too. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val dayGoal = trainings.workout(id).filterNotNull().map { LocalDate.ofEpochDay(it.entity.day) }.distinctUntilChanged()
        .flatMapLatest { day ->
            combine(profiles.profile.filterNotNull(), trainings.trainingDays(day, day)) { profile, days ->
                days[day.toEpochDay()]?.let { DayGoal(profile.kcalGoal, it) }
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setNote(note: String) = launch { trainings.updateNote(id, note) }
    fun removeBurned() = launch { trainings.removeBurned(id) }

    /** Saves the result right away. It counts towards the day's goal until it is removed. */
    fun estimate(note: String) {
        if (_burn.value.running) return
        viewModelScope.launch {
            _burn.value = BurnUi(running = true)
            _burn.value = try {
                val workout = workout.value ?: throw AnalysisException(AnalysisError.FAILED)
                val key = settings.claudeKey() ?: throw AnalysisException(AnalysisError.INVALID_KEY)
                val day = LocalDate.ofEpochDay(workout.entity.day)
                val profile = profiles.profile.filterNotNull().first()
                val body = Body(
                    profile.sex, day.year - profile.birthYear, profile.heightCm, profiles.latestWeight(day).first()?.weightKg,
                )
                val estimate = analyzer.estimate(key, settings.model.first(), workout, note, body)
                if (estimate.kcal > 0) trainings.setBurned(id, estimate.kcal, estimate.note)
                BurnUi(nothingFound = estimate.kcal == 0)
            } catch (e: AnalysisException) {
                BurnUi(error = e.error)
            }
        }
    }

    fun addSet(log: ExerciseLog) = launch {
        val last = log.sets.lastOrNull()
        trainings.addSet(id, log.exercise.id, last?.reps ?: 10, last?.weightKg ?: 0.0)
    }
    fun update(set: SetRow, reps: Int, kg: Double) = launch { trainings.updateSet(set.id, reps, kg) }
    fun delete(set: SetRow) = launch { trainings.deleteSet(set.id) }
    fun deleteWorkout(onDeleted: () -> Unit) = launch { trainings.deleteWorkout(id); onDeleted() }

    private fun launch(block: suspend () -> Unit) { viewModelScope.launch { block() } }
}

@Composable
fun WorkoutScreen(
    id: Long, onBack: () -> Unit, onOpenOptions: () -> Unit,
    viewModel: WorkoutViewModel = hiltViewModel<WorkoutViewModel, WorkoutViewModel.Factory> { it.create(id) },
) {
    val state by viewModel.workout.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val workout = state ?: return

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(workout.entity.planName, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        Text(
                            listOf(
                                LocalDate.ofEpochDay(workout.entity.day).full(),
                                stringResource(R.string.volume_value, workout.volume.grouped()),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton({ confirmDelete = true }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete_training)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).imePadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (workout.exercises.isEmpty()) item { EmptyHint(stringResource(R.string.no_exercises)) }
            items(workout.exercises, key = { it.exercise.id }) { ExerciseCard(it, viewModel) }
            item(key = "burned") { NotesAndBurned(workout, viewModel, onOpenOptions) }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_training_question)) },
        text = { Text(stringResource(R.string.delete_training_text)) },
        confirmButton = {
            TextButton({ confirmDelete = false; viewModel.deleteWorkout(onBack) }) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun NotesAndBurned(workout: Workout, viewModel: WorkoutViewModel, onOpenOptions: () -> Unit) {
    val burn by viewModel.burn.collectAsStateWithLifecycle()
    val hasKey by viewModel.hasKey.collectAsStateWithLifecycle()
    val goal by viewModel.dayGoal.collectAsStateWithLifecycle()
    var note by rememberSaveable { mutableStateOf(workout.entity.note) }
    val kcal = workout.entity.burnedKcal
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall

    AppCard(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            note, { note = it; viewModel.setNote(it) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.training_notes)) },
            placeholder = { Text(stringResource(R.string.training_notes_hint)) }, minLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = MaterialTheme.shapes.medium,
        )
        Text(stringResource(R.string.burned_title), Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleMedium)
        if (kcal == null) {
            Text(stringResource(R.string.burned_text), Modifier.padding(top = 4.dp), muted, style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(stringResource(R.string.kcal_value, kcal.grouped()), style = MaterialTheme.typography.headlineMedium)
            goal?.let {
                Text(
                    stringResource(R.string.burned_goal, it.rest.grouped(), it.burned.grouped(), (it.rest + it.burned).grouped()),
                    Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (workout.entity.burnedNote.isNotBlank()) {
                Text(workout.entity.burnedNote, Modifier.padding(top = 6.dp), muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        val problem = if (burn.nothingFound) R.string.burned_none else burn.error?.message
        problem?.let { Text(stringResource(it), Modifier.padding(top = 10.dp), MaterialTheme.colorScheme.error) }
        if (hasKey == false) {
            Text(stringResource(R.string.burned_needs_key), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(onOpenOptions, Modifier.fillMaxWidth().padding(top = 10.dp).height(48.dp)) {
                Text(stringResource(R.string.open_options))
            }
        } else {
            FilledTonalButton(
                { viewModel.estimate(note) }, Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp),
                enabled = !burn.running && (workout.exercises.isNotEmpty() || note.isNotBlank()),
            ) {
                if (burn.running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                Text(
                    stringResource(
                        when {
                            burn.running -> R.string.analyzing
                            kcal == null -> R.string.burned_estimate
                            else -> R.string.burned_again
                        },
                    ),
                    Modifier.padding(start = 10.dp),
                )
            }
        }
        if (kcal != null) TextButton(viewModel::removeBurned, Modifier.fillMaxWidth(), enabled = !burn.running) {
            Text(stringResource(R.string.burned_remove), color = MaterialTheme.colorScheme.error)
        } else if (hasKey == true) {
            Text(stringResource(R.string.burned_privacy), Modifier.padding(top = 10.dp), muted, style = small)
        }
    }
}

@Composable
private fun ExerciseCard(log: ExerciseLog, viewModel: WorkoutViewModel) {
    AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp)) {
        Text(log.exercise.name, style = MaterialTheme.typography.titleMedium)
        log.sets.forEachIndexed { i, set ->
            androidx.compose.runtime.key(set.id) {
                SetEditor(i + 1, set, onChange = { reps, kg -> viewModel.update(set, reps, kg) }) { viewModel.delete(set) }
            }
        }
        TextButton({ viewModel.addSet(log) }) {
            Icon(Icons.Rounded.Add, null)
            Text(stringResource(R.string.add_set), Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun SetEditor(number: Int, set: SetRow, onChange: (Int, Double) -> Unit, onDelete: () -> Unit) {
    var reps by remember { mutableStateOf(set.reps.toString()) }
    var weight by remember { mutableStateOf(set.weightKg.forInput(2)) }
    // Valid input is saved as it is typed. Unfinished input keeps the last valid value.
    LaunchedEffect(reps, weight) {
        val r = reps.toIntOrNull() ?: return@LaunchedEffect
        val w = weight.toNumber() ?: return@LaunchedEffect
        if (r != set.reps || w != set.weightKg) onChange(r, w)
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(number.toString(), Modifier.width(20.dp), muted, style = MaterialTheme.typography.titleMedium)
        CellField(reps, { reps = it.filterNumber(false).take(4) }, stringResource(R.string.reps_of_set, number), false, Modifier.weight(1f))
        Text("×", color = muted)
        CellField(weight, { weight = it.filterNumber(true) }, stringResource(R.string.weight_of_set, number), true, Modifier.weight(1.3f))
        Text("kg", color = muted)
        IconButton(onDelete) { Icon(Icons.Rounded.Close, stringResource(R.string.delete_set, number), tint = muted) }
    }
}

/** Compact number cell that selects its content on focus, so typing replaces the old value. */
@Composable
private fun CellField(text: String, onChange: (String) -> Unit, label: String, decimal: Boolean, modifier: Modifier) {
    var field by remember { mutableStateOf(TextFieldValue(text)) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused) { if (focused) field = field.copy(selection = TextRange(0, field.text.length)) }
    BasicTextField(
        value = field,
        onValueChange = {
            val clean = it.text.filterNumber(decimal)
            field = if (clean == it.text) it else it.copy(text = clean)
            onChange(clean)
        },
        modifier = modifier.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(
            color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Next,
        ),
        decorationBox = { inner ->
            androidx.compose.foundation.layout.Box(
                Modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                Alignment.Center,
            ) { inner() }
        },
    )
}
