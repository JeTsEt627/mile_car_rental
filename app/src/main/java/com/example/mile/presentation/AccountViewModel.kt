package com.example.mile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mile.R
import com.example.mile.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

enum class AccountPage { CHOICE, LOGIN, STEP1, STEP2, STEP3, CONFIRM, SUCCESS, HOME }
data class AccountState(val page: AccountPage = AccountPage.CHOICE, val busy: Boolean = false, val error: Int? = null, val url: String? = null)
class AccountViewModel(
    private val repository: AccountRepository,
    private val onSignedIn: () -> Unit = {},
    private val onSignedOut: () -> Unit = {},
) : ViewModel() {
    var form = Registration()
        private set
    private val mutable = MutableStateFlow(AccountState())
    val state = mutable.asStateFlow()
    private var created = false
    var photoTarget = "avatar"
    var cameraUri: String? = null
    private var origin = AccountPage.CHOICE
    fun open(page: AccountPage) {
        if (mutable.value.busy) return
        if (page == AccountPage.STEP1) origin = mutable.value.page
        mutable.value = AccountState(page)
    }
    fun back() { if (mutable.value.busy) return; mutable.value = AccountState(when (mutable.value.page) {
        AccountPage.STEP1 -> origin
        AccountPage.STEP2 -> AccountPage.STEP1
        AccountPage.STEP3 -> if (created) AccountPage.STEP3 else AccountPage.STEP2
        else -> AccountPage.CHOICE
    }) }
    fun acknowledge() { mutable.value = mutable.value.copy(error = null, url = null) }
    fun error(id: Int) { mutable.value = mutable.value.copy(error = id) }
    private fun request(block: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, error = null)
        viewModelScope.launch {
            try { withTimeout(120_000) { block() } }
            catch (e: kotlinx.coroutines.TimeoutCancellationException) { error(R.string.account_error) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error(R.string.account_error) }
            finally { mutable.value = mutable.value.copy(busy = false) }
        }
    }
    fun login() {
        if (!RegistrationValidation.email(form.email)) { error(R.string.invalid_email); return }
        request { repository.login(form.email, form.password); form.password = ""; form.confirmation = ""; enterHome() }
    }
    fun google() = request { mutable.value = mutable.value.copy(url = repository.googleUrl()) }
    fun callback(code: String) = request { repository.exchangeCode(code); enterHome() }
    fun logout() = request {
        repository.logout()
        sessionEnded()
        onSignedOut()
    }
    fun sessionEnded() {
        form = Registration()
        created = false
        cameraUri = null
        origin = AccountPage.CHOICE
        mutable.value = AccountState(AccountPage.LOGIN)
    }
    private fun enterHome() {
        onSignedIn()
        mutable.value = AccountState(AccountPage.HOME)
    }
    fun next() {
        val error = when (mutable.value.page) {
            AccountPage.STEP1 -> when {
                !RegistrationValidation.email(form.email) -> R.string.invalid_email
                form.password.isEmpty() -> R.string.required_error
                form.password != form.confirmation -> R.string.password_mismatch
                !form.consent -> R.string.consent_error
                else -> null
            }
            AccountPage.STEP2 -> when {
                form.name.isBlank() || form.surname.isBlank() || form.gender.isBlank() -> R.string.required_error
                RegistrationValidation.date(form.birth, true) == null -> R.string.birth_error
                else -> null
            }
            AccountPage.STEP3 -> when {
                !RegistrationValidation.license(form.license) -> R.string.license_error
                RegistrationValidation.date(form.issued, false) == null -> R.string.issued_error
                form.licensePhoto == null || form.passport == null -> R.string.photo_error
                else -> null
            }
            else -> null
        }
        if (error != null) { error(error); return }
        when (mutable.value.page) {
            AccountPage.STEP1 -> open(AccountPage.STEP2)
            AccountPage.STEP2 -> open(AccountPage.STEP3)
            AccountPage.STEP3 -> request {
                val active = if (created) { repository.login(form.email, form.password); true } else repository.register(form).also { created = true }
                if (active) complete() else mutable.value = AccountState(AccountPage.CONFIRM)
            }
            AccountPage.CONFIRM -> request { repository.login(form.email, form.password); complete() }
            AccountPage.SUCCESS -> enterHome()
            else -> Unit
        }
    }
    private suspend fun complete() {
        repository.saveProfile(form)
        form.password = ""; form.confirmation = ""
        mutable.value = AccountState(AccountPage.SUCCESS)
    }
}
