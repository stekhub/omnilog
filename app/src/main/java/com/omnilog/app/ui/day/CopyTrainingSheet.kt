package com.omnilog.app.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.omnilog.app.R
import com.omnilog.app.data.repo.Workout
import com.omnilog.app.ui.calendar.MonthGrid
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.full
import com.omnilog.app.ui.components.short
import com.omnilog.app.ui.theme.metrics
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Pick a day with training in a calendar, look at what was done, and copy it. Starts with the [latest] training. */
@Composable
fun CopyTrainingSheet(
    latest: LocalDate, trainingDays: (YearMonth) -> Flow<Map<Long, Int?>>, workoutsOf: (LocalDate) -> Flow<List<Workout>>,
    onDismiss: () -> Unit, onCopy: (Long) -> Unit,
) {
    var month by remember { mutableStateOf(YearMonth.from(latest)) }
    var picked by remember { mutableStateOf(latest) }
    val days by remember(month) { trainingDays(month) }.collectAsStateWithLifecycle(emptyMap())
    val workouts by remember(picked) { workoutsOf(picked) }.collectAsStateWithLifecycle(emptyList())

    FormSheet(stringResource(R.string.copy_training), onDismiss) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ month = month.minusMonths(1) }) { Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.previous_month)) }
                Text(
                    month.format(DateTimeFormatter.ofPattern("LLLL yyyy")), Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton({ month = month.plusMonths(1) }, enabled = month < YearMonth.now()) {
                    Icon(Icons.Rounded.ChevronRight, stringResource(R.string.next_month))
                }
            }
            MonthGrid(month) { date, modifier ->
                DayCell(date, date.toEpochDay() in days, date == picked, modifier) { picked = date }
            }
        }
        Text(picked.full(), style = MaterialTheme.typography.titleMedium)
        workouts.forEach { WorkoutPreview(it) { onCopy(it.entity.id) } }
    }
}

@Composable
private fun DayCell(date: LocalDate, trained: Boolean, picked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = MaterialTheme.metrics.training
    val shape = MaterialTheme.shapes.small
    val description = if (trained) "${date.full()}, ${stringResource(R.string.gym_day)}" else date.full()
    Box(
        modifier.height(44.dp).clip(shape)
            .background(if (trained) color.copy(alpha = 0.2f) else Color.Transparent)
            .then(if (picked) Modifier.border(2.dp, color, shape) else Modifier)
            .clickable(enabled = trained, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description; selected = picked },
        Alignment.Center,
    ) {
        Text(
            date.dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge,
            color = if (trained) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
        )
    }
}

@Composable
private fun WorkoutPreview(workout: Workout, onCopy: () -> Unit) {
    AppCard(Modifier.fillMaxWidth(), container = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(workout.entity.planName, style = MaterialTheme.typography.titleMedium)
            val logged = workout.exercises.filter { it.sets.isNotEmpty() }
            if (logged.isEmpty()) Detail(stringResource(R.string.no_sets_yet))
            logged.forEach { log ->
                Column {
                    Text(log.exercise.name, style = MaterialTheme.typography.bodyMedium)
                    Detail(log.sets.joinToString { "${it.reps} × ${it.weightKg.short(2)}" } + " kg")
                }
            }
            workout.entity.note.trim().takeIf { it.isNotEmpty() }?.let { Detail(it) }
            Button(onCopy, Modifier.fillMaxWidth().padding(top = 4.dp).height(48.dp)) {
                Icon(Icons.Rounded.ContentCopy, null)
                Text(stringResource(R.string.copy_this_training), Modifier.padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun Detail(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
