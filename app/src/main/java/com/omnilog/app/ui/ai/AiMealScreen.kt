package com.omnilog.app.ui.ai

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.omnilog.app.R
import com.omnilog.app.data.remote.AnalysisError
import com.omnilog.app.data.remote.MealEstimate
import com.omnilog.app.domain.Meal
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.BackButton
import com.omnilog.app.ui.components.CameraPreview
import com.omnilog.app.ui.components.MacroSummary
import com.omnilog.app.ui.components.NumberField
import com.omnilog.app.ui.components.icon
import com.omnilog.app.ui.components.label
import com.omnilog.app.ui.day.NutritionFields
import com.omnilog.app.ui.food.MealPicker
import java.time.LocalDate

/** Estimates a meal from a photo or, with [fromText], from a description in words. */
@Composable
fun AiMealScreen(
    day: LocalDate, initialMeal: Meal?, fromText: Boolean, onBack: () -> Unit, onSaved: (Meal) -> Unit, onOpenOptions: () -> Unit,
    viewModel: AiMealViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val hasKey by viewModel.hasKey.collectAsStateWithLifecycle()
    var meal by rememberSaveable { mutableStateOf(initialMeal) }
    fun back() { if (!viewModel.back()) onBack() }
    BackHandler(onBack = ::back)
    val title = stringResource(if (fromText) R.string.ai_text else R.string.ai_photo)

    when {
        hasKey == null -> Box(Modifier.fillMaxSize())
        hasKey == false -> MissingKey(title, onBack, onOpenOptions)
        !fromText && ui.photo == null -> CameraStage(ui.photoFailed, viewModel, onBack)
        else -> Scaffold(
            topBar = {
                TopAppBar(
                    title = { meal?.let { m -> MealPicker(m) { meal = it } } ?: Text(title) },
                    navigationIcon = { BackButton(::back) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { padding ->
            Column(
                Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                ui.photo?.let {
                    Image(
                        it.asImageBitmap(), stringResource(R.string.meal_photo),
                        Modifier.fillMaxWidth().heightIn(max = if (ui.items == null) 320.dp else 180.dp).clip(MaterialTheme.shapes.large),
                        // Before sending, show all of it, so a tall screenshot of a label can be checked.
                        contentScale = if (ui.items == null) ContentScale.Fit else ContentScale.Crop,
                    )
                }
                if (ui.items == null) InputStage(ui, fromText, viewModel)
                else ReviewStage(ui, viewModel, meal) { target -> viewModel.save(day, target) { onSaved(target) } }
            }
        }
    }
}

@Composable
private fun CameraStage(photoFailed: Boolean, viewModel: AiMealViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var busy by remember { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(viewModel::chosen) }
    val onDark = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White)

    fun shoot() {
        if (busy) return
        busy = true
        capture.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) { busy = false; viewModel.captured(image) }
                override fun onError(exception: ImageCaptureException) { busy = false; viewModel.captureFailed() }
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPreview(capture, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), Arrangement.SpaceBetween) {
            IconButton(onClose, colors = onDark) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text(
                    stringResource(if (photoFailed) R.string.photo_failed else R.string.photo_hint),
                    Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    Color.White, textAlign = TextAlign.Center,
                )
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    IconButton(
                        { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        Modifier.size(52.dp), colors = onDark,
                    ) { Icon(Icons.Rounded.PhotoLibrary, stringResource(R.string.choose_photo)) }
                    val label = stringResource(R.string.take_photo)
                    Box(
                        Modifier.size(80.dp).border(4.dp, Color.White, CircleShape).padding(9.dp).clip(CircleShape)
                            .background(if (busy) Color.Gray else Color.White)
                            .clickable(enabled = !busy, role = Role.Button, onClick = ::shoot)
                            .semantics { contentDescription = label },
                    )
                    Box(Modifier.size(52.dp))
                }
            }
        }
    }
}

@get:StringRes
val AnalysisError.message: Int
    get() = when (this) {
        AnalysisError.INVALID_KEY -> R.string.ai_invalid_key
        AnalysisError.RATE_LIMITED -> R.string.ai_rate_limited
        AnalysisError.OFFLINE -> R.string.ai_offline
        AnalysisError.DECLINED -> R.string.ai_declined
        AnalysisError.FAILED -> R.string.ai_failed
    }

@Composable
private fun InputStage(ui: AiUi, fromText: Boolean, viewModel: AiMealViewModel) {
    if (fromText) DescriptionField(ui, viewModel::setDetails)
    else {
        Column {
            NumberField(ui.eaten, viewModel::setEaten, stringResource(R.string.amount_eaten), Modifier.fillMaxWidth(), "g")
            Text(
                stringResource(R.string.amount_eaten_hint), Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            ui.details, viewModel::setDetails, Modifier.fillMaxWidth(), enabled = !ui.analyzing,
            label = { Text(stringResource(R.string.details)) }, placeholder = { Text(stringResource(R.string.details_hint)) },
            minLines = 3, shape = MaterialTheme.shapes.medium,
        )
    }
    val problem = when {
        ui.noFood -> if (fromText) R.string.ai_no_food_text else R.string.ai_no_food
        else -> ui.error?.message
    }
    problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    Button(viewModel::analyze, Modifier.fillMaxWidth().height(56.dp), enabled = ui.canAnalyze) {
        if (ui.analyzing) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.analyzing), Modifier.padding(start = 12.dp))
        } else {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp))
            Text(stringResource(R.string.analyze), Modifier.padding(start = 10.dp))
        }
    }
    Text(
        stringResource(if (fromText) R.string.ai_privacy_text else R.string.ai_privacy), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun DescriptionField(ui: AiUi, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    // Ready to type at once, but without covering a problem or an earlier text with the keyboard.
    LaunchedEffect(Unit) { if (ui.details.isEmpty()) focus.requestFocus() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.describe_meal), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            ui.details, onChange, Modifier.fillMaxWidth().focusRequester(focus), enabled = !ui.analyzing,
            placeholder = { Text(stringResource(R.string.describe_meal_example)) }, minLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = MaterialTheme.shapes.medium,
        )
        Text(
            stringResource(R.string.describe_meal_hint), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReviewStage(ui: AiUi, viewModel: AiMealViewModel, meal: Meal?, onSave: (Meal) -> Unit) {
    val items = ui.items.orEmpty()
    AppCard(Modifier.fillMaxWidth()) {
        MacroSummary(ui.total)
        val confidence = when (ui.confidence) {
            MealEstimate.Confidence.HIGH -> R.string.confidence_high
            MealEstimate.Confidence.MEDIUM -> R.string.confidence_medium
            else -> R.string.confidence_low
        }
        Text(
            listOf(stringResource(confidence), ui.note).filter { it.isNotBlank() }.joinToString(" "),
            Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ui.amountMissing) {
            Text(
                stringResource(R.string.label_amount_missing), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            )
        }
    }
    items.forEachIndexed { i, item ->
        AppCard(Modifier.fillMaxWidth()) {
            NutritionFields(item.form, item.base) { viewModel.change(i, it) }
            IconButton({ viewModel.remove(i) }, Modifier.align(Alignment.End)) {
                Icon(Icons.Rounded.Delete, stringResource(R.string.remove_item, item.form.name))
            }
        }
    }
    if (meal == null) MealButtons(ui.canSave, onSave)
    else Button({ onSave(meal) }, Modifier.fillMaxWidth().height(56.dp), enabled = ui.canSave) {
        Text(stringResource(R.string.add_to_diary))
    }
}

/** One button per meal. Tapping it saves right away. */
@Composable
private fun MealButtons(enabled: Boolean, onPick: (Meal) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.add_to_which_meal), style = MaterialTheme.typography.titleMedium)
        Meal.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { meal ->
                    val name = stringResource(meal.label)
                    val description = stringResource(R.string.add_to, name)
                    Button(
                        { onPick(meal) }, Modifier.weight(1f).height(56.dp).semantics { contentDescription = description },
                        enabled = enabled,
                    ) {
                        Icon(meal.icon, null, Modifier.size(20.dp))
                        Text(name, Modifier.padding(start = 8.dp), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun MissingKey(title: String, onBack: () -> Unit, onOpenOptions: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) }, navigationIcon = { BackButton(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.Key, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.key_needed), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.key_needed_text), textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onOpenOptions) { Text(stringResource(R.string.open_options)) }
        }
    }
}
