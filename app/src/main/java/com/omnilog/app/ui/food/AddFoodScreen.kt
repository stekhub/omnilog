package com.omnilog.app.ui.food

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.omnilog.app.R
import com.omnilog.app.domain.FoodItem
import com.omnilog.app.domain.FoodSource
import com.omnilog.app.domain.Macros
import com.omnilog.app.domain.Meal
import com.omnilog.app.ui.components.BackButton
import com.omnilog.app.ui.components.BarcodeCamera
import com.omnilog.app.ui.components.EmptyHint
import com.omnilog.app.ui.components.MacroSummary
import com.omnilog.app.ui.components.NumberField
import com.omnilog.app.ui.components.SectionTitle
import com.omnilog.app.ui.components.forInput
import com.omnilog.app.ui.components.grouped
import com.omnilog.app.ui.components.label
import com.omnilog.app.ui.components.short
import com.omnilog.app.ui.components.toNumber
import com.omnilog.app.ui.day.FormSheet
import com.omnilog.app.ui.day.NutritionFields
import com.omnilog.app.ui.day.NutritionForm
import com.omnilog.app.ui.day.SheetButtons
import com.omnilog.app.ui.theme.metrics
import java.time.LocalDate
import kotlinx.coroutines.launch

/** Stays open after adding, so several foods can go in one after another. [aiSavedTo] is set when an AI estimate was saved. */
@Composable
fun AddFoodScreen(
    day: LocalDate, initialMeal: Meal, aiSavedTo: Meal?, onAiSavedShown: () -> Unit, onBack: () -> Unit,
    onAiMeal: (Meal, fromText: Boolean) -> Unit, viewModel: AddFoodViewModel = hiltViewModel(),
) {
    var meal by rememberSaveable { mutableStateOf(initialMeal) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var showFavorites by rememberSaveable { mutableStateOf(false) }
    val query by viewModel.query.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val basics by viewModel.basics.collectAsStateWithLifecycle()
    val picked by viewModel.picked.collectAsStateWithLifecycle()
    val scanProblem by viewModel.scanProblem.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    fun showAdded(to: Meal) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(resources.getString(R.string.added_to, resources.getString(to.label)))
        }
    }
    LaunchedEffect(aiSavedTo) {
        if (aiSavedTo != null) {
            showAdded(aiSavedTo)
            onAiSavedShown()
        }
    }

    val problemText = scanProblem?.let {
        stringResource(if (it == ScanProblem.NOT_FOUND) R.string.barcode_not_found else R.string.barcode_failed)
    }
    LaunchedEffect(problemText) {
        if (problemText != null) {
            snackbar.showSnackbar(problemText)
            viewModel.clearScanProblem()
        }
    }

    if (scanning) {
        BackHandler { scanning = false }
        ScannerOverlay(onClose = { scanning = false }) { scanning = false; viewModel.scanned(it) }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { MealPicker(meal) { meal = it } }, navigationIcon = { BackButton(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding()) {
            TextField(
                query, viewModel::setQuery, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(stringResource(R.string.search_food)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (query.isEmpty()) IconButton({ scanning = true }) {
                        Icon(Icons.Rounded.QrCodeScanner, stringResource(R.string.scan_barcode))
                    } else IconButton({ viewModel.setQuery("") }) { Icon(Icons.Rounded.Clear, stringResource(R.string.clear)) }
                },
                singleLine = true, shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); viewModel.searchOnline() }),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                QuickAction(Icons.Rounded.QrCodeScanner, stringResource(R.string.scan), Modifier.weight(1f)) { scanning = true }
                QuickAction(Icons.Rounded.PhotoCamera, stringResource(R.string.ai_photo), Modifier.weight(1f)) { onAiMeal(meal, false) }
                QuickAction(Icons.Rounded.AutoAwesome, stringResource(R.string.ai_text), Modifier.weight(1f)) { onAiMeal(meal, true) }
                QuickAction(Icons.Rounded.Edit, stringResource(R.string.manual), Modifier.weight(1f)) { manual = true }
            }
            val state = search
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                when (state) {
                    SearchState.Loading -> item {
                        Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() }
                    }
                    is SearchState.Done -> {
                        if (state.result.failed.isNotEmpty()) item {
                            EmptyHint(
                                stringResource(
                                    when {
                                        state.result.failed.size == 2 -> R.string.search_failed
                                        FoodSource.USDA in state.result.failed -> R.string.usda_failed
                                        else -> R.string.off_failed
                                    },
                                ),
                            )
                        } else if (state.result.foods.isEmpty()) item { EmptyHint(stringResource(R.string.no_results)) }
                        items(state.result.foods, key = { it.key }) { FoodRow(it) { viewModel.pick(it) } }
                    }
                    SearchState.Idle -> {
                        if (query.trim().length >= 2) item {
                            FilledTonalButton(
                                { keyboard?.hide(); viewModel.searchOnline() },
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(48.dp),
                            ) { Text(stringResource(R.string.search_online, query.trim()), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                        item {
                            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                                FilterChip(!showFavorites, { showFavorites = false }, { Text(stringResource(R.string.recent)) })
                                FilterChip(showFavorites, { showFavorites = true }, { Text(stringResource(R.string.favorites)) })
                            }
                        }
                        val list = if (showFavorites) favorites else recent
                        val known = list.mapTo(HashSet()) { it.key }
                        val others = basics.filter { it.key !in known }
                        if (list.isEmpty() && others.isEmpty()) item {
                            EmptyHint(
                                stringResource(
                                    when {
                                        query.isNotBlank() -> R.string.no_local_match
                                        showFavorites -> R.string.no_favorites
                                        else -> R.string.no_recent
                                    },
                                ),
                            )
                        }
                        items(list, key = { it.key }) { FoodRow(it) { viewModel.pick(it) } }
                        if (others.isNotEmpty()) {
                            item { SectionTitle(stringResource(R.string.basic_foods), Modifier.padding(start = 12.dp, bottom = 4.dp)) }
                            items(others, key = { it.key }) { FoodRow(it) { viewModel.pick(it) } }
                        }
                    }
                }
            }
        }
    }

    picked?.let { food ->
        PortionSheet(
            food, onDismiss = { viewModel.pick(null) }, onFavorite = { viewModel.toggleFavorite(food) },
            onAdd = { grams -> viewModel.add(day, meal, food, grams) { viewModel.pick(null); showAdded(meal) } },
        )
    }
    if (manual) ManualSheet(onDismiss = { manual = false }) { name, grams, macros, remember ->
        viewModel.addManual(day, meal, name, grams, macros, remember) { manual = false; showAdded(meal) }
    }
}

@Composable
fun MealPicker(meal: Meal, onChange: (Meal) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(MaterialTheme.shapes.small).clickable { open = true }.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(meal.label), style = MaterialTheme.typography.titleLarge)
            Icon(Icons.Rounded.ArrowDropDown, stringResource(R.string.change_meal))
        }
        DropdownMenu(open, { open = false }) {
            Meal.entries.forEach { DropdownMenuItem({ Text(stringResource(it.label)) }, { onChange(it); open = false }) }
        }
    }
}

@Composable
private fun QuickAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit,
) {
    FilledTonalButton(onClick, modifier, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(4.dp, 10.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FoodRow(food: FoodItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            Alignment.Center,
        ) {
            Icon(Icons.Rounded.Restaurant, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.outline)
            food.imageUrl?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f)) {
            Text(food.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val source = when (food.source) {
                FoodSource.USDA -> stringResource(R.string.source_generic)
                FoodSource.CUSTOM -> stringResource(R.string.source_custom)
                FoodSource.AI -> stringResource(R.string.source_ai)
                FoodSource.BLS -> stringResource(R.string.source_basic)
                FoodSource.OFF -> food.brand
            }
            source?.let {
                Text(
                    it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(food.per100g.kcal.grouped(), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.kcal_per_100), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PortionSheet(food: FoodItem, onDismiss: () -> Unit, onFavorite: () -> Unit, onAdd: (Double) -> Unit) {
    var text by rememberSaveable(food.key) { mutableStateOf((food.lastAmountG ?: food.servingG ?: 100.0).forInput()) }
    var adding by remember { mutableStateOf(false) }
    val grams = text.toNumber()?.takeIf { it > 0 }
    fun submit() { if (grams != null && !adding) { adding = true; onAdd(grams) } }

    FormSheet(food.name, onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                food.brand ?: stringResource(R.string.kcal_per_100_value, food.per100g.kcal.grouped()), Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(onFavorite) {
                Icon(
                    if (food.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    stringResource(if (food.favorite) R.string.remove_favorite else R.string.add_favorite),
                    tint = if (food.favorite) MaterialTheme.metrics.carbs else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        MacroSummary(food.macrosFor(grams ?: 0.0))
        NumberField(
            text, { text = it }, stringResource(R.string.amount), Modifier.fillMaxWidth(), "g", imeAction = ImeAction.Done,
            onDone = ::submit,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            food.servingG?.let { serving ->
                listOf(1, 2).forEach { n ->
                    SuggestionChip({ text = (serving * n).forInput() }, {
                        Text(stringResource(R.string.servings, n, (serving * n).short()))
                    })
                }
            }
            listOf(50.0, 100.0, 200.0).filter { it != food.servingG }.forEach { g ->
                SuggestionChip({ text = g.forInput() }, { Text(stringResource(R.string.grams, g.short())) })
            }
        }
        SheetButtons(stringResource(R.string.add), grams != null && !adding, ::submit)
    }
}

@Composable
private fun ManualSheet(onDismiss: () -> Unit, onAdd: (String, Double?, Macros, Boolean) -> Unit) {
    val empty = NutritionForm("", "", "", "", "", "")
    var form by remember { mutableStateOf(empty) }
    var keep by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val grams = form.amount.toNumber()?.takeIf { it > 0 }
    FormSheet(stringResource(R.string.manual_entry), onDismiss) {
        NutritionFields(form, empty) { form = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.save_food), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.save_food_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(keep && grams != null, { keep = it }, enabled = grams != null)
        }
        SheetButtons(stringResource(R.string.add), form.valid && !adding, onSave = {
            adding = true
            val macros = Macros(
                form.kcal.toNumber() ?: 0.0, form.protein.toNumber() ?: 0.0, form.carbs.toNumber() ?: 0.0, form.fat.toNumber() ?: 0.0,
            )
            onAdd(form.name.trim(), grams, macros, keep && grams != null)
        })
    }
}

@Composable
private fun ScannerOverlay(onClose: () -> Unit, onScanned: (String) -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        BarcodeCamera(onScanned, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth(0.85f).height(170.dp).border(3.dp, Color.White, MaterialTheme.shapes.large))
            Text(stringResource(R.string.scan_hint), Modifier.padding(top = 20.dp), Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Button(onClose) { Text(stringResource(R.string.cancel)) }
        }
    }
}
