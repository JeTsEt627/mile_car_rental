package com.example.mile.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mile.domain.EntryRepository
import com.example.mile.domain.ResolveEntry
import com.example.mile.domain.Screen
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class EntryError { OFFLINE, BACKEND, STORAGE }
data class EntryState(val screen: Screen = Screen.SPLASH, val busy: Boolean = false, val error: EntryError? = null, val showServerError: Boolean = false)

class EntryViewModel(private val repository: EntryRepository, private val saved: SavedStateHandle) : ViewModel() {
    private val mutable = MutableStateFlow(EntryState())
    val state = mutable.asStateFlow()
    private val resolve = ResolveEntry(repository)
    private var operation: Job? = null
    var page: Int
        get() = saved["page"] ?: 0
        set(value) { saved["page"] = value.coerceIn(0, 2) }
    init {
        operation = viewModelScope.launch { delay(2_500); route() }
        viewModelScope.launch {
            repository.connectivity.collect { online ->
                if (online && mutable.value.screen == Screen.CONNECTION && operation?.isActive != true) retry()
                if (!online && mutable.value.screen in setOf(Screen.AUTH, Screen.HOME)) {
                    mutable.value = EntryState(Screen.CONNECTION)
                }
            }
        }
    }
    private suspend fun route() {
        try {
            val screen = resolve()
            mutable.value = EntryState(screen, error = if (screen == Screen.CONNECTION) {
                if (repository.isOnline()) EntryError.BACKEND else EntryError.OFFLINE
            } else null, showServerError = screen == Screen.CONNECTION && repository.isOnline())
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { mutable.value = EntryState(Screen.CONNECTION, error = EntryError.STORAGE) }
    }
    fun signedIn() {
        if (mutable.value.screen == Screen.AUTH) mutable.value = EntryState(Screen.HOME)
    }
    fun signedOut() {
        if (mutable.value.screen != Screen.HOME && mutable.value.screen != Screen.CONNECTION) return
        operation?.cancel()
        operation = null
        mutable.value = if (repository.isOnline()) EntryState(Screen.AUTH)
            else EntryState(Screen.CONNECTION, error = EntryError.OFFLINE)
    }
    fun serverErrorShown() { mutable.value = mutable.value.copy(showServerError = false) }
    fun retry() {
        if (operation?.isActive == true) return
        operation = viewModelScope.launch {
            mutable.value = mutable.value.copy(busy = true, error = null)
            route()
        }
    }
    fun finishOnboarding() {
        if (operation?.isActive == true) return
        operation = viewModelScope.launch {
            mutable.value = mutable.value.copy(busy = true, error = null)
            try {
                repository.completeOnboarding()
                route()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.value = EntryState(Screen.ONBOARDING, error = EntryError.STORAGE) }
        }
    }
}
