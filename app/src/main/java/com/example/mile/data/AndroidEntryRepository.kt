package com.example.mile.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.mile.BuildConfig
import com.example.mile.domain.EntryRepository
import com.example.mile.domain.Session
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.RestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class AndroidEntryRepository(context: Context) : EntryRepository {
    private val preferences = context.getSharedPreferences("mile_entry", Context.MODE_PRIVATE)
    private val manager = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
    // Lazy construction keeps disk access and SDK initialization off the UI thread.
    internal val client by lazy {
        if (BuildConfig.SUPABASE_URL.isBlank() || BuildConfig.SUPABASE_KEY.isBlank()) null
        else createSupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) { install(Auth) { alwaysAutoRefresh = false; flowType = io.github.jan.supabase.auth.FlowType.PKCE } }
    }
    override fun isOnline(): Boolean {
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
    override val connectivity = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(isOnline()) }
            override fun onLost(network: Network) { trySend(isOnline()) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { trySend(isOnline()) }
        }
        manager.registerDefaultNetworkCallback(callback)
        trySend(isOnline())
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    override suspend fun onboardingCompleted() = withContext(Dispatchers.IO) {
        preferences.getBoolean("onboarding_completed", false)
    }
    override suspend fun completeOnboarding() = withContext(Dispatchers.IO) {
        check(preferences.edit().putBoolean("onboarding_completed", true).commit())
    }
    override suspend fun session(): Session = withContext(Dispatchers.IO) {
        try {
            withTimeoutOrNull(12_000) {
                val auth = client?.auth ?: return@withTimeoutOrNull Session.NONE
                auth.awaitInitialization()
                if (auth.currentSessionOrNull() == null) return@withTimeoutOrNull Session.NONE
                // SDK refreshes and persists the session. Never trust a stored token string.
                try {
                    auth.refreshCurrentSession()
                    Session.VALID
                } catch (rejected: RestException) {
                    if (rejected.statusCode in setOf(400, 401, 403)) {
                        auth.clearSession()
                        Session.NONE
                    } else Session.UNAVAILABLE
                }
            } ?: Session.UNAVAILABLE
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the session for retry after transient network/configuration failures.
            Session.UNAVAILABLE
        }
    }
}
