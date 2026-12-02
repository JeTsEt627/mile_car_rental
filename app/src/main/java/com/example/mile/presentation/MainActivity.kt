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
import com.example.mile.data.SupabaseAccountRepository
import com.example.mile.databinding.ActivityMainBinding
import com.example.mile.domain.Screen
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    val model: EntryViewModel by viewModels {
        viewModelFactory { initializer {
            EntryViewModel((application as MileApplication).repository, createSavedStateHandle())
        } }
    }
    val account: AccountViewModel by viewModels {
        viewModelFactory { initializer {
            val entryModel = model
            val catalogModel = catalog
            AccountViewModel(
                SupabaseAccountRepository(applicationContext, (application as MileApplication).repository),
                onSignedIn = entryModel::signedIn,
                onSignedOut = {
                    catalogModel.reset()
                    entryModel.signedOut()
                },
            )
        } }
    }
    val catalog: CatalogViewModel by viewModels {
        viewModelFactory {
            initializer {
                val mile = application as MileApplication
                CatalogViewModel(mile.catalogRepository, mile.rentalRepository)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleAuthIntent(intent)
    }
    private fun handleAuthIntent(intent: android.content.Intent) {
        val uri = intent.data ?: return
        if (uri.scheme != "mile" || uri.host != "auth" || uri.path != "/callback") return
        intent.data = null
        val code = uri.getQueryParameter("code")
        if (code != null) account.callback(code) else account.error(R.string.account_error)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        handleAuthIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                combine(model.state, account.state) { entry, _ -> entry }.collect { state ->
                    val destination = resolveDestination(state.screen)
                    val previous = supportFragmentManager.findFragmentById(R.id.content)?.tag
                    if (previous != destination.name) {
                        val fragment = when (destination) {
                            Screen.ONBOARDING -> OnboardingFragment()
                            Screen.AUTH -> AccountFragment()
                            Screen.HOME -> CatalogFragment()
                            else -> MessageFragment.newInstance(destination)
                        }
                        if (destination == Screen.CONNECTION && previous == Screen.HOME.name) catalog.connectionLost()
                        if (destination == Screen.HOME && previous == Screen.CONNECTION.name) catalog.reconnect()
                        supportFragmentManager.beginTransaction()
                            .replace(R.id.content, fragment, destination.name)
                            .commitNow()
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

    private fun resolveDestination(screen: Screen): Screen {
        val page = account.state.value.page
        if (screen == Screen.AUTH && page == AccountPage.HOME) {
            catalog.reset()
            account.sessionEnded()
        }
        if (screen != Screen.HOME) return screen
        if (page == AccountPage.CHOICE) account.open(AccountPage.HOME)
        return if (account.state.value.page == AccountPage.HOME) Screen.HOME else Screen.AUTH
    }
}
