package com.example.mile.data

import com.example.mile.BuildConfig
import com.example.mile.domain.Car
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class SupabaseDataClient(private val entry: AndroidEntryRepository) {
    private val client = HttpClient(OkHttp) {
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 20_000
        }
    }
    private val refreshMutex = Mutex()

    suspend fun auth() = checkNotNull(entry.client).auth.also { it.awaitInitialization() }

    suspend fun request(path: String, configure: HttpRequestBuilder.() -> Unit = {}) =
        auth().let { auth ->
            suspend fun send(token: String) = client.request("${BuildConfig.SUPABASE_URL.trimEnd('/')}/$path") {
                header("apikey", BuildConfig.SUPABASE_KEY)
                bearerAuth(token)
                configure()
            }

            suspend fun refresh(session: UserSession) = refreshMutex.withLock {
                val current = checkNotNull(auth.currentSessionOrNull())
                check(current.user?.id == session.user?.id)
                if (current.accessToken == session.accessToken) auth.refreshCurrentSession()
                checkNotNull(auth.currentSessionOrNull()).also { check(it.user?.id == session.user?.id) }
            }

            val current = checkNotNull(auth.currentSessionOrNull())
            val expiring = current.expiresAt.toEpochMilliseconds() <= System.currentTimeMillis() + 10_000
            val session = if (expiring) refresh(current) else current
            val response = send(session.accessToken)
            if (response.status == HttpStatusCode.Unauthorized) send(refresh(session).accessToken) else response
        }
}

@Serializable
internal data class CarRow(
    val id: Long,
    val make: String,
    val model: String,
    @SerialName("daily_rate") val dailyRate: Int,
    val transmission: String,
    val fuel: String,
    val seats: Int,
    @SerialName("pickup_address") val pickupAddress: String,
    val description: String = "",
    @SerialName("daily_insurance") val dailyInsurance: Int? = null,
    val deposit: Int? = null,
) {
    fun toCar() = Car(id, make, model, dailyRate, transmission, fuel, seats, pickupAddress)
}
