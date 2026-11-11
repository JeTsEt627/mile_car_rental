package com.example.mile.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

class Registration {
    var email = ""
    var password = ""
    var confirmation = ""
    var consent = false
    var surname = ""
    var name = ""
    var patronymic = ""
    var birth = ""
    var gender = ""
    var license = ""
    var issued = ""
    var avatar: String? = null
    var licensePhoto: String? = null
    var passport: String? = null
}
object RegistrationValidation {
    fun email(value: String) = Regex("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}$").matches(value.trim())
    fun date(value: String, birth: Boolean): LocalDate? = try {
        LocalDate.parse(value, DateTimeFormatter.ofPattern(if (birth) "MM/dd/uuuu" else "dd/MM/uuuu", Locale.US).withResolverStyle(ResolverStyle.STRICT))
            .takeIf { !it.isAfter(LocalDate.now()) && it.year >= 1900 }
    } catch (_: Exception) { null }
    fun license(value: String) = value.length == 10
}
interface AccountRepository {
    suspend fun login(email: String, password: String)
    suspend fun register(form: Registration): Boolean
    suspend fun saveProfile(form: Registration)
    suspend fun googleUrl(): String
    suspend fun exchangeCode(code: String)
    suspend fun logout()
}
