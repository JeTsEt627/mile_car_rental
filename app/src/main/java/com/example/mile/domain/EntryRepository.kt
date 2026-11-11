package com.example.mile.domain

import kotlinx.coroutines.flow.Flow

interface EntryRepository {
    val connectivity: Flow<Boolean>
    fun isOnline(): Boolean
    suspend fun onboardingCompleted(): Boolean
    suspend fun completeOnboarding()
    suspend fun session(): Session
}
enum class Session { NONE, VALID, UNAVAILABLE }
enum class Screen { SPLASH, ONBOARDING, CONNECTION, AUTH, HOME }

class ResolveEntry(private val repository: EntryRepository) {
    suspend operator fun invoke(): Screen {
        if (!repository.isOnline()) return Screen.CONNECTION
        if (!repository.onboardingCompleted()) return Screen.ONBOARDING
        val destination = when (repository.session()) {
            Session.VALID -> Screen.HOME
            Session.NONE -> Screen.AUTH
            Session.UNAVAILABLE -> Screen.CONNECTION
        }
        return if (repository.isOnline()) destination else Screen.CONNECTION
    }
}
