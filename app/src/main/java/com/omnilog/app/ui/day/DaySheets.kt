package com.omnilog.app.ui.day

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.omnilog.app.R
import com.omnilog.app.data.db.FoodEntryEntity
import com.omnilog.app.data.repo.Plan
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.EmptyHint
import com.omnilog.app.ui.components.NumberField
import com.omnilog.app.ui.components.forInput
import com.omnilog.app.ui.components.toNumber

@Composable
fun FormSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            content()
        }
    }
}

@Composable
fun SheetButtons(saveLabel: String, canSave: Boolean, onSave: () -> Unit, onDelete: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        onDelete?.let {
            TextButton(it) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        }
        Button(onSave, Modifier.weight(1f).height(52.dp), enabled = canSave) { Text(saveLabel) }
    }
}

/** Editable name, amount and nutrition values. Changing the amount scales the values from [base]. */
data class NutritionForm(
    val name: String, val amount: String, val kcal: String, val protein: String, val carbs: String, val fat: String,
) {
    val valid get() = name.isNotBlank() && kcal.toNumber() != null

    fun withAmount(text: String, base: NutritionForm): NutritionForm {
        val before = base.amount.toNumber()?.takeIf { it > 0 }
        val factor = text.toNumber()?.takeIf { it > 0 }?.let { a -> before?.let { a / it } } ?: return copy(amount = text)
        fun scale(v: String, decimals: Int) = v.toNumber()?.let { (it * factor).forInput(decimals) } ?: v
        return copy(
            amount = text, kcal = scale(base.kcal, 0), protein = scale(base.protein, 1), carbs = scale(base.carbs, 1),
            fat = scale(base.fat, 1),
        )
    }
}

@Composable
fun NutritionFields(form: NutritionForm, base: NutritionForm, onChange: (NutritionForm) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            form.name, { onChange(form.copy(name = it)) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.name)) }, singleLine = true, shape = MaterialTheme.shapes.medium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                form.amount, { onChange(form.withAmount(it, base)) }, stringResource(R.string.amount), Modifier.weight(1f), "g",
            )
            NumberField(
                form.kcal, { onChange(form.copy(kcal = it)) }, stringResource(R.string.calories), Modifier.weight(1f),
                stringResource(R.string.kcal),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(form.protein, { onChange(form.copy(protein = it)) }, stringResource(R.string.protein), Modifier.weight(1f), "g")
            NumberField(form.carbs, { onChange(form.copy(carbs = it)) }, stringResource(R.string.carbs), Modifier.weight(1f), "g")
            NumberField(
                form.fat, { onChange(form.copy(fat = it)) }, stringResource(R.string.fat), Modifier.weight(1f), "g",
                imeAction = ImeAction.Done,
            )
        }
    }
}

@Composable
fun EntrySheet(entry: FoodEntryEntity, onDismiss: () -> Unit, onSave: (FoodEntryEntity) -> Unit, onDelete: () -> Unit) {
    val base = remember(entry) {
        NutritionForm(
            entry.name, entry.amountG?.forInput().orEmpty(), entry.kcal.forInput(0), entry.protein.forInput(),
            entry.carbs.forInput(), entry.fat.forInput(),
        )
    }
    var form by remember(entry) { mutableStateOf(base) }
    FormSheet(stringResource(R.string.edit_entry), onDismiss) {
        NutritionFields(form, base) { form = it }
        SheetButtons(
            stringResource(R.string.save), form.valid, onDelete = onDelete,
            onSave = {
                if (form == base) onDismiss() else onSave(
                    entry.copy(
                        name = form.name.trim(), amountG = form.amount.toNumber()?.takeIf { it > 0 }, kcal = form.kcal.toNumber() ?: 0.0,
                        protein = form.protein.toNumber() ?: 0.0, carbs = form.carbs.toNumber() ?: 0.0,
                        fat = form.fat.toNumber() ?: 0.0,
                    ),
                )
            },
        )
    }
}

@Composable
fun WeightSheet(
    initial: Double?, measuredToday: Boolean, onDismiss: () -> Unit, onSave: (Double) -> Unit, onDelete: () -> Unit,
) {
    var text by remember { mutableStateOf(initial?.forInput(2).orEmpty()) }
    val value = text.toNumber()?.takeIf { it in 30.0..350.0 }
    FormSheet(stringResource(R.string.bodyweight), onDismiss) {
        NumberField(
            text, { text = it }, stringResource(R.string.weight), Modifier.fillMaxWidth(), "kg", imeAction = ImeAction.Done,
            onDone = { value?.let(onSave) },
        )
        SheetButtons(
            stringResource(R.string.save), value != null, onSave = { value?.let(onSave) },
            onDelete = onDelete.takeIf { measuredToday },
        )
    }
}

@Composable
fun PlanSheet(
    plans: List<Plan>, onDismiss: () -> Unit, onPick: (Long) -> Unit, onCreate: () -> Unit, onCopy: (() -> Unit)?,
) {
    FormSheet(stringResource(R.string.choose_plan), onDismiss) {
        onCopy?.let {
            FilledTonalButton(it, Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Rounded.CalendarMonth, null)
                Text(stringResource(R.string.copy_previous_training), Modifier.padding(start = 10.dp))
            }
        }
        if (plans.isEmpty()) EmptyHint(stringResource(R.string.no_plans))
        plans.forEach { plan ->
            AppCard(Modifier.fillMaxWidth(), { onPick(plan.id) }, container = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(plan.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    plan.exercises.joinToString { it.name }, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TextButton(onCreate, Modifier.fillMaxWidth()) { Text(stringResource(R.string.new_plan)) }
    }
}
