package com.omnilog.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.omnilog.app.R
import com.omnilog.app.data.repo.ProfileRepository
import com.omnilog.app.data.steps.StepRepository
import com.omnilog.app.data.steps.StepService
import com.omnilog.app.ui.components.AppCard
import com.omnilog.app.ui.components.BackButton
import com.omnilog.app.ui.components.IconBadge
import com.omnilog.app.ui.components.ProgressLine
import com.omnilog.app.ui.theme.metrics
import android.content.Context
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val profiles: ProfileRepository,
    private val steps: StepRepository,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    private val _form = MutableStateFlow(ProfileForm())
    val form = _form.asStateFlow()
    private val _step = MutableStateFlow(0)
    val step = _step.asStateFlow()
    private var loadedWeight: Double? = null

    init {
        viewModelScope.launch {
            val profile = profiles.profile.first() ?: return@launch
            loadedWeight = profiles.latestWeight(LocalDate.now()).first()?.weightKg
            _form.value = ProfileForm.of(profile, loadedWeight)
        }
    }

    fun change(form: ProfileForm) { _form.value = form }
    fun back() = _step.update { (it - 1).coerceAtLeast(0) }
    fun next() {
        if (_step.value == 1) _form.update { f -> f.proposal()?.let(f::with) ?: f }
        _step.update { it + 1 }
    }

    fun save(onSaved: () -> Unit = {}) {
        val form = _form.value
        viewModelScope.launch {
            // The weight goes first, because the app leaves the setup as soon as a profile exists.
            form.weightKg?.takeIf { it != loadedWeight }?.let { profiles.saveWeight(LocalDate.now(), it) }
            profiles.save(form.toEntity())
            if (steps.canTrack()) StepService.start(context)
            onSaved()
        }
    }
}

private const val LAST_STEP = 3

@Composable
fun OnboardingScreen(viewModel: ProfileViewModel = hiltViewModel()) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    val step by viewModel.step.collectAsStateWithLifecycle()
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { viewModel.save() }
    BackHandler(step > 0) { viewModel.back() }

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp)) {
            ProgressLine((step + 1f) / (LAST_STEP + 1), MaterialTheme.colorScheme.primary, Modifier.padding(top = 16.dp), 6.dp)
            AnimatedContent(
                step, Modifier.weight(1f), label = "step",
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally { dir * it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -dir * it / 4 } + fadeOut())
                },
            ) { current ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 32.dp),
                    Arrangement.spacedBy(24.dp),
                ) {
                    val (title, text) = when (current) {
                        0 -> R.string.setup_body_title to R.string.setup_body_text
                        1 -> R.string.setup_goal_title to R.string.setup_goal_text
                        2 -> R.string.setup_target_title to R.string.setup_target_text
                        else -> R.string.setup_steps_title to R.string.setup_steps_text
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(title), style = MaterialTheme.typography.headlineLarge)
                        Text(
                            stringResource(text), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    when (current) {
                        0 -> BodyFields(form, viewModel::change)
                        1 -> GoalFields(form, viewModel::change)
                        2 -> TargetFields(form, viewModel::change)
                        else -> AppCard {
                            PermissionRow(Icons.AutoMirrored.Rounded.DirectionsWalk, R.string.permission_activity, R.string.permission_activity_text)
                            if (Build.VERSION.SDK_INT >= 33) {
                                PermissionRow(
                                    Icons.Rounded.Notifications, R.string.permission_notifications,
                                    R.string.permission_notifications_text, Modifier.padding(top = 20.dp),
                                )
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                if (step > 0) TextButton(viewModel::back) { Text(stringResource(R.string.back)) }
                if (step == LAST_STEP) TextButton({ viewModel.save() }) { Text(stringResource(R.string.not_now)) }
                Button(
                    onClick = {
                        if (step < LAST_STEP) viewModel.next()
                        else permissions.launch(
                            buildList {
                                add(Manifest.permission.ACTIVITY_RECOGNITION)
                                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                            }.toTypedArray(),
                        )
                    },
                    enabled = when (step) { 0 -> form.bodyValid; 2 -> form.goalsValid; else -> true },
                    modifier = Modifier.weight(1f).height(56.dp),
                ) { Text(stringResource(if (step == LAST_STEP) R.string.allow_and_start else R.string.next)) }
            }
        }
    }
}

@Composable
private fun PermissionRow(icon: ImageVector, title: Int, text: Int, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(16.dp)) {
        IconBadge(icon, MaterialTheme.metrics.steps)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(text), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The same fields as in the setup, on one page. */
@Composable
fun GoalsScreen(onBack: () -> Unit, viewModel: ProfileViewModel = hiltViewModel()) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.body_and_goals)) }, navigationIcon = { BackButton(onBack) },
                actions = {
                    TextButton({ viewModel.save(onBack) }, enabled = form.bodyValid && form.goalsValid) {
                        Text(stringResource(R.string.save))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            Arrangement.spacedBy(28.dp),
        ) {
            BodyFields(form, viewModel::change)
            GoalFields(form, viewModel::change)
            TargetFields(form, viewModel::change)
        }
    }
}
