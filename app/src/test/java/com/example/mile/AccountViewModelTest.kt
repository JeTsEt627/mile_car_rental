package com.example.mile

import com.example.mile.domain.*
import com.example.mile.presentation.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

private class AccountFake : AccountRepository {
 var active = true
 var failUpload = false
 var registrations = 0
 var uploads = 0
 var logins = 0
 override suspend fun login(email: String, password: String) { logins++; check(password.isNotEmpty()) }
 override suspend fun register(form: Registration): Boolean { registrations++; delay(10); return active }
 override suspend fun saveProfile(form: Registration) { uploads++; check(!failUpload) }
 override suspend fun googleUrl() = "https://example.test/oauth"
 override suspend fun exchangeCode(code: String) { check(code.isNotEmpty()) }
 override suspend fun logout() { }
}
@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelTest {
 private val dispatcher = StandardTestDispatcher()
 @Before fun setup() { Dispatchers.setMain(dispatcher) }
 @After fun cleanup() { Dispatchers.resetMain() }
 private fun valid(vm: AccountViewModel) {
  vm.form.apply {
   email = "demo@example.com"; password = "test-password"; confirmation = password; consent = true
   surname = "Тестов"; name = "Тест"; birth = "01/31/2000"; gender = "male"
   license = "1234567890"; issued = "31/01/2020"; licensePhoto = "content://test/license"; passport = "content://test/passport"
  }
 }
 @Test fun consentAndMatchingPasswordsAreRequired() {
  val vm = AccountViewModel(AccountFake()); valid(vm); vm.open(AccountPage.STEP1)
  vm.form.consent = false; vm.next(); assertEquals(R.string.consent_error, vm.state.value.error)
  vm.form.consent = true; vm.form.confirmation = "different"; vm.next()
  assertEquals(R.string.password_mismatch, vm.state.value.error)
 }
 @Test fun backRetainsFieldsAndOriginalScreen() {
  val vm = AccountViewModel(AccountFake()); valid(vm); vm.open(AccountPage.LOGIN); vm.open(AccountPage.STEP1)
  vm.next(); vm.back(); vm.back()
  assertEquals(AccountPage.LOGIN,vm.state.value.page)
  assertEquals("Тестов",vm.form.surname)
 }
 @Test fun missingDocumentsPreventRegistration() = runTest {
  val repo = AccountFake(); val vm = AccountViewModel(repo); valid(vm); vm.open(AccountPage.STEP3)
  vm.form.passport = null; vm.next(); advanceUntilIdle()
  assertEquals(0,repo.registrations); assertEquals(R.string.photo_error,vm.state.value.error)
 }
 @Test fun confirmationDoesNotUploadWithoutSession() = runTest {
  val repo = AccountFake().apply { active = false }; val vm = AccountViewModel(repo); valid(vm); vm.open(AccountPage.STEP3)
  vm.next(); advanceUntilIdle()
  assertEquals(AccountPage.CONFIRM,vm.state.value.page); assertEquals(0,repo.uploads)
  vm.next(); advanceUntilIdle()
  assertEquals(AccountPage.SUCCESS,vm.state.value.page); assertEquals(1,repo.logins); assertEquals(1,repo.uploads)
 }
 @Test fun repeatedTapCreatesOnlyOneAccount() = runTest {
  val repo = AccountFake(); val vm = AccountViewModel(repo); valid(vm); vm.open(AccountPage.STEP3)
  vm.next(); vm.next(); advanceUntilIdle()
  assertEquals(1,repo.registrations); assertEquals(AccountPage.SUCCESS,vm.state.value.page)
  assertEquals("",vm.form.password)
 }
 @Test fun uploadRetryDoesNotRegisterAgain() = runTest {
  val repo = AccountFake().apply { failUpload = true }; val vm = AccountViewModel(repo); valid(vm); vm.open(AccountPage.STEP3)
  vm.next(); advanceUntilIdle(); assertEquals(AccountPage.STEP3,vm.state.value.page)
  repo.failUpload = false; vm.next(); advanceUntilIdle()
  assertEquals(1,repo.registrations); assertEquals(2,repo.uploads); assertEquals(AccountPage.SUCCESS,vm.state.value.page)
 }
 @Test fun logoutClearsDocumentsAndCredentials() = runTest {
  val vm = AccountViewModel(AccountFake()); valid(vm); vm.open(AccountPage.HOME); vm.logout(); advanceUntilIdle()
  assertEquals(AccountPage.CHOICE,vm.state.value.page); assertNull(vm.form.passport); assertEquals("",vm.form.password)
 }
}
