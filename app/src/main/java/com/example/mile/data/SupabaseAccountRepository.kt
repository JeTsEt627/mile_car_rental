package com.example.mile.data

import android.content.Context
import android.net.Uri
import com.example.mile.BuildConfig
import com.example.mile.domain.*
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class SupabaseAccountRepository(private val context: Context, private val entry: AndroidEntryRepository) : AccountRepository {
    private fun client() = checkNotNull(entry.client) { "Backend is not configured" }
    override suspend fun login(email: String, password: String) = withContext(Dispatchers.IO) {
        val auth = client().auth
        auth.awaitInitialization()
        auth.signInWith(Email) { this.email = email.trim(); this.password = password }
        check(auth.currentSessionOrNull() != null)
    }
    override suspend fun register(form: Registration): Boolean = withContext(Dispatchers.IO) {
        val auth = client().auth
        auth.awaitInitialization()
        auth.signUpWith(Email) { email = form.email.trim(); password = form.password }
        auth.currentSessionOrNull() != null
    }
    override suspend fun googleUrl(): String = withContext(Dispatchers.IO) {
        client().auth.awaitInitialization()
        client().auth.getOAuthUrl(Google, redirectUrl = "mile://auth/callback")
    }
    override suspend fun exchangeCode(code: String) = withContext(Dispatchers.IO) {
        client().auth.awaitInitialization()
        client().auth.exchangeCodeForSession(code)
        check(client().auth.currentSessionOrNull() != null)
    }
    override suspend fun logout() = withContext(Dispatchers.IO) { client().auth.signOut() }
    override suspend fun saveProfile(form: Registration) = withContext(Dispatchers.IO) {
        val auth = client().auth
        auth.refreshCurrentSession()
        val id = checkNotNull(auth.currentUserOrNull()).id
        fun upload(uri: String?, name: String): String? {
            if (uri == null) return null
            val source = Uri.parse(uri)
            val type = context.contentResolver.getType(source) ?: "image/jpeg"
            require(type in setOf("image/jpeg", "image/png", "image/webp"))
            val data = context.contentResolver.openInputStream(source)!!.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= 10 * 1024 * 1024)
                    output.write(buffer, 0, count)
                }
                output.toByteArray() }
            require(data.isNotEmpty() && data.size <= 10 * 1024 * 1024)
            val path = "$id/$name"
            request("storage/v1/object/mile-documents/$path", "POST", data, type)
            return path
        }
        val avatar = upload(form.avatar, "avatar")
        val license = upload(form.licensePhoto, "license")
        val passport = upload(form.passport, "passport")
        check(license != null && passport != null)
        val profile = JSONObject().put("id", id).put("surname", form.surname.trim()).put("first_name", form.name.trim())
            .put("patronymic", form.patronymic.trim()).put("birth_date", RegistrationValidation.date(form.birth, true).toString())
            .put("gender", form.gender).put("license_number", form.license)
            .put("license_issued", RegistrationValidation.date(form.issued, false).toString())
            .put("avatar_path", avatar ?: JSONObject.NULL).put("license_path", license).put("passport_path", passport)
        request("rest/v1/profiles?on_conflict=id", "POST", profile.toString().toByteArray(), "application/json")
    }
    private fun request(path: String, method: String, bytes: ByteArray, type: String) {
        val connection = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + "/" + path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000; connection.readTimeout = 30_000
            connection.requestMethod = method
            connection.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            connection.setRequestProperty("Authorization", "Bearer " + checkNotNull(client().auth.currentSessionOrNull()).accessToken)
            connection.setRequestProperty("Content-Type", type)
            connection.setRequestProperty("Prefer", "resolution=merge-duplicates")
            connection.setRequestProperty("x-upsert", "true")
            connection.doOutput = true
            connection.outputStream.use { it.write(bytes) }
            check(connection.responseCode in 200..299) { "Request failed: ${connection.responseCode}" }
        } finally { connection.disconnect() }
    }
}
