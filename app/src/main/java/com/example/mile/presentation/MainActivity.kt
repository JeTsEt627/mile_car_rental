package com.example.mile.presentation

import android.os.Bundle
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.mile.MileApplication
import com.example.mile.R
import com.example.mile.databinding.ActivityMainBinding
import com.example.mile.domain.Screen
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    val model: EntryViewModel by viewModels {
        viewModelFactory { initializer {
            EntryViewModel((application as MileApplication).repository, createSavedStateHandle())
        } }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.state.collect { state ->
                    val tag = state.screen.name
                    if (supportFragmentManager.findFragmentById(R.id.content)?.tag != tag) {
                        val fragment = if (state.screen == Screen.ONBOARDING) OnboardingFragment()
                            else MessageFragment.newInstance(state.screen)
                        supportFragmentManager.beginTransaction().replace(R.id.content, fragment, tag).commitNow()
                    }
                    if (state.showServerError) {
                        if (supportFragmentManager.findFragmentByTag("server_error") == null) {
                            ServerErrorDialog().showNow(supportFragmentManager, "server_error")
                        }
                        model.serverErrorShown()
                    }
                }
            }
        }
    }
}
