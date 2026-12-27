package com.omnilog.app.ui.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.omnilog.app.R
import com.omnilog.app.data.repo.TrainingRepository
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.BackButton
import com.omnilog.app.ui.components.EmptyHint
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlansViewModel @Inject constructor(trainings: TrainingRepository) : ViewModel() {
    val plans = trainings.plans.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

@Composable
fun PlansScreen(onBack: () -> Unit, onEdit: (Long?) -> Unit, viewModel: PlansViewModel = hiltViewModel()) {
    val plans by viewModel.plans.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.training_plans)) }, navigationIcon = { BackButton(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.new_plan)) }, icon = { Icon(Icons.Rounded.Add, stringResource(R.string.new_plan)) }, onClick = { onEdit(null) },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (plans?.isEmpty() == true) item { EmptyHint(stringResource(R.string.no_plans)) }
            items(plans.orEmpty(), key = { it.id }) { plan ->
                AppCard(Modifier.fillMaxWidth(), { onEdit(plan.id) }) {
                    Text(plan.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        plan.exercises.joinToString { it.name }.ifEmpty { stringResource(R.string.no_exercises_yet) },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

data class PlanForm(val name: String = "", val exercises: List<String> = emptyList(), val saving: Boolean = false)

@HiltViewModel(assistedFactory = PlanEditorViewModel.Factory::class)
class PlanEditorViewModel @AssistedInject constructor(
    @Assisted private val id: Long?, private val trainings: TrainingRepository,
) : ViewModel() {
    @AssistedFactory interface Factory { fun create(id: Long?): PlanEditorViewModel }

    private val _form = MutableStateFlow(PlanForm())
    val form = _form.asStateFlow()
    val known = trainings.exercises.map { list -> list.map { it.name } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        if (id != null) viewModelScope.launch {
            trainings.plans.first().firstOrNull { it.id == id }?.let { p ->
                _form.value = PlanForm(p.name, p.exercises.map { it.name })
            }
        }
    }

    fun setName(name: String) = _form.update { it.copy(name = name) }

    fun add(exercise: String) {
        val name = exercise.trim()
        if (name.isEmpty()) return
        _form.update { f -> if (f.exercises.any { it.equals(name, true) }) f else f.copy(exercises = f.exercises + name) }
    }
    fun remove(index: Int) = _form.update { f -> f.copy(exercises = f.exercises.filterIndexed { i, _ -> i != index }) }
    fun move(index: Int, by: Int) = _form.update { f ->
        val target = index + by
        if (target !in f.exercises.indices) f
        else f.copy(exercises = f.exercises.toMutableList().apply { add(target, removeAt(index)) })
    }

    fun save(pending: String, onSaved: () -> Unit) {
        if (_form.value.saving) return
        add(pending) // Text still in the field counts too.
        _form.update { it.copy(saving = true) }
        viewModelScope.launch {
            trainings.savePlan(id, _form.value.name, _form.value.exercises)
            onSaved()
        }
    }

    fun delete(onDeleted: () -> Unit) {
        if (id != null) viewModelScope.launch { trainings.deletePlan(id); onDeleted() }
    }
}

@Composable
fun PlanEditorScreen(
    id: Long?, onBack: () -> Unit,
    viewModel: PlanEditorViewModel = hiltViewModel<PlanEditorViewModel, PlanEditorViewModel.Factory> { it.create(id) },
) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    val known by viewModel.known.collectAsStateWithLifecycle()
    var exercise by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    fun addExercise(name: String) { viewModel.add(name); exercise = "" }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (id == null) R.string.new_plan else R.string.edit_plan)) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (id != null) IconButton({ confirmDelete = true }) {
                        Icon(Icons.Rounded.Delete, stringResource(R.string.delete_plan))
                    }
                    TextButton(
                        { viewModel.save(exercise, onBack) },
                        enabled = form.name.isNotBlank() && (form.exercises.isNotEmpty() || exercise.isNotBlank()) && !form.saving,
                    ) { Text(stringResource(R.string.save)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                form.name, viewModel::setName, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.plan_name)) },
                singleLine = true, shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
            Text(stringResource(R.string.exercises), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            form.exercises.forEachIndexed { i, name ->
                AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 18.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        IconButton({ viewModel.move(i, -1) }, enabled = i > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.move_up, name))
                        }
                        IconButton({ viewModel.move(i, 1) }, enabled = i < form.exercises.lastIndex) {
                            Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.move_down, name))
                        }
                        IconButton({ viewModel.remove(i) }) { Icon(Icons.Rounded.Close, stringResource(R.string.remove_item, name)) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                OutlinedTextField(
                    exercise, { exercise = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.exercise_name)) },
                    singleLine = true, shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addExercise(exercise) }),
                )
                FilledTonalIconButton({ addExercise(exercise) }, enabled = exercise.isNotBlank()) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.add_exercise))
                }
            }
            val suggestions = known.filter { k ->
                k.contains(exercise.trim(), ignoreCase = true) && form.exercises.none { it.equals(k, true) }
            }.take(8)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { SuggestionChip({ addExercise(it) }, { Text(it) }) }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false }, title = { Text(stringResource(R.string.delete_plan_question)) },
        text = { Text(stringResource(R.string.delete_plan_text)) },
        confirmButton = {
            TextButton({ confirmDelete = false; viewModel.delete(onBack) }) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
