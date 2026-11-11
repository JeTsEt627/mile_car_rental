package com.example.mile

import androidx.lifecycle.SavedStateHandle
import com.example.mile.domain.*
import com.example.mile.presentation.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

private class FakeEntry : EntryRepository {
    override val connectivity = MutableStateFlow(true)
    var completed = false
    var auth = Session.NONE
    var failSave = false
    var saves = 0
    var disconnectDuringSession = false
    override fun isOnline() = connectivity.value
    override suspend fun onboardingCompleted() = completed
    override suspend fun completeOnboarding() { saves++; check(!failSave); completed = true }
    override suspend fun session(): Session {
        if (disconnectDuringSession) connectivity.value = false
        return auth
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class EntryTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun teardown() { Dispatchers.resetMain() }

    @Test fun firstLaunchShowsOnboarding() = runTest {
        assertEquals(Screen.ONBOARDING, ResolveEntry(FakeEntry())())
    }
    @Test fun completedOnboardingWithoutSessionShowsAuth() = runTest {
        assertEquals(Screen.AUTH, ResolveEntry(FakeEntry().apply { completed = true })())
    }
    @Test fun validSessionShowsHome() = runTest {
        assertEquals(Screen.HOME, ResolveEntry(FakeEntry().apply { completed = true; auth = Session.VALID })())
    }
    @Test fun serverFailureDoesNotGrantAccess() = runTest {
        assertEquals(Screen.CONNECTION, ResolveEntry(FakeEntry().apply { completed = true; auth = Session.UNAVAILABLE })())
    }
    @Test fun offlineEvenWithSessionShowsConnection() = runTest {
        assertEquals(Screen.CONNECTION, ResolveEntry(FakeEntry().apply {
            completed = true; auth = Session.VALID; connectivity.value = false
        })())
    }
    @Test fun splashRemainsForTwoAndHalfSeconds() = runTest {
        val vm = EntryViewModel(FakeEntry(), SavedStateHandle())
        advanceTimeBy(2499); runCurrent()
        assertEquals(Screen.SPLASH, vm.state.value.screen)
        advanceTimeBy(1); runCurrent()
        assertEquals(Screen.ONBOARDING, vm.state.value.screen)
    }
    @Test fun retryStaysOfflineThenAutomaticallyRecovers() = runTest {
        val repo = FakeEntry().apply { connectivity.value = false }
        val vm = EntryViewModel(repo, SavedStateHandle())
        advanceTimeBy(2500); runCurrent()
        vm.retry(); runCurrent()
        assertEquals(EntryError.OFFLINE, vm.state.value.error)
        repo.connectivity.value = true; runCurrent()
        assertEquals(Screen.ONBOARDING, vm.state.value.screen)
    }
    @Test fun completionPersistsAndDuplicateTapIsIgnored() = runTest {
        val repo = FakeEntry()
        val vm = EntryViewModel(repo, SavedStateHandle())
        advanceTimeBy(2500); runCurrent()
        vm.finishOnboarding(); vm.finishOnboarding(); runCurrent()
        assertTrue(repo.completed)
        assertEquals(1, repo.saves)
        assertEquals(Screen.AUTH, vm.state.value.screen)
        assertEquals(Screen.AUTH, ResolveEntry(repo)())
    }
    @Test fun saveFailureKeepsOnboardingAndAllowsRetry() = runTest {
        val repo = FakeEntry().apply { failSave = true }
        val vm = EntryViewModel(repo, SavedStateHandle())
        advanceTimeBy(2500); runCurrent()
        vm.finishOnboarding(); runCurrent()
        assertEquals(Screen.ONBOARDING, vm.state.value.screen)
        assertEquals(EntryError.STORAGE, vm.state.value.error)
        assertFalse(repo.completed)
        repo.failSave = false
        vm.finishOnboarding(); runCurrent()
        assertEquals(Screen.AUTH, vm.state.value.screen)
    }
    @Test fun losingNetworkAfterCompletionResumesCorrectRoute() = runTest {
        val repo = FakeEntry().apply { completed = true }
        val vm = EntryViewModel(repo, SavedStateHandle())
        advanceTimeBy(2500); runCurrent()
        repo.connectivity.value = false; runCurrent()
        assertEquals(Screen.CONNECTION, vm.state.value.screen)
        repo.connectivity.value = true; runCurrent()
        assertEquals(Screen.AUTH, vm.state.value.screen)
    }
    @Test fun offlineCompletionDoesNotLoseSavedFlag() = runTest {
        val repo = FakeEntry()
        val vm = EntryViewModel(repo, SavedStateHandle())
        advanceTimeBy(2500); runCurrent()
        repo.connectivity.value = false; runCurrent()
        vm.finishOnboarding(); runCurrent()
        assertTrue(repo.completed)
        assertEquals(Screen.CONNECTION, vm.state.value.screen)
        repo.connectivity.value = true; runCurrent()
        assertEquals(Screen.AUTH, vm.state.value.screen)
    }
    @Test fun disconnectDuringSessionCheckDoesNotOpenHome() = runTest {
        val repo = FakeEntry().apply {
            completed = true; auth = Session.VALID; disconnectDuringSession = true
        }
        assertEquals(Screen.CONNECTION, ResolveEntry(repo)())
    }
    @Test fun serverDialogIsAcknowledgedAndRetryCanShowItAgain() = runTest {
        val repo = FakeEntry().apply { completed = true; auth = Session.UNAVAILABLE }
        val vm = EntryViewModel(repo, SavedStateHandle())
        advanceTimeBy(2500); runCurrent()
        assertTrue(vm.state.value.showServerError)
        vm.serverErrorShown()
        assertFalse(vm.state.value.showServerError)
        vm.retry(); runCurrent()
        assertTrue(vm.state.value.showServerError)
    }
    @Test fun pageUsesSavedStateAndBounds() {
        val handle = SavedStateHandle(mapOf("page" to 1))
        val vm = EntryViewModel(FakeEntry(), handle)
        assertEquals(1, vm.page)
        vm.page = 2
        assertEquals(2, handle.get<Int>("page"))
        vm.page = 99
        assertEquals(2, vm.page)
    }
}
