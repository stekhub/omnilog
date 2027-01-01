package com.omnilog.app.ui.options

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.omnilog.app.R
import com.omnilog.app.data.backup.BackupManager
import com.omnilog.app.data.backup.InvalidBackupException
import com.omnilog.app.data.settings.ClaudeModel
import com.omnilog.app.data.settings.SettingsRepository
import com.omnilog.app.data.settings.ThemeMode
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.IconBadge
import com.omnilog.app.ui.components.SectionTitle
import com.omnilog.app.ui.onboarding.Segmented
import com.omnilog.app.ui.theme.metrics
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class OptionsViewModel @Inject constructor(
    private val settings: SettingsRepository, private val backup: BackupManager,
) : ViewModel() {
    val theme = settings.theme.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
    val model = settings.model.stateIn(viewModelScope, SharingStarted.Eagerly, ClaudeModel.OPUS)
    val hasClaudeKey = settings.hasClaudeKey.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val hasUsdaKey = settings.hasUsdaKey.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val _message = MutableStateFlow<Int?>(null)
    val message = _message.asStateFlow()

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settings.setTheme(mode) }
    fun setModel(model: ClaudeModel) = viewModelScope.launch { settings.setModel(model) }
    fun setClaudeKey(key: String?) = viewModelScope.launch { settings.setClaudeKey(key) }
    fun setUsdaKey(key: String?) = viewModelScope.launch { settings.setUsdaKey(key) }
    fun messageShown() { _message.value = null }

    fun export(uri: Uri) = viewModelScope.launch {
        _message.value = attempt { backup.export(uri) } ?: R.string.export_done
    }

    fun restore(uri: Uri) = viewModelScope.launch {
        val problem = attempt { backup.stageRestore(uri) }
        if (problem == null) backup.restartApp() else _message.value = problem
    }

    /** The message to show, or null if it worked. */
    private suspend fun attempt(block: suspend () -> Unit): Int? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (_: InvalidBackupException) {
        R.string.import_invalid
    } catch (_: Exception) {
        R.string.backup_failed
    }
}

private enum class Dialog { CLAUDE_KEY, USDA_KEY, MODEL, RESTORE }

@Composable
fun OptionsScreen(onOpenGoals: () -> Unit, onOpenPlans: () -> Unit, viewModel: OptionsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val theme by viewModel.theme.collectAsStateWithLifecycle()
    val model by viewModel.model.collectAsStateWithLifecycle()
    val hasClaudeKey by viewModel.hasClaudeKey.collectAsStateWithLifecycle()
    val hasUsdaKey by viewModel.hasUsdaKey.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    var restoreFrom by remember { mutableStateOf<Uri?>(null) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.sqlite3")) {
        it?.let(viewModel::export)
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) { restoreFrom = it; dialog = Dialog.RESTORE }
    }
    val uriHandler = LocalUriHandler.current
    // Without a browser there is nothing to open, and the text already names the source and licence.
    fun open(url: String) { runCatching { uriHandler.openUri(url) } }
    val messageText = message?.let { stringResource(it) }
    LaunchedEffect(messageText) {
        if (messageText != null) { snackbar.showSnackbar(messageText); viewModel.messageShown() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_options), style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val colors = MaterialTheme.metrics
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            Group {
                OptionRow(Icons.Rounded.Person, colors.calories, R.string.body_and_goals, stringResource(R.string.body_and_goals_text), onOpenGoals)
                OptionRow(Icons.Rounded.FitnessCenter, colors.training, R.string.training_plans, stringResource(R.string.training_plans_text), onOpenPlans)
            }
            SectionTitle(stringResource(R.string.ai_estimates))
            Group {
                OptionRow(
                    Icons.Rounded.Key, colors.protein, R.string.claude_key,
                    stringResource(if (hasClaudeKey) R.string.key_saved else R.string.key_missing),
                ) { dialog = Dialog.CLAUDE_KEY }
                OptionRow(null, colors.protein, R.string.claude_model, model.label) { dialog = Dialog.MODEL }
            }
            SectionTitle(stringResource(R.string.food_search))
            Group {
                OptionRow(
                    Icons.Rounded.Restaurant, colors.carbs, R.string.usda_key,
                    stringResource(if (hasUsdaKey) R.string.key_saved else R.string.usda_key_missing),
                ) { dialog = Dialog.USDA_KEY }
                OptionRow(null, colors.carbs, R.string.bls, stringResource(R.string.bls_text)) { open("https://blsdb.de/download") }
                OptionRow(null, colors.carbs, R.string.off, stringResource(R.string.off_text)) {
                    open("https://world.openfoodfacts.org/terms-of-use")
                }
            }
            SectionTitle(stringResource(R.string.steps))
            Group {
                OptionRow(
                    Icons.AutoMirrored.Rounded.DirectionsWalk, colors.steps, R.string.background_settings,
                    stringResource(R.string.background_settings_text),
                ) {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }
            }
            SectionTitle(stringResource(R.string.appearance))
            Segmented(
                listOf(
                    ThemeMode.SYSTEM to stringResource(R.string.theme_system), ThemeMode.LIGHT to stringResource(R.string.theme_light),
                    ThemeMode.DARK to stringResource(R.string.theme_dark),
                ),
                theme, { viewModel.setTheme(it) },
            )
            SectionTitle(stringResource(R.string.backup))
            Group {
                OptionRow(Icons.Rounded.Upload, colors.weight, R.string.export_data, stringResource(R.string.export_text)) {
                    export.launch("omnilog-${LocalDate.now()}.db")
                }
                OptionRow(Icons.Rounded.Download, colors.weight, R.string.import_data, stringResource(R.string.import_text)) {
                    import.launch(arrayOf("*/*"))
                }
            }
        }
    }

    when (dialog) {
        Dialog.CLAUDE_KEY -> KeyDialog(
            R.string.claude_key, R.string.claude_key_help, hasClaudeKey, { dialog = null }, { viewModel.setClaudeKey(it) },
        )
        Dialog.USDA_KEY -> KeyDialog(
            R.string.usda_key, R.string.usda_key_help, hasUsdaKey, { dialog = null }, { viewModel.setUsdaKey(it) },
        )
        Dialog.MODEL -> AlertDialog(
            onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.claude_model)) },
            text = {
                Column {
                    ClaudeModel.entries.forEach {
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { viewModel.setModel(it); dialog = null }
                                .padding(vertical = 10.dp),
                            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                        ) {
                            RadioButton(it == model, null)
                            Column {
                                Text(it.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(
                                        when (it) {
                                            ClaudeModel.OPUS -> R.string.model_opus
                                            ClaudeModel.SONNET -> R.string.model_sonnet
                                            ClaudeModel.HAIKU -> R.string.model_haiku
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
        Dialog.RESTORE -> AlertDialog(
            onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.import_question)) },
            text = { Text(stringResource(R.string.import_warning)) },
            confirmButton = {
                TextButton({ dialog = null; restoreFrom?.let(viewModel::restore) }) { Text(stringResource(R.string.replace)) }
            },
            dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
        null -> Unit
    }
}

@Composable
private fun Group(content: @Composable () -> Unit) =
    AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 6.dp)) { content() }

@Composable
private fun OptionRow(icon: ImageVector?, color: Color, @StringRes title: Int, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) IconBadge(icon, color)
        Column(Modifier.weight(1f).padding(start = if (icon == null) 54.dp else 0.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

/** The stored key is never shown again, only replaced or removed. */
@Composable
private fun KeyDialog(
    @StringRes title: Int, @StringRes help: Int, exists: Boolean, onDismiss: () -> Unit, onSave: (String?) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(help))
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(if (exists) R.string.new_key else R.string.api_key)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Password, autoCorrectEnabled = false,
                    ),
                )
            }
        },
        confirmButton = {
            TextButton({ onSave(text); onDismiss() }, enabled = text.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                if (exists) TextButton({ onSave(null); onDismiss() }) {
                    Text(stringResource(R.string.remove_key), color = MaterialTheme.colorScheme.error)
                }
                TextButton(onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
