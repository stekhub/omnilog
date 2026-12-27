package com.omnilog.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.omnilog.app.data.repo.ProfileRepository
import com.omnilog.app.data.settings.SettingsRepository
import com.omnilog.app.data.settings.ThemeMode
import com.omnilog.app.data.steps.StepRepository
import com.omnilog.app.data.steps.StepService
import com.omnilog.app.ui.nav.AppRoot
import com.omnilog.app.ui.theme.OmnilogTheme
import com.omnilog.app.ui.theme.isDark
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class RootViewModel @Inject constructor(profiles: ProfileRepository, settings: SettingsRepository) : ViewModel() {
    data class State(val theme: ThemeMode, val onboarded: Boolean)

    val state = combine(settings.theme, profiles.profile) { theme, profile -> State(theme, profile != null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var steps: StepRepository
    private val viewModel: RootViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { viewModel.state.value == null }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            state?.let {
                val dark = isDark(it.theme)
                LaunchedEffect(dark) {
                    val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(bars, bars)
                }
                OmnilogTheme(dark) { AppRoot(onboarded = it.onboarded) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (steps.canTrack()) StepService.start(this)
    }
}
