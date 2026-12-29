package com.omnilog.app.ui.onboarding

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.omnilog.app.R
import com.omnilog.app.data.db.ProfileEntity
import com.omnilog.app.domain.ActivityLevel
import com.omnilog.app.domain.CalorieCalculator
import com.omnilog.app.domain.Sex
import com.omnilog.app.domain.Targets
import com.omnilog.app.domain.WeightGoal
import com.omnilog.app.ui.components.NumberField
import com.omnilog.app.ui.components.forInput
import com.omnilog.app.ui.components.toNumber
import java.time.LocalDate

/** Raw text of the profile fields, shared by the first-run setup and the options. */
data class ProfileForm(
    val height: String = "", val weight: String = "", val age: String = "", val sex: Sex? = null,
    val activity: ActivityLevel = ActivityLevel.LIGHT, val goal: WeightGoal = WeightGoal.MAINTAIN,
    val kcal: String = "", val protein: String = "", val carbs: String = "", val fat: String = "",
    val steps: String = "10000", val trainingKcal: String = "",
) {
    private val heightCm get() = height.toNumber()?.takeIf { it in 100.0..250.0 }
    val weightKg get() = weight.toNumber()?.takeIf { it in 30.0..350.0 }
    private val ageYears get() = age.toIntOrNull()?.takeIf { it in 14..110 }

    val heightInvalid get() = height.isNotEmpty() && heightCm == null
    val weightInvalid get() = weight.isNotEmpty() && weightKg == null
    val ageInvalid get() = age.isNotEmpty() && ageYears == null
    val bodyValid get() = heightCm != null && weightKg != null && ageYears != null && sex != null
    val goalsValid get() = listOf(kcal, trainingKcal).all { (it.toIntOrNull() ?: 0) in KCAL } && (steps.toIntOrNull() ?: 0) in 500..100_000 &&
        listOf(protein, carbs, fat).all { it.toIntOrNull() != null }

    fun proposal(): Targets? =
        if (bodyValid) CalorieCalculator.propose(weightKg!!, heightCm!!, ageYears!!, sex!!, activity, goal) else null

    fun with(t: Targets) = copy(
        kcal = t.kcal.toString(), protein = t.proteinG.toString(), carbs = t.carbsG.toString(), fat = t.fatG.toString(),
    )

    /** The proposal is an average over the week, so it is the starting point for both kinds of days. */
    fun withProposal(t: Targets) = with(t).copy(trainingKcal = t.kcal.toString())

    /** Null while the input is incomplete or both kinds of days are the same. */
    val trainingCarbs: Int? get() {
        val rest = Targets(kcal.toIntOrNull() ?: return null, 0, carbs.toIntOrNull() ?: return null, 0)
        val training = trainingKcal.toIntOrNull()?.takeIf { it in KCAL && it != rest.kcal } ?: return null
        return CalorieCalculator.onTrainingDay(rest, training).carbsG
    }

    /** Changing the calories re-splits the macros. They can still be edited afterwards. */
    fun withKcal(text: String): ProfileForm {
        val value = text.toIntOrNull()?.takeIf { it in KCAL }
        val kg = weightKg
        return if (value == null || kg == null) copy(kcal = text)
        else with(CalorieCalculator.macrosFor(value, kg, goal)).copy(kcal = text)
    }

    fun toEntity() = ProfileEntity(
        heightCm = heightCm!!, birthYear = LocalDate.now().year - ageYears!!, sex = sex!!, activity = activity, goal = goal,
        kcalGoal = kcal.toInt(), proteinGoal = protein.toInt(), carbsGoal = carbs.toInt(), fatGoal = fat.toInt(),
        stepGoal = steps.toInt(), trainingKcalGoal = trainingKcal.toInt(),
    )

    companion object {
        private val KCAL = 800..8000

        fun of(p: ProfileEntity, weightKg: Double?) = ProfileForm(
            height = p.heightCm.forInput(), weight = weightKg?.forInput(2).orEmpty(),
            age = (LocalDate.now().year - p.birthYear).toString(), sex = p.sex, activity = p.activity, goal = p.goal,
            kcal = p.kcalGoal.toString(), protein = p.proteinGoal.toString(), carbs = p.carbsGoal.toString(),
            fat = p.fatGoal.toString(), steps = p.stepGoal.toString(),
            trainingKcal = p.trainingKcalGoal.toString(),
        )
    }
}

@get:StringRes
private val ActivityLevel.title get() = when (this) {
    ActivityLevel.SEDENTARY -> R.string.activity_sedentary
    ActivityLevel.LIGHT -> R.string.activity_light
    ActivityLevel.MODERATE -> R.string.activity_moderate
    ActivityLevel.HIGH -> R.string.activity_high
}

@get:StringRes
private val ActivityLevel.detail get() = when (this) {
    ActivityLevel.SEDENTARY -> R.string.activity_sedentary_detail
    ActivityLevel.LIGHT -> R.string.activity_light_detail
    ActivityLevel.MODERATE -> R.string.activity_moderate_detail
    ActivityLevel.HIGH -> R.string.activity_high_detail
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = value == selected, onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size), icon = {},
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
fun BodyFields(form: ProfileForm, onChange: (ProfileForm) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(form.height, { onChange(form.copy(height = it)) }, stringResource(R.string.height), Modifier.weight(1f), "cm")
            NumberField(form.weight, { onChange(form.copy(weight = it)) }, stringResource(R.string.weight), Modifier.weight(1f), "kg")
        }
        NumberField(
            form.age, { onChange(form.copy(age = it)) }, stringResource(R.string.age), Modifier.fillMaxWidth(),
            stringResource(R.string.years), decimal = false, imeAction = ImeAction.Done,
        )
        val problem = when {
            form.heightInvalid -> R.string.height_range
            form.weightInvalid -> R.string.weight_range
            form.ageInvalid -> R.string.age_range
            else -> null
        }
        problem?.let {
            Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Segmented(
            listOf(Sex.FEMALE to stringResource(R.string.female), Sex.MALE to stringResource(R.string.male)),
            form.sex, { onChange(form.copy(sex = it)) },
        )
        Text(
            stringResource(R.string.sex_reason), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun GoalFields(form: ProfileForm, onChange: (ProfileForm) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Segmented(
            listOf(
                WeightGoal.LOSE to stringResource(R.string.goal_lose),
                WeightGoal.MAINTAIN to stringResource(R.string.goal_maintain),
                WeightGoal.GAIN to stringResource(R.string.goal_gain),
            ),
            form.goal, { onChange(form.copy(goal = it)) },
        )
        Text(stringResource(R.string.activity), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
            ActivityLevel.entries.forEach { level ->
                val selected = level == form.activity
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { onChange(form.copy(activity = level)) },
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(level.title), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(level.detail), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        RadioButton(selected, null)
                    }
                }
            }
        }
    }
}

@Composable
fun TargetFields(form: ProfileForm, onChange: (ProfileForm) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.calorie_goal), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val unit = stringResource(R.string.kcal)
            NumberField(form.kcal, { onChange(form.withKcal(it)) }, stringResource(R.string.rest_days), Modifier.weight(1f), unit, false)
            NumberField(
                form.trainingKcal, { onChange(form.copy(trainingKcal = it)) }, stringResource(R.string.training_days),
                Modifier.weight(1f), unit, false,
            )
        }
        Hint(stringResource(R.string.training_day_help))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(form.protein, { onChange(form.copy(protein = it)) }, stringResource(R.string.protein), Modifier.weight(1f), "g", false)
            NumberField(form.carbs, { onChange(form.copy(carbs = it)) }, stringResource(R.string.carbs), Modifier.weight(1f), "g", false)
            NumberField(form.fat, { onChange(form.copy(fat = it)) }, stringResource(R.string.fat), Modifier.weight(1f), "g", false)
        }
        form.trainingCarbs?.let { Hint(stringResource(R.string.training_day_carbs, it)) }
        val proposal = form.proposal()
        if (proposal != null && listOf(form.kcal, form.trainingKcal).any { it != proposal.kcal.toString() }) {
            TextButton({ onChange(form.withProposal(proposal)) }) { Text(stringResource(R.string.use_proposal, proposal.kcal)) }
        }
        NumberField(
            form.steps, { onChange(form.copy(steps = it)) }, stringResource(R.string.step_goal), Modifier.fillMaxWidth(),
            stringResource(R.string.steps_per_day), decimal = false, imeAction = ImeAction.Done,
        )
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
